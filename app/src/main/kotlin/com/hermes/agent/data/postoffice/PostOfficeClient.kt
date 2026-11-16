package com.hermes.agent.data.postoffice

import com.hermes.agent.data.remote.TailnetNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** One mail on the night desk's read-only outbox feed. */
data class FeedItem(
    val cursor: Long,
    val sourceId: String,
    val thread: String,
    val kind: String,
    val sender: String,
    val text: String,
    /** Unix seconds the desk received it; 0 when absent. */
    val created: Double,
)

sealed interface FeedPage {
    data class Ok(val items: List<FeedItem>, val cursor: Long) : FeedPage

    /** HTTP 401/403: the feed token was refused. */
    data object Unauthorized : FeedPage

    /** Unreachable host, timeout, bad URL, unexpected status or body. */
    data class Failure(val message: String) : FeedPage
}

/**
 * Pulls mail from the Post Office night desk's feed: `GET {url}/v1/outbox?after=&limit=` with
 * the read-only feed bearer token. Response shape (po-nightdesk.py `outbox_get`):
 * `{"ok":true,"items":[{"cursor","source_id","thread","kind","sender","text","created"}],"cursor":N}`.
 */
@Singleton
class PostOfficeClient @Inject constructor(
    private val rawClient: OkHttpClient,
    private val tailnet: TailnetNode,
    private val json: Json,
) {
    private val client: OkHttpClient
        get() = tailnet.wrap(rawClient).newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()

    /**
     * Call once per pull, before the first [fetch]. When [baseUrl] points at a tailnet host this
     * waits (at most [timeoutMs]) for the embedded tailnet node: a background run starts the
     * process cold, and a request sent while the node is still coming up gets HTTP 502 from the
     * local proxy. Returns null when it is fine to send, or a failure message when the node is
     * not running (nothing should be sent; the next period retries). Other hosts never wait.
     */
    suspend fun awaitTailnet(baseUrl: String, timeoutMs: Long = TAILNET_WAIT_MS): String? {
        val host = baseUrl.trim().toHttpUrlOrNull()?.host
        if (!TailnetNode.isTailnetHost(host)) return null
        return if (tailnet.awaitRunning(timeoutMs)) null else TAILNET_NOT_READY
    }

    suspend fun fetch(baseUrl: String, token: String, after: Long, limit: Int = PAGE_SIZE): FeedPage =
        withContext(Dispatchers.IO) {
            val url = "${baseUrl.trim().trimEnd('/')}/v1/outbox".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("after", after.toString())
                ?.addQueryParameter("limit", limit.toString())
                ?.build()
                ?: return@withContext FeedPage.Failure("invalid feed URL")
            val request = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.code == 401 || response.code == 403 -> FeedPage.Unauthorized
                        !response.isSuccessful -> FeedPage.Failure("HTTP ${response.code}")
                        else -> parse(response.body?.string().orEmpty(), after)
                    }
                }
            } catch (e: IOException) {
                FeedPage.Failure("unreachable (${e.javaClass.simpleName})")
            } catch (e: RuntimeException) {
                FeedPage.Failure("failed (${e.javaClass.simpleName})")
            }
        }

    internal fun parse(body: String, after: Long): FeedPage = try {
        val root = json.parseToJsonElement(body).jsonObject
        val items = root["items"]?.jsonArray.orEmpty().mapNotNull { it.asItem() }
        val cursor = root["cursor"]?.jsonPrimitive?.longOrNull ?: items.lastOrNull()?.cursor ?: after
        FeedPage.Ok(items, cursor)
    } catch (e: Exception) {
        FeedPage.Failure("unexpected response")
    }

    private fun JsonElement.asItem(): FeedItem? {
        val o = jsonObject
        val sourceId = o["source_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
        val text = o["text"]?.jsonPrimitive?.contentOrNull ?: return null
        return FeedItem(
            cursor = o["cursor"]?.jsonPrimitive?.longOrNull ?: return null,
            sourceId = sourceId,
            thread = o["thread"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            sender = o["sender"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            text = text,
            created = o["created"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
        )
    }

    companion object {
        const val PAGE_SIZE = 50

        /** Background runs have a 10 minute WorkManager budget; 20 s covers a cold node start. */
        const val TAILNET_WAIT_MS = 20_000L
        const val TAILNET_NOT_READY = "tailnet node is not running yet, will retry"
    }
}
