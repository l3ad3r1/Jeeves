package com.hermes.agent.data.agent

import com.hermes.agent.domain.llm.LlmMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmallTalkTest {

    @Test fun `greetings and thanks are small talk`() {
        listOf("Hi", "hello there", "Hey Jeeves", "good morning", "Good night Jeeves", "thanks!", "thank you so much",
            "how are you", "hi how are you?", "what's up").forEach { assertTrue(it, isSmallTalk(it)) }
    }

    @Test fun `requests and confirmations keep their tools`() {
        listOf("ok", "yes", "sure", "no thanks", "do it", "good morning briefing", "hi, set an alarm for 6",
            "thanks, now turn on the torch", "say hello to mom", "what's up with my battery", "good", "").forEach {
            assertFalse(it, isSmallTalk(it))
        }
    }

    @Test fun `history is the last few spoken turns without tool traffic`() {
        val history = listOf("user", "assistant", "tool", "user", "assistant", "user").mapIndexed { i, role -> LlmMessage(role, "m$i") }
        assertEquals(listOf("m1", "m3", "m4", "m5"), smallTalkHistory(history).map { it.content })
    }
}
