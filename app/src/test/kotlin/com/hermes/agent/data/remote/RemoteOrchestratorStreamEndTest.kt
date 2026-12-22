package com.hermes.agent.data.remote

import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.tool.ToolConfirmationService
import com.hermes.agent.util.DispatcherProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteOrchestratorStreamEndTest {

    private fun orchestrator(vararg events: GatewayEvent): RemoteOrchestrator {
        val client = mockk<GatewayApiClient>(relaxed = true)
        coEvery { client.startRun(any(), any()) } returns "run-1"
        every { client.streamRunEvents("run-1") } returns flowOf(*events)
        return RemoteOrchestrator(
            gatewayClient = client,
            toolConfirmationService = mockk<ToolConfirmationService>(relaxed = true),
            json = Json,
            dispatchers = object : DispatcherProvider {
                override val io = Dispatchers.Unconfined
                override val default = Dispatchers.Unconfined
                override val main = Dispatchers.Unconfined
                override val unconfined = Dispatchers.Unconfined
            },
        )
    }

    private suspend fun run(o: RemoteOrchestrator) =
        o.run("c1", "hi", emptyList(), ExecutionOrigin.INTERACTIVE).toList()

    @Test
    fun `stream that ends with no terminal event after text completes the reply`() = runTest {
        val events = run(orchestrator(GatewayEvent.MessageDelta("Hel"), GatewayEvent.MessageDelta("lo")))
        val done = events.filterIsInstance<OrchestratorEvent.ReplyComplete>().single()
        assertEquals("Hello", done.finalText)
    }

    @Test
    fun `stream that ends with nothing at all reports a failure`() = runTest {
        val events = run(orchestrator())
        assertTrue(events.single() is OrchestratorEvent.Failed)
    }

    @Test
    fun `a normal finish adds no extra terminal event`() = runTest {
        val events = run(orchestrator(GatewayEvent.MessageDelta("Hi"), GatewayEvent.RunCompleted("Hi")))
        assertEquals(1, events.filterIsInstance<OrchestratorEvent.ReplyComplete>().size)
        assertTrue(events.none { it is OrchestratorEvent.Failed })
    }

    @Test
    fun `a failed run is reported once`() = runTest {
        val events = run(orchestrator(GatewayEvent.RunFailed("boom")))
        assertEquals(1, events.filterIsInstance<OrchestratorEvent.Failed>().size)
    }
}
