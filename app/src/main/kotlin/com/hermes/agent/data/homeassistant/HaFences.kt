package com.hermes.agent.data.homeassistant

/** What a fence is about; decides its icon, order and which graphs it gets. */
enum class HaFenceKind(val rank: Int) {
    EXTENSION_BOARD(0), ROUTER(1), PROJECTOR(2), SERVER(3), CLIMATE_WEATHER(4), LIGHTS(5),
    SECURITY(6), ENERGY_GRID(7), DEVICE(8), OTHER(9),
}

/**
 * A bordered card of related entities: one device (with its sub-devices), or a theme such as the
 * router or the projector. [controls] are shown as compact toggles, [sensors] as readings, [settings]
 * (a device's configuration entities) tucked away, and [unavailable] folded under a count.
 */
data class HaFence(
    /** Unique among all fences, section included: safe as a list key. */
    val id: String,
    val title: String,
    val kind: HaFenceKind,
    val glyph: HaGlyph,
    val controls: List<HaItem>,
    val sensors: List<HaItem>,
    val settings: List<HaItem>,
    val unavailable: List<HaItem>,
    /** A mirror shows entities that also live in their own device's fence (the projector socket). */
    val mirror: Boolean = false,
) {
    /** Nothing in it is reachable right now: drawn as one dim row. */
    val allUnavailable: Boolean get() = controls.isEmpty() && sensors.isEmpty() && settings.isEmpty() && unavailable.isNotEmpty()
    val onCount: Int get() = controls.count { it.on }
    val all: List<HaItem> get() = controls + sensors + settings + unavailable
    val total: Int get() = all.size
}

/** Where one entity goes. [mirror] placements add it to a second fence without moving it. */
internal data class HaPlacement(
    val item: HaItem,
    val sectionId: String,
    val fenceKey: String,
    val title: String,
    val kind: HaFenceKind,
    val mirror: Boolean,
    val deviceName: String?,
    val subDevice: Boolean,
    /** A device with one entity and nothing else to say: folded into "Other" under its full name. */
    val solo: Boolean = false,
)

/**
 * Forms the fences. An entity goes, in order, to: a theme fence (router, projector, server, ...) by
 * its name or id; else its device's fence (a socket's own sub-device rolls up into its power strip);
 * else a group of entities that share the first two words of their name; else "Other". Themes that
 * describe the whole house (router, server, grid, weather) live in the "Other" section; the rest sit
 * in the area most of their members are in.
 */
object HaFences {
    private data class Theme(
        val key: String,
        val title: String,
        val kind: HaFenceKind,
        /** True: a socket of a power strip is also shown in its own fence while staying on the strip; anything else just moves in. */
        val mirror: Boolean = false,
        /** True: the whole-house section rather than an area. */
        val house: Boolean = false,
    )

    private val PROJECTOR = Theme("projector", "Projector", HaFenceKind.PROJECTOR, mirror = true)
    private val ROUTER = Theme("router", "Router", HaFenceKind.ROUTER, house = true)
    private val SERVER = Theme("server", "Server", HaFenceKind.SERVER, house = true)
    private val CLIMATE = Theme("climate", "Climate & weather", HaFenceKind.CLIMATE_WEATHER, house = true)
    private val LIGHTS = Theme("lights", "Lights", HaFenceKind.LIGHTS)
    private val SECURITY = Theme("security", "Cameras & security", HaFenceKind.SECURITY)
    private val GRID = Theme("grid", "Energy grid", HaFenceKind.ENERGY_GRID, house = true)

    private val ROUTER_PREFIXES = listOf("router_", "interloper_", "wan_", "act_", "airtel_", "on_backup_uplink")
    private val ROUTER_DOMAINS = setOf("sensor", "binary_sensor", "select", "number", "button")
    private val SERVER_PREFIXES = listOf("system_monitor_", "backup_", "ha_backup", "oracle")
    private val SERVER_DEVICES = setOf("system monitor", "backup")
    private val SECURITY_DOMAINS = setOf("camera", "alarm_control_panel", "lock")

    private fun themeOf(item: HaItem, deviceName: String?, securityDevices: Set<String?>, rootId: String?): Theme? {
        val objectId = item.entityId.substringAfter('.')
        val words = HaGlyphs.words("${item.state.friendlyName.orEmpty()} $objectId")
        val device = deviceName?.lowercase()
        return when {
            "projector" in words -> PROJECTOR
            item.domain in SECURITY_DOMAINS || (rootId != null && rootId in securityDevices) -> SECURITY
            item.domain in ROUTER_DOMAINS &&
                (ROUTER_PREFIXES.any { objectId.startsWith(it) } || objectId == "internet_down" || "interloper" in words) -> ROUTER
            (item.domain in setOf("sensor", "binary_sensor", "event") &&
                (SERVER_PREFIXES.any { objectId.startsWith(it) } || "oracle" in words)) || device in SERVER_DEVICES -> SERVER
            objectId.startsWith("electricity_maps") || device == "electricity maps" -> GRID
            item.domain in setOf("weather", "climate", "humidifier", "sun") || objectId.startsWith("sun_") -> CLIMATE
            item.domain == "light" -> LIGHTS
            else -> null
        }
    }

    internal fun place(items: List<HaItem>, registry: HaRegistry, otherId: String): List<HaPlacement> {
        val rootOf = HashMap<String, String?>()
        for (it in items) rootOf[it.entityId] = registry.deviceIdOf(it.entityId)?.let(registry::rootDeviceOf)
        val securityDevices: Set<String?> = items.filter { it.domain in SECURITY_DOMAINS }.mapNotNull { rootOf[it.entityId] }.toSet()

        // Theme membership first: a theme's home area needs all of its members.
        val themeOfItem = HashMap<String, Theme?>()
        for (it in items) {
            val root = rootOf[it.entityId]
            themeOfItem[it.entityId] = themeOf(it, root?.let(registry::deviceName), securityDevices, root)
        }
        val themeHome = HashMap<String, String>()
        items.groupBy { themeOfItem[it.entityId] }.forEach { (theme, members) ->
            if (theme == null) return@forEach
            themeHome[theme.key] = if (theme.house) otherId else {
                members.mapNotNull { registry.areaIdOf(it.entityId) }
                    .groupingBy { it }.eachCount()
                    .entries.sortedWith(compareBy({ -it.value }, { it.key }))
                    .firstOrNull()?.key ?: otherId
            }
        }

        // Entities with no device and no theme: group by the first two words of their name.
        val prefixOf = HashMap<String, String?>()
        val loose = items.filter { rootOf[it.entityId] == null && themeOfItem[it.entityId] == null }
        loose.groupBy { (registry.areaIdOf(it.entityId) ?: otherId) to namePrefix(it) }
            .forEach { (key, members) ->
                if (key.second != null && members.size >= 2) members.forEach { prefixOf[it.entityId] = key.second }
            }

        val out = ArrayList<HaPlacement>()
        for (item in items) {
            val root = rootOf[item.entityId]
            val rootName = root?.let(registry::deviceName)
            val theme = themeOfItem[item.entityId]
            val own = registry.areaIdOf(item.entityId) ?: otherId
            val sub = root != null && registry.deviceIdOf(item.entityId) != root
            fun primary(): HaPlacement = when {
                root != null -> HaPlacement(item, own, "dev:$root", rootName ?: "Device", HaFenceKind.DEVICE, false, rootName, sub)
                prefixOf[item.entityId] != null -> HaPlacement(
                    item, own, "pre:${prefixOf[item.entityId]}", prefixTitle(item), HaFenceKind.DEVICE, false, null, false,
                )
                else -> HaPlacement(item, own, "other", "Other", HaFenceKind.OTHER, false, null, false)
            }
            if (theme == null) {
                out += primary()
            } else if (theme.mirror && sub) {
                out += primary()
                out += HaPlacement(item, themeHome[theme.key] ?: otherId, "theme:${theme.key}", theme.title, theme.kind, true, rootName, sub)
            } else {
                out += HaPlacement(item, themeHome[theme.key] ?: otherId, "theme:${theme.key}", theme.title, theme.kind, false, rootName, sub)
            }
        }
        // A device that holds a single entity is not worth a card of its own: its name would only repeat the row.
        val counts = out.filter { !it.mirror }.groupingBy { it.sectionId to it.fenceKey }.eachCount()
        return out.map { p ->
            if (!p.mirror && p.fenceKey.startsWith("dev:") && counts[p.sectionId to p.fenceKey] == 1 && !p.item.config) {
                p.copy(fenceKey = "other", title = "Other", kind = HaFenceKind.OTHER, solo = true)
            } else p
        }
    }

    private fun namePrefix(item: HaItem): String? {
        val w = (item.state.friendlyName ?: return null).lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        return if (w.size >= 3) "${w[0]} ${w[1]}" else null
    }

    private fun prefixTitle(item: HaItem): String =
        (item.state.friendlyName ?: item.entityId).split(Regex("\\s+")).take(2).joinToString(" ")

    /** Builds the fences of one section from its placements; [byId] holds the final (renamed) items. */
    internal fun fencesFor(sectionId: String, placements: List<HaPlacement>, byId: Map<String, HaItem>): List<HaFence> {
        val groups = placements.groupBy { it.fenceKey }
        val raw = groups.map { (key, members) ->
            val first = members.first()
            // A lone device's entity is filed under "Other" with only its area stripped, so it still says what it is.
            val items = members.map {
                val item = byId[it.item.entityId] ?: it.item
                if (it.solo) item.copy(name = HaNames.clean(item.state.friendlyName ?: item.entityId, item.areaName)) else item
            }
            val usable = items.filter { it.available }
            val settings = usable.filter { it.config && it.deviceId != null }
            val rest = usable - settings.toSet()
            val kind = if (first.kind == HaFenceKind.DEVICE && isBoard(members, items)) HaFenceKind.EXTENSION_BOARD else first.kind
            Triple(key, members, HaFence(
                id = "$sectionId/$key",
                title = first.title,
                kind = kind,
                glyph = glyphFor(kind, first.title),
                controls = rest.filter { it.action != HaAction.NONE }.sortedWith(HaDashboard.controlOrder),
                sensors = rest.filter { it.action == HaAction.NONE }.sortedWith(sensorOrder),
                settings = settings.sortedBy { it.name.lowercase() },
                unavailable = items.filter { !it.available }.sortedBy { it.name.lowercase() },
                mirror = first.mirror,
            ))
        }
        // Two devices with the same name ("Wipro Smart Extension" twice) are told apart by what
        // their own entities are called ("Main 1", "Main 2"); a router adds its device's name.
        val titled = raw.map { (_, members, fence) ->
            var title = fence.title
            if (fence.kind == HaFenceKind.ROUTER) {
                members.firstNotNullOfOrNull { it.deviceName }?.let { title = "Router — $it" }
            }
            val twins = raw.count { it.third.title == fence.title } > 1
            if (twins && members.first().fenceKey.startsWith("dev:")) {
                commonPrefix(members.filter { !it.subDevice }.mapNotNull { it.item.state.friendlyName })
                    ?.let { title = it }
            }
            if (fence.kind == HaFenceKind.EXTENSION_BOARD && !title.contains("extension", true) && !title.contains("board", true)) {
                title = "Extension board — $title"
            }
            fence.copy(title = title, glyph = glyphFor(fence.kind, title))
        }
        return titled.sortedWith(compareBy<HaFence>({ it.kind.rank }, { it.title.lowercase() }))
    }

    /** A power strip: a device with power readings that has sub-devices (its sockets) switching things. */
    private fun isBoard(members: List<HaPlacement>, items: List<HaItem>): Boolean {
        val meters = items.any { it.deviceClass == "power" || it.deviceClass == "energy" }
        val sockets = members.count { it.subDevice && it.item.domain == "switch" }
        return meters && sockets >= 2
    }

    private fun glyphFor(kind: HaFenceKind, title: String): HaGlyph = when (kind) {
        HaFenceKind.EXTENSION_BOARD -> HaGlyph.POWER_STRIP
        HaFenceKind.ROUTER -> HaGlyph.ROUTER
        HaFenceKind.PROJECTOR -> HaGlyph.PROJECTOR
        HaFenceKind.SERVER -> HaGlyph.SERVER
        HaFenceKind.CLIMATE_WEATHER -> HaGlyph.CLIMATE
        HaFenceKind.LIGHTS -> HaGlyph.LIGHT_BULB
        HaFenceKind.SECURITY -> HaGlyph.ALARM
        HaFenceKind.ENERGY_GRID -> HaGlyph.FACTORY
        HaFenceKind.DEVICE -> HaGlyphs.forEntity("device.x", title, domain = "device").let { if (it == HaGlyph.SENSOR) HaGlyph.PLUG else it }
        HaFenceKind.OTHER -> HaGlyph.SENSOR
    }

    /** The longest run of leading whole words that all of [names] share ("Main 1 Power", "Main 1 Voltage" gives "Main 1"). */
    fun commonPrefix(names: List<String>): String? {
        if (names.size < 2) return null
        val split = names.map { it.trim().split(Regex("\\s+")) }
        val first = split.first()
        var n = 0
        while (n < first.size - 1 && split.all { it.size > n + 1 && it[n].equals(first[n], ignoreCase = true) }) n++
        return if (n == 0) null else first.take(n).joinToString(" ")
    }

    /** Sensors in a fence: the electrical and headline readings first, then alphabetical. */
    private val sensorOrder: Comparator<HaItem> = compareBy<HaItem>({ readingRank(it) }, { it.name.lowercase() })

    private fun readingRank(item: HaItem): Int = when (item.deviceClass) {
        "power" -> 0
        "voltage" -> 1
        "current" -> 2
        "energy" -> 3
        "signal_strength" -> 4
        else -> 5
    }
}
