package com.hermes.agent.data.butler

import com.hermes.agent.data.llm.CloudLlmProvider
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Test

class ButlerAiProviderImplTest {

    @Test fun `no API key means no generated text, not a crash`() = runTest {
        // S24U, 2026-12-02 07:20: this exception killed the app while the alarm was ringing.
        val cloud = mockk<CloudLlmProvider> {
            coEvery { complete(any()) } throws IllegalArgumentException("Cloud LLM is enabled but no API key is set.")
        }
        val provider = ButlerAiProviderImpl(cloud)
        assertNull(provider.generateMorningGreeting("Unknown weather", "7:20", "Sir", 50))
        assertNull(provider.generateBriefing("nothing on", "Sir", 50))
    }
}
