package com.hermes.agent.data.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The icon keyword table, checked against the real names in this house. */
class HaGlyphsTest {
    private fun g(id: String, name: String, deviceClass: String? = null, device: String? = null, state: String? = null) =
        HaGlyphs.forEntity(id, name, deviceClass = deviceClass, deviceName = device, state = state)

    @Test
    fun `the 3D printer socket is a printer`() {
        assertEquals(HaGlyph.PRINTER_3D, g("switch.wipro_smart_extension_socket_4", "Channel 4 Bamboo Labs A1 Mini", "outlet", "Channel 4"))
    }

    @Test
    fun `everything about the projector is a projector`() {
        assertEquals(HaGlyph.PROJECTOR, g("switch.wipro_smart_extension_socket_1", "Channel 1 Projector", "outlet"))
        assertEquals(HaGlyph.PROJECTOR, g("script.projector_on", "Projector ON"))
        assertEquals(HaGlyph.PROJECTOR, g("script.projector_off", "Projector OFF"))
        assertEquals(HaGlyph.PROJECTOR, g("scene.turn_on_projector", "Turn on projector"))
    }

    @Test
    fun `router sensors read as router things, each by what it measures`() {
        assertEquals(HaGlyph.CLIENTS, g("sensor.router_clients", "Router Clients"))
        assertEquals(HaGlyph.LOAD, g("sensor.router_load", "Router Load"))
        assertEquals(HaGlyph.MEMORY, g("sensor.router_free_ram", "Router Free RAM"))
        assertEquals(HaGlyph.UPTIME, g("sensor.router_uptime", "Router Uptime"))
        assertEquals(HaGlyph.PUBLIC_IP, g("sensor.wan_public_ip", "WAN Public IP"))
        assertEquals(HaGlyph.PUBLIC_IP, g("sensor.interloper_public_ip", "Interloper Public IP", device = "Interloper"))
        assertEquals(HaGlyph.UPLINK, g("sensor.wan_uplink", "WAN Uplink"))
        assertEquals(HaGlyph.SIGNAL, g("sensor.act_signal", "ACT Signal", "signal_strength"))
        assertEquals(HaGlyph.SIGNAL, g("sensor.airtel_signal", "Airtel Signal", "signal_strength"))
        assertEquals(HaGlyph.DOWNLOAD, g("sensor.act_data_down", "ACT Data Down", "data_size"))
        assertEquals(HaGlyph.UPLOAD, g("sensor.airtel_data_up", "Airtel Data Up", "data_size"))
        assertEquals(HaGlyph.SIGNAL, g("sensor.interloper_act_signal", "Interloper ACT Signal", "signal_strength", "Interloper"))
    }

    @Test
    fun `internet down and the backup uplink are cloud-off and swap, not a router`() {
        assertEquals(HaGlyph.INTERNET_DOWN, g("binary_sensor.internet_down", "Internet Down", "problem"))
        assertEquals(HaGlyph.INTERNET_DOWN, g("binary_sensor.interloper_internet_down", "Interloper Internet Down", "problem", "Interloper"))
        assertEquals(HaGlyph.UPLINK, g("binary_sensor.on_backup_uplink_act", "On Backup Uplink (ACT)", "problem"))
        assertEquals(HaGlyph.UPLINK, g("binary_sensor.interloper_on_backup_uplink", "Interloper On Backup Uplink", "problem", "Interloper"))
        assertEquals(HaGlyph.UPLINK, g("sensor.interloper_active_uplink", "Interloper Active Uplink", device = "Interloper"))
    }

    @Test
    fun `an unnamed Interloper entity still falls back to the router`() {
        assertEquals(HaGlyph.ROUTER, g("sensor.interloper_thing", "Interloper Thing", device = "Interloper"))
    }

    @Test
    fun `the extension board and its channels`() {
        assertEquals(HaGlyph.BOLT, g("sensor.wipro_smart_extension_power", "Main 1 Power", "power", "Main 1"))
        assertEquals(HaGlyph.BOLT, g("sensor.wipro_smart_extension_total_energy", "Main 1 Total energy", "energy", "Main 1"))
        assertEquals(HaGlyph.VOLTAGE, g("sensor.wipro_smart_extension_voltage", "Main 1 Voltage", "voltage", "Main 1"))
        assertEquals(HaGlyph.CURRENT, g("sensor.wipro_smart_extension_current", "Main 1 Current", "current", "Main 1"))
        assertEquals(HaGlyph.LOCK, g("switch.wipro_smart_extension_child_lock", "Main 2 Child lock", device = "Main 2"))
        assertEquals(HaGlyph.POWER, g("select.wipro_smart_extension_power_on_behavior", "Main 2 Power-on behavior", device = "Main 2"))
        assertEquals(HaGlyph.INDICATOR, g("select.wipro_smart_extension_indicator_light_mode", "Main 2 Indicator light mode", device = "Main 2"))
        // A channel with no better match is a plug, even though its id says "extension".
        assertEquals(HaGlyph.PLUG, g("switch.wipro_smart_extension_socket_1_2", "Channel 1 Socket", "outlet", "Channel 1"))
        assertEquals(HaGlyph.PLUG, g("switch.wipro_smart_extension_socket_2_2", "Channel 2 Socket", "outlet", "Channel 2"))
    }

    @Test
    fun `laptop, UPS, cooler, fan, brains and washer`() {
        assertEquals(HaGlyph.LAPTOP, g("switch.wipro_smart_extension_socket_3", "Channel 3 Laptop", "outlet"))
        assertEquals(HaGlyph.UPS, g("switch.ups_plug", "Server UPS", "outlet"))
        assertEquals(HaGlyph.UPS, g("sensor.ups_battery", "UPS Battery", "battery"))
        assertEquals(HaGlyph.COOLER, g("switch.wipro_smart_extension_socket_4_2", "Channel 4 Cooler", "outlet"))
        assertEquals(HaGlyph.COOLER, g("binary_sensor.cooler_running", "Cooler Running", "running"))
        assertEquals(HaGlyph.FAN, g("fan.bedroom", "Bedroom"))
        assertEquals(HaGlyph.FAN, g("switch.table_fan", "Table fan", "outlet"))
        assertEquals(HaGlyph.SERVER, g("switch.wipro_smart_extension_socket_2", "Channel 2 Home Assistant Brains", "outlet"))
        assertEquals(HaGlyph.WASHER, g("switch.washing_machine_power_supply_socket_1", "Washing Machine Power Supply Socket", "outlet"))
        assertEquals(HaGlyph.WASHER, g("binary_sensor.washing_machine_running", "Washing Machine Running", "running"))
    }

    @Test
    fun `a device's own readings and settings keep their own glyph, not the device's`() {
        val dev = "Washing Machine Power Supply"
        assertEquals(HaGlyph.BOLT, g("sensor.washing_machine_power_supply_power", "$dev Power", "power", dev))
        assertEquals(HaGlyph.BOLT, g("sensor.washing_machine_power_supply_total_energy", "$dev Total energy", "energy", dev))
        assertEquals(HaGlyph.VOLTAGE, g("sensor.washing_machine_power_supply_voltage", "$dev Voltage", "voltage", dev))
        assertEquals(HaGlyph.LOCK, g("switch.washing_machine_power_supply_child_lock", "$dev Child lock", device = dev))
        assertEquals(HaGlyph.INDICATOR, g("select.washing_machine_power_supply_indicator_light_mode", "$dev Indicator light mode", device = dev))
        assertEquals(HaGlyph.BOLT, g("sensor.laptop_power", "Laptop Power", "power"))
    }

    @Test
    fun `AC is its own word and does not fire inside ACT or backup`() {
        assertEquals(HaGlyph.AC, g("switch.ac_power_socket_1", "AC power Socket", "outlet"))
        assertNotEquals(HaGlyph.AC, g("sensor.act_load", "ACT load"))
        assertNotEquals(HaGlyph.AC, g("sensor.stack", "Stack height"))
        assertNotEquals(HaGlyph.UPS, g("sensor.groups", "Groups count"))
        assertNotEquals(HaGlyph.FAN, g("sensor.fantasy", "Fantasy"))
    }

    @Test
    fun `lights, cameras, alarms and the rest of the domains`() {
        assertEquals(HaGlyph.LAMP, g("light.lamp_light", "Lamp Light"))
        assertEquals(HaGlyph.LIGHT_BULB, g("light.smart_bulb_10w_b22", "Smart Bulb 10W B22"))
        assertEquals(HaGlyph.CAMERA, g("camera.thettikattu_sharon", "Thettikattu Sharon"))
        assertEquals(HaGlyph.ALARM, g("alarm_control_panel.ezviz_alarm", "EZVIZ Alarm"))
        assertEquals(HaGlyph.AUTOMATION, g("automation.health_cpu_temperature_high", "Health: CPU temperature high"))
        assertEquals(HaGlyph.BUTTON, g("button.thettikattu_sharon_ptz_up", "PTZ up"))
        assertEquals(HaGlyph.SCRIPT, g("script.tidy", "Tidy"))
        assertEquals(HaGlyph.SCENE, g("scene.relax", "Relax"))
        assertEquals(HaGlyph.TODO, g("todo.chores", "Chores"))
        assertEquals(HaGlyph.SHOPPING, g("todo.shopping_list", "Shopping list"))
        assertEquals(HaGlyph.CLIMATE, g("climate.bedroom", "Bedroom"))
        assertEquals(HaGlyph.MEDIA, g("media_player.tv", "TV"))
        assertEquals(HaGlyph.COVER, g("cover.blinds", "Blinds"))
        assertEquals(HaGlyph.LOCK, g("lock.front_door", "Front door"))
        assertEquals(HaGlyph.TUNE, g("select.mode", "Mode"))
    }

    @Test
    fun `server, backup, grid, battery, sun, phone`() {
        assertEquals(HaGlyph.TEMPERATURE, g("sensor.system_monitor_processor_temperature", "System Monitor Processor temperature", "temperature"))
        assertEquals(HaGlyph.MEMORY, g("sensor.system_monitor_memory_usage", "System Monitor Memory usage"))
        assertEquals(HaGlyph.MEMORY, g("sensor.system_monitor_processor_use", "System Monitor Processor use"))
        assertEquals(HaGlyph.STORAGE, g("sensor.system_monitor_disk_usage_config", "System Monitor Disk usage /config"))
        assertEquals(HaGlyph.BACKUP, g("sensor.backup_last_successful_automatic_backup", "Backup Last successful automatic backup", "timestamp"))
        assertEquals(HaGlyph.BACKUP, g("sensor.ha_backup_age", "HA Backup Age"))
        assertEquals(HaGlyph.CLOUD_SERVER, g("binary_sensor.oracle_server", "Oracle Server", "connectivity"))
        assertEquals(HaGlyph.FACTORY, g("sensor.electricity_maps_co2_intensity", "Electricity Maps CO2 intensity"))
        assertEquals(HaGlyph.FACTORY, g("sensor.electricity_maps_grid_fossil_fuel_percentage", "Electricity Maps Grid fossil fuel percentage"))
        assertEquals(HaGlyph.BATTERY, g("sensor.jeeves_battery_level", "Jeeves Battery Level", "battery"))
        assertEquals(HaGlyph.SUN, g("sensor.sun_next_dawn", "Sun Next dawn", "timestamp"))
        assertEquals(HaGlyph.SUN, HaGlyphs.forEntity("sun.sun", "Sun"))
        assertEquals(HaGlyph.PHONE, g("input_boolean.phone_on_interloper_wi_fi", "Phone on Interloper Wi-Fi"))
        assertEquals(HaGlyph.PHONE, HaGlyphs.forEntity("device_tracker.jeeves", "Jeeves"))
        assertEquals(HaGlyph.WIFI, g("binary_sensor.link", "Wi-Fi link", "connectivity"))
    }

    @Test
    fun `weather icons follow the condition`() {
        val cases = mapOf(
            "sunny" to HaGlyph.WEATHER_SUNNY, "clear-night" to HaGlyph.WEATHER_NIGHT, "cloudy" to HaGlyph.WEATHER_CLOUDY,
            "partlycloudy" to HaGlyph.WEATHER_PARTLY, "rainy" to HaGlyph.WEATHER_RAIN, "pouring" to HaGlyph.WEATHER_RAIN,
            "snowy" to HaGlyph.WEATHER_SNOW, "lightning-rainy" to HaGlyph.WEATHER_STORM, "windy" to HaGlyph.WEATHER_WIND,
            "fog" to HaGlyph.WEATHER_FOG, "exceptional" to HaGlyph.WEATHER_OTHER,
        )
        for ((cond, glyph) in cases) assertEquals(cond, glyph, HaGlyphs.forEntity("weather.forecast_home", "Weather", state = cond))
    }

    @Test
    fun `a plain sensor and a plain switch fall back by domain`() {
        assertEquals(HaGlyph.SENSOR, g("sensor.mystery", "Mystery"))
        assertEquals(HaGlyph.POWER, g("switch.thing", "Thing"))
        assertEquals(HaGlyph.PLUG, g("switch.thing", "Thing", "outlet"))
    }
}
