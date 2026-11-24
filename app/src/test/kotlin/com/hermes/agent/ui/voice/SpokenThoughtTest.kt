package com.hermes.agent.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenThoughtTest {

    @Test fun theModelsOwnAsideIsSpokenAsIs() {
        assertEquals("Let me check your calendar.", SpokenThought.pick("Let me check your calendar.", "", listOf("calendar")))
        assertEquals("Okay, looking up the weather in Hyderabad.",
            SpokenThought.pick("Okay, looking up the weather in Hyderabad. Then I'll summarise it.", "", listOf("web_search")))
    }

    @Test fun thirdPersonNarrationIsNeverSpoken() {
        // The real bad reply from the tablet, as text alongside a tool call: not said aloud.
        val said = SpokenThought.pick(
            "The user wants to know what's on their schedule today. The calendar tool will help them with that.",
            "", listOf("calendar"),
        )
        assertEquals("Let me check your calendar.", said)   // the tool fallback instead
    }

    @Test fun aPlanInTheReasoningIsTurnedToTheUser() {
        assertEquals("Let me check your calendar for today.",
            SpokenThought.fromReasoning("The question is about today. I need to check the user's calendar for today."))
        assertEquals("Let me look up the forecast for Kochi.",
            SpokenThought.fromReasoning("I'll look up the forecast for Kochi"))
    }

    @Test fun reasoningAboutToolsOrCodeStaysQuiet() {
        assertNull(SpokenThought.fromReasoning("I should call the calendar tool with action=list."))
        assertNull(SpokenThought.fromReasoning("I need to pass {\"action\": \"list\"} as the argument."))
        assertNull(SpokenThought.fromReasoning("The user is asking about the weather."))
    }

    @Test fun longLinesAreNotSpoken() {
        val long = "Let me " + "really ".repeat(20) + "check."
        assertNull(SpokenThought.fromContent(long))
    }

    @Test fun fallbackFollowsTheToolAndVaries() {
        assertEquals("Let me look that up.", SpokenThought.forTools(listOf("web_search"), 0))
        assertEquals("Looking that up.", SpokenThought.forTools(listOf("web_search"), 1))
        assertEquals("Let me check the weather.", SpokenThought.forTools(listOf("weather"), 0))
        assertTrue(SpokenThought.forTools(listOf("something_new"), 0) in listOf("Let me see.", "One moment.", "Just a second."))
    }

    @Test fun everyLineFitsTheLimit() {
        listOf("calendar", "weather", "web_search", "todo", "home_assistant", "x").forEach { t ->
            (0..2).forEach { i -> assertTrue(SpokenThought.forTools(listOf(t), i).length <= SpokenThought.MAX_CHARS) }
        }
    }

    @Test fun reserveLinesRotateAndStayShort() {
        val acks = (0 until 6).map(SpokenThought::acknowledgement)
        val still = (0 until 6).map(SpokenThought::stillWorking)
        // Consecutive turns never open with the same line; nor do consecutive "still" fillers.
        (1 until 6).forEach { i ->
            assertTrue(acks[i] != acks[i - 1])
            assertTrue(still[i] != still[i - 1])
        }
        (acks + still).forEach { assertTrue(it, it.length <= SpokenThought.MAX_CHARS && !it.contains("user", ignoreCase = true)) }
    }
}
