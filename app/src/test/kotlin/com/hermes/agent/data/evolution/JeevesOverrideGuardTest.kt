package com.hermes.agent.data.evolution

import com.hermes.agent.data.plugin.evolution.ToolOverridePolicy
import com.hermes.agent.domain.tool.ToolDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JeevesOverrideGuardTest {

    private fun productivity(name: String) =
        ToolDescriptor(name = name, description = "d", parameters = emptyList(), category = "productivity")

    @Test
    fun `jotter and butler writers cannot be overridden`() {
        for (name in listOf("create_note", "set_alarm")) {
            val raw = productivity(name)
            // The shared policy alone would allow them: that is the gap this guard closes.
            assertEquals(ToolOverridePolicy.Decision.Allowed, ToolOverridePolicy.evaluate(name, raw))
            val decision = ToolOverridePolicy.evaluate(name, JeevesOverrideGuard.forOverridePolicy(raw))
            assertTrue("$name must be denied", decision is ToolOverridePolicy.Decision.Denied)
        }
    }

    @Test
    fun `other tools pass through unchanged`() {
        val search = productivity("search_notes")
        assertEquals(search, JeevesOverrideGuard.forOverridePolicy(search))
        assertNull(JeevesOverrideGuard.forOverridePolicy(null))
    }
}
