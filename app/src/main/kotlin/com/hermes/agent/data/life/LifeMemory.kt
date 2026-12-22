package com.hermes.agent.data.life

import android.content.Context
import android.content.SharedPreferences
import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.data.settings.KeystoreSecretCipher
import com.hermes.agent.data.settings.SecretCipher
import com.hermes.agent.data.swarm.SwarmReply
import com.hermes.agent.data.swarm.sameOrigin
import com.jeeves.core.settings.JeevesSettings
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The life-chief memory store on op8, as the two memory tools and the settings screen see it. */
interface LifeApi {
    fun configured(): Boolean
    suspend fun get(path: String): SwarmReply
    suspend fun post(path: String, jsonBody: String): SwarmReply
}

/**
 * URL and the two life-chief tokens, both sealed with the Keystore cipher. The agent token does everyday work (recall, propose,
 * route, pending count); the admin token only lists pending facts and approves, rejects or deletes them. If no agent token is
 * saved the admin token stands in, so an older setup keeps working.
 */
@Singleton
class LifeMemoryStore(
    private val prefs: SharedPreferences,
    private val cipher: SecretCipher,
) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(JeevesSettings.prefs(context), KeystoreSecretCipher())

    var url: String
        get() = prefs.getString(KEY_URL, DEFAULT_URL).orEmpty().ifBlank { DEFAULT_URL }
        set(value) {
            val next = value.trim().trimEnd('/')
            val previous = url // read before the edit
            val edit = prefs.edit().putString(KEY_URL, next)
            // The token was entered for the old server: never send it to another one. Same edit, so never half done.
            if (!sameOrigin(previous, next.ifBlank { DEFAULT_URL })) edit.remove(KEY_TOKEN).remove(KEY_AGENT_TOKEN)
            edit.apply()
        }

    var token: String
        get() = prefs.getString(KEY_TOKEN, "")?.takeIf { it.isNotEmpty() }?.let(cipher::decrypt).orEmpty()
        set(value) = prefs.edit().putString(KEY_TOKEN, cipher.encrypt(value.trim())).apply()

    var agentToken: String
        get() = prefs.getString(KEY_AGENT_TOKEN, "")?.takeIf { it.isNotEmpty() }?.let(cipher::decrypt).orEmpty()
        set(value) = prefs.edit().putString(KEY_AGENT_TOKEN, cipher.encrypt(value.trim())).apply()

    fun clearToken() = prefs.edit().remove(KEY_TOKEN).remove(KEY_AGENT_TOKEN).apply()

    companion object {
        const val DEFAULT_URL = "http://op8-server.tail7dc9bd.ts.net:9912"
        private const val KEY_URL = "life_mem_url"
        private const val KEY_TOKEN = "life_mem_token"
        private const val KEY_AGENT_TOKEN = "life_mem_agent_token"
    }
}

/** Only these calls need the admin token; everything else (recall, propose, route, pending count) uses the agent token. */
internal fun lifeNeedsAdmin(method: String, path: String): Boolean =
    path == "/memory/pending" || (method == "POST" && path in setOf("/memory/approve", "/memory/reject", "/memory/delete"))

/** The token to send for this call, or null when it needs the admin token and none is saved. Without an agent token the admin one stands in. */
internal fun lifeTokenFor(method: String, path: String, admin: String, agent: String): String? =
    if (lifeNeedsAdmin(method, path)) admin.ifEmpty { null } else agent.ifEmpty { admin }.ifEmpty { null }

@Singleton
class LifeClient @Inject constructor(
    private val rawClient: OkHttpClient,
    private val tailnet: TailnetNode,
    private val store: LifeMemoryStore,
) : LifeApi {
    private val client: OkHttpClient
        get() = tailnet.wrap(rawClient).newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()

    override fun configured(): Boolean = (store.token.isNotEmpty() || store.agentToken.isNotEmpty()) && store.url.isNotBlank()

    override suspend fun get(path: String): SwarmReply = call("GET", path) { it.get() }

    override suspend fun post(path: String, jsonBody: String): SwarmReply =
        call("POST", path) { it.post(jsonBody.toRequestBody("application/json".toMediaType())) }

    private suspend fun call(method: String, path: String, build: (Request.Builder) -> Request.Builder): SwarmReply =
        withContext(Dispatchers.IO) {
            val url = (store.url + path).toHttpUrlOrNull() ?: return@withContext SwarmReply(-1, "invalid memory URL")
            if (TailnetNode.isTailnetHost(url.host) && !tailnet.awaitRunning(15_000L)) {
                return@withContext SwarmReply(-1, "the tailnet node is not running")
            }
            val token = lifeTokenFor(method, path, store.token, store.agentToken)
                ?: return@withContext SwarmReply(-1, "this needs the admin token, which is not saved")
            val request = build(Request.Builder().url(url).header("Authorization", "Bearer $token")).build()
            try {
                client.newCall(request).execute().use { SwarmReply(it.code, it.body?.string().orEmpty()) }
            } catch (e: IOException) {
                SwarmReply(-1, e.message ?: e.javaClass.simpleName)
            }
        }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LifeModule {
    @Binds
    abstract fun bindLifeApi(client: LifeClient): LifeApi
}
