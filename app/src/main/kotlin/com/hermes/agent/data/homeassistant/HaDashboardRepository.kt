package com.hermes.agent.data.homeassistant

import com.hermes.agent.data.hamobile.HaBackoff
import com.hermes.agent.data.hamobile.HaEndpoint
import com.hermes.agent.data.hamobile.HaEndpointException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** What the dashboard screen is told, newest last. */
sealed interface HaFeed {
    /** Opening the connection or loading the registries; [text] says which. */
    data class Connecting(val text: String) : HaFeed

    /**
     * Everything is loaded. [connected] false means the socket dropped and a retry is under way:
     * the data is the last known, shown as such.
     */
    data class Live(val registry: HaRegistry, val states: Map<String, HaState>, val connected: Boolean = true) : HaFeed

    /** Nothing more will happen on its own. [canRetry] false means the user must change a setting. */
    data class Failed(val message: String, val canRetry: Boolean) : HaFeed
}

/**
 * The native dashboard's link to Home Assistant. [feed] is a cold flow: collecting it opens one
 * WebSocket (through [HaEndpoint], so a tailnet host gets its forward), loads areas, entities and
 * devices once, subscribes to `subscribe_entities` once and emits the merged picture on every
 * change; cancelling the collection closes the socket and gives the forward back, synchronously.
 * It is separate from the push socket, which has its own lifetime.
 */
@Singleton
class HaDashboardRepository @Inject constructor(
    private val endpoint: HaEndpoint,
) {
    private val http: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        // The WebSocket-level ping is the keepalive; a missing pong fails the socket.
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    @Volatile private var current: HaSession? = null

    fun feed(): Flow<HaFeed> = flow {
        val owner = Any()
        var attempt = 0
        var last: HaFeed.Live? = null
        val connecting = HaFeed.Connecting(if (endpoint.viaTailnet()) "Connecting over tailnet…" else "Connecting…")
        try {
            while (true) {
                emit(last?.copy(connected = false) ?: connecting)
                val outcome = runOnce(owner) { emit(it) }
                when (outcome) {
                    is Outcome.Fatal -> {
                        emit(HaFeed.Failed(outcome.message, canRetry = false))
                        return@flow
                    }
                    is Outcome.Dropped -> {
                        if (outcome.live != null) {
                            last = outcome.live
                            attempt = 0
                        } else if (last == null) {
                            // Never got in: say so now rather than retrying behind a spinner.
                            emit(HaFeed.Failed(outcome.message, canRetry = true))
                            return@flow
                        }
                    }
                }
                attempt++
                if (attempt > MAX_RETRIES) {
                    emit(HaFeed.Failed((outcome as Outcome.Dropped).message, canRetry = true))
                    return@flow
                }
                delay(HaBackoff.delayMs(attempt - 1, Random.nextDouble()))
            }
        } finally {
            current = null
        }
    }

    /** `domain.service` on [entityId] over the live socket. Throws a [HaCommandException] or [HaConnectionException]. */
    suspend fun callService(domain: String, service: String, entityId: String, data: JsonObject? = null) {
        val session = current?.takeIf { it.isOpen } ?: throw HaConnectionException("Not connected to Home Assistant")
        session.callService(domain, service, entityId, data)
    }

    private sealed interface Outcome {
        data class Fatal(val message: String) : Outcome
        data class Dropped(val message: String, val live: HaFeed.Live?) : Outcome
    }

    private suspend fun runOnce(owner: Any, emit: suspend (HaFeed) -> Unit): Outcome {
        val lease = endpoint.resolve(owner).getOrElse {
            val failure = (it as? HaEndpointException)?.failure
            val reason = failure?.reason ?: "no endpoint"
            return if (failure?.fatal == true) {
                Outcome.Fatal(setupHint(reason))
            } else {
                Outcome.Dropped(
                    "Couldn't reach Home Assistant over the tailnet — the built-in tailnet node isn't connected. " +
                        "Start it in Settings → Connections and sign in, then try again.",
                    null,
                )
            }
        }
        var session: HaSession? = null
        var live: HaFeed.Live? = null
        try {
            session = try {
                HaSession.open(http, lease.wsUrl, lease.token())
            } catch (e: HaAuthException) {
                return Outcome.Fatal("Home Assistant rejected the saved access token. Create a new long-lived token and save it in Settings → Connections.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Outcome.Dropped("Couldn't reach Home Assistant — check that the server is up and, away from home, that the tailnet node is connected.", null)
            }
            current = session
            emit(HaFeed.Connecting("Loading your home…"))
            val registry: HaRegistry
            val events: kotlinx.coroutines.channels.Channel<JsonObject>
            try {
                val s = session
                val (reg, ch) = coroutineScope {
                    val areas = async { s.request("config/area_registry/list") }
                    val entities = async { s.request("config/entity_registry/list") }
                    val devices = async { s.request("config/device_registry/list") }
                    val parsed = HaRegistry.parse(areas.await(), entities.await(), devices.await())
                    parsed to s.subscribe("subscribe_entities")
                }
                registry = reg
                events = ch
            } catch (e: CancellationException) {
                throw e
            } catch (e: HaCommandException) {
                return Outcome.Fatal("Home Assistant refused to share its devices (${e.code}). The saved token needs administrator rights.")
            } catch (e: Exception) {
                return Outcome.Dropped("The connection to Home Assistant dropped while loading.", null)
            }
            var states: Map<String, HaState> = emptyMap()
            // The first event is the whole picture; wait for it so the screen never shows an empty home.
            val first = try {
                withTimeout(FIRST_EVENT_TIMEOUT_MS) { events.receiveCatching().getOrNull() }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                null
            } ?: return Outcome.Dropped("Home Assistant connected but sent nothing.", null)
            states = HaStateReducer.apply(states, first)
            live = HaFeed.Live(registry, states)
            emit(live)
            while (true) {
                val event = events.receiveCatching().getOrNull() ?: break
                // Several diffs often queue up behind a slow collector: fold them before emitting.
                states = HaStateReducer.apply(states, event)
                while (true) {
                    val more = events.tryReceive().getOrNull() ?: break
                    states = HaStateReducer.apply(states, more)
                }
                live = HaFeed.Live(registry, states)
                emit(live)
            }
            return Outcome.Dropped("The connection to Home Assistant was lost.", live)
        } finally {
            session?.close()
            if (current === session) current = null
            lease.release()
        }
    }

    private fun setupHint(reason: String): String = when {
        reason.contains("URL") -> "Set the Home Assistant URL in Settings → Connections first."
        reason.contains("token") -> "Save a Home Assistant long-lived access token in Settings → Connections first."
        else -> reason
    }

    private companion object {
        const val MAX_RETRIES = 4
        const val FIRST_EVENT_TIMEOUT_MS = 20_000L
    }
}
