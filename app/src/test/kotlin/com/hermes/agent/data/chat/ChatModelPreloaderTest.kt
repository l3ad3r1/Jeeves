package com.hermes.agent.data.chat

import com.hermes.agent.data.llm.LlmRouter
import com.hermes.agent.data.llm.LocalLlmManager
import com.hermes.agent.data.llm.RoutingDecision
import com.hermes.agent.data.llm.hasRoomToPreload
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatModelPreloaderTest {

    private fun routerPicking(onDevice: Boolean) = mockk<LlmRouter> {
        coEvery { route(any(), any()) } returns RoutingDecision.Ready(mockk(relaxed = true) { every { isOnDevice } returns onDevice }, "test")
    }

    @Test fun `loads only when the phone would answer`() = runTest {
        for (onDevice in listOf(true, false)) {
            val manager = mockk<LocalLlmManager> { coEvery { preloadChatModel() } returns true }
            val preloader = ChatModelPreloader(routerPicking(onDevice), manager)
            preloader.scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
            preloader.preload()
            coVerify(exactly = if (onDevice) 1 else 0) { manager.preloadChatModel() }
        }
    }

    @Test fun `no preload without room for the model and a margin`() {
        val gb = 1L shl 30
        assertTrue(hasRoomToPreload(availableBytes = 3 * gb, lowMemory = false, modelBytes = gb))
        assertFalse(hasRoomToPreload(availableBytes = 2 * gb - 1, lowMemory = false, modelBytes = gb))
        assertFalse(hasRoomToPreload(availableBytes = 8 * gb, lowMemory = true, modelBytes = gb))
    }
}
