package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonElement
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

    /** button, input_button: tap presses it. */
    PRESS,

    /** climate, media_player, cover, lock, alarm, camera, select, number, todo: tap opens its sheet. */
    DETAIL,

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
    /** The registry device it belongs to; sub-devices roll up into their parent's fence. */
    val deviceId: String? = null,
    /** A device's configuration entity (child lock, power-on behaviour): tucked into its fence's Settings. */
    val config: Boolean = false,
    val glyph: HaGlyph = HaGlyph.SENSOR,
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
    /** The same entities grouped into fenced cards; [controls] and friends stay as the flat view. */
    val fences: List<HaFence> = emptyList(),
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

/**
 * One place (a home, or Infrastructure) and the sections in it. [favourites] is the automatic pick of
 * its everyday switches; the user's own pins replace it everywhere.
 */
data class HaPlace(
    val id: String,
    val name: String,
    val sectionIds: List<String>,
    val favourites: List<HaItem>,
    /** The place the person is in now. */
    val here: Boolean,
)

data class HaDashboardModel(
    val header: HaHeader,
    val favourites: List<HaItem>,
    /** True when [favourites] is the user's own pins; false when it is the automatic pick. */
    val favouritesPinned: Boolean,
    val sections: List<HaSection>,
    /** Entities held back as hidden or diagnostic/config; "Show all" reveals them. */
    val hiddenCount: Int,
    /** Every automation, kept out of the areas and the quick controls: they have their own section. */
    val automations: List<HaItem> = emptyList(),
    /** The places, the one the person is in first; empty when HA has no labels (then every section shows). */
    val places: List<HaPlace> = emptyList(),
)

/** Builds [HaDashboardModel] from the live states and the registries. Pure: no Android, no clock. */
object HaDashboard {
    /**
     * The person the dashboard is about. Not simply the first by id: a service account made for an
     * integration (person.ha_mcp, no trackers, state unknown) sorted before the real owner and left
     * the dashboard and the watch with no place. Prefer a person whose location is known, then one
     * with trackers, then by id.
     */
    fun mainPerson(states: Map<String, HaState>): HaState? = states.values.filter { it.domain == "person" }
        .sortedWith(
            compareBy<HaState> { it.state == HaState.UNKNOWN || it.state == HaState.UNAVAILABLE }
                .thenBy { (it.attributes["device_trackers"] as? kotlinx.serialization.json.JsonArray).isNullOrEmpty() }
                .thenBy { it.entityId },
        )
        .firstOrNull()

    private val CONTROL_DOMAINS = setOf("switch", "light", "input_boolean", "script", "scene", "fan", "button", "input_button")
    private val DETAIL_DOMAINS = setOf(
        "climate", "media_player", "cover", "lock", "alarm_control_panel", "camera",
        "select", "input_select", "number", "input_number", "todo",
    )
    private val READ_DOMAINS = setOf(
        "sensor", "binary_sensor", "update", "device_tracker", "vacuum", "input_text", "weather", "sun",
    ) + DETAIL_DOMAINS
    private val TOGGLE_DOMAINS = setOf("switch", "light", "input_boolean", "fan", "automation")

    /** Domains whose state or attributes the optimistic overlay may paint over. */
    private val OVERLAY_DOMAINS = TOGGLE_DOMAINS + DETAIL_DOMAINS
    private const val AUTO_FAVOURITES = 8
    private val AUTO_ORDER = listOf("script", "scene", "input_boolean", "light", "switch", "fan")

    /** What a place's automatic quick controls pick from: things you switch, not routines (those have their own cards). */
    private val PLACE_PICK = setOf("light", "fan", "switch", "input_boolean")

    /** Sockets with nothing named on them, and the UPS, are not everyday switches. */
    private val PICK_SKIP = Regex("^(spare\\b.*|socket\\s*\\d*|ups)$", RegexOption.IGNORE_CASE)

    /** Where a domain sorts among controls; domains with no rank go last instead of first. */
    private val ORDER = AUTO_ORDER + listOf(
        "button", "input_button", "climate", "media_player", "cover", "lock", "alarm_control_panel",
        "camera", "select", "input_select", "number", "input_number", "todo",
    )
    private fun rank(domain: String): Int = ORDER.indexOf(domain).let { if (it < 0) ORDER.size else it }

    const val OTHER_ID = "_other"

    /**
     * @param overrides optimistic states (entity id to "on"/"off", or whatever state a command expects) laid over the server's.
     * @param pinned entity ids the user pinned as favourites.
     * @param hourOfDay local hour 0-23, for the greeting.
     * @param attrOverrides optimistic attributes (a climate's target, a fan's speed) merged over the server's.
     */
    fun build(
        states: Map<String, HaState>,
        registry: HaRegistry,
        pinned: Set<String>,
        showAll: Boolean,
        overrides: Map<String, String>,
        hourOfDay: Int,
        zone: ZoneId,
        attrOverrides: Map<String, Map<String, JsonElement>> = emptyMap(),
    ): HaDashboardModel {
        var hidden = 0
        val items = ArrayList<HaItem>()
        val automations = ArrayList<HaItem>()
        for ((id, raw) in states) {
            val domain = raw.domain
            val shown = domain in CONTROL_DOMAINS || domain in READ_DOMAINS || domain == "automation"
            if (!shown) continue
            val reg = registry.entity(id)
            if (reg?.disabled == true) continue
            val config = reg?.category == "config"
            val quiet = reg != null && (reg.hidden || reg.category == "diagnostic" || config)
            // A device's own configuration (child lock, power-on behaviour) belongs in its fence's Settings row.
            val tucked = config && reg != null && !reg.hidden && reg.deviceId != null
            if (quiet && !tucked && !showAll) {
                hidden++
                continue
            }
            var state = raw
            if (domain in OVERLAY_DOMAINS && !raw.unavailable) {
                overrides[id]?.let { state = state.copy(state = it) }
                attrOverrides[id]?.let { state = state.copy(attributes = state.attributes + it) }
            }
            val built = item(state, registry, pinned, zone, config)
            if (domain == "automation") automations += built else items += built
        }

        val places = HaPlaces(registry)
        val placements = HaFences.place(items, registry, OTHER_ID).let { if (places.isEmpty) it else refile(it, places) }
        val primary = placements.filter { !it.mirror }
        // A name that is the same as a neighbour's after stripping the device name ("Power" twice)
        // keeps the device name, so the two rows can still be told apart.
        val renamed = HashMap<String, HaItem>()
        primary.groupBy { it.sectionId }.values.forEach { ps ->
            val list = ps.map { it.item }
            val dup = list.groupBy { it.name }.filterValues { it.size > 1 }.keys
            list.forEach { renamed[it.entityId] = if (it.name in dup) it.copy(name = fullName(it.state, it.areaName)) else it }
        }
        val sectionIds = placements.map { it.sectionId }.distinct()
        val sections = sectionIds.map { areaId ->
            val mine = primary.filter { it.sectionId == areaId }.map { renamed.getValue(it.item.entityId) }
            val title = when {
                areaId == OTHER_ID -> "Other"
                areaId.startsWith(HaPlaces.SECTION_PREFIX) -> {
                    val place = areaId.removePrefix(HaPlaces.SECTION_PREFIX)
                    if (registry.areas.keys.any { places.ofArea(it) == place }) "Whole house" else places.name(place)
                }
                else -> registry.areas[areaId]?.name ?: areaId
            }
            val usable = mine.filter { it.available }
            HaSection(
                id = areaId,
                title = title,
                controls = usable.filter { it.action != HaAction.NONE }.sortedWith(controlOrder),
                sensors = usable.filter { it.action == HaAction.NONE }.sortedBy { it.name.lowercase() },
                unavailable = mine.filter { !it.available }.sortedBy { it.name.lowercase() },
                fences = HaFences.fencesFor(areaId, placements.filter { it.sectionId == areaId }, renamed),
            )
        }.sortedWith(
            compareBy<HaSection> { it.id == OTHER_ID }
                .thenBy { it.id.startsWith(HaPlaces.SECTION_PREFIX) }
                .thenBy { it.title.lowercase() },
        )

        val all = sections.flatMap { it.controls + it.sensors + it.unavailable }
        val byId = all.associateBy { it.entityId }
        val pins = pinned.mapNotNull { byId[it] }.filter { it.action != HaAction.NONE }
        val favourites = if (pins.isNotEmpty()) {
            pins.sortedWith(controlOrder)
        } else {
            sections.flatMap { it.controls }
                .filter { it.domain in AUTO_ORDER }
                .sortedWith(compareBy<HaItem> { rank(it.domain) }.thenBy { !it.on }.thenBy { it.name.lowercase() })
                .take(AUTO_FAVOURITES)
        }
        val person = mainPerson(states)
        val zoneName = when (person?.state) {
            null -> null
            "home" -> states["zone.home"]?.friendlyName
            else -> person.state
        }
        val here = places.byZoneName(zoneName)
        val placeList = if (places.isEmpty) emptyList() else placeList(sections, places, here)
        return HaDashboardModel(
            header = header(states, hourOfDay, registry, places, here),
            favourites = favourites,
            favouritesPinned = pins.isNotEmpty(),
            sections = sections,
            hiddenCount = hidden,
            automations = automations.sortedBy { it.name.lowercase() },
            places = placeList,
        )
    }

    /**
     * Files an entity labelled for a place other than its area's into that place (the router sits in
     * the flat but belongs to Infrastructure). A place with one area takes area-less entities into it;
     * otherwise they go in a place-wide section.
     */
    private fun refile(placements: List<HaPlacement>, places: HaPlaces): List<HaPlacement> {
        val areasOf = HashMap<String, MutableList<String>>()
        placements.map { it.sectionId }.distinct().forEach { s ->
            if (s != OTHER_ID) places.ofArea(s)?.let { areasOf.getOrPut(it) { ArrayList() } += s }
        }
        val moved = placements.map { p ->
            val label = places.labelledPlaceOf(p.item.entityId) ?: return@map p
            val sectionPlace = if (p.sectionId == OTHER_ID) null else places.ofArea(p.sectionId)
            if (label == sectionPlace) return@map p
            val only = areasOf[label]?.singleOrNull()
            p.copy(sectionId = if (sectionPlace == null && only != null) only else HaPlaces.SECTION_PREFIX + label)
        }
        // A house-wide card (Router, Server) split by the move follows its labelled members, when they all went one way.
        val follow = moved.filter { it.fenceKey.startsWith("theme:") && it.sectionId != OTHER_ID }
            .groupBy { it.fenceKey }
            .mapValues { (_, ps) -> ps.map { it.sectionId }.distinct().singleOrNull() }
        val joined = moved.map { p ->
            if (p.sectionId == OTHER_ID && p.fenceKey.startsWith("theme:")) follow[p.fenceKey]?.let { p.copy(sectionId = it) } ?: p else p
        }
        // A device named like a card already in its section (the "Router" device beside the Router card) joins that card.
        val themes = joined.filter { it.fenceKey.startsWith("theme:") && !it.mirror }
            .associateBy { it.sectionId to it.title.lowercase() }
        return joined.map { p ->
            val theme = if (p.fenceKey.startsWith("dev:")) themes[p.sectionId to p.title.lowercase()] else null
            if (theme == null) p else p.copy(fenceKey = theme.fenceKey, kind = theme.kind)
        }
    }

    private fun placeList(sections: List<HaSection>, places: HaPlaces, here: String?): List<HaPlace> {
        val byPlace = sections.groupBy { if (it.id == OTHER_ID) null else places.ofSection(it.id) }
        val geographic = places.ids.filter { id -> byPlace[id]?.any { !it.id.startsWith(HaPlaces.SECTION_PREFIX) } == true }
        val order = listOfNotNull(here) + geographic.filter { it != here } +
            places.ids.filter { it != here && it !in geographic }
        val out = order.filter { byPlace[it] != null }.map { id ->
            HaPlace(id, places.name(id), byPlace.getValue(id).map { it.id }, pick(byPlace.getValue(id)), id == here)
        }
        val rest = byPlace[null]
        return if (rest == null) out else out + HaPlace(OTHER_ID, "Other", rest.map { it.id }, pick(rest), false)
    }

    private fun pick(sections: List<HaSection>): List<HaItem> =
        sections.flatMap { it.controls }
            .filter { it.domain in PLACE_PICK && !it.config && !PICK_SKIP.matches(it.name.trim()) }
            .filter { !HaSafety.matchesProtectedWords(it.entityId, it.state.friendlyName) }
            .distinctBy { it.entityId }
            .sortedWith(compareBy<HaItem> { rank(it.domain) }.thenBy { it.name.lowercase() })
            .take(AUTO_FAVOURITES)

    internal val controlOrder: Comparator<HaItem> = compareBy<HaItem> { rank(it.domain) }.thenBy { it.name.lowercase() }

    private fun fullName(state: HaState, areaName: String?): String =
        HaNames.clean(state.friendlyName ?: state.entityId, areaName)

    private fun item(state: HaState, registry: HaRegistry, pinned: Set<String>, zone: ZoneId, config: Boolean): HaItem {
        val id = state.entityId
        val area = registry.areaNameOf(id)
        val name = HaNames.clean(state.friendlyName ?: id, area, registry.deviceNameOf(id))
        val action = when (state.domain) {
            in TOGGLE_DOMAINS -> HaAction.TOGGLE
            "script", "scene" -> HaAction.RUN
            "button", "input_button" -> HaAction.PRESS
            in DETAIL_DOMAINS -> HaAction.DETAIL
            else -> HaAction.NONE
        }
        val unit = state.attr("unit_of_measurement")
        val numeric = state.domain == "sensor" && state.state.toDoubleOrNull() != null
        val deviceClass = state.attr("device_class")
        return HaItem(
            entityId = id,
            domain = state.domain,
            name = name,
            state = state,
            valueText = valueText(state, zone),
            unit = unit?.takeIf { numeric || state.domain == "number" || state.domain == "input_number" },
            on = isOn(state),
            available = !state.unavailable,
            action = action,
            pinned = id in pinned,
            deviceClass = deviceClass,
            areaName = area,
            deviceId = registry.deviceIdOf(id),
            config = config,
            glyph = HaGlyphs.forEntity(id, state.friendlyName, state.domain, deviceClass, registry.deviceNameOf(id), state.state),
        )
    }

    /** What "on" means per domain: the tile is filled when this is true. */
    fun isOn(s: HaState): Boolean = when (s.domain) {
        "climate" -> s.state != "off" && !s.unavailable && s.state != HaState.UNKNOWN
        "media_player" -> s.state in setOf("playing", "paused", "idle", "on", "buffering")
        "cover" -> s.state in setOf("open", "opening", "closing")
        "lock" -> s.state == "locked"
        "alarm_control_panel" -> s.state.startsWith("armed") || s.state in setOf("arming", "pending", "triggered")
        else -> s.state == "on"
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
            "button", "input_button" -> return "Press"
            "automation" -> return if (s == "on") "On" else if (s == "off") "Off" else humanize(s)
            "fan" -> {
                if (s != "on") return if (s == "off") "Off" else humanize(s)
                val p = state.attrNumber("percentage")
                return if (p != null) "On, ${p.toInt()}%" else "On"
            }
            "climate" -> {
                val cur = state.attrNumber("current_temperature")
                return humanize(s) + (cur?.let { ", ${number(it)}°" } ?: "")
            }
            "cover" -> {
                val p = state.attrNumber("current_position")
                return humanize(s) + (p?.takeIf { s == "open" && it < 100 }?.let { ", ${it.toInt()}%" } ?: "")
            }
            "media_player" -> {
                val title = state.attr("media_title")
                return if (s == "playing" && !title.isNullOrBlank()) title else humanize(s)
            }
            "todo" -> return if (s.toIntOrNull() != null) "$s open" else humanize(s)
            "weather" -> {
                val t = state.attrNumber("temperature")?.let { number(it) + (state.attr("temperature_unit") ?: "") }
                return weatherText(s) + (t?.let { ", $it" } ?: "")
            }
            "select", "input_select" -> return s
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

    private fun header(
        states: Map<String, HaState>,
        hourOfDay: Int,
        registry: HaRegistry,
        places: HaPlaces,
        here: String?,
    ): HaHeader {
        val person = mainPerson(states)
        val weathers = states.values.filter { it.domain == "weather" && !it.unavailable }.sortedBy { it.entityId }
        // The weather where the person is: labelled for this place, else named after it, else the home forecast.
        val local = here?.let { h ->
            val slug = HaPlaces.slug(places.name(h))
            weathers.firstOrNull { places.ofEntity(it.entityId) == h }
                ?: weathers.firstOrNull { slug in it.entityId.substringAfter('.') }
        }
        val weather = local
            ?: weathers.firstOrNull { person?.state == "home" && it.entityId == "weather.forecast_home" }
            ?: weathers.firstOrNull()
        val checks = states.values
            .filter { it.domain == "binary_sensor" && !it.unavailable }
            .filter { s -> registry.entity(s.entityId).let { it == null || (!it.hidden && !it.disabled) } }
            .mapNotNull { s ->
                val bad = when (s.attr("device_class")) {
                    "problem" -> s.state == "on"
                    // A connection only counts when it is labelled for a place (the servers, the router):
                    // the phone being on mobile data is not a fault.
                    "connectivity" ->
                        if (places.isEmpty || places.labelledPlaceOf(s.entityId) != null) s.state == "off" else return@mapNotNull null
                    else -> return@mapNotNull null
                }
                HaHealthChip(s.friendlyName ?: s.entityId, bad)
            }
        // Only what is wrong; one quiet chip when nothing is.
        val bad = checks.filter { it.bad }.sortedBy { it.label.lowercase() }
        val health = when {
            bad.isNotEmpty() -> bad
            checks.isNotEmpty() -> listOf(HaHealthChip("All systems OK", false))
            else -> emptyList()
        }
        return HaHeader(
            greeting = greeting(hourOfDay),
            personName = person?.friendlyName?.substringBefore(' ')?.takeIf { it.isNotBlank() },
            presence = here?.let { places.name(it) } ?: person?.let { presenceText(it.state) },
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
