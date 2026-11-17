package com.hermes.agent.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.homeassistant.HaAction
import com.hermes.agent.data.homeassistant.HaCommandException
import com.hermes.agent.data.homeassistant.HaConnectionException
import com.hermes.agent.data.homeassistant.HaDashboard
import com.hermes.agent.data.homeassistant.HaDashboardModel
import com.hermes.agent.data.homeassistant.HaDashboardPrefs
import com.hermes.agent.data.homeassistant.HaDashboardRepository
import com.hermes.agent.data.homeassistant.HaFeed
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.data.homeassistant.HaSafety
import com.hermes.agent.data.homeassistant.HaState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/** What the dashboard screen shows. */
sealed interface HaScreenState {
    data class Loading(val text: String) : HaScreenState
    data class Failed(val message: String, val canRetry: Boolean) : HaScreenState

    /**
     * [connected] false: the socket dropped and is being re-opened; the model is the last known.
     * [refreshing]: a pull-to-refresh or a (re)connect is under way behind the data.
     */
    data class Content(val model: HaDashboardModel, val connected: Boolean, val refreshing: Boolean) : HaScreenState
}

/** A turn-off waiting for the user's yes. */
data class HaConfirm(val entityId: String, val name: String)

/**
 * Drives [HaDashboardScreen]. The Home Assistant socket lives exactly as long as the screen is
 * collected: [state] is a WhileSubscribed flow, so leaving the screen (or the app) closes the
 * socket a few seconds later and coming back opens a fresh one. Nothing here polls.
 */
@HiltViewModel
class HaDashboardViewModel @Inject constructor(
    private val repo: HaDashboardRepository,
    private val prefs: HaDashboardPrefs,
) : ViewModel() {

    private val restart = MutableStateFlow(0)
    private val showAll = MutableStateFlow(false)
    private val collapsed = MutableStateFlow<Set<String>>(emptySet())
    private val unavailableOpen = MutableStateFlow<Set<String>>(emptySet())

    /** Optimistic states, entity id to the state we expect; each carries a token so a late reply cannot clear a newer tap. */
    private data class Pending(val expected: String, val token: Long)

    private val pending = MutableStateFlow<Map<String, Pending>>(emptyMap())
    private var tokens = 0L

    private val feed: StateFlow<HaFeed> = restart
        .flatMapLatest { repo.feed() }
        .conflate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HaFeed.Connecting("Connecting…"))

    private val busyIds = MutableStateFlow<Set<String>>(emptySet())
    private val _confirm = MutableStateFlow<HaConfirm?>(null)
    private val _detail = MutableStateFlow<String?>(null)
    private val _messages = Channel<String>(Channel.BUFFERED)

    val confirm: StateFlow<HaConfirm?> = _confirm
    val detailId: StateFlow<String?> = _detail
    val showAllEntities: StateFlow<Boolean> = showAll
    val collapsedSections: StateFlow<Set<String>> = collapsed
    val openUnavailable: StateFlow<Set<String>> = unavailableOpen
    val busy: StateFlow<Set<String>> = busyIds
    val askBeforeOff: StateFlow<Set<String>> = prefs.askBeforeOff

    /** One-shot messages for a snackbar: failures, with what to do about them. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    @Volatile private var lastContent: HaScreenState.Content? = null

    val state: StateFlow<HaScreenState> = combine(
        feed, prefs.pinned, showAll, pending,
    ) { feed, pinned, all, pend ->
        when (feed) {
            is HaFeed.Failed -> HaScreenState.Failed(feed.message, feed.canRetry)
            is HaFeed.Connecting -> lastContent?.copy(connected = false, refreshing = true)
                ?: HaScreenState.Loading(feed.text)
            is HaFeed.Live -> {
                val model = HaDashboard.build(
                    states = feed.states,
                    registry = feed.registry,
                    pinned = pinned,
                    showAll = all,
                    overrides = pend.mapValues { it.value.expected },
                    hourOfDay = LocalTime.now().hour,
                    zone = ZoneId.systemDefault(),
                )
                HaScreenState.Content(model, connected = feed.connected, refreshing = false)
            }
        }.also { if (it is HaScreenState.Content && it.connected) lastContent = it }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HaScreenState.Loading("Connecting…"))

    // ---- screen actions ----

    /** Pull-to-refresh and the Retry button: a fresh connection and a fresh read of the registries. */
    fun refresh() {
        restart.update { it + 1 }
    }

    fun setShowAll(value: Boolean) { showAll.value = value }

    fun toggleSection(id: String) = collapsed.update { if (id in it) it - id else it + id }

    fun toggleUnavailable(id: String) = unavailableOpen.update { if (id in it) it - id else it + id }

    fun openDetail(entityId: String) { _detail.value = entityId }
    fun closeDetail() { _detail.value = null }

    fun setPinned(entityId: String, value: Boolean) = prefs.setPinned(entityId, value)
    fun setAskBeforeOff(entityId: String, value: Boolean) = prefs.setAskBeforeOff(entityId, value)

    // ---- controlling things ----

    /** A tap on a tile: flips a switch, light or input_boolean; runs a script or scene. */
    fun onTap(item: HaItem) {
        if (!item.available) return
        when (item.action) {
            HaAction.TOGGLE -> setOn(item.entityId, item.name, turnOn = !effectiveOn(item.entityId, item.on))
            HaAction.RUN -> run(item)
            HaAction.NONE -> Unit
        }
    }

    /**
     * The one place a switch is turned on or off from, for tiles and the detail sheet alike, so the
     * "ask before switching off" rule cannot be skipped by a second path.
     */
    fun setOn(entityId: String, name: String, turnOn: Boolean) {
        if (!turnOn) {
            val friendly = (feed.value as? HaFeed.Live)?.states?.get(entityId)?.friendlyName
            if (HaSafety.needsConfirmOff(entityId, friendly ?: name, prefs.askBeforeOff.value)) {
                _confirm.value = HaConfirm(entityId, name)
                return
            }
        }
        perform(entityId, name, turnOn)
    }

    fun confirmOff() {
        val c = _confirm.value ?: return
        _confirm.value = null
        perform(c.entityId, c.name, turnOn = false)
    }

    fun cancelConfirm() { _confirm.value = null }

    fun setBrightness(entityId: String, name: String, percent: Int) {
        viewModelScope.launch {
            try {
                repo.callService("light", "turn_on", entityId, buildJsonObject { put("brightness_pct", percent.coerceIn(1, 100)) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.trySend(failureText("change the brightness of $name", e))
            }
        }
    }

    private fun effectiveOn(entityId: String, serverOn: Boolean): Boolean =
        pending.value[entityId]?.let { it.expected == "on" } ?: serverOn

    private fun perform(entityId: String, name: String, turnOn: Boolean) {
        val domain = entityId.substringBefore('.')
        val expected = if (turnOn) "on" else "off"
        val token = ++tokens
        pending.update { it + (entityId to Pending(expected, token)) }
        viewModelScope.launch {
            var failure: String? = null
            try {
                repo.callService(domain, if (turnOn) "turn_on" else "turn_off", entityId)
                // The command is accepted; the device may still not follow (offline plug, flaky cloud).
                val followed = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
                    feed.first { (it as? HaFeed.Live)?.states?.get(entityId)?.state == expected }
                } != null
                if (!followed) failure = "$name didn't switch ${if (turnOn) "on" else "off"} — it may be offline."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = failureText("switch $name ${if (turnOn) "on" else "off"}", e)
            } finally {
                // Success or not, the server's state is the truth again; a newer tap keeps its own.
                pending.update { if (it[entityId]?.token == token) it - entityId else it }
            }
            failure?.let { _messages.trySend(it) }
        }
    }

    private fun run(item: HaItem) {
        val id = item.entityId
        if (id in busyIds.value) return
        busyIds.update { it + id }
        viewModelScope.launch {
            try {
                repo.callService(item.domain, "turn_on", id)
                _messages.trySend(if (item.domain == "scene") "Activated ${item.name}" else "Started ${item.name}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.trySend(failureText("run ${item.name}", e))
            } finally {
                busyIds.update { it - id }
            }
        }
    }

    private fun failureText(what: String, e: Exception): String = when (e) {
        is HaCommandException -> "Couldn't $what: ${e.message}"
        is HaConnectionException -> "Couldn't $what — not connected to Home Assistant. Pull down to reconnect."
        else -> "Couldn't $what (${e.javaClass.simpleName})."
    }

    /** The raw state behind a tile, for the detail sheet. */
    fun stateOf(entityId: String): HaState? = (feed.value as? HaFeed.Live)?.states?.get(entityId)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val CONFIRM_TIMEOUT_MS = 8_000L
    }
}
