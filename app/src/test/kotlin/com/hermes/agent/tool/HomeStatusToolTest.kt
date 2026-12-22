package com.hermes.agent.tool

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStatusToolTest {
    private fun e(id: String, state: String, name: String = id, dc: String? = null) = HaEntity(id, state, name, dc)

    private class Fake(val list: List<HaEntity>?, val groups: Map<String, Set<String>>? = emptyMap()) : HaSource {
        override suspend fun entities() = list
        override suspend fun labelMembers(labels: List<String>) = groups
    }

    private val sample = listOf(
        e("light.hall", "on", "Hall"), e("light.bed", "off", "Bed"),
        e("switch.cooler", "on", "Cooler"), e("switch.washer", "unavailable", "Washer"),
        e("binary_sensor.front", "on", "Front door", "door"), e("binary_sensor.motion", "on", "Motion", "motion"),
        e("lock.main", "unlocked", "Main lock"), e("sensor.temp", "unavailable", "Temp"),
    )

    @Test fun `attention items are found and noisy domains ignored`() = runTest {
        val out = HomeStatusTool(Fake(sample, mapOf("hyderabad_flat" to setOf("light.hall", "switch.cooler", "switch.washer")))).execute(emptyMap()).output
        assertTrue(out.contains("Open: Front door"))
        assertTrue(out.contains("Unlocked: Main lock"))
        assertTrue(out.contains("Unavailable (1): Washer"))
        assertFalse("sensor.temp is noise", out.contains("Temp"))
        assertFalse("motion is not an opening", out.contains("Motion"))
        assertTrue(out.contains("PLACE hyderabad_flat (3 entities): 1 lights on, 1 switches on, 1 unavailable"))
        assertTrue(out.startsWith(HomeStatusTool.FENCE_OPEN))
    }

    @Test fun `an all-quiet house says so`() = runTest {
        val line = HomeStatusTool(Fake(listOf(e("light.a", "off"), e("switch.b", "on")))).summaryLine()
        assertEquals(
            "All fine in what was checked (0 door/window sensors and 0 locks): nothing open, unlocked, unknown or unavailable. 0 lights and 1 switches on.",
            line,
        )
    }

    @Test fun `an open garage cover and an unknown lock are never all fine`() = runTest {
        val line = HomeStatusTool(Fake(listOf(
            e("cover.garage", "open", "Garage", "garage"), e("cover.blind", "open", "Blind", "blind"),
            e("lock.main", "unknown", "Main lock"), e("binary_sensor.back", "unknown", "Back door", "door"),
        ))).summaryLine().orEmpty()
        assertFalse(line.contains("All fine"))
        assertTrue(line.startsWith("1 open (Garage)"))
        assertTrue(line.contains("2 in an unknown state (Main lock, Back door)"))
        assertFalse(line.contains("Blind"))
    }

    @Test fun `unreachable or unconfigured home is an error and no summary line`() = runTest {
        val tool = HomeStatusTool(Fake(null))
        assertFalse(tool.execute(emptyMap()).success)
        assertNull(tool.summaryLine())
    }

    @Test fun `a label lookup failure still gives the whole-house report`() = runTest {
        val out = HomeStatusTool(Fake(sample, null)).execute(emptyMap()).output
        assertTrue(out.contains("Open: Front door"))
        assertFalse(out.contains("PLACE "))
        assertTrue(out.contains("PLACES: could not be looked up"))
        assertTrue(HomeStatusTool(Fake(sample)).execute(emptyMap()).output.contains("PLACES: nothing carries the place labels."))
    }
}
