package com.hermes.agent.data.homeassistant

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** What kind of thing a tile is. */
enum class HaAction {
    /** switch, light, input_boolean: tap flips it. */
    TOGGLE,

    /** script, scene: tap runs it. */
    RUN,

    /** Shown for its value only. */
    NONE,
}

/** One entity as the dashboard draws it. */
data class HaItem(
    val entityId: String,
    val domain: String,
    /** Display name, already cleaned of the area/device prefix. */
    val name: String,
    /** The state after any optimistic override. */
    val state: HaState,
    /** "On", "Off", "85.3", "Detected"... */
    val valueText: String,
    val unit: String?,
    val on: Boolean,
    val available: Boolean,
    val action: HaAction,
    val pinned: Boolean,
    val deviceClass: String?,
    val areaName: String?,
) {
    /** Value and unit as one string: "85.3 W". */
    val valueWithUnit: String get() = if (unit.isNullOrEmpty()) valueText else "$valueText $unit"
}

/** An area (or "Other") and what is in it. Unavailable entities are kept apart. */
data class HaSection(
    val id: String,
    val title: String,
    val controls: List<HaItem>,
    val sensors: List<HaItem>,
    val unavailable: List<HaItem>,
) {
    val onCount: Int get() = controls.count { it.on }
    val total: Int get() = controls.size + sensors.size + unavailable.size
}

data class HaWeather(val condition: String, val conditionKey: String, val temperature: String?)

data class HaHealthChip(val label: String, val bad: Boolean)

data class HaHeader(
    val greeting: String,
    val personName: String?,
    /** "Home", "Away" or a zone name. */
    val presence: String?,
    val weather: HaWeather?,
    val health: List<HaHealthChip>,
)

data class HaDashboardModel(
    val header: HaHeader,
    val favourites: List<HaItem>,
    /** True when [favourites] is the user's own pins; false when it is the automatic pick. */
    val favouritesPinned: Boolean,
    val sections: List<HaSection>,
    /** Entities held back as hidden or diagnostic/config; "Show all" reveals them. */
    val hiddenCount: Int,
)

/** Builds [HaDashboardModel] from the live states and the registries. Pure: no Android, no clock. */
object HaDashboard {
    private val CONTROL_DOMAINS = setOf("switch", "light", "input_boolean", "script", "scene")
    private val READ_DOMAINS = setOf(
        "sensor", "binary_sensor", "alarm_control_panel", "update", "select", "camera", "device_tracker",
        "lock", "cover", "fan", "climate", "media_player", "vacuum", "number", "input_number",
        "input_select", "input_text",
    )
    private val TOGGLE_DOMAINS = setOf("switch", "light", "input_boolean")
    private const val AUTO_FAVOURITES = 8
    private val AUTO_ORDER = listOf("script", "scene", "input_boolean", "light", "switch")

    const val OTHER_ID = "_other"

    /**
     * @param overrides optimistic states (entity id to "on"/"off") laid over the server's.
     * @param pinned entity ids the user pinned as favourites.
     * @param hourOfDay local hour 0-23, for the greeting.
     */
    fun build(
        states: Map<String, HaState>,
        registry: HaRegistry,
        pinned: Set<String>,
        showAll: Boolean,
        overrides: Map<String, String>,
        hourOfDay: Int,
        zone: ZoneId,
    ): HaDashboardModel {
        var hidden = 0
        val items = ArrayList<HaItem>()
        for ((id, raw) in states) {
            val domain = raw.domain
            val control = domain in CONTROL_DOMAINS
            if (!control && domain !in READ_DOMAINS) continue
            val reg = registry.entity(id)
            if (reg?.disabled == true) continue
            val quiet = reg != null && (reg.hidden || reg.category == "diagnostic" || reg.category == "config")
            if (quiet && !showAll) {
                hidden++
                continue
            }
            val state = overrides[id]?.takeIf { control && !raw.unavailable }?.let { raw.copy(state = it) } ?: raw
            items += item(state, registry, pinned, zone)
        }

        // A name that is the same as a neighbour's after stripping the device name ("Power" twice)
        // keeps the device name, so the two rows can still be told apart.
        val bySection = items.groupBy { registry.areaIdOf(it.entityId) ?: OTHER_ID }
        val sections = bySection.map { (areaId, list) ->
            val dup = list.groupBy { it.name }.filterValues { it.size > 1 }.keys
            val fixed = list.map { if (it.name in dup) it.copy(name = fullName(it.state, it.areaName)) else it }
            val title = if (areaId == OTHER_ID) "Other" else registry.areas[areaId]?.name ?: areaId
            val usable = fixed.filter { it.available }
            HaSection(
                id = areaId,
                title = title,
                controls = usable.filter { it.action != HaAction.NONE }.sortedWith(controlOrder),
                sensors = usable.filter { it.action == HaAction.NONE }.sortedBy { it.name.lowercase() },
                unavailable = fixed.filter { !it.available }.sortedBy { it.name.lowercase() },
            )
        }.sortedWith(compareBy<HaSection> { it.id == OTHER_ID }.thenBy { it.title.lowercase() })

        val all = sections.flatMap { it.controls + it.sensors + it.unavailable }
        val byId = all.associateBy { it.entityId }
        val pins = pinned.mapNotNull { byId[it] }.filter { it.action != HaAction.NONE }
        val favourites = if (pins.isNotEmpty()) {
            pins.sortedWith(controlOrder)
        } else {
            sections.flatMap { it.controls }
                .sortedWith(compareBy<HaItem> { AUTO_ORDER.indexOf(it.domain) }.thenBy { !it.on }.thenBy { it.name.lowercase() })
                .take(AUTO_FAVOURITES)
        }
        return HaDashboardModel(
            header = header(states, hourOfDay),
            favourites = favourites,
            favouritesPinned = pins.isNotEmpty(),
            sections = sections,
            hiddenCount = hidden,
        )
    }

    private val controlOrder = compareBy<HaItem> { AUTO_ORDER.indexOf(it.domain) }.thenBy { it.name.lowercase() }

    private fun fullName(state: HaState, areaName: String?): String =
        HaNames.clean(state.friendlyName ?: state.entityId, areaName)

    private fun item(state: HaState, registry: HaRegistry, pinned: Set<String>, zone: ZoneId): HaItem {
        val id = state.entityId
        val area = registry.areaNameOf(id)
        val name = HaNames.clean(state.friendlyName ?: id, area, registry.deviceNameOf(id))
        val action = when (state.domain) {
            in TOGGLE_DOMAINS -> HaAction.TOGGLE
            "script", "scene" -> HaAction.RUN
            else -> HaAction.NONE
        }
        val unit = state.attr("unit_of_measurement")
        val numeric = state.domain == "sensor" && state.state.toDoubleOrNull() != null
        return HaItem(
            entityId = id,
            domain = state.domain,
            name = name,
            state = state,
            valueText = valueText(state, zone),
            unit = unit?.takeIf { numeric || state.domain == "number" || state.domain == "input_number" },
            on = state.state == "on",
            available = !state.unavailable,
            action = action,
            pinned = id in pinned,
            deviceClass = state.attr("device_class"),
            areaName = area,
        )
    }

    // ---- values ----

    fun valueText(state: HaState, zone: ZoneId): String {
        val s = state.state
        if (state.unavailable) return "Unavailable"
        when (state.domain) {
            "switch", "input_boolean" -> return if (s == "on") "On" else if (s == "off") "Off" else humanize(s)
            "light" -> {
                if (s != "on") return if (s == "off") "Off" else humanize(s)
                val b = state.attrNumber("brightness")
                return if (b != null) "On, ${(b / 255.0 * 100).toInt().coerceIn(1, 100)}%" else "On"
            }
            "script" -> return if (s == "on") "Running" else "Run"
            "scene" -> return "Activate"
            "binary_sensor" -> return binaryText(state.attr("device_class"), s)
        }
        if (s == HaState.UNKNOWN) return "—"
        if (state.attr("device_class") == "timestamp") {
            runCatching { Instant.parse(s) }.getOrNull()?.let {
                return DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.getDefault()).withZone(zone).format(it)
            }
        }
        s.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { return number(it) }
        return humanize(s)
    }

    /** "85.30" to "85.3", "12.0" to "12", up to two decimals. */
    fun number(d: Double): String {
        if (d == Math.rint(d) && abs(d) < 1e15) return d.toLong().toString()
        return String.format(Locale.ROOT, "%.2f", d).trimEnd('0').trimEnd('.')
    }

    fun humanize(s: String): String =
        s.replace('_', ' ').replace('-', ' ').trim().replaceFirstChar { it.uppercase() }

    private fun binaryText(deviceClass: String?, s: String): String {
        val (on, off) = when (deviceClass) {
            "problem", "safety", "tamper", "smoke", "gas", "carbon_monoxide", "moisture", "cold", "heat" -> "Problem" to "OK"
            "connectivity" -> "Connected" to "Disconnected"
            "motion", "occupancy", "presence", "sound", "vibration" -> "Detected" to "Clear"
            "running" -> "Running" to "Idle"
            "door", "window", "opening", "garage_door" -> "Open" to "Closed"
            "lock" -> "Unlocked" to "Locked"
            "battery" -> "Low" to "OK"
            "plug", "power" -> "Plugged in" to "Unplugged"
            else -> "On" to "Off"
        }
        return when (s) {
            "on" -> on
            "off" -> off
            else -> humanize(s)
        }
    }

    // ---- header ----

    fun greeting(hourOfDay: Int): String = when (hourOfDay) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Hello"
    }

    private fun header(states: Map<String, HaState>, hourOfDay: Int): HaHeader {
        val person = states.values.filter { it.domain == "person" }.minByOrNull { it.entityId }
        val weather = states.values.filter { it.domain == "weather" && !it.unavailable }.minByOrNull { it.entityId }
        val health = states.values
            .filter { it.domain == "binary_sensor" && !it.unavailable }
            .mapNotNull { s ->
                val bad = when (s.attr("device_class")) {
                    "problem" -> s.state == "on"
                    "connectivity" -> s.state == "off"
                    else -> return@mapNotNull null
                }
                HaHealthChip(s.friendlyName ?: s.entityId, bad)
            }
            .sortedWith(compareBy<HaHealthChip> { !it.bad }.thenBy { it.label.lowercase() })
        return HaHeader(
            greeting = greeting(hourOfDay),
            personName = person?.friendlyName?.substringBefore(' ')?.takeIf { it.isNotBlank() },
            presence = person?.let { presenceText(it.state) },
            weather = weather?.let {
                val temp = it.attrNumber("temperature")?.let { t -> number(t) + (it.attr("temperature_unit") ?: "") }
                HaWeather(weatherText(it.state), it.state, temp)
            },
            health = health,
        )
    }

    fun presenceText(state: String): String? = when (state) {
        "home" -> "Home"
        "not_home" -> "Away"
        HaState.UNKNOWN, HaState.UNAVAILABLE -> null
        else -> state
    }

    fun weatherText(condition: String): String = when (condition) {
        "partlycloudy" -> "Partly cloudy"
        "lightning-rainy" -> "Thunderstorms"
        "clear-night" -> "Clear night"
        else -> humanize(condition)
    }
}
