package com.hermes.agent.data.agent

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolActionSummaryTest {

    private fun args(vararg p: Pair<String, Any>) = p.associate { (k, v) ->
        k to if (v is Boolean) JsonPrimitive(v) else JsonPrimitive(v.toString())
    }

    @Test
    fun `browser open reads as action then url`() {
        assertEquals("open · https://example.com", ToolActionSummary.of(args("url" to "https://example.com", "action" to "open")))
    }

    @Test
    fun `typed text and secrets are never written down`() {
        val s = ToolActionSummary.of(args("action" to "type", "ref" to "e3", "text" to "hunter2", "api_key" to "sk-123"))
        assertEquals("type · e3 · api_key hidden · text hidden", s)
        assertFalse(s.contains("hunter2"))
        assertFalse(s.contains("sk-123"))
    }

    @Test
    fun `long commands are cut and whitespace folded`() {
        val s = ToolActionSummary.of(args("command" to "ls  -la\n" + "x".repeat(200)))
        assertTrue(s.startsWith("ls -la x"))
        assertTrue(s.endsWith("…"))
        assertTrue(s.length <= 80)
    }

    @Test
    fun `ledger detail puts the request before the result and keeps old format without args`() {
        assertEquals("asked: open · https://a.example\nok", ToolActionSummary.ledgerDetail(args("action" to "open", "url" to "https://a.example"), "ok"))
        assertEquals("ok", ToolActionSummary.ledgerDetail(emptyMap(), "ok"))
    }
}
