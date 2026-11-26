package com.hermes.agent.data.homeassistant

import com.hermes.agent.data.hamobile.HaWsFrames
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** The token was refused. Retrying cannot help; HA may ban repeated failures. */
class HaAuthException : Exception("Home Assistant rejected the access token")

/** HA answered a command with `success: false`. */
class HaCommandException(val code: String, message: String) : Exception(message)

/** The socket is gone or never opened. */
class HaConnectionException(message: String) : Exception(message)

/**
 * One authenticated Home Assistant WebSocket for the dashboard: request/response by message id,
 * plus event subscriptions. It belongs to whoever opened it, who must [close] it; it never
 * reconnects by itself (the owner decides whether to). Frames are parsed defensively: one odd frame
 * is dropped, never fatal.
 */
class HaSession private constructor() {
    private lateinit var socket: WebSocket

    private val nextId = AtomicInteger(1)
    private val sendLock = Any()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()
    private val subscriptions = ConcurrentHashMap<Int, Channel<JsonObject>>()
    private val authResult = CompletableDeferred<Unit>()

    /** Completes (normally) when the socket ends, whatever the reason; the value says why. */
    val closed = CompletableDeferred<String>()

    val isOpen: Boolean get() = !closed.isCompleted

    private val listener = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
            when ((obj["type"] as? JsonPrimitive)?.contentOrNull) {
                "auth_required" -> webSocket.send(HaWsFrames.auth(token))
                "auth_ok" -> authResult.complete(Unit)
                "auth_invalid" -> authResult.completeExceptionally(HaAuthException())
                "result" -> obj.id()?.let { pending.remove(it)?.complete(obj) }
                "event" -> obj.id()?.let { subscriptions[it]?.trySend((obj["event"] as? JsonObject) ?: return) }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
            end("connection closed")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end("connection closed")

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            // Class name only: a message could carry the URL.
            end("connection lost (${t.javaClass.simpleName})")
        }
    }

    private lateinit var token: String

    private fun end(reason: String) {
        closed.complete(reason)
        authResult.completeExceptionally(HaConnectionException(reason))
        val gone = HaConnectionException(reason)
        pending.values.forEach { it.completeExceptionally(gone) }
        pending.clear()
        subscriptions.values.forEach { it.close() }
    }

    /** Sends a command and returns the `result` payload. Throws [HaCommandException] on `success: false`. */
    suspend fun request(type: String, fields: JsonObject = JsonObject(emptyMap()), timeoutMs: Long = REQUEST_TIMEOUT_MS): JsonElement? {
        val reply = send(type, fields, timeoutMs)
        return reply["result"]
    }

    /**
     * Numbers and sends one command. HA requires every id to be higher than the last one it saw on
     * the socket ("id_reuse" otherwise), so taking the number and queueing the frame happen together
     * under [sendLock]: parallel requests (the registry lists) used to take 1..4 and go out 2,1,3,4.
     * [beforeSend] sees the id first, for a subscription whose events may follow the reply at once.
     */
    private suspend fun send(type: String, fields: JsonObject, timeoutMs: Long, beforeSend: (Int) -> Unit = {}): JsonObject {
        if (!isOpen) throw HaConnectionException("not connected")
        val waiter = CompletableDeferred<JsonObject>()
        val id: Int
        val sent: Boolean
        synchronized(sendLock) {
            id = nextId.getAndIncrement()
            beforeSend(id)
            pending[id] = waiter
            val frame = buildJsonObject {
                put("id", id)
                put("type", type)
                fields.forEach { (k, v) -> put(k, v) }
            }
            sent = socket.send(frame.toString())
        }
        if (!sent) {
            pending.remove(id)
            throw HaConnectionException("not connected")
        }
        val reply = try {
            withTimeout(timeoutMs) { waiter.await() }
        } catch (e: TimeoutCancellationException) {
            pending.remove(id)
            throw HaConnectionException("Home Assistant did not answer in time")
        }
        if ((reply["success"] as? JsonPrimitive)?.booleanOrNull != true) {
            val err = reply["error"] as? JsonObject
            throw HaCommandException(
                (err?.get("code") as? JsonPrimitive)?.contentOrNull ?: "unknown",
                (err?.get("message") as? JsonPrimitive)?.contentOrNull ?: "Home Assistant refused the command",
            )
        }
        return reply
    }

    /**
     * Starts an event subscription. Events arrive on the returned channel, in order and none
     * dropped; it closes when the socket does. The subscription's confirmation is awaited first.
     */
    suspend fun subscribe(type: String, fields: JsonObject = JsonObject(emptyMap())): Channel<JsonObject> {
        val channel = Channel<JsonObject>(Channel.UNLIMITED)
        // Registered before the frame leaves, because HA may send the first event right behind the reply.
        var id = -1
        try {
            send(type, fields, REQUEST_TIMEOUT_MS) { id = it; subscriptions[it] = channel }
        } catch (e: Exception) {
            if (id >= 0) subscriptions.remove(id)
            channel.close()
            throw e
        }
        return channel
    }

    /** `domain.service` on one entity. [data] is merged into the service data. */
    suspend fun callService(domain: String, service: String, entityId: String, data: JsonObject? = null) {
        request(
            "call_service",
            buildJsonObject {
                put("domain", domain)
                put("service", service)
                put("target", buildJsonObject { put("entity_id", entityId) })
                if (data != null && data.isNotEmpty()) put("service_data", data)
            },
            CALL_TIMEOUT_MS,
        )
    }

    fun close() {
        socket.cancel()
        end("closed")
    }

    private fun JsonObject.id(): Int? = (this["id"] as? JsonPrimitive)?.intOrNull

    companion object {
        const val REQUEST_TIMEOUT_MS = 15_000L
        const val CALL_TIMEOUT_MS = 15_000L
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Opens [wsUrl] ("ws://host/api/websocket") and authenticates with [token]. Throws
         * [HaAuthException] when the token is refused and [HaConnectionException] when the socket
         * cannot be opened or does not answer within [authTimeoutMs].
         */
        suspend fun open(client: OkHttpClient, wsUrl: String, token: String, authTimeoutMs: Long = 15_000L): HaSession {
            val session = HaSession()
            session.token = token
            session.socket = client.newWebSocket(
                Request.Builder().url(wsUrl.replaceFirst("ws", "http")).build(),
                session.listener,
            )
            try {
                withTimeout(authTimeoutMs) { session.authResult.await() }
            } catch (e: TimeoutCancellationException) {
                session.close()
                throw HaConnectionException("Home Assistant did not answer in time")
            } catch (e: Exception) {
                session.close()
                throw e
            }
            return session
        }
    }
}
