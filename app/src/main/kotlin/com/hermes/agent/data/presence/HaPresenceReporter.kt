package com.hermes.agent.data.presence

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.domain.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The device side of reporting: is there a network, and is the embedded tailnet node up. */
interface HaPresenceLink {
    fun online(): Boolean

    /** Brings the embedded node up if the user left it on and waits at most [timeoutMs]. */
    suspend fun awaitTailnet(timeoutMs: Long): Boolean
}

data class HttpReply(val code: Int, val body: String)

/** Plain HTTP over the tailnet. Implementations throw [IOException] on transport failure. */
interface HaPresenceHttp {
    /** POST with an empty body. */
    suspend fun postEmpty(url: String): HttpReply

    /** GET with an optional bearer token. */
    suspend fun get(url: String, bearer: String?): HttpReply
}

/** The Home Assistant long-lived token the `home_assistant` agent tool already uses. */
fun interface HaTokenSource {
    suspend fun token(): String
}

enum class ReportOutcome(val delivered: Boolean) {
    /** Webhook answered 2xx and the check entity now shows the expected state. */
    CONFIRMED(true),

    /** Webhook answered 2xx; no check entity is set, so there is nothing to verify against. */
    ACCEPTED_UNVERIFIED(true),

    /** Webhook answered 2xx but the check entity did not change (Home Assistant answers 200 even when it did nothing). */
    NOT_CONFIRMED(false),
    HTTP_ERROR(false),
    NETWORK_ERROR(false),
    OFFLINE(false),
    TAILNET_DOWN(false),
    NOT_CONFIGURED(false),
}

data class ReportResult(val outcome: ReportOutcome, val detail: String)

/**
 * Tells Home Assistant the phone arrived or left: POST to `http://<tailnet name>:<port>/api/webhook/<id>`
 * over the embedded tailnet, then, when a check entity is set, reads that entity back and compares.
 *
 * The webhook id never appears in a log line, an exception message, a result line or a flow: failures
 * are described by fixed phrases, HTTP codes and exception class names only.
 */
@Singleton
class HaPresenceReporter @Inject constructor(
    private val store: HaPresenceStore,
    private val link: HaPresenceLink,
    private val http: HaPresenceHttp,
    private val tokens: HaTokenSource,
) {
    suspend fun report(state: PresenceState): ReportResult {
        val config = store.config()
            ?: return ReportResult(ReportOutcome.NOT_CONFIGURED, "set the home network check")
        val kind = if (state == PresenceState.HOME) WebhookKind.ARRIVED else WebhookKind.LEFT
        val id = store.webhookId(kind)
        if (id.isEmpty()) {
            return ReportResult(ReportOutcome.NOT_CONFIGURED, "the ${label(state)} webhook is not set")
        }
        if (config.tailnetHost.isEmpty()) {
            return ReportResult(ReportOutcome.NOT_CONFIGURED, "set the Home Assistant tailnet name")
        }
        // Cleartext is only permitted for MagicDNS names; a raw 100.x address would be refused.
        if (!config.tailnetHost.trimEnd('.').endsWith(".ts.net")) {
            return ReportResult(ReportOutcome.NOT_CONFIGURED, "the tailnet name must be a .ts.net name, not an address")
        }
        if (!link.online()) {
            return ReportResult(ReportOutcome.OFFLINE, "no network, will retry")
        }
        if (!link.awaitTailnet(TAILNET_WAIT_MS)) {
            return ReportResult(ReportOutcome.TAILNET_DOWN, "tailnet node is not running (start it in Settings > Tailnet)")
        }

        val post = try {
            http.postEmpty(HaPresenceInput.webhookUrl(config.tailnetHost, config.tailnetPort, id))
        } catch (e: IOException) {
            return ReportResult(ReportOutcome.NETWORK_ERROR, "unreachable (${e.javaClass.simpleName})")
        }
        if (post.code !in 200..299) {
            return ReportResult(ReportOutcome.HTTP_ERROR, "webhook answered HTTP ${post.code}")
        }
        if (config.checkEntity.isEmpty()) {
            return ReportResult(ReportOutcome.ACCEPTED_UNVERIFIED, "reported (HTTP ${post.code}, no check entity set)")
        }
        return readBack(config, if (state == PresenceState.HOME) "on" else "off")
    }

    private suspend fun readBack(config: HaPresenceConfig, expected: String): ReportResult {
        val token = tokens.token().trim()
        if (token.isEmpty()) {
            return ReportResult(ReportOutcome.NOT_CONFIRMED, "reported, NOT confirmed (no Home Assistant token in Settings > Connections)")
        }
        val url = HaPresenceInput.stateUrl(config.tailnetHost, config.tailnetPort, config.checkEntity)
        var seen = "unknown"
        repeat(READBACK_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(READBACK_GAP_MS)
            val reply = try {
                http.get(url, token)
            } catch (e: IOException) {
                return ReportResult(ReportOutcome.NETWORK_ERROR, "reported, NOT confirmed (read-back ${e.javaClass.simpleName})")
            }
            if (reply.code !in 200..299) {
                return ReportResult(ReportOutcome.NOT_CONFIRMED, "reported, NOT confirmed (read-back HTTP ${reply.code})")
            }
            seen = stateOf(reply.body)
            if (seen == expected) return ReportResult(ReportOutcome.CONFIRMED, "reported, confirmed (entity $expected)")
        }
        return ReportResult(ReportOutcome.NOT_CONFIRMED, "reported, NOT confirmed (entity is $seen)")
    }

    private fun stateOf(body: String): String = try {
        Json.parseToJsonElement(body).jsonObject["state"]?.jsonPrimitive?.contentOrNull.orEmpty()
            .take(MAX_STATE_CHARS).ifEmpty { "unknown" }
    } catch (e: Exception) {
        "unreadable"
    }

    companion object {
        /** The node came up in about 2.5 s on the test phone; allow for a cold radio. */
        const val TAILNET_WAIT_MS = 15_000L
        const val READBACK_ATTEMPTS = 4
        const val READBACK_GAP_MS = 1_500L
        private const val MAX_STATE_CHARS = 20

        fun label(state: PresenceState) = if (state == PresenceState.HOME) "arrived" else "left"
    }
}

/**
 * Real [HaPresenceHttp]: a dedicated client with no logging interceptor (the app's shared client
 * logs full URLs in debug builds, and the webhook id is part of the path), routed through the
 * embedded tailnet node. Redirects are not followed, so neither the id nor the token can be sent
 * anywhere the user did not name.
 */
@Singleton
class OkHttpHaPresenceHttp @Inject constructor(
    private val tailnet: TailnetNode,
) : HaPresenceHttp {
    private val base: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    override suspend fun postEmpty(url: String): HttpReply = execute(
        Request.Builder().url(parse(url)).post(ByteArray(0).toRequestBody(null)).build(),
    )

    override suspend fun get(url: String, bearer: String?): HttpReply = execute(
        Request.Builder().url(parse(url)).apply { bearer?.let { header("Authorization", "Bearer $it") } }.get().build(),
    )

    // Not "invalid URL: $url": the message would carry the webhook id into a log.
    private fun parse(url: String) = url.toHttpUrlOrNull() ?: throw IOException("invalid request")

    private suspend fun execute(request: Request): HttpReply = withContext(Dispatchers.IO) {
        tailnet.wrap(base).newCall(request).execute().use { HttpReply(it.code, it.body?.string().orEmpty()) }
    }
}

/** Real [HaPresenceLink]: connectivity from the system, the node from [TailnetNode]. */
@Singleton
class AndroidHaPresenceLink @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tailnet: TailnetNode,
) : HaPresenceLink {
    override fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override suspend fun awaitTailnet(timeoutMs: Long): Boolean = tailnet.awaitRunning(timeoutMs)
}

/** Real [HaTokenSource]: the token saved under Settings > Connections > Home Assistant. */
@Singleton
class SettingsHaTokenSource @Inject constructor(
    private val settings: SettingsRepository,
) : HaTokenSource {
    override suspend fun token(): String = settings.current().homeAssistantToken
}
