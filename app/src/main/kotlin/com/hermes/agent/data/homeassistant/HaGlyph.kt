package com.hermes.agent.data.homeassistant

/** Which picture an entity gets. The UI maps each to an `ImageVector`; the choosing lives here, testable on the JVM. */
enum class HaGlyph {
    PRINTER_3D, PROJECTOR, LAPTOP, UPS, COOLER, FAN, WASHER, AC, SERVER, CLOUD_SERVER,
    ROUTER, WIFI, SIGNAL, DOWNLOAD, UPLOAD, CLIENTS, PUBLIC_IP, INTERNET_DOWN, UPLINK,
    POWER_STRIP, PLUG, POWER, BOLT, VOLTAGE, CURRENT, LOCK, INDICATOR,
    MEMORY, STORAGE, TEMPERATURE, HUMIDITY, LOAD, UPTIME, BACKUP, BATTERY, SCHEDULE,
    FACTORY, LEAF, SUN, PHONE, PERSON, LOCATION,
    LIGHT_BULB, LAMP, CAMERA, ALARM, SCRIPT, SCENE, AUTOMATION, BUTTON, TOGGLE, TUNE, UPDATE,
    CLIMATE, MEDIA, COVER, TODO, SHOPPING, MOTION, PROBLEM, RUNNING, DATA,
    WEATHER_SUNNY, WEATHER_NIGHT, WEATHER_CLOUDY, WEATHER_PARTLY, WEATHER_RAIN, WEATHER_SNOW,
    WEATHER_STORM, WEATHER_WIND, WEATHER_FOG, WEATHER_OTHER,
    SENSOR,
}

/**
 * The keyword table for icons, in one place. An entity's words (friendly name, entity id and device
 * name, split on anything that is not a letter or digit) are tested against [STRONG] first, then its
 * device class, then [WEAK], then its domain. Words match whole, never as substrings, so "ac" does
 * not fire inside "ACT" or "backup" and "ups" does not fire inside "groups". A rule is one or more
 * alternatives; an alternative is a set of words that must all be present, in any order.
 */
object HaGlyphs {
    private class Rule(val glyph: HaGlyph, vararg alternatives: String) {
        val sets: List<Set<String>> = alternatives.map { a -> a.split(' ').filter { it.isNotEmpty() }.toSet() }
        fun matches(words: Set<String>): Boolean = sets.any { words.containsAll(it) }
    }

    /** Specific names: they beat the device class, so "Channel 4 Cooler" is a cooler, not a generic outlet. */
    private val STRONG = listOf(
        // A device's own settings read as settings, whatever device they belong to ("Washing Machine ... Child lock").
        Rule(HaGlyph.LOCK, "child lock"),
        Rule(HaGlyph.INDICATOR, "indicator"),
        Rule(HaGlyph.POWER, "power on", "behavior", "behaviour"),
        Rule(HaGlyph.PRINTER_3D, "bamboo", "bambu", "printer", "3d print"),
        Rule(HaGlyph.PROJECTOR, "projector"),
        Rule(HaGlyph.INTERNET_DOWN, "internet down", "no internet"),
        Rule(HaGlyph.UPLINK, "uplink", "failover"),
        Rule(HaGlyph.LAPTOP, "laptop", "macbook", "notebook"),
        Rule(HaGlyph.UPS, "ups", "inverter"),
        Rule(HaGlyph.COOLER, "cooler"),
        Rule(HaGlyph.FAN, "fan"),
        Rule(HaGlyph.WASHER, "washing", "washer", "laundry"),
        Rule(HaGlyph.AC, "ac", "aircon", "air conditioner", "air conditioning"),
        Rule(HaGlyph.SERVER, "brains", "home assistant", "homeassistant"),
        Rule(HaGlyph.CLOUD_SERVER, "oracle", "vps"),
        Rule(HaGlyph.PHONE, "phone"),
        Rule(HaGlyph.DOWNLOAD, "data down", "download"),
        Rule(HaGlyph.UPLOAD, "data up", "upload"),
        Rule(HaGlyph.SIGNAL, "signal", "rssi", "dbm"),
        Rule(HaGlyph.CLIENTS, "clients"),
        Rule(HaGlyph.PUBLIC_IP, "public ip", "wan ip"),
        Rule(HaGlyph.TEMPERATURE, "temperature"),
        Rule(HaGlyph.MEMORY, "ram", "memory", "cpu", "processor"),
        Rule(HaGlyph.STORAGE, "disk", "storage"),
        Rule(HaGlyph.LOAD, "load"),
        Rule(HaGlyph.UPTIME, "uptime"),
        Rule(HaGlyph.BACKUP, "backup"),
        Rule(HaGlyph.FACTORY, "co2", "fossil"),
        Rule(HaGlyph.LEAF, "renewable", "carbon free"),
        Rule(HaGlyph.SUN, "sun"),
        Rule(HaGlyph.SHOPPING, "shopping"),
        Rule(HaGlyph.LAMP, "lamp"),
        Rule(HaGlyph.LIGHT_BULB, "bulb"),
        Rule(HaGlyph.WIFI, "wifi"),
    )

    /** Generic names, only consulted when neither a strong word nor the device class decided. */
    private val WEAK = listOf(
        Rule(HaGlyph.ROUTER, "router", "interloper", "wan", "airtel", "act"),
        Rule(HaGlyph.POWER_STRIP, "extension", "power strip", "powerstrip"),
    )

    private val DEVICE_CLASS = mapOf(
        "power" to HaGlyph.BOLT, "apparent_power" to HaGlyph.BOLT, "power_factor" to HaGlyph.BOLT, "energy" to HaGlyph.BOLT,
        "voltage" to HaGlyph.VOLTAGE, "current" to HaGlyph.CURRENT, "frequency" to HaGlyph.VOLTAGE,
        "temperature" to HaGlyph.TEMPERATURE, "humidity" to HaGlyph.HUMIDITY, "moisture" to HaGlyph.HUMIDITY,
        "battery" to HaGlyph.BATTERY, "timestamp" to HaGlyph.SCHEDULE, "date" to HaGlyph.SCHEDULE, "duration" to HaGlyph.UPTIME,
        "signal_strength" to HaGlyph.SIGNAL, "data_size" to HaGlyph.DATA, "data_rate" to HaGlyph.DATA,
        "connectivity" to HaGlyph.WIFI, "motion" to HaGlyph.MOTION, "occupancy" to HaGlyph.MOTION, "presence" to HaGlyph.MOTION,
        "running" to HaGlyph.RUNNING, "problem" to HaGlyph.PROBLEM, "safety" to HaGlyph.PROBLEM,
        "lock" to HaGlyph.LOCK,
    )

    /** Splits [text] into lower-case words. "Wi-Fi" is one word. */
    fun words(text: String): Set<String> {
        val t = text.lowercase().replace("wi-fi", "wifi").replace("wi fi", "wifi").replace("wi_fi", "wifi")
        return t.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()
    }

    /**
     * The glyph for one entity. [name] is the raw friendly name (not the area/device-stripped one) and
     * [deviceName] the registry device it belongs to; both feed the keyword match along with the id.
     * [on] picks the lit variant where it matters (the UI fills a bulb when it is on).
     */
    fun forEntity(
        entityId: String,
        name: String?,
        domain: String = entityId.substringBefore('.'),
        deviceClass: String? = null,
        deviceName: String? = null,
        state: String? = null,
    ): HaGlyph {
        val words = words("${name.orEmpty()} ${entityId.substringAfter('.')} ${deviceName.orEmpty()}")
        // Weather, sun and the like are decided by the domain alone: their ids carry no useful words.
        if (domain == "weather") return weather(state ?: "")
        if (domain == "sun") return HaGlyph.SUN
        // A real light is a light whatever it is called ("Lamp Light"), and so on for domains whose
        // whole point is the glyph; but a switch or sensor is read by its words first.
        when (domain) {
            "light" -> return if ("lamp" in words) HaGlyph.LAMP else HaGlyph.LIGHT_BULB
            "camera" -> return HaGlyph.CAMERA
            "alarm_control_panel" -> return HaGlyph.ALARM
            "climate" -> return HaGlyph.CLIMATE
            "media_player" -> return if ("projector" in words) HaGlyph.PROJECTOR else HaGlyph.MEDIA
            "cover" -> return HaGlyph.COVER
            "lock" -> return HaGlyph.LOCK
            "todo" -> return if ("shopping" in words) HaGlyph.SHOPPING else HaGlyph.TODO
            "automation" -> return HaGlyph.AUTOMATION
            "fan" -> return HaGlyph.FAN
            "person" -> return HaGlyph.PERSON
            "device_tracker" -> return if ("phone" in words || "jeeves" in words) HaGlyph.PHONE else HaGlyph.LOCATION
        }
        // An electrical reading is a reading, even when the device it belongs to is a washer or a laptop.
        if (domain == "sensor" && deviceClass in ELECTRICAL) return DEVICE_CLASS.getValue(deviceClass!!)
        STRONG.firstOrNull { it.matches(words) }?.let { return it.glyph }
        deviceClass?.let { DEVICE_CLASS[it] }?.let { return it }
        if (domain == "switch" && (deviceClass == "outlet" || words.any { it in OUTLET_WORDS })) return HaGlyph.PLUG
        WEAK.firstOrNull { it.matches(words) }?.let { return it.glyph }
        return when (domain) {
            "switch" -> if (deviceClass == "outlet") HaGlyph.PLUG else HaGlyph.POWER
            "input_boolean" -> HaGlyph.TOGGLE
            "script" -> HaGlyph.SCRIPT
            "scene" -> HaGlyph.SCENE
            "button", "input_button" -> HaGlyph.BUTTON
            "select", "input_select", "number", "input_number", "input_text" -> HaGlyph.TUNE
            "update" -> HaGlyph.UPDATE
            else -> HaGlyph.SENSOR
        }
    }

    private val ELECTRICAL = setOf("power", "apparent_power", "power_factor", "energy", "voltage", "current", "frequency")

    private val OUTLET_WORDS = setOf("socket", "outlet", "plug", "channel")

    /** The glyph for a `weather.*` condition. */
    fun weather(condition: String): HaGlyph = when (condition) {
        "sunny" -> HaGlyph.WEATHER_SUNNY
        "clear-night" -> HaGlyph.WEATHER_NIGHT
        "cloudy" -> HaGlyph.WEATHER_CLOUDY
        "partlycloudy" -> HaGlyph.WEATHER_PARTLY
        "rainy", "pouring" -> HaGlyph.WEATHER_RAIN
        "snowy", "snowy-rainy", "hail" -> HaGlyph.WEATHER_SNOW
        "lightning", "lightning-rainy" -> HaGlyph.WEATHER_STORM
        "windy", "windy-variant" -> HaGlyph.WEATHER_WIND
        "fog" -> HaGlyph.WEATHER_FOG
        else -> HaGlyph.WEATHER_OTHER
    }
}
