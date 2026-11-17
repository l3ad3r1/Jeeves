package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class HaDashboardModelTest {
    private val utc = ZoneId.of("UTC")

    private fun st(id: String, state: String, vararg attrs: Pair<String, Any>): HaState =
        HaState(
            id,
            state,
            attrs.associate { (k, v) ->
                k to (when (v) {
                    is Number -> JsonPrimitive(v)
                    is Boolean -> JsonPrimitive(v)
                    else -> JsonPrimitive(v.toString())
                } as JsonElement)
            },
        )

    private fun states(vararg s: HaState): Map<String, HaState> = s.associateBy { it.entityId }

    private val registry = HaRegistry(
        areas = listOf(HaArea("den", "Den"), HaArea("garage", "Garage")),
        entities = listOf(
            HaRegEntity("switch.den_lamp", areaId = "den"),
            HaRegEntity("switch.den_fan", areaId = "den"),
            HaRegEntity("switch.child_lock", areaId = "den", category = "config"),
            HaRegEntity("sensor.den_power", deviceId = "meter"),
            HaRegEntity("sensor.den_rssi", deviceId = "meter", category = "diagnostic"),
            HaRegEntity("sensor.secret", areaId = "den", hidden = true),
            HaRegEntity("sensor.off_by_user", areaId = "den", disabled = true),
            HaRegEntity("switch.garage_door", areaId = "garage"),
            HaRegEntity("sensor.garage_temp", areaId = "garage"),
        ),
        devices = listOf(HaDevice("meter", name = "Meter", areaId = "den")),
    )

    private fun build(
        s: Map<String, HaState>,
        pinned: Set<String> = emptySet(),
        showAll: Boolean = false,
        overrides: Map<String, String> = emptyMap(),
        reg: HaRegistry = registry,
    ) = HaDashboard.build(s, reg, pinned, showAll, overrides, hourOfDay = 9, zone = utc)

    private val base = states(
        st("switch.den_lamp", "on", "friendly_name" to "Den Lamp"),
        st("switch.den_fan", "off", "friendly_name" to "Den Fan"),
        st("switch.child_lock", "off", "friendly_name" to "Child lock"),
        st("sensor.den_power", "85.30", "friendly_name" to "Meter Power", "unit_of_measurement" to "W", "device_class" to "power"),
        st("sensor.den_rssi", "-60", "friendly_name" to "Meter RSSI"),
        st("sensor.secret", "1", "friendly_name" to "Secret"),
        st("switch.garage_door", "unavailable", "friendly_name" to "Garage door"),
        st("sensor.garage_temp", "21.456", "friendly_name" to "Garage temp", "unit_of_measurement" to "°C"),
        st("script.movie", "off", "friendly_name" to "Movie"),
        st("automation.nightly", "on", "friendly_name" to "Nightly"),
    )

    @Test
    fun `entities are grouped under their area, areas sorted, Other last`() {
        val m = build(base)
        assertEquals(listOf("Den", "Garage", "Other"), m.sections.map { it.title })
        assertEquals(listOf("Den Fan", "Den Lamp").map { it.removePrefix("Den ") }, m.sections[0].controls.map { it.name })
        assertEquals(listOf("script.movie"), m.sections[2].controls.map { it.entityId })
    }

    @Test
    fun `entities without an area land in Other`() {
        val m = build(states(st("script.x", "off", "friendly_name" to "X")))
        assertEquals(listOf(HaDashboard.OTHER_ID), m.sections.map { it.id })
        assertEquals("Other", m.sections[0].title)
    }

    @Test
    fun `an entity gets its area from its device`() {
        val m = build(base)
        val den = m.sections.first { it.title == "Den" }
        assertTrue(den.sensors.any { it.entityId == "sensor.den_power" })
    }

    @Test
    fun `unavailable entities are kept apart from the live ones`() {
        val m = build(base)
        val garage = m.sections.first { it.title == "Garage" }
        assertEquals(listOf("switch.garage_door"), garage.unavailable.map { it.entityId })
        assertTrue(garage.controls.isEmpty())
        assertEquals(listOf("sensor.garage_temp"), garage.sensors.map { it.entityId })
        assertFalse(garage.unavailable.single().available)
    }

    @Test
    fun `diagnostic, config and hidden entities are held back and counted`() {
        val m = build(base)
        val ids = m.sections.flatMap { it.controls + it.sensors + it.unavailable }.map { it.entityId }
        assertFalse("sensor.den_rssi" in ids)
        assertFalse("switch.child_lock" in ids)
        assertFalse("sensor.secret" in ids)
        assertEquals(3, m.hiddenCount)
    }

    @Test
    fun `show all reveals them`() {
        val m = build(base, showAll = true)
        val ids = m.sections.flatMap { it.controls + it.sensors + it.unavailable }.map { it.entityId }
        assertTrue("sensor.den_rssi" in ids && "switch.child_lock" in ids && "sensor.secret" in ids)
        assertEquals(0, m.hiddenCount)
    }

    @Test
    fun `disabled entities never show, even with show all`() {
        val m = build(base + states(st("sensor.off_by_user", "3")), showAll = true)
        val ids = m.sections.flatMap { it.controls + it.sensors + it.unavailable }.map { it.entityId }
        assertFalse("sensor.off_by_user" in ids)
    }

    @Test
    fun `domains the dashboard does not draw are skipped`() {
        val m = build(base)
        val ids = m.sections.flatMap { it.controls + it.sensors + it.unavailable }.map { it.entityId }
        assertFalse("automation.nightly" in ids)
    }

    @Test
    fun `names lose the device or area prefix`() {
        val m = build(base)
        val den = m.sections.first { it.title == "Den" }
        assertEquals("Power", den.sensors.single { it.entityId == "sensor.den_power" }.name)
        assertEquals("Lamp", den.controls.single { it.entityId == "switch.den_lamp" }.name)
    }

    @Test
    fun `two rows that would both be called Power keep the longer name`() {
        val reg = HaRegistry(
            listOf(HaArea("den", "Den")),
            listOf(HaRegEntity("sensor.a", deviceId = "m1"), HaRegEntity("sensor.b", deviceId = "m2")),
            listOf(HaDevice("m1", "Main 1", "den"), HaDevice("m2", "Main 2", "den")),
        )
        val m = build(
            states(
                st("sensor.a", "1", "friendly_name" to "Main 1 Power"),
                st("sensor.b", "2", "friendly_name" to "Main 2 Power"),
            ),
            reg = reg,
        )
        assertEquals(listOf("Main 1 Power", "Main 2 Power"), m.sections.single().sensors.map { it.name })
    }

    @Test
    fun `a sensor shows a tidy number and its unit`() {
        val den = build(base).sections.first { it.title == "Den" }
        assertEquals("85.3 W", den.sensors.single { it.entityId == "sensor.den_power" }.valueWithUnit)
        val garage = build(base).sections.first { it.title == "Garage" }
        assertEquals("21.46 °C", garage.sensors.single().valueWithUnit)
    }

    @Test
    fun `values read in words`() {
        assertEquals("Detected", HaDashboard.valueText(st("binary_sensor.m", "on", "device_class" to "motion"), utc))
        assertEquals("OK", HaDashboard.valueText(st("binary_sensor.p", "off", "device_class" to "problem"), utc))
        assertEquals("Idle", HaDashboard.valueText(st("binary_sensor.r", "off", "device_class" to "running"), utc))
        assertEquals("Disconnected", HaDashboard.valueText(st("binary_sensor.c", "off", "device_class" to "connectivity"), utc))
        assertEquals("—", HaDashboard.valueText(st("sensor.u", "unknown"), utc))
        assertEquals("Unavailable", HaDashboard.valueText(st("sensor.x", "unavailable"), utc))
        assertEquals("Idle", HaDashboard.valueText(st("sensor.s", "idle"), utc))
        assertEquals("On, 50%", HaDashboard.valueText(st("light.l", "on", "brightness" to 128), utc))
        assertEquals("12", HaDashboard.valueText(st("sensor.n", "12.0"), utc))
        assertEquals("19 Nov 10:30", HaDashboard.valueText(st("sensor.t", "2026-11-19T10:30:00+00:00", "device_class" to "timestamp"), utc).let {
            // The month name follows the JVM locale; only the shape matters here.
            it.replace(Regex("[A-Za-z]{3,}"), "Nov")
        })
    }

    @Test
    fun `an optimistic state is laid over the server's, controls only`() {
        val m = build(base, overrides = mapOf("switch.den_fan" to "on", "sensor.den_power" to "999", "switch.garage_door" to "on"))
        val den = m.sections.first { it.title == "Den" }
        assertTrue(den.controls.single { it.entityId == "switch.den_fan" }.on)
        // A sensor cannot be overridden, and an unavailable switch stays unavailable.
        assertEquals("85.3 W", den.sensors.single { it.entityId == "sensor.den_power" }.valueWithUnit)
        assertTrue(m.sections.first { it.title == "Garage" }.unavailable.any { it.entityId == "switch.garage_door" })
    }

    @Test
    fun `with nothing pinned the favourites are an automatic pick of live controls`() {
        val m = build(base)
        assertFalse(m.favouritesPinned)
        // Scripts first, then switches (on before off); unavailable and hidden ones are not picked.
        assertEquals(listOf("script.movie", "switch.den_lamp", "switch.den_fan"), m.favourites.map { it.entityId })
    }

    @Test
    fun `pinned entities are the favourites when there are any`() {
        val m = build(base, pinned = setOf("switch.den_fan", "sensor.den_power", "light.gone"))
        assertTrue(m.favouritesPinned)
        // A sensor cannot be a favourite and a pin for something that vanished is ignored.
        assertEquals(listOf("switch.den_fan"), m.favourites.map { it.entityId })
        assertTrue(m.favourites.single().pinned)
    }

    @Test
    fun `the automatic favourites are capped`() {
        val many = (1..20).map { st("script.s$it", "off", "friendly_name" to "S$it") }
        val m = build(many.associateBy { it.entityId })
        assertEquals(8, m.favourites.size)
    }

    // ---- header ----

    @Test
    fun `the header reports presence, weather and health`() {
        val m = build(
            states(
                st("person.sam_jones", "Flat", "friendly_name" to "Sam Jones"),
                st("weather.home", "partlycloudy", "temperature" to 25, "temperature_unit" to "°C"),
                st("binary_sensor.net_down", "off", "device_class" to "problem", "friendly_name" to "Internet down"),
                st("binary_sensor.backup", "on", "device_class" to "problem", "friendly_name" to "On backup uplink"),
                st("binary_sensor.server", "off", "device_class" to "connectivity", "friendly_name" to "Server"),
                st("binary_sensor.gone", "unavailable", "device_class" to "problem", "friendly_name" to "Gone"),
                st("binary_sensor.door", "on", "device_class" to "door", "friendly_name" to "Door"),
            ),
        )
        val h = m.header
        assertEquals("Good morning", h.greeting)
        assertEquals("Sam", h.personName)
        assertEquals("Flat", h.presence)
        assertEquals("Partly cloudy", h.weather!!.condition)
        assertEquals("25°C", h.weather!!.temperature)
        // Only problem/connectivity sensors, only live ones, faults first.
        assertEquals(listOf("On backup uplink", "Server", "Internet down"), h.health.map { it.label })
        assertEquals(listOf(true, true, false), h.health.map { it.bad })
    }

    @Test
    fun `an empty home still has a header`() {
        val h = build(emptyMap()).header
        assertNull(h.personName)
        assertNull(h.presence)
        assertNull(h.weather)
        assertTrue(h.health.isEmpty())
    }

    @Test
    fun `presence and greeting wording`() {
        assertEquals("Home", HaDashboard.presenceText("home"))
        assertEquals("Away", HaDashboard.presenceText("not_home"))
        assertNull(HaDashboard.presenceText("unknown"))
        assertEquals("Good evening", HaDashboard.greeting(19))
        assertEquals("Good afternoon", HaDashboard.greeting(13))
        assertEquals("Hello", HaDashboard.greeting(2))
    }
}
