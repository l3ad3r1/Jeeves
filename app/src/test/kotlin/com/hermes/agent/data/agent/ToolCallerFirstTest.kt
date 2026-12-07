package com.hermes.agent.data.agent

import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.domain.llm.LlmProvider
import com.hermes.agent.domain.llm.LlmStreamChunk
import com.hermes.agent.domain.llm.LlmToolResponse
import com.hermes.agent.domain.llm.ToolCall
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ToolCallerFirstTest {

    private val messages = listOf(LlmMessage("user", "wake me up at 6:30"))
    private val alarmCall = ToolCall(id = "1", name = "alarm", arguments = emptyMap())

    private fun response(vararg calls: ToolCall, model: String) =
        LlmToolResponse(content = "", toolCalls = calls.toList(), tokensUsed = 0, model = model, finishReason = "tool_calls")

    private fun toolCaller(answer: (() -> LlmToolResponse)?) = mockk<LlmProvider>(relaxed = true) {
        every { name } returns "On-device tool caller"
        every { isOnDevice } returns true
        if (answer == null) {
            coEvery { completeWithTools(any(), any()) } throws IOException("the request names none of the offered tools")
        } else {
            coEvery { completeWithTools(any(), any()) } answers { answer() }
        }
    }

    private fun cloud() = mockk<LlmProvider>(relaxed = true) {
        every { name } returns "NVIDIA NIM"
        every { isOnDevice } returns false
        coEvery { completeWithTools(any(), any()) } returns response(model = "nemotron")
        every { streamWithTools(any(), any()) } returns flowOf(LlmStreamChunk.Done)
    }

    @Test fun `a call from the tool caller is used and the voice pick is not asked`() = runTest {
        val rest = cloud()
        val p = ToolCallerFirst(toolCaller { response(alarmCall, model = "fg") }, rest)
        val r = p.completeWithTools(messages, emptyList())
        assertEquals(listOf(alarmCall), r.toolCalls)
        assertEquals("On-device tool caller", p.name)
        assertTrue(p.isOnDevice)
        coVerify(exactly = 0) { rest.completeWithTools(any(), any()) }
    }

    @Test fun `an abstain falls through to the voice pick`() = runTest {
        val rest = cloud()
        val p = ToolCallerFirst(toolCaller(null), rest)
        val r = p.completeWithTools(messages, emptyList())
        assertEquals("nemotron", r.model)
        assertEquals("NVIDIA NIM", p.name)
        coVerify(exactly = 1) { rest.completeWithTools(any(), any()) }
    }

    @Test fun `streaming emits the call, or the voice pick's stream after an abstain`() = runTest {
        val withCall = ToolCallerFirst(toolCaller { response(alarmCall, model = "fg") }, cloud())
        assertEquals(
            listOf(LlmStreamChunk.ToolCallDelta(alarmCall), LlmStreamChunk.Done),
            withCall.streamWithTools(messages, emptyList()).toList(),
        )
        val rest = cloud()
        val abstained = ToolCallerFirst(toolCaller(null), rest)
        assertEquals(listOf(LlmStreamChunk.Done), abstained.streamWithTools(messages, emptyList()).toList())
        assertEquals("NVIDIA NIM", abstained.name)
    }

    @Test fun `plain chat never goes to the tool caller`() = runTest {
        val tc = toolCaller { response(alarmCall, model = "fg") }
        val rest = cloud()
        ToolCallerFirst(tc, rest).complete(messages)
        coVerify(exactly = 1) { rest.complete(messages) }
        coVerify(exactly = 0) { tc.complete(any()) }
    }
}
