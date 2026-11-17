package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaRegistryTest {
    private val areas = listOf(HaArea("den", "Den"), HaArea("garage", "Garage"))

    @Test
    fun `an entity's own area wins over its device's`() {
        val reg = HaRegistry(
            areas,
            listOf(HaRegEntity("light.a", deviceId = "d1", areaId = "garage")),
            listOf(HaDevice("d1", areaId = "den")),
        )
        assertEquals("garage", reg.areaIdOf("light.a"))
        assertEquals("Garage", reg.areaNameOf("light.a"))
    }

    @Test
    fun `an entity with no area takes its device's`() {
        val reg = HaRegistry(
            areas,
            listOf(HaRegEntity("light.a", deviceId = "d1")),
            listOf(HaDevice("d1", areaId = "den")),
        )
        assertEquals("den", reg.areaIdOf("light.a"))
    }

    @Test
    fun `a sub-device with no area takes its parent's`() {
        // A power strip's sockets are sub-devices; only the strip itself is placed in a room.
        val reg = HaRegistry(
            areas,
            listOf(HaRegEntity("switch.socket", deviceId = "child")),
            listOf(HaDevice("strip", areaId = "den"), HaDevice("child", parentId = "strip")),
        )
        assertEquals("den", reg.areaIdOf("switch.socket"))
    }

    @Test
    fun `the nearest placed device wins`() {
        val reg = HaRegistry(
            areas,
            listOf(HaRegEntity("switch.socket", deviceId = "child")),
            listOf(
                HaDevice("root", areaId = "den"),
                HaDevice("mid", areaId = "garage", parentId = "root"),
                HaDevice("child", parentId = "mid"),
            ),
        )
        assertEquals("garage", reg.areaIdOf("switch.socket"))
    }

    @Test
    fun `a cycle of parents ends instead of looping`() {
        val reg = HaRegistry(
            areas,
            listOf(HaRegEntity("switch.s", deviceId = "a")),
            listOf(HaDevice("a", parentId = "b"), HaDevice("b", parentId = "a")),
        )
        assertNull(reg.areaIdOf("switch.s"))
    }

    @Test
    fun `an area id that no longer exists counts as no area`() {
        val reg = HaRegistry(
            areas,
            listOf(HaRegEntity("light.a", deviceId = "d1", areaId = "deleted")),
            listOf(HaDevice("d1", areaId = "also_deleted")),
        )
        assertNull(reg.areaIdOf("light.a"))
    }

    @Test
    fun `an entity the registry does not know has no area`() {
        assertNull(HaRegistry(areas).areaIdOf("script.restored"))
    }

    @Test
    fun `parses the registry lists as HA sends them`() {
        val reg = HaRegistry.parse(
            Json.parseToJsonElement("""[{"area_id":"den","name":"Den","aliases":[]},{"area_id":"garage","name":"Garage"}]"""),
            Json.parseToJsonElement(
                """[
                {"entity_id":"sensor.x","device_id":"d1","area_id":null,"entity_category":"diagnostic","hidden_by":null,"disabled_by":null},
                {"entity_id":"light.y","device_id":null,"area_id":"garage","entity_category":null,"hidden_by":"user","disabled_by":null},
                {"entity_id":"light.z","device_id":null,"area_id":null,"entity_category":null,"hidden_by":null,"disabled_by":"integration"}
                ]""",
            ),
            Json.parseToJsonElement(
                """[{"id":"d1","name":"Meter","name_by_user":"Hall meter","area_id":"den","parent_device_id":null}]""",
            ),
        )
        assertEquals("diagnostic", reg.entity("sensor.x")?.category)
        assertEquals("den", reg.areaIdOf("sensor.x"))
        assertEquals("Hall meter", reg.deviceNameOf("sensor.x"))
        assertTrue(reg.entity("light.y")!!.hidden)
        assertFalse(reg.entity("light.y")!!.disabled)
        assertTrue(reg.entity("light.z")!!.disabled)
        assertEquals("garage", reg.areaIdOf("light.y"))
    }

    @Test
    fun `garbage registry payloads give an empty registry`() {
        val reg = HaRegistry.parse(null, Json.parseToJsonElement("""{"not":"a list"}"""), Json.parseToJsonElement("""[1,"x",null]"""))
        assertTrue(reg.areas.isEmpty())
        assertNull(reg.entity("a.b"))
    }
}
