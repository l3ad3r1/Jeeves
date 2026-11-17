package com.hermes.agent.data.homeassistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaStateReducerTest {
    private fun ev(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun apply(map: Map<String, HaState>, s: String) = HaStateReducer.apply(map, ev(s))

    private val start = apply(
        emptyMap(),
        """{"a":{
          "switch.a":{"s":"on","a":{"friendly_name":"A","icon":"mdi:x"},"c":"01CTX","lc":100.5},
          "sensor.b":{"s":"12.5","a":{"unit_of_measurement":"W"},"c":{"id":"01CTX","parent_id":null,"user_id":null},"lc":90.0,"lu":95.0}
        }}""",
    )

    @Test
    fun `added entities carry state, attributes and timestamps`() {
        assertEquals(2, start.size)
        val a = start.getValue("switch.a")
        assertEquals("on", a.state)
        assertEquals("A", a.friendlyName)
        assertEquals(100.5, a.lastChanged!!, 0.0)
    }

    @Test
    fun `lu is last-changed when the event leaves it out`() {
        val a = start.getValue("switch.a")
        assertEquals(a.lastChanged, a.lastUpdated)
    }

    @Test
    fun `lu and lc are kept apart when both are sent`() {
        val b = start.getValue("sensor.b")
        assertEquals(90.0, b.lastChanged!!, 0.0)
        assertEquals(95.0, b.lastUpdated!!, 0.0)
    }

    @Test
    fun `a state change moves the state and both timestamps`() {
        val next = apply(start, """{"c":{"switch.a":{"+":{"s":"off","lc":200.0,"c":"01NEW"}}}}""")
        val a = next.getValue("switch.a")
        assertEquals("off", a.state)
        assertEquals(200.0, a.lastChanged!!, 0.0)
        assertEquals(200.0, a.lastUpdated!!, 0.0)
        // Untouched attributes survive.
        assertEquals("A", a.friendlyName)
    }

    @Test
    fun `an attribute-only change moves last-updated alone`() {
        val next = apply(start, """{"c":{"switch.a":{"+":{"a":{"icon":"mdi:y","extra":1},"lu":150.0}}}}""")
        val a = next.getValue("switch.a")
        assertEquals("on", a.state)
        assertEquals(100.5, a.lastChanged!!, 0.0)
        assertEquals(150.0, a.lastUpdated!!, 0.0)
        assertEquals("mdi:y", a.attr("icon"))
        assertEquals(1.0, a.attrNumber("extra")!!, 0.0)
        assertEquals("A", a.friendlyName)
    }

    @Test
    fun `removed attribute keys are deleted`() {
        val next = apply(start, """{"c":{"switch.a":{"-":{"a":["icon","never_there"]}}}}""")
        val a = next.getValue("switch.a")
        assertNull(a.attr("icon"))
        assertEquals("A", a.friendlyName)
    }

    @Test
    fun `plus and minus in one diff both apply`() {
        val next = apply(start, """{"c":{"switch.a":{"+":{"s":"off","lc":300.0},"-":{"a":["icon"]}}}}""")
        val a = next.getValue("switch.a")
        assertEquals("off", a.state)
        assertNull(a.attr("icon"))
    }

    @Test
    fun `removed entities are dropped`() {
        val next = apply(start, """{"r":["sensor.b","not.there"]}""")
        assertEquals(setOf("switch.a"), next.keys)
    }

    @Test
    fun `a change for an unknown entity is ignored`() {
        val next = apply(start, """{"c":{"switch.ghost":{"+":{"s":"on","lc":1.0}}}}""")
        assertEquals(start, next)
    }

    @Test
    fun `an entity re-added replaces the old state whole`() {
        val next = apply(start, """{"a":{"switch.a":{"s":"off","a":{"friendly_name":"A2"},"c":"x","lc":500.0}}}""")
        val a = next.getValue("switch.a")
        assertEquals("off", a.state)
        assertEquals("A2", a.friendlyName)
        assertNull(a.attr("icon"))
    }

    @Test
    fun `add, remove and change in one event`() {
        val next = apply(
            start,
            """{"a":{"light.c":{"s":"on","a":{},"c":"x","lc":1.0}},"r":["sensor.b"],"c":{"switch.a":{"+":{"s":"off","lc":2.0}}}}""",
        )
        assertEquals(setOf("switch.a", "light.c"), next.keys)
        assertEquals("off", next.getValue("switch.a").state)
    }

    @Test
    fun `the previous map is never modified`() {
        val before = HashMap(start)
        apply(start, """{"r":["switch.a"],"c":{"sensor.b":{"+":{"s":"1","lc":9.0}}}}""")
        assertEquals(before, start)
    }

    @Test
    fun `odd frames are skipped, not fatal`() {
        val next = apply(start, """{"a":"nope","c":{"switch.a":"nope","sensor.b":{"+":{"a":"nope","s":5}}},"r":[1,null]}""")
        assertEquals(2, next.size)
        assertEquals("on", next.getValue("switch.a").state)
        // A numeric state is read as its text, as HA sends it.
        assertEquals("5", next.getValue("sensor.b").state)
    }

    @Test
    fun `an added state with no state field is unknown`() {
        val next = apply(emptyMap(), """{"a":{"sensor.z":{"a":{},"lc":1.0}}}""")
        assertEquals(HaState.UNKNOWN, next.getValue("sensor.z").state)
        assertFalse(next.getValue("sensor.z").unavailable)
        assertTrue(JsonPrimitive("x").isString)
    }
}
