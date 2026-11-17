package com.hermes.agent.data.hamobile

import com.hermes.agent.data.remote.TailnetNode
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.ui.dashboard.haForwardTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** How one connection attempt ended. */
internal data class HaPushOutcome(
    /** Reached the subscribed state, so the next retry starts from the shortest delay. */
    val subscribed: Boolean,
    /** Retrying cannot help until the user changes something. */
    val fatal: Boolean,
    val reason: String,
)

/**
 * The local-push WebSocket to Home Assistant: authenticate with the long-lived token, subscribe to
 * `mobile_app/push_notification_channel`, confirm and show every notification, reconnect with
 * backoff. One loop, [runForever], owned by the foreground service; the loop alone decides to
 * reconnect, so a stale socket's callback can never start a second connection.
 *
 * A tailnet host is reached through a loopback forward in the embedded node (OkHttp cannot open a
 * WebSocket through the node's HTTP proxy). The forward is requested afresh on every attempt and
 * never released here: the dashboard screen releases its own, which would close this socket, and
 * the next attempt simply asks again.
 */
@Singleton
class HaPushChannel @Inject constructor(
    private val store: HaMobileStore,
    private val settings: SettingsRepository,
    private val tailnet: TailnetNode,
    private val notifier: HaMobileNotifier,
    private val client: HaMobileClient,
) {
    private val kick = Channel<Unit>(Channel.CONFLATED)

    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        // The WebSocket-level ping is the keepalive; a missing pong fails the socket and we reconnect.
        .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
        .build()

    /** Cuts a backoff wait short, e.g. because the network just came back. */
    fun reconnectNow() { kick.trySend(Unit) }

    suspend fun runForever(scope: CoroutineScope) {
        var attempt = 0
        while (scope.isActive && store.registered) {
            kick.tryReceive()
            store.setLink(HaLinkState.Connecting)
            val outcome = try {
                connectOnce(scope)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HaPushOutcome(false, false, "connection error (${e.javaClass.simpleName})")
            }
            if (outcome.fatal) {
                store.recordChannelError(outcome.reason, System.currentTimeMillis())
                store.setLink(HaLinkState.Stopped(outcome.reason))
                return
            }
            if (outcome.subscribed) attempt = 0 else {
                store.recordChannelError(outcome.reason, System.currentTimeMillis())
                attempt++
            }
            val wait = HaBackoff.delayMs(if (outcome.subscribed) 0 else attempt - 1, Random.nextDouble())
            store.setLink(HaLinkState.Reconnecting(System.currentTimeMillis() + wait))
            withTimeoutOrNull(wait) { kick.receive() }
        }
    }

    private suspend fun connectOnce(scope: CoroutineScope): HaPushOutcome {
        val s = settings.current()
        val base = HaMobileUrls.base(s.homeAssistantUrl)
            ?: return HaPushOutcome(false, true, "the Home Assistant URL is not set")
        val token = s.homeAssistantToken.trim()
        if (token.isEmpty()) return HaPushOutcome(false, true, "no Home Assistant access token saved")
        val webhookId = store.webhookId()
        if (webhookId.isEmpty()) return HaPushOutcome(false, true, "not registered")

        val forwardTarget = haForwardTarget(base)
        val url = if (forwardTarget != null) {
            val addr = tailnet.forward(forwardTarget, FORWARD_WAIT_MS)
                ?: return HaPushOutcome(false, false, "tailnet node is not running")
            HaMobileUrls.websocketViaForward(addr)
        } else {
            HaMobileUrls.websocket(base)
        }

        val protocol = HaPushProtocol(token, webhookId)
        val done = CompletableDeferred<HaPushOutcome>()
        val subscribed = java.util.concurrent.atomic.AtomicBoolean(false)
        val socket = http.newWebSocket(
            Request.Builder().url(url.replaceFirst("ws", "http")).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    for (action in protocol.onMessage(text)) {
                        when (action) {
                            is HaWsAction.Send -> webSocket.send(action.text)
                            HaWsAction.Subscribed -> {
                                subscribed.set(true)
                                store.setLink(HaLinkState.Connected)
                                store.recordLinkAlive(System.currentTimeMillis())
                                store.clearChannelError()
                            }
                            is HaWsAction.Push -> handle(webSocket, protocol, action.push, scope)
                            HaWsAction.AuthInvalid -> done.complete(
                                HaPushOutcome(false, true, "Home Assistant rejected the access token"),
                            )
                            is HaWsAction.SubscribeFailed -> done.complete(
                                HaPushOutcome(false, action.code in FATAL_CODES, "push channel refused (${action.code})"),
                            )
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    // The server hung up. OkHttp reports onClosed only after we answer the close
                    // frame, so without this the link could sit "connected" on a dead socket.
                    webSocket.close(code, null)
                    done.complete(HaPushOutcome(subscribed.get(), false, "connection closed"))
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    done.complete(HaPushOutcome(subscribed.get(), false, "connection closed"))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    // Class name only: a message could carry the URL.
                    done.complete(HaPushOutcome(subscribed.get(), false, "connection lost (${t.javaClass.simpleName})"))
                }
            },
        )
        return try {
            done.await()
        } finally {
            socket.cancel()
        }
    }

    private fun handle(ws: WebSocket, protocol: HaPushProtocol, push: HaPush, scope: CoroutineScope) {
        // HA tears the channel down if a push is not confirmed within 10 s, so confirm first.
        push.confirmId?.let { ws.send(protocol.confirmFrame(it)) }
        val now = System.currentTimeMillis()
        store.recordLinkAlive(now)
        when (push) {
            is HaPush.Show -> {
                if (notifier.show(push)) store.recordNotification(now)
                else store.recordChannelError("notification blocked: allow Jeeves notifications in Android settings", now)
            }
            is HaPush.Clear -> notifier.clear(push.tag)
            is HaPush.RequestLocation -> scope.launch {
                runCatching { client.reportLocation(force = true) }
                    .onFailure { if (it is CancellationException) throw it }
            }
            is HaPush.Ignored -> Timber.tag("HaMobile").d("ignored a pushed command")
        }
    }

    private companion object {
        const val PING_SECONDS = 30L
        const val FORWARD_WAIT_MS = 20_000L
        val FATAL_CODES = setOf("not_found", "unauthorized")
    }
}
