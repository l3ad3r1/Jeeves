package com.hermes.agent.data.today

import com.hermes.agent.domain.model.Memory
import com.hermes.agent.domain.model.ScheduledTask
import com.sassybutler.alarm.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class TodayLogicTest {

    private fun at(hour: Int, minute: Int = 0): Calendar = Calendar.getInstance().apply {
        set(2026, Calendar.NOVEMBER, 2, hour, minute, 0) // a Monday
        set(Calendar.MILLISECOND, 0)
    }

    @Test
    fun `next alarm is the soonest enabled one`() {
        val now = at(6, 0)
        val alarms = listOf(
            Alarm(1, 9, 0, "Late", enabled = true, days = emptySet()),
            Alarm(2, 7, 0, "Wake", enabled = true, days = emptySet()),
            Alarm(3, 6, 30, "Off", enabled = false, days = emptySet()),
        )
        val next = TodayLogic.nextAlarm(alarms, now)!!
        assertEquals("Wake", next.label)
        assertEquals(at(7).timeInMillis, next.atMillis)
    }

    @Test
    fun `no enabled alarm means no next alarm`() {
        assertNull(TodayLogic.nextAlarm(listOf(Alarm(1, 7, 0, "x", enabled = false, days = emptySet())), at(6)))
    }

    private fun memory(id: String, content: String, createdAt: Long) =
        Memory(id = id, content = content, createdAt = createdAt, lastAccessedAt = createdAt)

    @Test
    fun `ideas are recent undismissed commitments, newest first`() {
        val now = 10L * 24 * 60 * 60 * 1000
        val day = 24L * 60 * 60 * 1000
        val memories = listOf(
            memory("old", "Commitment: renew passport", now - 8 * day),
            memory("a", "Commitment: call the dentist", now - 2 * day),
            memory("b", "Commitment: send the invoice", now - 1 * day),
            memory("gone", "Commitment: dismissed one", now - 1 * day),
            memory("fact", "User likes tea", now),
        )
        val ideas = TodayLogic.ideas(memories, dismissed = setOf("gone"), commitmentPrefix = "Commitment: ", nowMillis = now)
        assertEquals(listOf("send the invoice", "call the dentist"), ideas.map { it.evidence })
    }

    @Test
    fun `a watch round-trips through its stored prompt`() {
        val task = ScheduledTask(
            id = "w1",
            label = "Watch: price",
            prompt = Watches.storedPrompt("https://example.com/item", "the price drops below 50"),
            cronExpression = "0 * * * *",
            lastResult = "Price is 64",
            createdAt = 0L,
        )
        val w = Watches.parse(task)!!
        assertEquals("https://example.com/item", w.what)
        assertEquals("the price drops below 50", w.condition)
        assertEquals("Price is 64", w.lastFinding)
        assertNull(Watches.parse(task.copy(prompt = "Summarise my inbox")))
    }

    @Test
    fun `run prompt asks for NO_CHANGE only when there is a baseline`() {
        val stored = Watches.storedPrompt("site", "it changes")
        assertFalse(Watches.runPrompt(stored, null).contains(Watches.NO_CHANGE))
        assertTrue(Watches.runPrompt(stored, "v1").contains("Last time you found: v1"))
        assertTrue(Watches.runPrompt(stored, "v1").contains(Watches.NO_CHANGE))
        assertFalse("the marker is not sent to the model", Watches.runPrompt(stored, "v1").contains(Watches.MARKER))
    }

    @Test
    fun `no-change detection tolerates case, whitespace and a full stop`() {
        assertTrue(Watches.isNoChange(" no_change.\n"))
        assertFalse(Watches.isNoChange("NO_CHANGE in price, but stock dropped"))
    }
}
