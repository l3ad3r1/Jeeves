package com.hermes.agent.data.evolution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReflectivePromptRefinerParseTest {

    private val notes = "Prefer short answers and always give amounts in rupees."

    @Test
    fun `parses rationale and notes`() {
        val p = ReflectivePromptRefiner.parse("RATIONALE: user wants rupees\n---NOTES---\n$notes")
        assertNotNull(p)
        assertEquals("user wants rupees", p!!.rationale)
        assertEquals(notes, p.content)
    }

    @Test
    fun `NO_CHANGE in any case means no proposal`() {
        assertNull(ReflectivePromptRefiner.parse("no_change"))
        assertNull(ReflectivePromptRefiner.parse("NO_CHANGE\n---NOTES---\n$notes"))
    }

    @Test
    fun `missing marker, blank input or too-short notes are rejected`() {
        assertNull(ReflectivePromptRefiner.parse("RATIONALE: x\n$notes"))
        assertNull(ReflectivePromptRefiner.parse("   "))
        assertNull(ReflectivePromptRefiner.parse("RATIONALE: x\n---NOTES---\nshort"))
    }

    @Test
    fun `missing rationale line gives an empty rationale`() {
        assertEquals("", ReflectivePromptRefiner.parse("---NOTES---\n$notes")!!.rationale)
    }

    @Test
    fun `version bumps the patch number and recovers from odd input`() {
        assertEquals("1.0.0", ReflectivePromptRefiner.nextVersion(null))
        assertEquals("1.0.1", ReflectivePromptRefiner.nextVersion("1.0.0"))
        assertEquals("1.0.10", ReflectivePromptRefiner.nextVersion("1.0.9"))
        assertEquals("2.3.1", ReflectivePromptRefiner.nextVersion("2.3.x"))
        assertEquals("1.0.0", ReflectivePromptRefiner.nextVersion("v2"))
    }
}
