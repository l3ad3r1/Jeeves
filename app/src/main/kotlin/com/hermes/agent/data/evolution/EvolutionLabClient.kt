package com.hermes.agent.data.evolution

import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.domain.settings.CloudProviderProfile
import com.hermes.agent.domain.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone's connection to the PC evolution lab, which sits behind the Hermes compute relay
 * (`<relay>/v1/eval-cases`, `/v1/skills`, `/v1/skill-updates`) and uses the relay's own token.
 *
 * Only a provider on the user's own tailnet is ever considered, and only one that answers the
 * relay's lab probe, so nothing sent here can reach a cloud API.
 */
@Singleton
class EvolutionLabClient @Inject constructor(
    private val settings: SettingsRepository,
    private val tailnet: TailnetNode,
    okHttpClient: OkHttpClient,
) {
    private val client = okHttpClient.newBuilder().callTimeout(60, TimeUnit.SECONDS).build()

    /** The relay to talk to, or null when none on the tailnet answers. */
    suspend fun findRelay(): CloudProviderProfile? = withContext(Dispatchers.IO) {
        val candidates = settings.current().cloudProviderProfiles
            .filter { it.enabled && it.apiKey.isNotBlank() && TailnetNode.isTailnetHost(host(it.baseUrl)) }
        if (candidates.isEmpty()) return@withContext null
        // The built-in node lives in this process: right after a launch, or when WorkManager has
        // just started the process for the daily job, it is still connecting and the relay is
        // unreachable. Wait for it rather than report "no relay".
        tailnet.awaitRunning()
        candidates.firstOrNull { profile ->
            runCatching { get(profile, "eval-cases").toString().contains(PROBE_SERVICE) }.getOrDefault(false)
        }
    }

    suspend fun get(relay: CloudProviderProfile, path: String): JsonElement = withContext(Dispatchers.IO) {
        call(relay, path, Request.Builder().get())
    }

    suspend fun post(relay: CloudProviderProfile, path: String, body: JsonElement): JsonElement = withContext(Dispatchers.IO) {
        call(relay, path, Request.Builder().post(body.toString().toRequestBody(JSON_TYPE)))
    }

    private fun call(relay: CloudProviderProfile, path: String, request: Request.Builder): JsonElement {
        val built = request.url(endpoint(relay, path)).header("Authorization", "Bearer ${relay.apiKey}").build()
        client.newCall(built).execute().use { response ->
            val text = response.body?.string().orEmpty()
            check(response.isSuccessful) { "Relay answered ${response.code}" }
            return Json.parseToJsonElement(text)
        }
    }

    private fun host(url: String): String? = url.trim().toHttpUrlOrNull()?.host

    companion object {
        const val PROBE_SERVICE = "hermes-relay-eval-cases"
        private val JSON_TYPE = "application/json".toMediaType()

        /** `<base>/<path>` for an OpenAI-style `.../v1` base, else `<base>/v1/<path>`. */
        fun endpoint(profile: CloudProviderProfile, path: String): String {
            val base = profile.baseUrl.trim().trimEnd('/')
            return if (base.endsWith("/v1")) "$base/$path" else "$base/v1/$path"
        }
    }
}
