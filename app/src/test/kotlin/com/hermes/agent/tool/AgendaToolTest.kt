package com.hermes.agent.tool

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AgendaToolTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 12, 7, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()

    private fun utc(day: Int) = ZonedDateTime.of(2026, 12, day, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()

    private class Fake(var items: List<AgendaItem>?) : AgendaSource {
        var range: Pair<Long, Long>? = null
        override suspend fun events(fromMs: Long, toMs: Long): List<AgendaItem>? { range = fromMs to toMs; return items }
    }

    private fun tool(src: AgendaSource) = AgendaTool(src).also { it.clock = { now }; it.zone = zone }

    @Test
    fun `groups by day orders by time and fences the titles as data`() = runTest {
        val src = Fake(listOf(
            AgendaItem("Dentist", at(13, 10), at(13, 11), false, "Clinic"),
            AgendaItem("Standup", at(12, 9, 30), at(12, 10), false, null),
            AgendaItem("Mum's birthday", utc(12), utc(13), true, null),
            AgendaItem("Already over", at(12, 5), at(12, 6), false, null),
        ))
        val out = tool(src).execute(emptyMap()).output
        assertTrue(out.startsWith(AgendaTool.FENCE_OPEN) && out.endsWith(AgendaTool.FENCE_CLOSE))
        assertTrue(out.indexOf("all day Mum's birthday") < out.indexOf("09:30-10:00 Standup"))
        assertTrue(out.indexOf("Today:") < out.indexOf("Sun 13 Dec:"))
        assertTrue(out.contains("10:00-11:00 Dentist @ Clinic"))
        assertFalse(out.contains("Already over"))
    }

    @Test
    fun `a calendar that cannot be read is an error, not an empty day`() = runTest {
        val broken = object : AgendaSource {
            override suspend fun events(fromMs: Long, toMs: Long): List<AgendaItem>? = error("provider crashed")
        }
        val r = tool(broken).execute(emptyMap())
        assertFalse(r.success)
        assertTrue(r.errorMessage.orEmpty().contains("could not be read"))
    }

    @Test
    fun `an all-day event keeps its date on both sides of UTC`() {
        val events = listOf(
            AgendaItem("Yesterday", utc(11), utc(12), true, null),
            AgendaItem("Holiday", utc(12), utc(13), true, null),
            AgendaItem("Later", utc(14), utc(15), true, null),
        )
        for (id in listOf("America/New_York", "Asia/Kolkata", "Pacific/Auckland")) {
            val there = ZoneId.of(id)
            for (hour in listOf(1, 23)) {
                val at = ZonedDateTime.of(2026, 12, 12, hour, 0, 0, 0, there).toInstant().toEpochMilli()
                assertEquals("$id $hour:00", listOf("Holiday"), AgendaTool.upcoming(events, at, 2, there).map { it.title })
                assertTrue(AgendaTool.format(events, at, 2, there).contains("Today:\n  all day Holiday"))
            }
        }
    }

    @Test
    fun `the cap keeps today's timed events ahead of later all-day ones`() {
        val later = (1..45).map { AgendaItem("Later $it", utc(14), utc(15), true, null) }
        val out = AgendaTool.format(later + AgendaItem("Standup", at(12, 9), at(12, 10), false, null), now, 7, zone)
        assertTrue(out.contains("09:00-10:00 Standup"))
        assertTrue(out.contains("(46 events, first 40 shown)"))
    }

    @Test
    fun `days is clamped and the window ends at midnight`() = runTest {
        val src = Fake(emptyList()); val t = tool(src)
        assertTrue(t.execute(mapOf("days" to JsonPrimitive(99))).output.contains("next 7 day(s)"))
        assertEquals(ZonedDateTime.of(2026, 12, 19, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), src.range!!.second)
        t.execute(emptyMap()); assertEquals(ZonedDateTime.of(2026, 12, 14, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), src.range!!.second)
    }

    @Test
    fun `empty day and missing permission are clear, and the tool never asks to confirm`() = runTest {
        assertTrue(tool(Fake(emptyList())).execute(emptyMap()).output.contains("No events in the next 2 day(s)."))
        val denied = tool(Fake(null)).execute(emptyMap())
        assertFalse(denied.success); assertTrue(denied.errorMessage.orEmpty().contains("not granted"))
        assertFalse(tool(Fake(emptyList())).descriptor.requiresConfirmation)
    }
}
