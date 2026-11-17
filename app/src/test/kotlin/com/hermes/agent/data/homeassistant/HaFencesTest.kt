package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** How entities are cut into fenced cards, on a fixture shaped like the real house. */
class HaFencesTest {
    private val utc = ZoneId.of("UTC")

    private fun st(id: String, state: String, name: String, vararg attrs: Pair<String, Any>): HaState =
        HaState(
            id,
            state,
            mapOf("friendly_name" to JsonPrimitive(name)) + attrs.associate { (k, v) ->
                k to (when (v) {
                    is Number -> JsonPrimitive(v)
                    is Boolean -> JsonPrimitive(v)
                    else -> JsonPrimitive(v.toString())
                } as JsonElement)
            },
        )

    private val registry = HaRegistry(
        areas = listOf(HaArea("hf", "Hyderabad Flat"), HaArea("terrace", "Terrace")),
        entities = listOf(
            // Main 1 board and its sockets
            HaRegEntity("sensor.strip_power", deviceId = "main1"),
            HaRegEntity("sensor.strip_voltage", deviceId = "main1"),
            HaRegEntity("sensor.strip_current", deviceId = "main1"),
            HaRegEntity("sensor.strip_total_energy", deviceId = "main1"),
            HaRegEntity("switch.strip_socket_1", deviceId = "m1c1"),
            HaRegEntity("switch.strip_socket_2", deviceId = "m1c2"),
            HaRegEntity("switch.strip_socket_3", deviceId = "m1c3"),
            HaRegEntity("switch.strip_socket_4", deviceId = "m1c4"),
            // Main 2: same device name, config entities
            HaRegEntity("sensor.strip_power_2", deviceId = "main2"),
            HaRegEntity("sensor.strip_voltage_2", deviceId = "main2"),
            HaRegEntity("switch.strip_child_lock", deviceId = "main2", category = "config"),
            HaRegEntity("select.strip_power_on_behavior", deviceId = "main2", category = "config"),
            HaRegEntity("switch.strip_socket_1_2", deviceId = "m2c1"),
            HaRegEntity("switch.strip_socket_2_2", deviceId = "m2c2"),
            // Router: the Interloper device holds the dead copies
            HaRegEntity("sensor.interloper_clients", deviceId = "interloper"),
            HaRegEntity("sensor.interloper_act_signal", deviceId = "interloper"),
            // Server
            HaRegEntity("sensor.system_monitor_processor_use", deviceId = "sysmon"),
            HaRegEntity("sensor.backup_state", deviceId = "backup"),
            // Washing machine, all dead
            HaRegEntity("switch.washer_socket", deviceId = "washer"),
            HaRegEntity("sensor.washer_power", deviceId = "washer"),
            // Projector scene has its own device
            HaRegEntity("scene.turn_on_projector", deviceId = "projscene"),
            HaRegEntity("light.lamp", areaId = "hf"),
            HaRegEntity("light.bulb", areaId = "hf"),
        ),
        devices = listOf(
            HaDevice("main1", "Main 1", "hf"),
            HaDevice("main2", "Main 2", "hf"),
            HaDevice("m1c1", "Channel 1", "hf", parentId = "main1"),
            HaDevice("m1c2", "Channel 2", "hf", parentId = "main1"),
            HaDevice("m1c3", "Channel 3", "hf", parentId = "main1"),
            HaDevice("m1c4", "Channel 4", "hf", parentId = "main1"),
            HaDevice("m2c1", "Channel 1", "hf", parentId = "main2"),
            HaDevice("m2c2", "Channel 2", "hf", parentId = "main2"),
            HaDevice("interloper", "Interloper", "hf"),
            HaDevice("sysmon", "System Monitor"),
            HaDevice("backup", "Backup"),
            HaDevice("washer", "Washing Machine Power Supply", "terrace"),
            HaDevice("projscene", "Turn on projector", "hf"),
        ),
    )

    private val states: Map<String, HaState> = listOf(
        st("sensor.strip_power", "80.7", "Main 1 Power", "device_class" to "power", "unit_of_measurement" to "W", "state_class" to "measurement"),
        st("sensor.strip_voltage", "229.2", "Main 1 Voltage", "device_class" to "voltage", "unit_of_measurement" to "V", "state_class" to "measurement"),
        st("sensor.strip_current", "0.393", "Main 1 Current", "device_class" to "current", "unit_of_measurement" to "A", "state_class" to "measurement"),
        st("sensor.strip_total_energy", "0.371", "Main 1 Total energy", "device_class" to "energy", "unit_of_measurement" to "kWh", "state_class" to "total_increasing"),
        st("switch.strip_socket_1", "on", "Channel 1 Projector", "device_class" to "outlet"),
        st("switch.strip_socket_2", "on", "Channel 2 Home Assistant Brains", "device_class" to "outlet"),
        st("switch.strip_socket_3", "on", "Channel 3 Laptop", "device_class" to "outlet"),
        st("switch.strip_socket_4", "on", "Channel 4 Bamboo Labs A1 Mini", "device_class" to "outlet"),
        st("sensor.strip_power_2", "0.0", "Main 2 Power", "device_class" to "power", "unit_of_measurement" to "W"),
        st("sensor.strip_voltage_2", "230.7", "Main 2 Voltage", "device_class" to "voltage", "unit_of_measurement" to "V"),
        st("switch.strip_child_lock", "off", "Main 2 Child lock"),
        st("select.strip_power_on_behavior", "last", "Main 2 Power-on behavior"),
        st("switch.strip_socket_1_2", "on", "Channel 1 Socket", "device_class" to "outlet"),
        st("switch.strip_socket_2_2", "off", "Channel 2 Socket", "device_class" to "outlet"),
        st("sensor.router_clients", "3", "Router Clients"),
        st("sensor.act_signal", "-56", "ACT Signal", "device_class" to "signal_strength", "unit_of_measurement" to "dBm", "state_class" to "measurement"),
        st("sensor.act_data_down", "2884", "ACT Data Down", "device_class" to "data_size", "unit_of_measurement" to "MB", "state_class" to "total_increasing"),
        st("sensor.wan_uplink", "ACT", "WAN Uplink"),
        st("binary_sensor.internet_down", "off", "Internet Down", "device_class" to "problem"),
        st("sensor.interloper_clients", "unavailable", "Interloper Clients"),
        st("sensor.interloper_act_signal", "unavailable", "Interloper ACT Signal", "device_class" to "signal_strength"),
        st("sensor.system_monitor_processor_use", "5", "System Monitor Processor use", "unit_of_measurement" to "%"),
        st("sensor.backup_state", "idle", "Backup Backup Manager state"),
        st("binary_sensor.oracle_server", "on", "Oracle Server", "device_class" to "connectivity"),
        st("sensor.ha_backup_age", "3", "HA Backup Age", "unit_of_measurement" to "h"),
        st("switch.washer_socket", "unavailable", "Washing Machine Power Supply Socket", "device_class" to "outlet"),
        st("sensor.washer_power", "unavailable", "Washing Machine Power Supply Power", "device_class" to "power"),
        st("script.projector_on", "off", "Projector ON"),
        st("script.projector_off", "off", "Projector OFF"),
        st("scene.turn_on_projector", "unknown", "Turn on projector"),
        st("light.lamp", "unavailable", "Lamp Light"),
        st("light.bulb", "unavailable", "Smart Bulb"),
        st("weather.forecast_home", "sunny", "Weather", "temperature" to 29, "temperature_unit" to "°C"),
        st("automation.a", "on", "Health: disk nearly full"),
        st("automation.b", "off", "Routine: leaving"),
        st("button.restart", "unknown", "Restart"),
        st("todo.shopping_list", "0", "Shopping list"),
    ).associateBy { it.entityId }

    private fun model(showAll: Boolean = false) =
        HaDashboard.build(states, registry, emptySet(), showAll, emptyMap(), hourOfDay = 9, zone = utc)

    private fun fences(m: HaDashboardModel) = m.sections.flatMap { it.fences }
    private fun fence(m: HaDashboardModel, title: String) = fences(m).single { it.title == title }

    @Test
    fun `each extension board is one fence, its sockets rolled up from their sub-devices`() {
        val m = model()
        val main1 = fence(m, "Extension board — Main 1")
        val main2 = fence(m, "Extension board — Main 2")
        assertEquals(HaFenceKind.EXTENSION_BOARD, main1.kind)
        assertEquals(HaGlyph.POWER_STRIP, main1.glyph)
        assertEquals(
            setOf("switch.strip_socket_1", "switch.strip_socket_2", "switch.strip_socket_3", "switch.strip_socket_4"),
            main1.controls.map { it.entityId }.toSet(),
        )
        assertEquals(listOf("switch.strip_socket_1_2", "switch.strip_socket_2_2"), main2.controls.map { it.entityId }.sorted())
        // Power, voltage, current, energy in that order.
        assertEquals(
            listOf("sensor.strip_power", "sensor.strip_voltage", "sensor.strip_current", "sensor.strip_total_energy"),
            main1.sensors.map { it.entityId },
        )
    }

    @Test
    fun `a device's configuration is tucked into its fence's settings and not counted as hidden`() {
        val m = model()
        val main2 = fence(m, "Extension board — Main 2")
        assertEquals(setOf("switch.strip_child_lock", "select.strip_power_on_behavior"), main2.settings.map { it.entityId }.toSet())
        assertTrue(main2.controls.none { it.config })
        assertEquals(0, m.hiddenCount)
    }

    @Test
    fun `the router fence merges the live sensors with the dead Interloper ones`() {
        val m = model()
        val router = fence(m, "Router — Interloper")
        assertEquals(HaFenceKind.ROUTER, router.kind)
        assertEquals(
            setOf("sensor.router_clients", "sensor.act_signal", "sensor.act_data_down", "sensor.wan_uplink", "binary_sensor.internet_down"),
            router.sensors.map { it.entityId }.toSet(),
        )
        assertEquals(setOf("sensor.interloper_clients", "sensor.interloper_act_signal"), router.unavailable.map { it.entityId }.toSet())
        assertFalse(router.allUnavailable)
        // House-level fences live in the "Other" section.
        assertTrue(m.sections.single { it.id == HaDashboard.OTHER_ID }.fences.any { it.title == "Router — Interloper" })
    }

    @Test
    fun `the projector fence gathers the socket, the scripts and the scene, and the socket stays on its board too`() {
        val m = model()
        val projector = fence(m, "Projector")
        assertEquals(
            setOf("switch.strip_socket_1", "script.projector_on", "script.projector_off", "scene.turn_on_projector"),
            projector.controls.map { it.entityId }.toSet(),
        )
        // Mirrored: the board still lists it.
        assertTrue(fence(m, "Extension board — Main 1").controls.any { it.entityId == "switch.strip_socket_1" })
        // But the flat view counts it once.
        val flat = m.sections.flatMap { it.controls + it.sensors + it.unavailable }.map { it.entityId }
        assertEquals(1, flat.count { it == "switch.strip_socket_1" })
        // The scripts had no area; the projector's home is where most of it lives.
        assertEquals("Hyderabad Flat", m.sections.single { s -> s.fences.any { it.title == "Projector" } }.title)
    }

    @Test
    fun `the server fence gathers system monitor, backup and Oracle`() {
        val server = fence(model(), "Server")
        assertEquals(HaFenceKind.SERVER, server.kind)
        assertEquals(
            setOf("sensor.system_monitor_processor_use", "sensor.backup_state", "binary_sensor.oracle_server", "sensor.ha_backup_age"),
            server.sensors.map { it.entityId }.toSet(),
        )
    }

    @Test
    fun `a fence whose entities are all unavailable becomes one dim row`() {
        val m = model()
        val washer = fence(m, "Washing Machine Power Supply")
        assertTrue(washer.allUnavailable)
        assertEquals(2, washer.unavailable.size)
        val lights = fence(m, "Lights")
        assertTrue(lights.allUnavailable)
        assertEquals(HaFenceKind.LIGHTS, lights.kind)
    }

    @Test
    fun `weather lands in climate and weather`() {
        val m = model()
        val climate = fence(m, "Climate & weather")
        assertEquals(listOf("weather.forecast_home"), climate.sensors.map { it.entityId })
        assertEquals("Sunny, 29°C", climate.sensors.single().valueText)
    }

    @Test
    fun `automations are their own list, out of the areas and the quick controls`() {
        val m = model()
        assertEquals(listOf("automation.a", "automation.b"), m.automations.map { it.entityId })
        assertTrue(m.favourites.none { it.domain == "automation" })
        assertTrue(m.sections.flatMap { it.fences }.flatMap { it.all }.none { it.domain == "automation" })
        assertEquals(HaAction.TOGGLE, m.automations.first().action)
    }

    @Test
    fun `fence ids are unique across the whole dashboard`() {
        val ids = fences(model()).map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `the new domains become controls and sort after the old ones, not before`() {
        val m = model()
        val other = m.sections.single { it.id == HaDashboard.OTHER_ID }
        val button = other.controls.single { it.entityId == "button.restart" }
        assertEquals(HaAction.PRESS, button.action)
        assertEquals(HaAction.DETAIL, other.controls.single { it.entityId == "todo.shopping_list" }.action)
        // A script sorts before a button in a section.
        val order = other.controls.map { it.domain }
        assertTrue(order.indexOf("script").let { it >= 0 && it < order.indexOf("button") } || order.indexOf("script") == -1)
        // The automatic favourites only draw from the switch/script/scene/light family.
        assertTrue(m.favourites.all { it.domain in setOf("script", "scene", "input_boolean", "light", "switch", "fan") })
    }

    @Test
    fun `entities with no device are grouped by the first two words of their name, else Other`() {
        val reg = HaRegistry(listOf(HaArea("den", "Den")), listOf(HaRegEntity("sensor.a", areaId = "den"), HaRegEntity("sensor.b", areaId = "den"), HaRegEntity("sensor.c", areaId = "den")))
        val s = listOf(
            st("sensor.a", "1", "Garden pump pressure"),
            st("sensor.b", "2", "Garden pump flow"),
            st("sensor.c", "3", "Lonely thing"),
        ).associateBy { it.entityId }
        val m = HaDashboard.build(s, reg, emptySet(), false, emptyMap(), 9, utc)
        val titles = m.sections.single().fences.map { it.title }
        assertEquals(listOf("Garden pump", "Other"), titles)
    }

    @Test
    fun `a common name prefix tells two same-named devices apart`() {
        assertEquals("Main 1", HaFences.commonPrefix(listOf("Main 1 Power", "Main 1 Voltage", "Main 1 Current")))
        assertEquals("Main", HaFences.commonPrefix(listOf("Main 1 Power", "Main 2 Power"))) // whole words only
        assertEquals(null, HaFences.commonPrefix(listOf("Power", "Voltage")))
        assertEquals(null, HaFences.commonPrefix(listOf("Power")))
        val reg = HaRegistry(
            listOf(HaArea("hf", "HF")),
            listOf(HaRegEntity("sensor.p1", deviceId = "d1"), HaRegEntity("sensor.v1", deviceId = "d1"), HaRegEntity("sensor.p2", deviceId = "d2"), HaRegEntity("sensor.v2", deviceId = "d2")),
            listOf(HaDevice("d1", "Smart Extension", "hf"), HaDevice("d2", "Smart Extension", "hf")),
        )
        val s = listOf(
            st("sensor.p1", "1", "Main 1 Power"), st("sensor.v1", "2", "Main 1 Voltage"),
            st("sensor.p2", "3", "Main 2 Power"), st("sensor.v2", "4", "Main 2 Voltage"),
        ).associateBy { it.entityId }
        val m = HaDashboard.build(s, reg, emptySet(), false, emptyMap(), 9, utc)
        assertEquals(listOf("Main 1", "Main 2"), m.sections.single().fences.map { it.title })
        assertNotNull(m.sections.single().fences.first().id)
    }

    @Test
    fun `the existing flat view still carries everything`() {
        val m = model()
        val flat = m.sections.flatMap { it.controls + it.sensors + it.unavailable }.map { it.entityId }.toSet()
        for (id in listOf("sensor.act_signal", "switch.strip_socket_3", "light.lamp", "sensor.interloper_clients")) assertTrue(id, id in flat)
    }

    @Test
    fun `a device with a single entity is folded into Other under its full name`() {
        val reg = HaRegistry(
            listOf(HaArea("bed", "Bedroom")),
            listOf(HaRegEntity("switch.ac_socket", deviceId = "ac"), HaRegEntity("scene.all_off", deviceId = "sc")),
            listOf(HaDevice("ac", "AC power", "bed"), HaDevice("sc", "All off", "bed")),
        )
        val s = listOf(
            st("switch.ac_socket", "off", "AC power Socket", "device_class" to "outlet"),
            st("scene.all_off", "unknown", "All off"),
        ).associateBy { it.entityId }
        val m = HaDashboard.build(s, reg, emptySet(), false, emptyMap(), 9, utc)
        val f = m.sections.single().fences.single()
        assertEquals("Other", f.title)
        assertEquals(setOf("AC power Socket", "All off"), f.controls.map { it.name }.toSet())
        // The flat view keeps the device-stripped name the rest of the app already used.
        assertEquals("Socket", m.sections.single().controls.single { it.entityId == "switch.ac_socket" }.name)
    }
}
