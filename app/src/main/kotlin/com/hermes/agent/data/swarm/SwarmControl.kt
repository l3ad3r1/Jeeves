package com.hermes.agent.data.swarm

import android.content.Context
import android.content.SharedPreferences
import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.data.settings.KeystoreSecretCipher
import com.hermes.agent.data.settings.SecretCipher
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

/** A reply from the swarm control endpoint; [code] is -1 when the request never got an answer. */
data class SwarmReply(val code: Int, val body: String) {
    val ok: Boolean get() = code in 200..299
}

/** The swarm control endpoint on op8, as the two swarm tools and the settings screen see it. */
interface SwarmApi {
    fun configured(): Boolean
    suspend fun get(path: String): SwarmReply
    suspend fun post(path: String, jsonBody: String): SwarmReply
}

/**
 * Where the swarm control endpoint is and the token it wants. The token is a credential, so it is
 * sealed with the same Android Keystore cipher as the app's other keys. Same prefs file and shape as
 * [com.hermes.agent.data.postoffice.PostOfficeFeedStore].
 */
@Singleton
class SwarmControlStore(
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
            if (!sameOrigin(previous, next.ifBlank { DEFAULT_URL })) edit.remove(KEY_TOKEN)
            edit.apply()
        }

    var token: String
        get() = prefs.getString(KEY_TOKEN, "")?.takeIf { it.isNotEmpty() }?.let(cipher::decrypt).orEmpty()
        set(value) = prefs.edit().putString(KEY_TOKEN, cipher.encrypt(value.trim())).apply()

    fun clearToken() = prefs.edit().remove(KEY_TOKEN).apply()

    companion object {
        const val DEFAULT_URL = "http://op8-server.tail7dc9bd.ts.net:9911"
        private const val KEY_URL = "swarm_ctl_url"
        private const val KEY_TOKEN = "swarm_ctl_token"
    }
}

@Singleton
class SwarmClient @Inject constructor(
    private val rawClient: OkHttpClient,
    private val tailnet: TailnetNode,
    private val store: SwarmControlStore,
) : SwarmApi {
    private val client: OkHttpClient
        get() = tailnet.wrap(rawClient).newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()

    override fun configured(): Boolean = store.token.isNotEmpty() && store.url.isNotBlank()

    override suspend fun get(path: String): SwarmReply = call(path) { it.get() }

    override suspend fun post(path: String, jsonBody: String): SwarmReply =
        call(path) { it.post(jsonBody.toRequestBody("application/json".toMediaType())) }

    private suspend fun call(path: String, build: (Request.Builder) -> Request.Builder): SwarmReply =
        withContext(Dispatchers.IO) {
            val base = store.url
            val url = (base + path).toHttpUrlOrNull() ?: return@withContext SwarmReply(-1, "invalid swarm URL")
            if (TailnetNode.isTailnetHost(url.host) && !tailnet.awaitRunning(TAILNET_WAIT_MS)) {
                return@withContext SwarmReply(-1, "the tailnet node is not running")
            }
            val request = build(Request.Builder().url(url).header("Authorization", "Bearer ${store.token}")).build()
            try {
                client.newCall(request).execute().use { SwarmReply(it.code, it.body?.string().orEmpty()) }
            } catch (e: IOException) {
                SwarmReply(-1, e.message ?: e.javaClass.simpleName)
            }
        }

    private companion object {
        const val TAILNET_WAIT_MS = 15_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SwarmModule {
    @Binds
    abstract fun bindSwarmApi(client: SwarmClient): SwarmApi
}
