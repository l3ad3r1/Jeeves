package com.hermes.agent.data.agent

import com.hermes.agent.data.llm.LlmRouter
import com.hermes.agent.data.llm.RoutingDecision
import com.hermes.agent.data.memory.ConversationLearner
import com.hermes.agent.data.memory.UserModelService
import com.hermes.agent.domain.agent.Agent
import com.hermes.agent.domain.agent.AgentRouter
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.agent.RoutingResult
import com.hermes.agent.domain.ledger.ActivityLedger
import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.domain.llm.LlmProvider
import com.hermes.agent.domain.model.AgentRole
import com.hermes.agent.domain.model.Memory
import com.hermes.agent.domain.rag.RagPipeline
import com.hermes.agent.domain.repository.ExecutionPlanRepository
import com.hermes.agent.domain.repository.MemoryRepository
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.domain.settings.UserSettings
import com.hermes.agent.domain.tool.ToolConfirmationService
import com.hermes.agent.domain.tool.ToolExecutionPolicy
import com.hermes.agent.domain.tool.ToolRegistry
import com.hermes.agent.util.DispatcherProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrchestratorSmallTalkTest {

    @Test
    fun `greeting on cloud keeps memories and user profile without extra route probe`() = runTest {
        val f = buildFixture(onDevice = false)

        f.orchestrator.run("conv-1", "hi", emptyList(), ExecutionOrigin.INTERACTIVE).toList()

        coVerify(exactly = 1) { f.memoryRepository.searchMemories("hi", any()) }
        coVerify(exactly = 1) { f.ragPipeline.buildContext("hi", any()) }
        // Only the real pick calls route(); the on-device check uses isOnDevicePrimary().
        coVerify(exactly = 1) { f.llmRouter.route(any(), any()) }
        val systemPrompt = f.shownToModel.single().filter { it.role == "system" }.joinToString("\n") { it.content }
        assertTrue(systemPrompt.contains("User profile"))
        assertTrue(systemPrompt.contains("Likes black coffee"))
    }

    @Test
    fun `greeting on device drops memories and user profile without extra route probe`() = runTest {
        val f = buildFixture(onDevice = true)

        f.orchestrator.run("conv-1", "hi", emptyList(), ExecutionOrigin.INTERACTIVE).toList()

        coVerify(exactly = 0) { f.memoryRepository.searchMemories(any(), any()) }
        coVerify(exactly = 0) { f.ragPipeline.buildContext(any(), any()) }
        coVerify(exactly = 1) { f.llmRouter.route(any(), any()) }
        val systemPrompt = f.shownToModel.single().filter { it.role == "system" }.joinToString("\n") { it.content }
        assertFalse(systemPrompt.contains("User profile"))
        assertFalse(systemPrompt.contains("Likes black coffee"))
    }

    @Test
    fun `OnDeviceHint avoids calling isOnDevicePrimary again`() = runTest {
        val f = buildFixture(onDevice = false)

        f.orchestrator.run("conv-1", "hi", emptyList(), ExecutionOrigin.INTERACTIVE)
            .flowOn(OnDeviceHint(false))
            .toList()

        coVerify(exactly = 0) { f.llmRouter.isOnDevicePrimary(any()) }
        coVerify(exactly = 1) { f.llmRouter.route(any(), any()) }
    }

    @Test
    fun `a reply claiming a reminder no tool set is corrected before it is shown`() = runTest {
        val f = buildFixture(onDevice = true, reply = "I've set a reminder for 9.")

        val events = f.orchestrator.run("conv-1", "Remind me at 9", emptyList(), ExecutionOrigin.INTERACTIVE).toList()

        assertEquals(ActionClaims.NOT_DONE, events.filterIsInstance<OrchestratorEvent.ReplyToken>().single().text)
        assertEquals(ActionClaims.NOT_DONE, events.filterIsInstance<OrchestratorEvent.ReplyComplete>().single().finalText)
    }

    private class Fixture(
        val orchestrator: OrchestratorImpl,
        val llmRouter: LlmRouter,
        val memoryRepository: MemoryRepository,
        val ragPipeline: RagPipeline,
        val shownToModel: MutableList<List<LlmMessage>>,
    )

    private fun buildFixture(onDevice: Boolean, reply: String = "Hello!"): Fixture {
        val agentRouter = mockk<AgentRouter>()
        coEvery { agentRouter.route(any()) } returns RoutingResult.Solo(AgentRole.DEFAULT, 1f)

        val agent = mockk<Agent>()
        every { agent.systemPrompt } returns "system"
        every { agent.availableTools(any()) } returns emptyList()
        val agentRegistry = mockk<AgentRegistry>()
        every { agentRegistry.get(any()) } returns agent

        val provider = mockk<LlmProvider>(relaxed = true)
        every { provider.isOnDevice } returns onDevice
        val llmRouter = mockk<LlmRouter>()
        coEvery { llmRouter.isOnDevicePrimary(any()) } returns onDevice
        val shownToModel = mutableListOf<List<LlmMessage>>()
        coEvery { llmRouter.route(any(), any()) } coAnswers {
            shownToModel += firstArg<List<LlmMessage>>()
            RoutingDecision.Ready(provider, "test")
        }

        val loopRunner = mockk<AgentLoopRunner>()
        coEvery { loopRunner.run(any(), any(), any(), any(), any(), any(), any()) } returns
            AgentLoopOutcome.Completed(reply, emptyList())

        val memoryRepository = mockk<MemoryRepository>(relaxed = true)
        coEvery { memoryRepository.searchMemories(any(), any()) } returns listOf(
            Memory(
                id = "m1",
                content = "Likes black coffee",
                relevanceScore = 0.8f,
                createdAt = 1L,
                lastAccessedAt = 1L,
            ),
        )
        val userModelService = mockk<UserModelService>(relaxed = true)
        coEvery { userModelService.currentModel() } returns "Prefers concise replies."
        val ragPipeline = mockk<RagPipeline>(relaxed = true)
        coEvery { ragPipeline.buildContext(any(), any()) } returns ""

        val deterministicRouter = mockk<DeterministicPhoneCommandRouter>()
        every { deterministicRouter.match(any<String>()) } returns null

        val orchestrator = OrchestratorImpl(
            agentRouter = agentRouter,
            agentRegistry = agentRegistry,
            toolRegistry = mockk<ToolRegistry>(relaxed = true),
            deferredToolScope = com.hermes.agent.data.tools.DeferredToolScope(),
            llmRouter = llmRouter,
            agentLoopRunner = loopRunner,
            deterministicPhoneCommandRouter = deterministicRouter,
            toolCallExecutor = mockk(relaxed = true),
            toolExecutionPolicy = ToolExecutionPolicy(mockk(relaxed = true)),
            dispatchers = object : DispatcherProvider {
                override val io = Dispatchers.Unconfined
                override val default = Dispatchers.Unconfined
                override val main = Dispatchers.Unconfined
                override val unconfined = Dispatchers.Unconfined
            },
            memoryRepository = memoryRepository,
            supplementalPromptRepository = mockk(relaxed = true),
            conversationLearner = mockk<ConversationLearner>(relaxed = true),
            toolConfirmationService = mockk<ToolConfirmationService>(relaxed = true),
            autonomousSkillCreator = mockk<AutonomousSkillCreator>(relaxed = true),
            userModelService = userModelService,
            skillMatcher = mockk<SkillMatcher>(relaxed = true),
            ragPipeline = ragPipeline,
            executionPlanRepository = mockk<ExecutionPlanRepository>(relaxed = true),
            activityLedger = mockk<ActivityLedger>(relaxed = true),
            settingsRepository = mockk<SettingsRepository>(relaxed = true) {
                coEvery { current() } returns UserSettings()
            },
            localBotStore = mockk<com.hermes.agent.data.local.LocalBotStore>(relaxed = true) {
                every { isLocalBot(any()) } returns false
                every { isChiefOfBots(any()) } returns false
            },
        )
        return Fixture(orchestrator, llmRouter, memoryRepository, ragPipeline, shownToModel)
    }
}
