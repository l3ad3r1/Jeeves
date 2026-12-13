package com.hermes.agent.watch

import com.hermes.agent.data.homeassistant.HaArea
import com.hermes.agent.data.homeassistant.HaDashboard
import com.hermes.agent.data.homeassistant.HaDevice
import com.hermes.agent.data.homeassistant.HaRegEntity
import com.hermes.agent.data.homeassistant.HaRegistry
import com.hermes.agent.data.homeassistant.HaState
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

/** The watch's switch list: which place, which switches, in what order, and which taps are refused. */
@RunWith(RobolectricTestRunner::class)
class WatchSwitchboardTest {
    private fun st(id: String, state: String, name: String) =
        HaState(id, state, mapOf("friendly_name" to JsonPrimitive(name) as JsonElement))

    // A flat (power strip with a Pi socket) and a house, like the user's two homes.
    private val registry = HaRegistry(
        areas = listOf(HaArea("flat", "Flat", floorId = "fourth"), HaArea("living", "Living Room", floorId = "ground")),
        entities = listOf(
            HaRegEntity("switch.fan", deviceId = "strip"),
            HaRegEntity("switch.ups", deviceId = "strip"),
            HaRegEntity("switch.pi_power", deviceId = "strip"),
            HaRegEntity("switch.child_lock", deviceId = "strip", category = "config"),
            HaRegEntity("sensor.strip_power", deviceId = "strip"),
            HaRegEntity("switch.tv", deviceId = "tv"),
            HaRegEntity("light.lamp", deviceId = "tv"),
        ),
        devices = listOf(
            HaDevice("strip", "Strip", areaId = "flat", labels = listOf("flat_place")),
            HaDevice("tv", "TV", areaId = "living", labels = listOf("house")),
        ),
        labelNames = mapOf("flat_place" to "Hyderabad Flat", "house" to "Thettikattu Sharon"),
    )

    private fun model(person: String, pinned: Set<String> = emptySet(), fan: String = "off") = HaDashboard.build(
        states = listOf(
            st("person.rinu", person, "Rinu"),
            st("switch.fan", fan, "Strip Fan"),
            st("switch.ups", "on", "Strip UPS"),
            st("switch.pi_power", "on", "Strip Pi power"),
            st("switch.child_lock", "off", "Strip Child lock"),
            st("sensor.strip_power", "40", "Strip Power"),
            st("switch.tv", "off", "TV"),
            st("light.lamp", "on", "Lamp"),
        ).associateBy { it.entityId },
        registry = registry,
        pinned = pinned,
        showAll = false,
        overrides = emptyMap(),
        hourOfDay = 9,
        zone = ZoneId.of("UTC"),
    )

    private fun pick(person: String, pinned: Set<String> = emptySet(), taps: Map<String, Int> = emptyMap(), fan: String = "off") =
        WatchSwitches.pick(model(person, pinned, fan), pinned, taps, askBeforeOff = emptySet())

    @Test
    fun `in the flat it lists the flat's switches only, without config switches`() {
        val w = pick("Hyderabad Flat")

        assertEquals("Hyderabad Flat", w.place)
        assertTrue(w.here)
        assertEquals(setOf("switch.fan", "switch.ups", "switch.pi_power"), w.items.map { it.id }.toSet())
    }

    @Test
    fun `a Pi or router switch asks before switching off`() {
        val w = pick("Hyderabad Flat")

        assertTrue(w.items.single { it.id == "switch.pi_power" }.ask)
        assertFalse(w.items.single { it.id == "switch.fan" }.ask)
    }

    @Test
    fun `order is pins, then taps from the watch, then name - never the switch's state`() {
        val taps = mapOf("switch.ups" to 5)
        val off = pick("Hyderabad Flat", pinned = setOf("switch.pi_power"), taps = taps, fan = "off").items.map { it.id }
        val on = pick("Hyderabad Flat", pinned = setOf("switch.pi_power"), taps = taps, fan = "on").items.map { it.id }

        assertEquals(listOf("switch.pi_power", "switch.ups", "switch.fan"), off)
        assertEquals("switching one on must not reshuffle the list", off, on)
    }

    @Test
    fun `a service-account person without trackers does not hide where the owner is`() {
        val states = listOf(
            st("person.ha_mcp", "unknown", "HA MCP"),
            HaState(
                "person.rinu",
                "Hyderabad Flat",
                mapOf(
                    "friendly_name" to JsonPrimitive("Rinu") as JsonElement,
                    "device_trackers" to kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("device_tracker.jeeves"))),
                ),
            ),
            st("switch.fan", "off", "Strip Fan"),
        ).associateBy { it.entityId }
        val m = HaDashboard.build(states, registry, emptySet(), false, emptyMap(), 9, ZoneId.of("UTC"))

        assertEquals("Hyderabad Flat", WatchSwitches.pick(m, emptySet(), emptyMap(), emptySet()).place)
    }

    @Test
    fun `away from every place it falls back to the pins`() {
        val w = pick("not_home", pinned = setOf("switch.tv", "sensor.strip_power"))

        assertEquals("Favourites", w.place)
        assertFalse(w.here)
        assertEquals(listOf("switch.tv"), w.items.map { it.id })
    }

    private val published = mapOf(
        "switch.fan" to WatchSwitch("switch.fan", "Fan", on = true, available = true, ask = false),
        "switch.pi_power" to WatchSwitch("switch.pi_power", "Pi power", on = true, available = true, ask = true),
        "switch.dead" to WatchSwitch("switch.dead", "Dead", on = false, available = false, ask = false),
    )

    @Test
    fun `only switches on the published list can be switched`() {
        assertTrue(watchToggleRefusal(published, "lock.front_door", on = false, confirmed = true)!!.contains("not on the watch"))
        assertTrue(watchToggleRefusal(published, "switch.dead", on = true, confirmed = false)!!.contains("unavailable"))
        assertNull(watchToggleRefusal(published, "switch.fan", on = false, confirmed = false))
    }

    @Test
    fun `an ask-first switch goes off only when the watch confirmed`() {
        assertTrue(watchToggleRefusal(published, "switch.pi_power", on = false, confirmed = false)!!.contains("asks before"))
        assertNull(watchToggleRefusal(published, "switch.pi_power", on = false, confirmed = true))
        assertNull("turning it on asks nothing", watchToggleRefusal(published, "switch.pi_power", on = true, confirmed = false))
    }

    @Test
    fun `the watch gets the dashboard's sections, tiles with glyphs, and the header`() {
        val w = pick("Hyderabad Flat")

        assertEquals(1, w.sections.size)
        assertEquals(setOf("switch.fan", "switch.ups", "switch.pi_power"), w.sections.single().tiles.toSet())
        assertEquals("the strip's power reading rides along as a sensor row", "Power", w.sections.single().sensors.single().name.substringAfterLast(' '))
        assertEquals(2, w.sections.single().onCount)
        assertTrue(w.items.all { it.glyph.isNotBlank() && it.value.isNotBlank() })
        assertEquals("Hyderabad Flat", w.header!!.presence)
        val o = JSONObject(w.toJson())
        assertEquals(3, o.getJSONArray("sections").getJSONObject(0).getJSONArray("tiles").length())
        assertTrue(o.getJSONObject("header").getString("greeting").isNotBlank())
    }

    @Test
    fun `the list travels to the watch as JSON`() {
        val o = JSONObject(pick("Hyderabad Flat").toJson())

        assertEquals("Hyderabad Flat", o.getString("place"))
        assertEquals(3, o.getJSONArray("items").length())
        assertTrue(o.getJSONArray("items").getJSONObject(0).has("ask"))
    }

    @Test
    fun `a watch location message becomes a fix, and anything else does not`() {
        val fix = watchFix(JSONObject("""{"lat": 17.47, "lon": 78.36, "acc": 12.5, "t": 1000, "alt": 480.0}"""))!!
        assertEquals(17.47, fix.latitude, 1e-9)
        assertEquals(12.5f, fix.accuracyM)
        assertEquals(480.0, fix.altitudeM!!, 1e-9)
        assertNull(fix.speedMps)

        assertNull(watchFix(JSONObject("""{"lat": 17.47, "lon": 78.36}""")))
    }
}
