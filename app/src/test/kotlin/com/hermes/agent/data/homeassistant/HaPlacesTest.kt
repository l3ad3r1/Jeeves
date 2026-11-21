package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Places: the dashboard shows one home at a time, picked from the person's zone and HA labels. */
class HaPlacesTest {
    private fun st(id: String, state: String, vararg attrs: Pair<String, Any>): HaState =
        HaState(id, state, attrs.associate { (k, v) -> k to (if (v is Number) JsonPrimitive(v) else JsonPrimitive(v.toString())) as JsonElement })

    // A flat on its own floor, a house over two floors (only one room has a labelled device), and a
    // router that sits in the flat but is labelled Infrastructure.
    private val registry = HaRegistry(
        areas = listOf(
            HaArea("flat", "Flat", floorId = "fourth"),
            HaArea("living", "Living Room", floorId = "ground"),
            HaArea("kitchen", "Kitchen", floorId = "ground"),
        ),
        entities = listOf(
            HaRegEntity("switch.fan", deviceId = "strip"),
            HaRegEntity("switch.ups", deviceId = "strip"),
            HaRegEntity("switch.socket_2", deviceId = "strip"),
            HaRegEntity("switch.tv", deviceId = "tv"),
            HaRegEntity("light.kitchen", areaId = "kitchen"),
            HaRegEntity("sensor.router_load", deviceId = "router"),
            HaRegEntity("binary_sensor.oracle", labels = listOf("infra")),
            HaRegEntity("binary_sensor.phone_wifi"),
            HaRegEntity("weather.flat_met", labels = listOf("flat_place")),
            HaRegEntity("weather.forecast_home"),
        ),
        devices = listOf(
            HaDevice("strip", "Strip", areaId = "flat", labels = listOf("flat_place")),
            HaDevice("tv", "TV", areaId = "living", labels = listOf("house")),
            HaDevice("router", "Router", areaId = "flat", labels = listOf("infra")),
        ),
        labelNames = mapOf("flat_place" to "Hyderabad Flat", "house" to "Thettikattu Sharon", "infra" to "Infrastructure"),
    )

    private fun states(person: String, oracle: String = "on") = listOf(
        st("person.rinu", person, "friendly_name" to "Rinu Jacob"),
        st("zone.home", "1", "friendly_name" to "Thettikattu Sharon"),
        st("switch.fan", "on", "friendly_name" to "Strip Table fan"),
        st("switch.ups", "on", "friendly_name" to "Strip UPS"),
        st("switch.socket_2", "off", "friendly_name" to "Strip Socket 2"),
        st("switch.tv", "off", "friendly_name" to "TV"),
        st("light.kitchen", "off", "friendly_name" to "Kitchen light"),
        st("sensor.router_load", "0.4", "friendly_name" to "Router load"),
        st("binary_sensor.oracle", oracle, "friendly_name" to "Oracle server", "device_class" to "connectivity"),
        st("binary_sensor.phone_wifi", "off", "friendly_name" to "Phone Wi-Fi", "device_class" to "connectivity"),
        st("weather.flat_met", "sunny", "temperature" to 31, "friendly_name" to "Met.no"),
        st("weather.forecast_home", "rainy", "temperature" to 27, "friendly_name" to "Home"),
    ).associateBy { it.entityId }

    private fun build(person: String, oracle: String = "on", reg: HaRegistry = registry) =
        HaDashboard.build(states(person, oracle), reg, emptySet(), false, emptyMap(), hourOfDay = 18, zone = ZoneId.of("UTC"))

    @Test
    fun `at the flat the flat comes first and its weather is shown`() {
        val m = build("Hyderabad Flat")
        // Unlabelled things (the phone, the home forecast) wait in Other, last.
        assertEquals(listOf("Hyderabad Flat", "Thettikattu Sharon", "Infrastructure", "Other"), m.places.map { it.name })
        assertTrue(m.places[0].here)
        assertEquals("Hyderabad Flat", m.header.presence)
        assertEquals("31", m.header.weather?.temperature?.substringBefore('°')?.trim())
    }

    @Test
    fun `at home the home zone's place comes first with the home forecast`() {
        val m = build("home")
        assertEquals("Thettikattu Sharon", m.places[0].name)
        assertTrue(m.places[0].here)
        assertEquals("Rainy", m.header.weather?.condition)
    }

    @Test
    fun `away from both no place is here and the order is stable`() {
        val m = build("not_home")
        assertFalse(m.places.any { it.here })
        assertEquals("Away", m.header.presence)
        // Unlabelled things (the phone, the home forecast) wait in Other, last.
        assertEquals(listOf("Hyderabad Flat", "Thettikattu Sharon", "Infrastructure", "Other"), m.places.map { it.name })
    }

    @Test
    fun `a room with no labelled device takes its floor's place`() {
        val m = build("home")
        val house = m.places.first { it.name == "Thettikattu Sharon" }
        assertTrue("kitchen" in house.sectionIds)
        assertTrue("living" in house.sectionIds)
    }

    @Test
    fun `a device labelled for another place leaves its area`() {
        val m = build("Hyderabad Flat")
        val infra = m.places.first { it.name == "Infrastructure" }
        val ids = m.sections.filter { it.id in infra.sectionIds }.flatMap { s -> s.fences.flatMap { it.controls + it.sensors } }.map { it.entityId }
        assertTrue("sensor.router_load" in ids)
        val flat = m.sections.first { it.id == "flat" }.fences.flatMap { it.controls + it.sensors }.map { it.entityId }
        assertFalse("sensor.router_load" in flat)
    }

    @Test
    fun `quick controls are the place's own switches, without the UPS or unnamed sockets`() {
        val m = build("Hyderabad Flat")
        assertEquals(listOf("switch.fan"), m.places[0].favourites.map { it.entityId })
    }

    @Test
    fun `health shows only what is wrong, and the phone's Wi-Fi is not a fault`() {
        assertEquals(listOf("All systems OK"), build("home").header.health.map { it.label })
        val bad = build("home", oracle = "off").header.health
        assertEquals(listOf("Oracle server"), bad.map { it.label })
        assertTrue(bad.single().bad)
    }

    @Test
    fun `without labels there are no places and every section shows`() {
        val plain = HaRegistry(
            areas = listOf(HaArea("flat", "Flat")),
            entities = listOf(HaRegEntity("switch.fan", areaId = "flat")),
        )
        val m = build("home", reg = plain)
        assertTrue(m.places.isEmpty())
        assertTrue(m.sections.any { it.id == "flat" })
    }
}
