package com.hermes.agent.data.jotter

import com.hermes.agent.data.llm.LocalLlmManager
import com.hermes.agent.data.voice.VoiceOutputManager
import com.hermes.agent.domain.llm.LlmProvider
import com.hermes.agent.domain.llm.LlmStreamChunk
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JotterAiProviderImplTest {
    private val cloud = mockk<LlmProvider>()
    private val local = mockk<LocalLlmManager>()
    private val provider = JotterAiProviderImpl(cloud, local, mockk<VoiceOutputManager>(relaxed = true))

    @Test
    fun `a cloud error is shown instead of an empty answer`() = runTest {
        coEvery { local.isModelDownloaded() } returns false
        every { cloud.stream(any()) } returns flowOf(LlmStreamChunk.Delta("Part"), LlmStreamChunk.Error("rate limited"))

        val out = provider.generateSummary("a note").toList().joinToString("")

        assertTrue(out, out.startsWith("Part"))
        assertTrue(out, out.contains("rate limited"))
    }

    @Test
    fun `a long note tells the reader the on-device model saw only part of it`() = runTest {
        coEvery { local.isModelDownloaded() } returns true
        every { local.generateResponse(any<String>(), any<String>()) } returns flowOf("answer")

        val long = provider.chatWithNote("word ".repeat(2_000), "what?").toList()
        val short = provider.chatWithNote("a short note", "what?").toList()

        assertEquals(JotterAiProviderImpl.PARTIAL_NOTE_NOTICE, long.first())
        assertEquals(listOf("answer"), short)
    }
}
