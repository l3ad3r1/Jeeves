package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * supported_features decoding and command building for the domains this house has no devices for
 * yet. The bit values are Home Assistant's own `*EntityFeature` flags (read from its source), so a
 * fixture here is what a real entity of that kind reports.
 */
class HaControlsTest {
    private fun j(v: Any): JsonElement = when (v) {
        is List<*> -> JsonArray(v.map { JsonPrimitive(it.toString()) })
        is Number -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }

    private fun st(id: String, state: String, vararg attrs: Pair<String, Any>) =
        HaState(id, state, attrs.associate { it.first to j(it.second) })

    // ---- climate ----

    private val aircon = st(
        "climate.bedroom", "cool",
        "supported_features" to (1 or 8 or 16 or 128 or 256), // target temperature, fan mode, preset, turn off, turn on
        "hvac_modes" to listOf("off", "cool", "heat", "auto"),
        "fan_modes" to listOf("low", "high"), "fan_mode" to "low",
        "preset_modes" to listOf("eco", "sleep"),
        "current_temperature" to 27.5, "temperature" to 24.0,
        "min_temp" to 16, "max_temp" to 30, "target_temp_step" to 1,
    )

    @Test
    fun `climate features and attributes decode`() {
        val m = HaClimate.parse(aircon)
        assertTrue(m.canTarget && m.canFanMode && m.canPreset && m.canTurnOn && m.canTurnOff)
        assertFalse(m.canRange)
        assertEquals(listOf("off", "cool", "heat", "auto"), m.hvacModes)
        assertEquals(27.5, m.current!!, 0.0)
        assertEquals(24.0, m.target!!, 0.0)
        assertEquals(16.0, m.min, 0.0)
        assertEquals(1.0, m.step, 0.0)
        assertEquals(listOf("low", "high"), m.fanModes)
    }

    @Test
    fun `a climate that supports only a range, or nothing, offers only that`() {
        val range = HaClimate.parse(st("climate.x", "heat_cool", "supported_features" to 2, "target_temp_low" to 19, "target_temp_high" to 24))
        assertTrue(range.canRange)
        assertFalse(range.canTarget)
        assertEquals(19.0, range.targetLow!!, 0.0)
        val bare = HaClimate.parse(st("climate.y", "heat"))
        assertFalse(bare.canTarget || bare.canFanMode || bare.canPreset)
        // Fan modes without the feature bit are not offered.
        assertFalse(HaClimate.parse(st("climate.z", "heat", "fan_modes" to listOf("low"))).canFanMode)
    }

    @Test
    fun `the temperature stepper snaps to the step and stops at the limits`() {
        val m = HaClimate.parse(aircon)
        assertEquals(25.0, HaClimate.stepped(m, 1)!!, 0.0)
        assertEquals(23.0, HaClimate.stepped(m, -1)!!, 0.0)
        val atMax = HaClimate.parse(st("climate.a", "heat", "supported_features" to 1, "temperature" to 30, "max_temp" to 30, "min_temp" to 16))
        assertEquals(30.0, HaClimate.stepped(atMax, 1)!!, 0.0)
        val half = HaClimate.parse(st("climate.b", "heat", "supported_features" to 1, "temperature" to 21.0))
        assertEquals(21.5, HaClimate.stepped(half, 1)!!, 0.0) // default Celsius step is half a degree
        assertNull(HaClimate.stepped(HaClimate.parse(st("climate.c", "off")), 1))
    }

    @Test
    fun `fahrenheit changes the defaults`() {
        val m = HaClimate.parse(st("climate.f", "heat", "supported_features" to 1, "temperature_unit" to "°F", "temperature" to 70))
        assertEquals(1.0, m.step, 0.0)
        assertEquals(45.0, m.min, 0.0)
    }

    // ---- fan ----

    @Test
    fun `fan features decode`() {
        val m = HaFan.parse(st("fan.f", "on", "supported_features" to (1 or 2 or 8 or 16 or 32), "percentage" to 66, "percentage_step" to 33.33, "oscillating" to true, "preset_modes" to listOf("auto")))
        assertTrue(m.on && m.canSpeed && m.canOscillate && m.canPreset)
        assertEquals(66, m.percentage)
        assertEquals(true, m.oscillating)
        val plain = HaFan.parse(st("fan.g", "off", "supported_features" to 0))
        assertFalse(plain.canSpeed || plain.canOscillate || plain.canPreset)
    }

    // ---- media player ----

    private val tv = st(
        "media_player.tv", "playing",
        "supported_features" to (1 or 4 or 16 or 32 or 128 or 256 or 2048 or 4096 or 16384),
        "media_title" to "Song", "media_artist" to "Band", "volume_level" to 0.4,
        "source" to "HDMI 1", "source_list" to listOf("HDMI 1", "HDMI 2"),
    )

    @Test
    fun `media player features decode`() {
        val m = HaMedia.parse(tv)
        assertTrue(m.canPause && m.canPlay && m.canStop && m.canPrevious && m.canNext && m.canVolumeSet)
        assertTrue(m.canSource && m.canTurnOn && m.canTurnOff)
        assertFalse(m.canVolumeStep)
        assertEquals("Song", m.title)
        assertEquals(0.4, m.volume!!, 0.0)
        assertTrue(m.playing)
    }

    @Test
    fun `play pause picks the right service for what the player can do`() {
        assertEquals("media_pause", HaMedia.playPauseService(HaMedia.parse(tv)))
        val paused = HaMedia.parse(st("media_player.tv", "paused", "supported_features" to (1 or 16384)))
        assertEquals("media_play", HaMedia.playPauseService(paused))
        val streamOnly = HaMedia.parse(st("media_player.s", "playing", "supported_features" to 4096))
        assertEquals("media_stop", HaMedia.playPauseService(streamOnly))
        val unknown = HaMedia.parse(st("media_player.u", "idle", "supported_features" to 0))
        assertEquals("media_play_pause", HaMedia.playPauseService(unknown))
        // A source list without the select-source bit is not offered.
        assertFalse(HaMedia.parse(st("media_player.v", "on", "source_list" to listOf("a"))).canSource)
        assertTrue(HaMedia.parse(st("media_player.w", "on", "supported_features" to 1024)).canVolumeStep)
    }

    // ---- cover ----

    @Test
    fun `cover features decode`() {
        val m = HaCover.parse(st("cover.blind", "opening", "supported_features" to (1 or 2 or 4 or 8), "current_position" to 40))
        assertTrue(m.canOpen && m.canClose && m.canPosition && m.canStop && m.moving)
        assertEquals(40, m.position)
        val simple = HaCover.parse(st("cover.g", "closed", "supported_features" to 3))
        assertTrue(simple.canOpen && simple.canClose)
        assertFalse(simple.canPosition || simple.canStop || simple.moving)
    }

    // ---- alarm ----

    @Test
    fun `alarm panel arm modes come from the feature bits`() {
        val m = HaAlarm.parse(st("alarm_control_panel.a", "disarmed", "supported_features" to (1 or 2 or 32), "code_format" to "number"))
        assertEquals(listOf(HaAlarmMode.HOME, HaAlarmMode.AWAY, HaAlarmMode.VACATION), m.armModes)
        assertTrue(m.needsCode)
        assertFalse(m.armed)
        assertTrue(HaAlarm.parse(st("alarm_control_panel.b", "armed_away")).armed)
        assertTrue(HaAlarm.parse(st("alarm_control_panel.c", "arming")).armed)
        assertFalse(HaAlarm.parse(st("alarm_control_panel.d", "disarmed")).needsCode)
    }

    // ---- number ----

    @Test
    fun `number and input_number read their own range`() {
        val m = HaNumber.parse(st("number.n", "21.5", "min" to 10, "max" to 30, "step" to 0.5, "unit_of_measurement" to "°C"))
        assertEquals(21.5, m.value!!, 0.0)
        assertEquals(10.0, m.min, 0.0)
        assertEquals(0.5, m.step, 0.0)
        assertEquals("°C", m.unit)
        assertNull(HaNumber.parse(st("input_number.x", "unknown")).value)
    }

    // ---- dashboard values for the new domains ----

    @Test
    fun `new domains read in words on their tiles`() {
        val z = ZoneId.of("UTC")
        assertEquals("Cool, 27.5°", HaDashboard.valueText(aircon, z))
        assertEquals("On, 66%", HaDashboard.valueText(st("fan.f", "on", "percentage" to 66), z))
        assertEquals("Off", HaDashboard.valueText(st("fan.f", "off"), z))
        assertEquals("Song", HaDashboard.valueText(tv, z))
        assertEquals("Paused", HaDashboard.valueText(st("media_player.p", "paused"), z))
        assertEquals("Open, 40%", HaDashboard.valueText(st("cover.c", "open", "current_position" to 40), z))
        assertEquals("Closed", HaDashboard.valueText(st("cover.c", "closed"), z))
        assertEquals("Locked", HaDashboard.valueText(st("lock.l", "locked"), z))
        assertEquals("Armed away", HaDashboard.valueText(st("alarm_control_panel.a", "armed_away"), z))
        assertEquals("Press", HaDashboard.valueText(st("button.b", "2026-11-17T10:00:00+00:00"), z))
        assertEquals("3 open", HaDashboard.valueText(st("todo.t", "3"), z))
        assertEquals("night", HaDashboard.valueText(st("select.s", "night"), z))
        assertEquals("On", HaDashboard.valueText(st("automation.a", "on"), z))
    }

    @Test
    fun `what on means differs by domain`() {
        assertTrue(HaDashboard.isOn(aircon))
        assertFalse(HaDashboard.isOn(st("climate.x", "off")))
        assertTrue(HaDashboard.isOn(st("lock.l", "locked")))
        assertFalse(HaDashboard.isOn(st("lock.l", "unlocked")))
        assertTrue(HaDashboard.isOn(st("alarm_control_panel.a", "armed_night")))
        assertFalse(HaDashboard.isOn(st("alarm_control_panel.a", "disarmed")))
        assertTrue(HaDashboard.isOn(st("cover.c", "opening")))
        assertTrue(HaDashboard.isOn(st("media_player.m", "paused")))
        assertFalse(HaDashboard.isOn(st("media_player.m", "off")))
    }

    // ---- commands ----

    @Test
    fun `commands carry the right service and payload`() {
        assertEquals("set_temperature", HaCommands.climateTemperature("climate.a", 23.5).service)
        assertEquals("23.5", HaCommands.climateTemperature("climate.a", 23.5).data!!["temperature"].toString())
        assertEquals("hvac_mode", HaCommands.climateMode("climate.a", "heat").data!!.keys.single())
        assertEquals("set_percentage", HaCommands.fanSpeed("fan.f", 150).service)
        assertEquals("100", HaCommands.fanSpeed("fan.f", 150).data!!["percentage"].toString()) // clamped
        assertEquals("oscillate", HaCommands.fanOscillate("fan.f", true).service)
        assertEquals("volume_set", HaCommands.mediaVolume("media_player.m", 1.7).service)
        assertEquals("1.0", HaCommands.mediaVolume("media_player.m", 1.7).data!!["volume_level"].toString())
        assertEquals("select_source", HaCommands.mediaSource("media_player.m", "HDMI 2").service)
        assertEquals("set_cover_position", HaCommands.coverPosition("cover.c", 40).service)
        assertEquals("lock", HaCommands.lock("lock.l", true).service)
        assertEquals("unlock", HaCommands.lock("lock.l", false).service)
        assertEquals("alarm_arm_away", HaCommands.alarmArm("alarm_control_panel.a", HaAlarmMode.AWAY).service)
        assertNull(HaCommands.alarmArm("alarm_control_panel.a", HaAlarmMode.AWAY, "").data)
        assertEquals("1234", (HaCommands.alarmDisarm("alarm_control_panel.a", "1234").data!!["code"] as JsonPrimitive).content)
        assertEquals("input_select", HaCommands.select("input_select.s", "x").domain)
        assertEquals("set_value", HaCommands.number("input_number.n", 4.0).service)
        assertEquals("press", HaCommands.press("input_button.b").service)
        assertEquals("input_button", HaCommands.press("input_button.b").domain)
        assertEquals("trigger", HaCommands.trigger("automation.a").service)
        assertEquals("turn_off", HaCommands.turn("switch.x", false).service)
    }

    @Test
    fun `a command is satisfied when the server shows what it asked for`() {
        val c = HaCommands.climateTemperature("climate.a", 23.0)
        assertFalse(c.satisfiedBy(aircon)) // target is 24
        assertTrue(c.satisfiedBy(st("climate.a", "cool", "temperature" to 23.004)))
        assertTrue(HaCommands.turn("switch.x", true).satisfiedBy(st("switch.x", "on")))
        assertFalse(HaCommands.turn("switch.x", true).satisfiedBy(st("switch.x", "off")))
        assertTrue(HaCommands.fanOscillate("fan.f", true).satisfiedBy(st("fan.f", "on", "oscillating" to true)))
        assertFalse(HaCommands.press("button.b").hasExpectation)
        assertTrue(HaCommands.lock("lock.l", true).hasExpectation)
        assertTrue(HaCommands.select("select.s", "night").satisfiedBy(st("select.s", "night")))
    }

    // ---- ask first ----

    private fun confirm(c: HaCommand, name: String, friendly: String? = name, ask: Set<String> = emptySet()) =
        HaConfirms.forCommand(c, name, friendly, ask)

    @Test
    fun `a button asks only when its name matches the protected words`() {
        assertNotNull(confirm(HaCommands.press("button.restart_router"), "Restart router"))
        assertNotNull(confirm(HaCommands.press("input_button.pi_reboot"), "Reboot Pi"))
        assertNotNull(confirm(HaCommands.press("button.x"), "Home Assistant restart"))
        assertNull(confirm(HaCommands.press("button.doorbell"), "Doorbell"))
        assertNull(confirm(HaCommands.press("button.thettikattu_sharon_ptz_up"), "PTZ up"))
        assertNull(confirm(HaCommands.press("button.spider"), "Spider cam"))
    }

    @Test
    fun `every lock and unlock asks`() {
        assertNotNull(confirm(HaCommands.lock("lock.front", true), "Front door"))
        val unlock = confirm(HaCommands.lock("lock.front", false), "Front door")!!
        assertEquals("Unlock Front door?", unlock.title)
        assertEquals("Unlock", unlock.confirmLabel)
    }

    @Test
    fun `every alarm arm and disarm asks`() {
        assertNotNull(confirm(HaCommands.alarmArm("alarm_control_panel.a", HaAlarmMode.HOME), "EZVIZ Alarm"))
        assertEquals("Disarm", confirm(HaCommands.alarmDisarm("alarm_control_panel.a"), "EZVIZ Alarm")!!.confirmLabel)
    }

    @Test
    fun `switching off still asks for protected switches and user-marked ones, and never on switching on`() {
        assertNotNull(confirm(HaCommands.turn("switch.s2", false), "Channel 2 Home Assistant Brains"))
        assertNotNull(confirm(HaCommands.turn("light.lamp", false), "Lamp", ask = setOf("light.lamp")))
        assertNull(confirm(HaCommands.turn("light.lamp", false), "Lamp"))
        assertNull(confirm(HaCommands.turn("switch.s2", true), "Channel 2 Home Assistant Brains"))
    }

    @Test
    fun `ordinary commands do not ask`() {
        assertNull(confirm(HaCommands.climateTemperature("climate.a", 22.0), "Bedroom AC"))
        assertNull(confirm(HaCommands.fanSpeed("fan.f", 40), "Fan"))
        assertNull(confirm(HaCommands.coverPosition("cover.c", 30), "Blinds"))
        assertNull(confirm(HaCommands.trigger("automation.a"), "Nightly"))
        assertNull(confirm(HaCommands.mediaTransport("media_player.m", "media_pause"), "TV"))
    }
}
