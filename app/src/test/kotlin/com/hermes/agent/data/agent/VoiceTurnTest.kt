package com.hermes.agent.data.agent

import com.hermes.agent.domain.tool.ToolDescriptor
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTurnTest {
    private fun tool(name: String, category: String, vararg caps: String) =
        ToolDescriptor(name, "", emptyList(), category = category, capabilities = caps.toSet().ifEmpty { setOf(category) })

    @Test fun keepsQuickSpokenTools() {
        val tools = listOf(
            tool("datetime", "information", "time"),
            tool("web_search", "information", "web"),
            tool("ha_control", "device", "home_assistant"),
            tool("memory", "memory", "user_memory"),
        )
        assertEquals(tools.map { it.name }, VoiceTurn.narrow(tools).map { it.name })
    }

    @Test fun dropsHeavyAndUnrelatedTools() {
        val tools = listOf(
            tool("read_file", "files", "files"),
            tool("kanban", "productivity", "kanban"),
            tool("generate_image", "creative", "media_generation"),
            tool("desktop_bots", "communication", "desktop_bots"),
            tool("mcp_call", "mcp"),
        )
        assertTrue(VoiceTurn.narrow(tools).isEmpty())
    }

    @Test fun theCalendarStaysInAVoiceTurn() {
        // The real case: an allow list without "calendar" left "what's on my calendar today?" with no
        // calendar tool, and the model answered with its plan instead of the events.
        val calendar = ToolDescriptor("calendar", "", emptyList(), category = "productivity", capabilities = setOf("calendar", "deferrable"))
        assertEquals(listOf("calendar"), VoiceTurn.narrow(listOf(calendar)).map { it.name })
    }

    @Test fun aToolNobodyListedIsKept() {
        // Block list: a new tool is offered by voice unless it is one of the excluded kinds.
        assertEquals(listOf("weather"), VoiceTurn.narrow(listOf(tool("weather", "information", "weather"))).map { it.name })
    }

    @Test fun speakToolIsNeverOfferedInTalk() {
        // Talk mode already speaks the reply; the speak tool would say it twice.
        val speak = tool("speak", "information", "voice", "common")
        assertTrue(VoiceTurn.narrow(listOf(speak)).isEmpty())
    }

    @Test fun anExcludedTagWinsOverAnAllowedOne() {
        assertTrue(VoiceTurn.narrow(listOf(tool("web_fetch_to_file", "information", "web", "files"))).isEmpty())
    }

    @Test fun markerReachesCodeInsideAChannelFlowOnAnotherDispatcher() = runBlocking {
        // The orchestrator reads it inside channelFlow { }.flowOn(io): it must survive both.
        val seen = withContext(VoiceTurn) {
            channelFlow { send(coroutineContext[VoiceTurn.Key] != null) }.flowOn(Dispatchers.IO).first()
        }
        assertTrue(seen)
        val unmarked = channelFlow { send(coroutineContext[VoiceTurn.Key] != null) }.flowOn(Dispatchers.IO).first()
        assertEquals(false, unmarked)
    }
}
