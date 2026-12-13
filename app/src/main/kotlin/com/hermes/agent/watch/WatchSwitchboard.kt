package com.hermes.agent.watch

import android.content.Context
import android.content.SharedPreferences
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.hermes.agent.data.hamobile.HaMobileHttp
import com.hermes.agent.data.hamobile.HaMobileUrls
import com.hermes.agent.data.homeassistant.HaAction
import com.hermes.agent.data.homeassistant.HaDashboard
import com.hermes.agent.data.homeassistant.HaDashboardModel
import com.hermes.agent.data.homeassistant.HaDashboardPrefs
import com.hermes.agent.data.homeassistant.HaDashboardRepository
import com.hermes.agent.data.homeassistant.HaFeed
import com.hermes.agent.data.homeassistant.HaItem
import com.hermes.agent.data.homeassistant.HaSafety
import com.hermes.agent.domain.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

// The watch's "switches here" screen and tile. The phone does all the thinking - which place you
// are in (the dashboard's own rule: your HA person's zone), which switches belong there, which ask
// before switching off - and the watch only shows the list and sends taps back.
//
//   watch → phone  message /jeeves/switches/refresh   (empty)        publish the list now
//   watch → phone  message /jeeves/toggle             JSON {id, on, confirmed}
//   phone → watch  data    /jeeves/switches           {json, stamp}: WatchSwitches.toJson()
//   phone → watch  message /jeeves/toggle/result      JSON {id, on, ok, error?}

object WatchSwitchPaths {
    const val SWITCHES = "/jeeves/switches"
    const val REFRESH = "/jeeves/switches/refresh"
    const val TOGGLE = "/jeeves/toggle"
    const val TOGGLE_RESULT = "/jeeves/toggle/result"
}

/** One switch on the watch. [ask]: switching it off needs a yes on the watch first. */
data class WatchSwitch(
    val id: String,
    val name: String,
    val on: Boolean,
    val available: Boolean,
    val ask: Boolean,
    /** [com.hermes.agent.data.homeassistant.HaGlyph] name: the watch draws the dashboard's icon. */
    val glyph: String = "TOGGLE",
    /** "On", "Off": the tile's second line, as the dashboard shows it. */
    val value: String = "",
)

/** A read-only row (power, temperature) under a section, as the dashboard's sensor slabs. */
data class WatchSensor(val name: String, val value: String, val glyph: String)

/** An area of the place, with its switch tiles (ids into [WatchSwitches.items]) and a few sensors. */
data class WatchSection(val title: String, val tiles: List<String>, val onCount: Int, val sensors: List<WatchSensor>)

/** The dashboard's header card: greeting, where you are, weather, health. */
data class WatchHeader(
    val greeting: String,
    val presence: String?,
    val temperature: String?,
    val condition: String?,
    val weatherGlyph: String?,
    val health: List<Pair<String, Boolean>>,
)

/** What the watch shows: the place and its switches, in a stable order. */
data class WatchSwitches(
    val place: String,
    /** True when [place] is where the person is; false for the "Favourites" fallback. */
    val here: Boolean,
    val items: List<WatchSwitch>,
    val error: String? = null,
    val header: WatchHeader? = null,
    /** "Favourites" (the user's pins) or "Quick controls" (the automatic pick), as on the phone. */
    val favouritesTitle: String = "Favourites",
    val favourites: List<String> = emptyList(),
    val sections: List<WatchSection> = emptyList(),
) {
    fun toJson(): String = JSONObject()
        .put("place", place)
        .put("here", here)
        .put("error", error ?: "")
        .put("items", JSONArray().apply {
            items.forEach {
                put(
                    JSONObject().put("id", it.id).put("name", it.name).put("on", it.on).put("available", it.available)
                        .put("ask", it.ask).put("glyph", it.glyph).put("value", it.value),
                )
            }
        })
        .apply {
            header?.let { h ->
                put(
                    "header",
                    JSONObject().put("greeting", h.greeting).put("presence", h.presence ?: "")
                        .put("temperature", h.temperature ?: "").put("condition", h.condition ?: "")
                        .put("weather_glyph", h.weatherGlyph ?: "")
                        .put("health", JSONArray().apply { h.health.forEach { (label, bad) -> put(JSONObject().put("label", label).put("bad", bad)) } }),
                )
            }
            put("favourites_title", favouritesTitle)
            put("favourites", JSONArray(favourites))
            put("sections", JSONArray().apply {
                sections.forEach { sec ->
                    put(
                        JSONObject().put("title", sec.title).put("on", sec.onCount).put("tiles", JSONArray(sec.tiles))
                            .put("sensors", JSONArray().apply { sec.sensors.forEach { put(JSONObject().put("name", it.name).put("value", it.value).put("glyph", it.glyph)) } }),
                    )
                }
            })
        }
        .toString()

    companion object {
        /** At most this many switches in the ranked list (the tile shows the first four). */
        const val MAX_ITEMS = 24

        /** Sensor rows per section: a wrist shows the few that matter, the phone has the rest. */
        const val MAX_SENSORS = 4

        /**
         * The switches for the place the dashboard says you are in. Order never depends on state, so
         * the list does not reshuffle between glances: available first, then your pins, then the ones
         * you tap most from the watch, then by name. Away from every labelled place: your pins.
         */
        fun pick(
            model: HaDashboardModel,
            pinned: Set<String>,
            taps: Map<String, Int>,
            askBeforeOff: Set<String>,
        ): WatchSwitches {
            val here = model.places.firstOrNull { it.here }
            val pool: List<HaItem> = if (here != null) {
                model.sections.filter { it.id in here.sectionIds }.flatMap { it.controls + it.unavailable }
            } else {
                model.favourites
            }
            fun HaItem.switchable() = action == HaAction.TOGGLE && !config
            val favouriteItems = (if (model.favouritesPinned || here == null) model.favourites else here.favourites).filter { it.switchable() }
            val items = (pool + favouriteItems)
                .filter { it.switchable() }
                .distinctBy { it.entityId }
                .sortedWith(
                    compareBy<HaItem> { !it.available }
                        .thenBy { it.entityId !in pinned }
                        .thenByDescending { taps[it.entityId] ?: 0 }
                        .thenBy { it.name.lowercase() },
                )
                .take(MAX_ITEMS)
                .map {
                    WatchSwitch(
                        id = it.entityId,
                        name = it.name,
                        on = it.on,
                        available = it.available,
                        ask = HaSafety.needsConfirmOff(it.entityId, it.state.friendlyName ?: it.name, askBeforeOff),
                        glyph = it.glyph.name,
                        value = it.valueText,
                    )
                }
            val listed = items.map { it.id }.toSet()
            // The place's areas in the dashboard's own order, tiles in its own order: the watch is the same dashboard, smaller.
            val sections = if (here == null) emptyList() else model.sections.filter { it.id in here.sectionIds }.mapNotNull { sec ->
                val tiles = (sec.controls + sec.unavailable).filter { it.switchable() && it.entityId in listed }.map { it.entityId }.distinct()
                val sensors = sec.sensors.take(MAX_SENSORS).map { WatchSensor(it.name, it.valueWithUnit, it.glyph.name) }
                if (tiles.isEmpty() && sensors.isEmpty()) null
                else WatchSection(sec.title, tiles, sec.controls.count { it.on && it.switchable() }, sensors)
            }
            val h = model.header
            return WatchSwitches(
                place = here?.name ?: "Favourites",
                here = here != null,
                items = items,
                header = WatchHeader(
                    greeting = h.greeting + (h.personName?.let { ", $it" } ?: ""),
                    presence = h.presence,
                    temperature = h.weather?.temperature,
                    condition = h.weather?.condition,
                    weatherGlyph = h.weather?.let { com.hermes.agent.data.homeassistant.HaGlyphs.weather(it.conditionKey).name },
                    health = h.health.take(3).map { it.label to it.bad },
                ),
                favouritesTitle = if (model.favouritesPinned) "Favourites" else "Quick controls",
                favourites = favouriteItems.map { it.entityId }.filter { it in listed },
                sections = sections,
            )
        }
    }
}

/** Why a toggle from the watch was refused; null when it may go ahead. */
internal fun watchToggleRefusal(published: Map<String, WatchSwitch>, id: String, on: Boolean, confirmed: Boolean): String? {
    val item = published[id] ?: return "That switch is not on the watch's list any more"
    if (!item.available) return "${item.name} is unavailable"
    if (!on && item.ask && !confirmed) return "${item.name} asks before switching off"
    return null
}

/** Builds and publishes the list, and carries out taps. Everything here runs in a worker. */
@Singleton
class WatchSwitchboard internal constructor(
    private val context: Context,
    private val repository: HaDashboardRepository,
    private val prefs: HaDashboardPrefs,
    private val settings: SettingsRepository,
    private val http: HaMobileHttp,
    private val taps: SharedPreferences,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        repository: HaDashboardRepository,
        prefs: HaDashboardPrefs,
        settings: SettingsRepository,
        http: HaMobileHttp,
    ) : this(context, repository, prefs, settings, http, context.getSharedPreferences("watch_switch_taps", Context.MODE_PRIVATE))

    private val lock = Mutex()

    /** The last list sent to the watch: a tap is only carried out for a switch on it. */
    @Volatile private var published: Map<String, WatchSwitch> = emptyMap()

    /** Reads Home Assistant once and sends the list to the watch. */
    suspend fun publish(): WatchSwitches = lock.withLock {
        val list = try {
            build()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w("switch list failed: ${e.javaClass.simpleName}")
            WatchSwitches("Home", here = false, items = emptyList(), error = "Could not read Home Assistant")
        }
        if (list.error == null) published = list.items.associateBy { it.id }
        send(list)
        list
    }

    private suspend fun build(): WatchSwitches {
        val feed = withTimeoutOrNull(FEED_TIMEOUT_MS) {
            repository.feed().first { it is HaFeed.Live || it is HaFeed.Failed }
        } ?: return WatchSwitches("Home", false, emptyList(), "Home Assistant did not answer in time")
        if (feed is HaFeed.Failed) return WatchSwitches("Home", false, emptyList(), feed.message)
        feed as HaFeed.Live
        val pinned = prefs.pinned.value
        val model = HaDashboard.build(
            states = feed.states,
            registry = feed.registry,
            pinned = pinned,
            showAll = false,
            overrides = emptyMap(),
            hourOfDay = LocalTime.now().hour,
            zone = ZoneId.systemDefault(),
        )
        val tapCounts = taps.all.mapNotNull { (k, v) -> (v as? Int)?.let { k to it } }.toMap()
        return WatchSwitches.pick(model, pinned, tapCounts, prefs.askBeforeOff.value)
    }

    /**
     * Turns one switch on or off for the watch, after the same checks the phone's dashboard makes.
     * Explicit on/off, never toggle: a repeated or late message cannot flip it back.
     */
    suspend fun toggle(node: String, id: String, on: Boolean, confirmed: Boolean) {
        if (published.isEmpty()) runCatching { publish() }
        val refusal = watchToggleRefusal(published, id, on, confirmed)
        val error = refusal ?: call(id, on)
        if (error == null) taps.edit().putInt(id, (taps.getInt(id, 0) + 1)).apply()
        Timber.tag(TAG).i("watch toggle %s -> %s: %s", id, if (on) "on" else "off", error ?: "ok")
        val result = JSONObject().put("id", id).put("on", on).put("ok", error == null).apply { error?.let { put("error", it) } }
        runCatching { Wearable.getMessageClient(context).sendMessage(node, WatchSwitchPaths.TOGGLE_RESULT, result.toString().toByteArray()).await() }
        // HA's state follows the call; send the list again so the watch shows what really happened.
        runCatching { publish() }
    }

    /** `POST /api/services/<domain>/turn_on|turn_off`. Null on success, else a short reason without URL or token. */
    private suspend fun call(id: String, on: Boolean): String? {
        val s = settings.current()
        val base = HaMobileUrls.base(s.homeAssistantUrl) ?: return "Home Assistant is not set up"
        val token = s.homeAssistantToken.trim().ifEmpty { return "Home Assistant is not set up" }
        val domain = id.substringBefore('.')
        val body = JSONObject().put("entity_id", id).toString()
        return try {
            val reply = http.postJson("$base/api/services/$domain/${if (on) "turn_on" else "turn_off"}", body, token)
            if (reply.code in 200..299) null else "Home Assistant answered HTTP ${reply.code}"
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            "Could not reach Home Assistant"
        }
    }

    private suspend fun send(list: WatchSwitches) {
        runCatching {
            val req = PutDataMapRequest.create(WatchSwitchPaths.SWITCHES).apply {
                dataMap.putString("json", list.toJson())
                // A data item only reaches the watch when it changes: the stamp makes every publish arrive.
                dataMap.putLong("stamp", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
        }.onFailure { Timber.tag(TAG).d(it, "switch list not sent") }
    }

    private companion object {
        const val TAG = "WatchSwitches"
        const val FEED_TIMEOUT_MS = 30_000L
    }
}
