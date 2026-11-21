package com.hermes.agent.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.homeassistant.HaAction
import com.hermes.agent.data.homeassistant.HaChartData
import com.hermes.agent.data.homeassistant.HaChartMath
import com.hermes.agent.data.homeassistant.HaCommand
import com.hermes.agent.data.homeassistant.HaCommands
import com.hermes.agent.data.homeassistant.HaConfirms
import com.hermes.agent.data.homeassistant.HaFence
import com.hermes.agent.data.homeassistant.HaFetchResult
import com.hermes.agent.data.homeassistant.HaGraphSource
import com.hermes.agent.data.homeassistant.HaGraphSpec
import com.hermes.agent.data.homeassistant.HaGraphs
import com.hermes.agent.data.homeassistant.HaRange
import com.hermes.agent.data.homeassistant.HaTodoItem
import kotlinx.serialization.json.JsonElement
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

/**
 * Something waiting for the user's yes: a turn-off, a lock, an alarm, a protected button. [command]
 * is what goes out when they agree; the texts are what the dialog says.
 */
data class HaConfirm(
    val entityId: String,
    val name: String,
    val title: String? = null,
    val message: String? = null,
    val confirmLabel: String? = null,
    val command: HaCommand? = null,
)

/** A graph as the screen sees it: what is drawn, whether a fetch is out, and why the last one failed. */
data class HaChartState(
    val data: HaChartData? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** True when live readings from the state stream are appended to it. */
    val live: Boolean = false,
)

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
    private data class Pending(val state: String?, val attrs: Map<String, JsonElement>, val token: Long)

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
    private val _graphs = MutableStateFlow<Map<String, HaChartState>>(emptyMap())
    private val _ranges = MutableStateFlow<Map<String, HaRange>>(emptyMap())
    private val _expanded = MutableStateFlow<Set<String>>(emptySet())
    private val _settingsOpen = MutableStateFlow<Set<String>>(emptySet())
    private val _automationsOpen = MutableStateFlow(false)

    /** The place picked in the strip under the header; null follows the person. */
    private val _place = MutableStateFlow<String?>(null)
    private val _graphEpoch = MutableStateFlow(0)

    val confirm: StateFlow<HaConfirm?> = _confirm
    val detailId: StateFlow<String?> = _detail
    val showAllEntities: StateFlow<Boolean> = showAll
    val collapsedSections: StateFlow<Set<String>> = collapsed
    val openUnavailable: StateFlow<Set<String>> = unavailableOpen
    val busy: StateFlow<Set<String>> = busyIds
    val askBeforeOff: StateFlow<Set<String>> = prefs.askBeforeOff
    val graphs: StateFlow<Map<String, HaChartState>> = _graphs
    val ranges: StateFlow<Map<String, HaRange>> = _ranges
    val expandedFences: StateFlow<Set<String>> = _expanded
    val settingsOpen: StateFlow<Set<String>> = _settingsOpen
    val automationsOpen: StateFlow<Boolean> = _automationsOpen
    val selectedPlace: StateFlow<String?> = _place

    /** Picking the place the person is in goes back to following them. */
    fun selectPlace(id: String, here: Boolean) { _place.value = if (here) null else id }

    /** Bumped by a pull-to-refresh: visible graphs reload when it changes. */
    val graphEpoch: StateFlow<Int> = _graphEpoch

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
                    overrides = pend.filterValues { it.state != null }.mapValues { it.value.state!! },
                    hourOfDay = LocalTime.now().hour,
                    zone = ZoneId.systemDefault(),
                    attrOverrides = pend.filterValues { it.attrs.isNotEmpty() }.mapValues { it.value.attrs },
                )
                appendLive(feed.states)
                HaScreenState.Content(model, connected = feed.connected, refreshing = false)
            }
        }.also { if (it is HaScreenState.Content && it.connected) lastContent = it }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HaScreenState.Loading("Connecting…"))

    // ---- screen actions ----

    /** Pull-to-refresh and the Retry button: a fresh connection and a fresh read of the registries. */
    fun refresh() {
        // Cached graphs are stale once the socket is rebuilt; the visible ones reload when it is back.
        _graphs.value = emptyMap()
        _graphEpoch.update { it + 1 }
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

    /** A tap on a tile: flips a switch, light, fan or automation; runs a script or scene; presses a button; opens the sheet of the rest. */
    fun onTap(item: HaItem) {
        if (!item.available) return
        when (item.action) {
            HaAction.TOGGLE -> setOn(item.entityId, item.name, turnOn = !effectiveOn(item.entityId, item.on))
            HaAction.RUN -> run(item)
            HaAction.PRESS -> command(HaCommands.press(item.entityId), item.name, "Pressed ${item.name}")
            HaAction.DETAIL -> openDetail(item.entityId)
            HaAction.NONE -> Unit
        }
    }

    /**
     * The one place a switch is turned on or off from, for tiles and the detail sheet alike, so the
     * "ask before switching off" rule cannot be skipped by a second path.
     */
    fun setOn(entityId: String, name: String, turnOn: Boolean) = command(HaCommands.turn(entityId, turnOn), name)

    /**
     * Every command goes through here: it asks first when [HaConfirms] says so, otherwise it goes out
     * at once. A command with an expectation (a switch state, a target temperature) is shown on the
     * tile straight away and rolled back if the server never follows; one without (a button press, a
     * script) shows [done] when HA accepts it.
     */
    fun command(command: HaCommand, name: String, done: String? = null) {
        val friendly = (feed.value as? HaFeed.Live)?.states?.get(command.entityId)?.friendlyName
        HaConfirms.forCommand(command, name, friendly, prefs.askBeforeOff.value)?.let {
            _confirm.value = HaConfirm(command.entityId, name, it.title, it.message, it.confirmLabel, command)
            return
        }
        execute(command, name, done)
    }

    fun confirmOff() {
        val c = _confirm.value ?: return
        _confirm.value = null
        execute(c.command ?: HaCommands.turn(c.entityId, false), c.name, null)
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
        pending.value[entityId]?.state?.let { it == "on" } ?: serverOn

    private fun execute(cmd: HaCommand, name: String, done: String?) {
        if (!cmd.hasExpectation) {
            fire(cmd, name, done)
            return
        }
        val entityId = cmd.entityId
        val token = ++tokens
        pending.update { it + (entityId to Pending(cmd.expectState, cmd.expectAttrs, token)) }
        viewModelScope.launch {
            var failure: String? = null
            try {
                repo.callService(cmd.domain, cmd.service, entityId, cmd.data)
                // The command is accepted; the device may still not follow (offline plug, flaky cloud).
                val followed = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
                    feed.first { f -> (f as? HaFeed.Live)?.states?.get(entityId)?.let(cmd::satisfiedBy) == true }
                } != null
                if (!followed) {
                    failure = when (cmd.service) {
                        "turn_on" -> "$name didn't switch on — it may be offline."
                        "turn_off" -> "$name didn't switch off — it may be offline."
                        else -> "$name didn't respond — it may be offline."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = failureText(cmd.what(name), e)
            } finally {
                // Success or not, the server's state is the truth again; a newer command keeps its own.
                pending.update { if (it[entityId]?.token == token) it - entityId else it }
            }
            failure?.let { _messages.trySend(it) }
        }
    }

    private fun run(item: HaItem) =
        command(HaCommands.run(item.entityId), item.name, if (item.domain == "scene") "Activated ${item.name}" else "Started ${item.name}")

    /** A command with nothing to wait for: a busy mark while it is out, a message when HA accepts it. */
    private fun fire(cmd: HaCommand, name: String, done: String?) {
        val id = cmd.entityId
        if (id in busyIds.value) return
        busyIds.update { it + id }
        viewModelScope.launch {
            try {
                repo.callService(cmd.domain, cmd.service, id, cmd.data)
                done?.let { _messages.trySend(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.trySend(failureText(cmd.what(name), e))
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

    // ---- graphs ----

    fun rangeOf(fenceId: String): HaRange = _ranges.value[fenceId] ?: HaRange.H24

    fun setRange(fenceId: String, range: HaRange) = _ranges.update { it + (fenceId to range) }

    fun toggleFence(id: String) = _expanded.update { if (id in it) it - id else it + id }

    fun toggleSettings(id: String) = _settingsOpen.update { if (id in it) it - id else it + id }

    fun toggleAutomations() = _automationsOpen.update { !it }

    /**
     * Fetches the graphs of [fence] for [range]: only the one shown in the header while the fence is
     * closed ([onlyPrimary]), all of them once it is open. Cached answers are reused for a few
     * minutes; a refresh clears them. Called when a fence comes on screen, so nothing off screen is
     * ever asked for.
     */
    fun loadGraphs(fence: HaFence, range: HaRange, onlyPrimary: Boolean) {
        val specs = HaGraphs.specsFor(fence).filter { !onlyPrimary || it.primary }
        for (spec in specs) {
            val key = graphKey(fence.id, spec.id, range)
            val now = System.currentTimeMillis()
            val have = _graphs.value[key]
            if (have != null && (have.loading || (have.data != null && now - have.data.fetchedAt < CACHE_MS))) continue
            _graphs.update { it + (key to HaChartState(have?.data, loading = true, live = isLive(spec, range))) }
            viewModelScope.launch { fetchGraph(key, spec, range) }
        }
    }

    private fun isLive(spec: HaGraphSpec, range: HaRange) = spec.source == HaGraphSource.HISTORY && range != HaRange.D7

    private suspend fun fetchGraph(key: String, spec: HaGraphSpec, range: HaRange) {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val outcome = try {
            val result: HaFetchResult = repo.fetch(HaGraphs.plan(spec, range, now, zone))
            HaChartState(HaGraphs.assemble(spec, range, now, zone, result), live = isLive(spec, range))
        } catch (e: CancellationException) {
            throw e
        } catch (e: HaConnectionException) {
            HaChartState(error = "Not connected")
        } catch (e: Exception) {
            HaChartState(error = "Couldn't load the graph")
        }
        _graphs.update { it + (key to outcome) }
    }

    /** Adds the newest reading of each live graph's entities, so a graph moves without being re-fetched. */
    private fun appendLive(states: Map<String, HaState>) {
        if (_graphs.value.none { it.value.live && it.value.data != null }) return
        val now = System.currentTimeMillis()
        _graphs.update { map ->
            map.mapValues { (_, st) ->
                val data = st.data
                if (!st.live || data == null) return@mapValues st
                var changed = false
                val series = data.series.map { s ->
                    val state = states[s.key] ?: return@map s
                    val t = ((state.lastUpdated ?: (now / 1000.0)) * 1000).toLong()
                    val next = HaChartMath.appendLive(s.points, t, state.state)
                    if (next === s.points) s else { changed = true; s.copy(points = next) }
                }
                if (changed) st.copy(data = data.copy(series = series, toMs = maxOf(data.toMs, now))) else st
            }
        }
    }

    // ---- extras for the sheet ----

    suspend fun todoItems(entityId: String): List<HaTodoItem>? = try {
        repo.todoItems(entityId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    suspend fun cameraSnapshot(entityId: String): ByteArray? = try {
        repo.cameraSnapshot(entityId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The raw state behind a tile, for the detail sheet. */
    fun stateOf(entityId: String): HaState? = (feed.value as? HaFeed.Live)?.states?.get(entityId)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val CONFIRM_TIMEOUT_MS = 8_000L
        const val CACHE_MS = 5 * 60_000L
    }
}

/** The key a graph is cached and looked up by. */
fun graphKey(fenceId: String, graphId: String, range: HaRange): String = "$fenceId|$graphId|${range.name}"
