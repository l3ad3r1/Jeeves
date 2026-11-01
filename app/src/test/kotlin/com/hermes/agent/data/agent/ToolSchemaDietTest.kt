package com.hermes.agent.data.agent

import com.hermes.agent.domain.tool.ToolDescriptor
import com.hermes.agent.domain.tool.ToolParameter
import com.hermes.agent.domain.tool.ToolParameterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSchemaDietTest {

    private val alarm = ToolDescriptor(
        name = "set_alarm",
        description = "Set an alarm on this phone. Use 24-hour time. Never set more than one alarm per request " +
            "unless the user asks, and confirm the time back to the user afterwards in plain words.",
        parameters = listOf(ToolParameter("time", ToolParameterType.STRING, "HH:MM in 24-hour time. Ask if unclear.")),
        category = "device",
        requiresConfirmation = true,
        capabilities = setOf("device_alarm"),
    )
    private val web = ToolDescriptor(
        name = "web_search",
        description = "Search the web for current information. Prefer recent sources and cite them.",
        parameters = listOf(ToolParameter("query", ToolParameterType.STRING, "What to search for.")),
        capabilities = setOf("web"),
    )

    @Test
    fun `a tool the message mentions keeps its full instructions, the rest are short`() {
        val out = ToolSchemaDiet.forTurn(listOf(alarm, web), "set an alarm for 6:30")
        assertEquals(alarm, out[0])
        assertEquals("Search the web for current information.", out[1].description)
    }

    @Test
    fun `trimming changes words only, never what the tool is or whether it needs approval`() {
        val short = ToolSchemaDiet.trimmed(alarm)
        assertEquals(alarm.name, short.name)
        assertTrue(short.requiresConfirmation)
        assertEquals(alarm.parameters.map { it.name }, short.parameters.map { it.name })
        assertEquals("Set an alarm on this phone.", short.description)
        assertTrue(short.description.length <= ToolSchemaDiet.SHORT_DESCRIPTION)
    }

    @Test
    fun `a plain question sends every tool short`() {
        val out = ToolSchemaDiet.forTurn(listOf(alarm, web), "In one short sentence, what is 17 times 3?")
        assertFalse(out.any { it == alarm || it == web })
        assertTrue(toolSchemaChars(out) < toolSchemaChars(listOf(alarm, web)))
    }
}
