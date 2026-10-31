package com.hermes.agent.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowUpQueueTest {

    @Test
    fun `messages go out in order, one per finished turn`() {
        val q = FollowUpQueue()
        q.add("first"); q.add("second")
        assertEquals("first", q.onTurnEnded(failed = false)?.text)
        assertEquals("second", q.onTurnEnded(failed = false)?.text)
        assertNull(q.onTurnEnded(failed = false))
    }

    @Test
    fun `blank text is not queued`() {
        val q = FollowUpQueue()
        assertNull(q.add("   "))
        assertTrue(q.items.value.isEmpty())
    }

    @Test
    fun `stopping pauses until resumed`() {
        val q = FollowUpQueue()
        q.add("next")
        q.pause()
        assertNull(q.onTurnEnded(failed = false))
        assertEquals(1, q.items.value.size)
        q.resume()
        assertEquals("next", q.onTurnEnded(failed = false)?.text)
        assertFalse(q.paused.value)
    }

    @Test
    fun `a failed turn pauses instead of sending the next message into the same failure`() {
        val q = FollowUpQueue()
        q.add("next")
        assertNull(q.onTurnEnded(failed = true))
        assertTrue(q.paused.value)
        assertEquals(1, q.items.value.size)
    }

    @Test
    fun `pausing an empty queue does nothing and emptying it clears the pause`() {
        val q = FollowUpQueue()
        q.pause()
        assertFalse(q.paused.value)
        val item = q.add("x")!!
        q.pause()
        q.remove(item.id)
        assertFalse(q.paused.value)
    }
}
