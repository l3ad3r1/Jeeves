package com.hermes.agent.data.agent

import com.hermes.agent.data.llm.rateLimitRetryAtMillis
import com.hermes.agent.domain.llm.ProviderFallbackNotes
import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.domain.llm.LlmProvider
import com.hermes.agent.data.llm.LlmRouter
import com.hermes.agent.data.llm.RoutingDecision
import com.hermes.agent.data.llm.RoutingContext
import com.hermes.agent.data.local.BotThreads
import com.hermes.agent.data.local.LocalBotStore
import com.hermes.agent.data.memory.ConversationLearner
import com.hermes.agent.data.memory.UserModelService
import com.hermes.agent.data.remote.ChiefOfBots
import com.hermes.agent.data.tool.ToolCallExecutor
import com.hermes.agent.domain.agent.AgentRouter
import com.hermes.agent.domain.agent.Orchestrator
import com.hermes.agent.data.tools.DeferredToolScope
import com.hermes.agent.data.tools.ToolSearchEngine
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.RoutingResult
import com.hermes.agent.domain.model.AgentRole
import com.hermes.agent.domain.model.StandingInstructions
import com.hermes.agent.domain.model.ExecutionPlan
import com.hermes.agent.domain.model.ExecutionStep
import com.hermes.agent.domain.ledger.ActivityLedger
import com.hermes.agent.domain.model.ActivityEntry
import com.hermes.agent.domain.model.ActivityKind
import com.hermes.agent.domain.model.StepStatus
import com.hermes.agent.domain.repository.ExecutionPlanRepository
import com.hermes.agent.domain.repository.MemoryRepository
import com.hermes.agent.domain.repository.SupplementalPromptRepository
import com.hermes.agent.domain.tool.PrivateDataMark
import com.hermes.agent.domain.tool.ToolRegistry
import com.hermes.agent.domain.tool.ToolExecutionDecision
import com.hermes.agent.domain.tool.ToolExecutionPolicy
import com.hermes.agent.domain.tool.ToolResult
import com.hermes.agent.util.DispatcherProvider
import com.hermes.agent.util.IdGenerator
import com.hermes.agent.domain.agent.AgentActivity
import com.hermes.agent.domain.agent.AgentPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import com.hermes.agent.util.runCatchingCancellable
import javax.inject.Singleton

/**
 * Context size assumed when deciding whether MCP/plugin tool schemas should
 * hide behind the tool-search bridge.
 *
 * The tools array is built before the router picks a provider, so the real
 * context of the model that will serve the turn is not known here. This is a
 * deliberate fixed assumption: high enough that a handful of MCP tools stay
 * inline (deferring them costs an extra round trip), low enough that a large
 * catalogue is hidden before it crowds out the conversation. Revisit if the
 * routing decision ever moves ahead of tool assembly.
 */
private const val ASSUMED_CONTEXT_TOKENS = 32_768

/** A reply that begins with a tool-call envelope, tagged (`<tool_call>`) or bare (`tool_call {`). */
private val RAW_TOOL_CALL_START = Regex("""^\s*(?:<tool_?call>|tool_call\b)""", RegexOption.IGNORE_CASE)

/** An assistant message that is nothing but a tool call that never ran. */
internal fun isRawToolCallReply(message: LlmMessage): Boolean =
    message.role == "assistant" && RAW_TOOL_CALL_START.containsMatchIn(message.content)


/**
 * Default [Orchestrator] implementation.
 *
 * Wires together routing, agent personas, tool execution, and the
 * closed self-improvement learning loop:
 *
 *   1. Route user message → RoutingResult.
 *   2. Load memories + user model → inject into system prompt.
 *   3. Execute steps (tool-call loop per step).
 *   4. After completion, fire off [ConversationLearner] (extract new
 *      facts → memory) and [AutonomousSkillCreator] (generate skill if
 *      complex task detected) in the background [learningScope].
 *   5. Notify [UserModelService] so it can rebuild the user profile
 *      every N conversations.
 */
@Singleton
class OrchestratorImpl @Inject constructor(
    private val agentRouter: AgentRouter,
    private val agentRegistry: AgentRegistry,
    private val toolRegistry: ToolRegistry,
    private val deferredToolScope: DeferredToolScope,
    private val llmRouter: LlmRouter,
    private val agentLoopRunner: AgentLoopRunner,
    private val deterministicPhoneCommandRouter: DeterministicPhoneCommandRouter,
    private val toolCallExecutor: ToolCallExecutor,
    private val toolExecutionPolicy: ToolExecutionPolicy,
    private val dispatchers: DispatcherProvider,
    private val memoryRepository: MemoryRepository,
    private val supplementalPromptRepository: SupplementalPromptRepository,
    private val conversationLearner: ConversationLearner,
    private val toolConfirmationService: com.hermes.agent.domain.tool.ToolConfirmationService,
    private val autonomousSkillCreator: AutonomousSkillCreator,
    private val userModelService: UserModelService,
    private val skillMatcher: SkillMatcher,
    private val ragPipeline: com.hermes.agent.domain.rag.RagPipeline,
    private val executionPlanRepository: ExecutionPlanRepository,
    private val activityLedger: ActivityLedger,
    private val settingsRepository: com.hermes.agent.domain.settings.SettingsRepository,
    private val localBotStore: LocalBotStore,
    private val chatOptionsStore: com.hermes.agent.data.chat.ChatOptionsStore? = null,
    /** Voice turns: a provider proven clearly faster than the routed one, tried first (see VoiceSpeed). */
    private val voiceProviderChooser: VoiceProviderChooser? = null,
    /** Voice turns with tools: the on-device tool caller is tried ahead of the voice pick (see ToolCallerFirst). */
    private val voiceToolCaller: com.hermes.agent.data.llm.ToolCallerLlmProvider? = null,
) : Orchestrator {

    // Supervisor scope for fire-and-forget post-turn learning tasks.
    private val learningScope = CoroutineScope(SupervisorJob() + dispatchers.io)

    /**
     * A spoken turn that offers tools: [voicePick] with the on-device tool caller tried first, when the
     * tool caller is switched on and its model is present. The voice choice replaces the router's chain,
     * which was the only place the tool caller led, so without this a spoken "wake me up at 6:30" never
     * reached it (seen on the S24U, 2026-11-30). When the router's own chain survived (it already leads
     * with the tool caller), it is left as it is.
     */
    private suspend fun toolCallerFirstForVoice(voicePick: LlmProvider): LlmProvider {
        val toolCaller = voiceToolCaller ?: return voicePick
        if (voicePick.name == toolCaller.name) return voicePick
        val enabled = runCatching { settingsRepository.current().onDeviceToolCallerEnabled }.getOrDefault(false)
        if (!enabled || !runCatching { toolCaller.isAvailable() }.getOrDefault(false)) return voicePick
        JeevesTiming.log("voice turn: on-device tool caller first, then ${voicePick.name}")
        return ToolCallerFirst(toolCaller, voicePick)
    }

    override fun run(
        conversationId: String,
        userMessage: String,
        recentMessages: List<LlmMessage>,
        origin: ExecutionOrigin,
    // channelFlow, not flow: the agent loop runs inside DeferredToolScope.withScope, which adds a
    // thread-local element to the coroutine context, and its callbacks emit from there. A plain
    // flow refuses that ("Flow invariant is violated") and kills the turn on any deferred tool
    // call; channelFlow's send is context-safe.
    ): Flow<OrchestratorEvent> = channelFlow {
        val startedAt = System.currentTimeMillis()

        // High-confidence phone commands bypass model inference entirely.
        // The same execution policy, confirmation UI, ledger, and tool registry
        // used by the LLM path remain authoritative.
        val deterministic = if (origin == ExecutionOrigin.INTERACTIVE) {
            deterministicPhoneCommandRouter.match(userMessage)
        } else null
        val refusal = deterministic?.refusal
        if (deterministic != null && refusal != null) {
            // A request that cannot be carried out as asked (a time that has passed): say so, run nothing.
            send(OrchestratorEvent.ReplyToken(refusal))
            send(OrchestratorEvent.ReplyComplete(refusal, deterministic.role, isOnDevice = true))
            return@channelFlow
        }
        if (deterministic != null) {
            AgentActivity.setPhase(AgentPhase.SOLVING)
            val routing = RoutingResult.Solo(deterministic.role, confidence = 1f)
            val plan = buildPlan(conversationId, userMessage, routing)
            executionPlanRepository.save(plan)
            send(OrchestratorEvent.PlanReady(plan))
            val step = plan.steps.single()
            executionPlanRepository.markStepRunning(step.id)
            send(OrchestratorEvent.StepStarted(step.id, step.agentRole))

            val tool = toolRegistry.byName(deterministic.call.name)
            val result = if (tool == null) {
                ToolResult.error("Phone action is unavailable: ${deterministic.call.name}")
            } else {
                val decision = toolExecutionPolicy.evaluate(
                    origin,
                    deterministic.call.name,
                    tool.requiresConfirmation(deterministic.call.arguments),
                )
                val mustConfirm = decision is ToolExecutionDecision.Confirm
                Timber.tag("DeterministicPhone").i(
                    "Matched tool=%s decision=%s requiresConfirmation=%s",
                    deterministic.call.name,
                    decision::class.simpleName,
                    tool.requiresConfirmation(deterministic.call.arguments),
                )
                send(OrchestratorEvent.ToolCallRequested(deterministic.call, mustConfirm))
                when {
                    decision is ToolExecutionDecision.Deny -> ToolResult.error(decision.reason)
                    mustConfirm && !toolConfirmationService.awaitConfirmation(deterministic.call) ->
                        ToolResult.error("Action cancelled")
                    else -> toolCallExecutor.execute(deterministic.call, confirmationGate = ToolCallExecutor.ConfirmationGate.ALREADY_APPROVED)
                }
            }

            activityLedger.record(
                ActivityEntry(
                    timestamp = System.currentTimeMillis(),
                    kind = ActivityKind.TOOL_CALL,
                    origin = origin.name.lowercase(),
                    conversationId = conversationId,
                    title = deterministic.call.name,
                    detail = ToolActionSummary.ledgerDetail(
                        deterministic.call.arguments,
                        result.output.ifEmpty { result.errorMessage.orEmpty() },
                    ),
                    success = result.success,
                ),
            )
            send(
                OrchestratorEvent.ToolCallResult(
                    deterministic.call,
                    result.output.ifEmpty { result.errorMessage.orEmpty() },
                    result.success,
                ),
            )
            executionPlanRepository.markStepFinished(
                step.id,
                if (result.success) StepStatus.SUCCEEDED else StepStatus.FAILED,
                result.errorMessage,
            )
            send(OrchestratorEvent.StepFinished(step.id, result.success))
            val raw = if (result.success) result.output else result.errorMessage.orEmpty()
            val reply = deterministic.reply?.invoke(result.success, raw) ?: raw
            send(OrchestratorEvent.ReplyToken(reply))
            send(OrchestratorEvent.ReplyComplete(reply, deterministic.role, isOnDevice = true))
            return@channelFlow
        }

        // 1. Route.
        AgentActivity.setPhase(AgentPhase.SOLVING)
        // A persona chat — a local bot, or the Chief of Bots' own thread — is one fixed agent: the
        // persona. Routing it by keyword sent "create a bot … that takes meeting notes" to the
        // PRODUCTIVITY agent, whose prompt describes a `todo` tool the Chief does not have, and the
        // small on-device model improvised from it: it replied with a raw `todo` call, and, asked to
        // list bots, invented "ManageBots" and "Todo".
        val routing = if (localBotStore.isLocalBot(conversationId)) {
            RoutingResult.Solo(AgentRole.CONVERSATIONAL, confidence = 1f)
        } else {
            agentRouter.route(userMessage)
        }
        val primaryRole = when (routing) {
            is RoutingResult.Solo -> routing.agent
            is RoutingResult.MultiAgent -> routing.agents.first()
            is RoutingResult.Fallback -> AgentRole.DEFAULT
        }
        Timber.tag("Orchestrator").d("Routed to %s", primaryRole)
        JeevesTiming.log("turn start: routed to $primaryRole after ${JeevesTiming.since(startedAt)} ms")

        // 2. Build plan.
        val plan = buildPlan(conversationId, userMessage, routing)
        executionPlanRepository.save(plan)
        send(OrchestratorEvent.PlanReady(plan))

        // 3. Load memories + user model and inject into system prompt.
        // The four context lookups are independent — run them concurrently so
        // the pre-first-token wait is the slowest one, not the sum of all four.
        AgentActivity.setPhase(AgentPhase.SEARCHING)
        val contextStart = System.currentTimeMillis()
        // On the phone's own model, greetings/thanks and general questions drop tools/recall/long
        // history so the 2B model doesn't spend 20+ s prefilling context. Cloud models keep full
        // memories and user profile; bot threads keep their own rules.
        val isBotThread = localBotStore.isLocalBot(conversationId) || localBotStore.isChiefOfBots(conversationId)
        val candidateSmallTalk = !isBotThread && isSmallTalk(userMessage)
        val candidateGeneral = !candidateSmallTalk && !isBotThread &&
            com.hermes.agent.data.llm.isGeneralQuestion(userMessage)
        val onDeviceForTrim = if (candidateSmallTalk || candidateGeneral) {
            coroutineContext[OnDeviceHint.Key]?.isOnDevice
                ?: runCatchingCancellable { llmRouter.isOnDevicePrimary() }.getOrDefault(false)
        } else {
            false
        }
        val smallTalk = candidateSmallTalk && onDeviceForTrim
        val generalOnDevice = candidateGeneral && onDeviceForTrim
        val lean = smallTalk || generalOnDevice
        val (memories, ragContext, userModel, skillBlockDeferred) = coroutineScope {
            val memoriesJob = async {
                if (lean) return@async emptyList()
                runCatching { memoryRepository.searchMemories(userMessage, limit = 15) }
                    .getOrDefault(emptyList())
            }
            val ragJob = async {
                if (lean) return@async ""
                runCatching { ragPipeline.buildContext(userMessage, maxChars = 3000) }
                    .getOrDefault("")
            }
            val userModelJob = async {
                runCatching { userModelService.currentModel() }.getOrNull()
            }
            val skillJob = async {
                if (smallTalk) return@async ""
                runCatching { skillMatcher.findRelevantSkill(userMessage) }
                    .getOrNull()
                    ?.let { skillMatcher.renderSkillBlock(it) }
                    ?: ""
            }
            ContextLookups(memoriesJob.await(), ragJob.await(), userModelJob.await(), skillJob.await())
        }
        Timber.tag("Orchestrator").d(
            "context lookups took %d ms", System.currentTimeMillis() - contextStart,
        )
        JeevesTiming.log("context lookups (memory, RAG, user model, skills): ${JeevesTiming.since(contextStart)} ms")

        val memoryBlock = buildString {
            if (userModel != null && !lean) {
                append("\n\n## User profile\n$userModel")
            }
            val regularMemories = memories.filter {
                !it.content.startsWith(UserModelService.MODEL_PREFIX)
            }
            if (regularMemories.isNotEmpty()) {
                append("\n\n## What you know about the user\n")
                regularMemories.forEach { m -> append("- ${m.content}\n") }
                append("\nUse this context naturally. ")
                append("Save any new personal facts with the memory tool (action='add').")
            }
            if (ragContext.isNotBlank()) {
                append("\n\n## Relevant Personal Documents\n")
                append(ragContext)
                append("\nUse this context to inform your answers when asked about the user's notes or documents.")
            }
        }

        // 3.5. Skill block was fetched concurrently above (deterministic
        // lexical match — zero LLM cost; see SkillMatcher).
        val skillBlock = skillBlockDeferred

        // 3.6. Continual-harness state: learned, user-approved guidance layered
        // on top of each agent's immutable base prompt. Fetched once here rather
        // than per step — it is five rows at most and the plan may revisit a role.
        val supplementalPrompts = runCatching { supplementalPromptRepository.getAll() }
            .getOrDefault(emptyMap())

        // This conversation's own options (ChatOptionsStore): extra instructions, and the
        // temperature and reply length that cloud requests in this run carry.
        val chatOptions = runCatching { chatOptionsStore?.get(conversationId) }.getOrNull() ?: com.hermes.agent.data.chat.ChatOptions()
        val chatBlock = chatOptions.promptBlock()
        val generationOverrides = chatOptions.generationOverrides()

        // Tools that can only fail right now are not offered. With no PC gateway set,
        // a small on-device model still picked desktop_bots for "Reply with the word
        // offline-ok", and its "not configured" error became the whole reply.
        val unconfiguredTools = runCatching {
            val s = settingsRepository.current()
            buildSet {
                if (s.remoteGatewayUrl.isBlank() || s.remoteGatewayApiKey.isBlank()) add("desktop_bots")
            }
        }.getOrDefault(emptySet())

        // 4. Execute each step; collect all tool names used for learning.
        val aggregator = StringBuilder()
        var lastModel = ""
        var lastContextTokens = 0
        val reasoningParts = mutableListOf<String>()
        var reasoningMillis = 0L
        val allToolsUsed = mutableListOf<String>()
        var lastProviderWasOnDevice = true
        // Tools that actually completed. A step can fail after its work landed —
        // the provider 500s, or on-device inference times out, on the round that
        // was meant to word the reply. Reporting only the failure left the user
        // with no answer at all for a task Jeeves had in fact carried out.
        val completedWork = mutableListOf<String>()
        // Cloud providers the router had to pass over this turn; read after the turn to tell the user.
        val fallbackNotes = ProviderFallbackNotes()
        // Why the to-do saved last will not alert, in the tool's words; null when it will.
        var noAlert: String? = null
        // Title of a to-do saved last without a due time; null when the last one had one.
        var savedWithoutTime: String? = null
        // One per turn: a later plan step is fed what an earlier one read.
        val privateData = PrivateDataMark()

        for (step in plan.steps) {
            executionPlanRepository.markStepRunning(step.id)
            send(OrchestratorEvent.StepStarted(step.id, step.agentRole))

            val agent = agentRegistry.get(step.agentRole)
            // manage_bots is deliberately granted to no role in AgentToolAccess — it is
            // added back in here, only for the one conversation belonging to the local bot
            // flagged as Chief of Bots (or the Chief's own thread), rather than to every
            // conversation of this role.
            val availableTools = when {
                smallTalk -> emptyList()
                // A persona chat is just a chat: offering the full catalogue to a small
                // on-device model made it improvise calls to unrelated tools (desktop_bots,
                // kanban) instead of answering. The Chief of Bots gets exactly one tool.
                localBotStore.isChiefOfBots(conversationId) ->
                    listOfNotNull(toolRegistry.byName("manage_bots")?.descriptor)
                localBotStore.isLocalBot(conversationId) -> emptyList()
                // A spoken turn (Talk mode) gets a short voice toolset: see VoiceTurn.
                coroutineContext[VoiceTurn.Key] != null -> VoiceTurn.narrow(agent.availableTools(toolRegistry))
                // A typed turn never speaks on its own: the `speak` tool was being called
                // unprompted. Only Talk mode (above) reads replies aloud, and it does so itself.
                else -> agent.availableTools(toolRegistry).filterNot { "voice" in it.capabilities }
            }.filterNot { it.name in unconfiguredTools }
            // Progressive disclosure: MCP and plugin tools hide behind the three
            // bridge tools once their schemas would eat into the context. Without
            // this call the bridge tools were advertised on every turn (with
            // nothing to find) and a large MCP catalogue was sent in full. The
            // context size assumed here is fixed because routing has not happened
            // yet at this point - see ASSUMED_CONTEXT_TOKENS.
            val disclosure = ToolSearchEngine.evaluate(
                availableTools,
                contextWindowTokens = ASSUMED_CONTEXT_TOKENS,
            )
            // Only tools that match the message keep their full instructions; the rest are sent
            // short (ToolSchemaDiet). All stay directly callable, so approvals are unchanged.
            val tools = ToolSchemaDiet.forTurn(disclosure.modelVisibleDescriptors, userMessage)
            // The bridge may only reach names this step already has grants for.
            // Its scope is installed around the tool loop below so concurrent
            // orchestrations cannot replace one another's grants.
            val deferredToolNames = disclosure.deferredDescriptors.map { it.name }.toSet()

            // Pin a single text tool-call format so models that don't use
            // structured tool_calls (Gemma's ```tool_code```, Nemotron's
            // <TOOLCALL>) emit the <tool_call> JSON the parser recovers.
            val previousContext = if (aggregator.isNotEmpty()) {
                "\n\n## Context from previous agents\n$aggregator"
            } else ""

            // Hiding a tool's schema is not the same as hiding the tool. With the
            // catalogue behind the bridge and nothing naming what is back there,
            // the model cannot know an MCP tool exists: asked to "use deepwiki" it
            // ran web_search and scraped deepwiki.com instead of calling
            // mcp__deepwiki__ask_question. Names and one line each cost a few
            // hundred tokens against the several thousand deferring saves.
            val deferredBlock = if (disclosure.isProgressiveDisclosureActive && !generalOnDevice) {
                buildString {
                    append("\n\n## Tools available through tool_search\n")
                    append(
                        "These are ready to use; only their argument schemas are withheld " +
                            "to save room. When one of them fits the request, prefer it over a " +
                            "generic web search: call tool_describe for its arguments, then " +
                            "tool_call to run it.\n"
                    )
                    disclosure.deferredDescriptors.forEach { descriptor ->
                        append("- ")
                        append(descriptor.name)
                        append(": ")
                        append(descriptor.description.substringBefore('\n').take(110))
                        append('\n')
                    }
                }
            } else ""

            // Standing instructions: user-authored guidance that applies to every
            // turn (OpenClaw docs/automation/index.md). Screened on the way in —
            // it shares a context window with tool output, so it must not be able
            // to forge a role or a tool call. Context only: it grants nothing.
            val standingBlock = StandingInstructions.promptBlock(
                runCatching { settingsRepository.current().standingInstructions }.getOrDefault(""),
            )

            val toolInstruction = if (tools.isNotEmpty()) ToolCallPrompt.INSTRUCTION else ""

            // Appended to the base prompt, never substituted for it: the base
            // declares the agent's tools and wiring and stays immutable, while
            // this block is the part refinement is allowed to change.
            val supplementalBlock = supplementalPrompts[step.agentRole]
                ?.takeIf { !it.isEmpty && !smallTalk }
                ?.let { "\n\n## Learned operating notes\n${it.content.trim()}" }
                ?: ""

            // Two system messages so provider prompt caching (OpenAI/Gemini/DeepSeek
            // do it automatically on a stable prefix) can hit the big stable chunk —
            // tool schema + persona + standing/learned notes + tool-call format —
            // every turn. Per-turn recall (memory, skill match, prior-agent context)
            // goes in a second system block that the cache skips.
            // A local bot's persona is layered on top of the role's default prompt for
            // its own conversation thread, rather than replacing it — the default prompt
            // carries tool-use guardrails tuned for the on-device model, and dropping them
            // made a small model (Llama 3.2 1B) noticeably more prone to hallucinating tool
            // calls. Every other conversation is unaffected.
            val localPersona = localBotStore.systemPromptFor(conversationId)
            val persona = if (smallTalk) {
                // Tool and memory rules are no use to a greeting, and the phone reads every word of them.
                SMALL_TALK_PERSONA
            } else if (localPersona != null) {
                agent.systemPrompt + "\n\n## Custom persona for this conversation\n" + localPersona
            } else {
                agent.systemPrompt
            }
            val stableSystem = persona + standingBlock + chatBlock + supplementalBlock + toolInstruction
            val voiceBlock = if (coroutineContext[VoiceTurn.Key] != null) VoiceTurn.CONTEXT_BLOCK else ""
            // The date and a weather-tool hint ride in the per-turn block, never the cached stable one.
            val timeBlock = currentTimeBlock()
            val weatherBlock = weatherToolHint(userMessage, tools.mapTo(HashSet()) { it.name })
            val turnContext = memoryBlock + skillBlock + previousContext + deferredBlock + voiceBlock + timeBlock + weatherBlock
            // A persona chat is replayed to a small model as history, so what it once said badly
            // is what it says next: a reply that was only a raw `tool_call {...}` (the call never
            // ran; it was stored as if it were an answer) made the Chief answer the next request
            // with the same call again. Those rows carry nothing the model should imitate.
            val history = when {
                // Creating or removing a bot is one self-contained instruction; the thread adds
                // nothing to it and can only mislead. Given the earlier turns, the Chief answered
                // "remove the bot named scribe" by repeating its own earlier (invented) list of
                // bots word for word, and never called the tool. A fresh context cannot do that.
                BotThreads.baseOf(conversationId) == ChiefOfBots.THREAD && ChiefOfBots.looksLikeBotManagement(userMessage) ->
                    emptyList()
                localBotStore.isLocalBot(conversationId) -> recentMessages.filterNot(::isRawToolCallReply)
                lean -> smallTalkHistory(recentMessages)
                else -> recentMessages
            }.map { m ->
                // The "a provider failed" line is for the person reading the chat, not for the model.
                if (m.role == "assistant") m.copy(content = ProviderFallbackNotes.strip(m.content)) else m
            }
            val llmMessages = buildList {
                add(LlmMessage(role = "system", content = stableSystem))
                if (turnContext.isNotBlank()) add(LlmMessage(role = "system", content = turnContext))
                addAll(history)
                // Chat persists the turn first, so it is already the last history entry.
                // The API server passes only earlier turns; an identical earlier "yes"
                // must not stand in for this one, so only the last entry counts.
                val last = history.lastOrNull()
                if (last?.role != "user" || last.content != userMessage) {
                    add(LlmMessage(role = "user", content = userMessage))
                }
            }

            val routingContext = RoutingContext(
                requiresReliableToolCalls = tools.isNotEmpty() &&
                    step.agentRole != AgentRole.CONVERSATIONAL,
                // The router is handed messages, never the tool list, so it
                // cannot otherwise tell a tool turn from a chat turn — and
                // the on-device tool caller is only worth its prefill on the
                // former. This is the only path that advertises tools.
                toolCount = tools.size,
            )
            suspend fun pick(): RoutingDecision {
                val pickStartedAt = System.currentTimeMillis()
                val decision = llmRouter.route(llmMessages, routingContext)
                JeevesTiming.log(
                    "provider pick: ${JeevesTiming.since(pickStartedAt)} ms -> " +
                        ((decision as? RoutingDecision.Ready)?.provider?.let { "${it.name} (${it.model})" } ?: decision.toString()),
                )
                return decision
            }
            val voiceTurn = coroutineContext[VoiceTurn.Key] != null
            // A spoken turn waits in silence: a provider proven quick is taken straight away, and the
            // router (~1.2 s, whose pick it would override anyway) is asked only if that one fails.
            val quick = if (voiceTurn) voiceProviderChooser?.fastEnough {
                when (val d = pick()) {
                    is RoutingDecision.Ready -> d.provider
                    is RoutingDecision.Unavailable -> error(d.reason)
                }
            } else null
            val decision = if (quick != null) RoutingDecision.Ready(quick, "voice turn: proven fast provider") else pick()
            val voicePick = when (decision) {
                is RoutingDecision.Ready -> if (voiceTurn && quick == null) {
                    // A spoken turn waits in silence: take the provider that has proven fastest.
                    voiceProviderChooser?.choose(decision.provider) ?: decision.provider
                } else {
                    decision.provider
                }
                is RoutingDecision.Unavailable -> {
                    executionPlanRepository.markStepFinished(
                        step.id,
                        StepStatus.FAILED,
                        decision.reason,
                    )
                    send(OrchestratorEvent.StepFinished(step.id, success = false))
                    send(OrchestratorEvent.Failed(withCompletedWork(decision.reason, completedWork)))
                    return@channelFlow
                }
            }
            val provider = if (voiceTurn && tools.isNotEmpty()) toolCallerFirstForVoice(voicePick) else voicePick
            AgentActivity.setPhase(AgentPhase.THINKING)
            lastModel = provider.model
            // Messages plus the tool schemas sent with them: with 30-odd tools the schemas are most
            // of the request, and leaving them out showed ~1.7K for a request of ~6.6K tokens.
            lastContextTokens = (llmMessages.sumOf { it.content.length } + toolSchemaChars(tools)) / 4
            val loopOutcome = try {
                withContext((generationOverrides ?: kotlin.coroutines.EmptyCoroutineContext) + privateData + fallbackNotes) {
                deferredToolScope.withScope(deferredToolNames) {
                    agentLoopRunner.run(
                    provider = provider,
                    initialMessages = llmMessages,
                    tools = tools,
                    origin = origin,
                    onToolRequested = { call, requiresConfirmation ->
                        AgentActivity.setPhase(AgentPhase.WORKING)
                        send(OrchestratorEvent.ToolCallRequested(call, requiresConfirmation))
                    },
                    confirmationGate = ToolCallExecutor.ConfirmationGate { call, requiresConfirmation ->
                        if (requiresConfirmation) {
                            // A background run is asked by notification and waits longer (ApprovalNotifier).
                            toolConfirmationService.awaitConfirmation(call, background = origin == ExecutionOrigin.BACKGROUND)
                        } else {
                            true
                        }
                    },
                    onToolResult = { call, result ->
                        activityLedger.record(
                            ActivityEntry(
                                timestamp = System.currentTimeMillis(),
                                kind = ActivityKind.TOOL_CALL,
                                origin = origin.name.lowercase(),
                                conversationId = conversationId,
                                title = call.name,
                                detail = ToolActionSummary.ledgerDetail(
                                    call.arguments,
                                    result.output.ifEmpty { result.errorMessage.orEmpty() },
                                ),
                                success = result.success,
                            ),
                        )
                        if (result.success) {
                            completedWork += call.name
                            noAlert = ActionClaims.noAlertReason(result.output, noAlert)
                            savedWithoutTime = ActionClaims.noTimeTitle(result.output, savedWithoutTime)
                        }
                        send(
                            OrchestratorEvent.ToolCallResult(
                                call = call,
                                output = result.output.ifEmpty { result.errorMessage.orEmpty() },
                                success = result.success,
                            ),
                        )
                        // The loop feeds the result back to the model, so we
                        // are waiting on inference again until it either calls
                        // another tool or starts replying.
                        AgentActivity.setPhase(AgentPhase.THINKING)
                    },
                    )
                }
                }
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    executionPlanRepository.markStepFinished(
                        step.id,
                        StepStatus.BLOCKED,
                        "Execution was interrupted before this step completed.",
                    )
                }
                throw cancelled
            } catch (error: Exception) {
                val message = error.message ?: "The plan step failed unexpectedly."
                executionPlanRepository.markStepFinished(step.id, StepStatus.FAILED, message)
                send(OrchestratorEvent.StepFinished(step.id, success = false))
                send(OrchestratorEvent.Failed(withCompletedWork(message, completedWork), error.rateLimitRetryAtMillis()))
                return@channelFlow
            }

            val completed = when (loopOutcome) {
                is AgentLoopOutcome.Completed -> loopOutcome
                is AgentLoopOutcome.Failed -> {
                    allToolsUsed += loopOutcome.toolsInvoked
                    executionPlanRepository.markStepFinished(
                        step.id,
                        StepStatus.FAILED,
                        loopOutcome.userMessage,
                    )
                    send(OrchestratorEvent.StepFinished(step.id, success = false))
                    send(OrchestratorEvent.Failed(withCompletedWork(loopOutcome.userMessage, completedWork)))
                    return@channelFlow
                }
            }

            lastProviderWasOnDevice = provider.isOnDevice
            allToolsUsed += completed.toolsInvoked
            // completedWork spans the earlier steps too, which a later step's reply may sum up.
            val honestReply = ActionClaims.honest(
                completed.reply,
                recentMessages.filter { it.role == "user" }.map { it.content }.dropLastWhile { it == userMessage } + userMessage,
                completedWork,
            )
            // They gave a time (or asked to be reminded) and the to-do went in without one: whatever the
            // model said about a time is not true, so the reply says what was saved instead.
            val reply = savedWithoutTime?.takeIf { ActionClaims.askedForTime(userMessage) }
                ?.let { ActionClaims.noTimeReply(it) }
                ?: noAlert?.takeIf { "alarm" !in completedWork }
                    ?.let { ActionClaims.withoutAlert(honestReply, it) } ?: honestReply
            // A cloud provider that failed and was replaced says so in one line (not for voice, which
            // would read it aloud). The fallback itself is unchanged.
            val withNotice = if (voiceTurn) {
                reply
            } else {
                fallbackNotes.sentence(provider.name, provider.isOnDevice)?.let { ProviderFallbackNotes.attach(reply, it) } ?: reply
            }
            aggregator.append(withNotice)
            if (completed.reasoning.isNotBlank()) {
                reasoningParts += completed.reasoning
                reasoningMillis += completed.reasoningMillis
            }
            AgentActivity.setPhase(AgentPhase.COMPOSING)
            send(OrchestratorEvent.ReplyToken(withNotice))
            executionPlanRepository.markStepFinished(step.id, StepStatus.SUCCEEDED)
            send(OrchestratorEvent.StepFinished(step.id, success = true))
        }

        val finalText = aggregator.toString()
        send(
            OrchestratorEvent.ReplyComplete(
                finalText = finalText,
                agentRole = primaryRole,
                isOnDevice = lastProviderWasOnDevice,
                reasoning = reasoningParts.joinToString("\n\n"),
                reasoningMillis = reasoningMillis,
                model = lastModel,
                contextTokens = lastContextTokens,
                elapsedMillis = System.currentTimeMillis() - startedAt,
            )
        )

        JeevesTiming.log("turn done: ${JeevesTiming.since(startedAt)} ms total")

        // 5. Fire-and-forget learning tasks — do NOT block the UI.
        learningScope.launch {
            // Not while a voice chat runs: on a one-request-at-a-time provider (the op8 relay) this
            // call queued ahead of the user's next spoken question.
            VoiceSession.awaitIdle()
            // Extract personal facts from this turn.
            val learnStartedAt = System.currentTimeMillis()
            conversationLearner.extractAndLearn(userMessage, ProviderFallbackNotes.strip(finalText))
            JeevesTiming.log("after-turn learning: ${JeevesTiming.since(learnStartedAt)} ms (runs in the background)")

            // Auto-create a skill if this was a complex multi-tool task.
            if (allToolsUsed.toSet().size >= 2) {
                autonomousSkillCreator.maybeCreateSkill(userMessage, ProviderFallbackNotes.strip(finalText), allToolsUsed)
            }

            // Update the user model every N conversations.
            userModelService.onConversationComplete()
        }
    }
        // Live "thinking" presence: any orchestrator run (chat, kanban,
        // delegate, API server) flips the process-wide activity signal the
        // home screen's eyes observe.
        .onStart { AgentActivity.begin() }
        .onCompletion { AgentActivity.end() }
        .flowOn(dispatchers.io)

    /** Build the deterministic role plan for this conversation turn. */
    private fun buildPlan(
        conversationId: String,
        userMessage: String,
        routing: RoutingResult,
    ): ExecutionPlan {
        val now = System.currentTimeMillis()
        val steps = when (routing) {
            is RoutingResult.Solo -> listOf(
                ExecutionStep(
                    id = IdGenerator.newId(),
                    agentRole = routing.agent,
                    description = "Handle user request: ${userMessage.take(80)}",
                )
            )
            is RoutingResult.MultiAgent -> buildList {
                routing.agents.forEachIndexed { i, role ->
                    val previousStepId = lastOrNull()?.id
                    add(
                        ExecutionStep(
                            id = IdGenerator.newId(),
                            agentRole = role,
                            description = if (i == 0) "Research: ${userMessage.take(80)}"
                            else "Continue using the previous agent's result.",
                            dependsOn = previousStepId?.let(::listOf).orEmpty(),
                        ),
                    )
                }
            }
            is RoutingResult.Fallback -> listOf(
                ExecutionStep(
                    id = IdGenerator.newId(),
                    agentRole = AgentRole.DEFAULT,
                    description = "Fallback: ${userMessage.take(80)}",
                )
            )
        }
        return ExecutionPlan(
            id = IdGenerator.newId(),
            conversationId = conversationId,
            userMessage = userMessage,
            steps = steps,
            createdAt = now,
        )
    }

}

/** Results of the concurrent pre-turn context lookups. */
private data class ContextLookups(
    val memories: List<com.hermes.agent.domain.model.Memory>,
    val ragContext: String,
    val userModel: String?,
    val skillBlock: String,
)

/**
 * Appends the work that succeeded before [reason] stopped the turn.
 *
 * A tool result is durable: the task really was created, the message really was
 * sent. When the step that follows fails, the user has to be told what already
 * happened, or they repeat an action that has already taken effect.
 */
internal const val SMALL_TALK_PERSONA =
    "You are Jeeves, the user's personal assistant. Reply warmly in one short sentence."

private val SMALL_TALK_CORE = setOf(
    "hi", "hii", "hiii", "hello", "hey", "heya", "yo", "thanks", "thx", "thank", "morning", "afternoon",
    "evening", "goodnight", "night", "bye", "goodbye",
)
private val SMALL_TALK_FILLER = setOf(
    "good", "you", "so", "much", "very", "a", "lot", "there", "jeeves", "again", "for", "that", "the", "help",
)

/**
 * True when the whole message is a greeting or a thank-you. "ok", "yes" and "sure" are left out on
 * purpose: they often confirm an action, which then needs its tools.
 */
internal fun isSmallTalk(message: String): Boolean {
    val words = message.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }
    if (words.isEmpty() || words.size > 6) return false
    val phrase = words.filterNot { it == "jeeves" }.joinToString(" ")
    if (phrase.removePrefix("hi ").removePrefix("hey ").removePrefix("hello ") in
        setOf("how are you", "how's it going", "what's up", "how are you doing")
    ) return true
    return words.any { it in SMALL_TALK_CORE } && words.all { it in SMALL_TALK_CORE || it in SMALL_TALK_FILLER }
}

/** The last exchange, enough to answer a greeting in context, without tool traffic. */
internal fun smallTalkHistory(messages: List<LlmMessage>): List<LlmMessage> =
    messages.filter { (it.role == "user" || it.role == "assistant") && it.content.isNotBlank() }.takeLast(2)

/** Rough size of [tools] as an OpenAI `tools` array (names, descriptions, parameters, JSON). */
internal fun toolSchemaChars(tools: List<com.hermes.agent.domain.tool.ToolDescriptor>): Int =
    tools.sumOf { tool ->
        TOOL_JSON_OVERHEAD + tool.name.length + tool.description.length +
            tool.parameters.sumOf { p ->
                PARAM_JSON_OVERHEAD + p.name.length + p.description.length +
                    (p.enumValues?.sumOf { it.length + 3 } ?: 0)
            }
    }

private const val TOOL_JSON_OVERHEAD = 90
private const val PARAM_JSON_OVERHEAD = 45

internal fun withCompletedWork(reason: String, completedWork: List<String>): String {
    if (completedWork.isEmpty()) return reason
    val names = completedWork.distinct().joinToString(", ")
    return "$reason\n\nThis ran first and did take effect: $names."
}

/**
 * The local date and time for the turn. Without it the cloud model called get_current_datetime first
 * on every morning briefing ("todos due today") just to learn what today was: a whole extra round.
 * Minute precision, in the per-turn block so the cached stable prefix is untouched.
 */
internal fun currentTimeBlock(now: java.time.ZonedDateTime = java.time.ZonedDateTime.now()): String {
    val text = now.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", java.util.Locale.ENGLISH))
    return "\n\n## Right now\nLocal date and time: $text (${now.zone.id}). Use this for today, tomorrow and the " +
        "time; do not call a tool only to learn the date or time."
}

/**
 * Asked about the weather, the cloud model searched the web and then fetched a page (two slow rounds)
 * although weather_get answers current conditions in one. Added only when the message is about the
 * weather and weather_get is offered. Forecasts and advisories, which weather_get does not give, may
 * still use web search.
 */
internal fun weatherToolHint(userMessage: String, toolNames: Set<String>): String =
    if ("weather_get" in toolNames && WEATHER_WORDS.containsMatchIn(userMessage)) {
        "\n\n## Weather\nFor current weather, temperature, conditions or humidity, call weather_get with the city: " +
            "one step. Use web_search only if weather_get fails or the question needs something it does not " +
            "give, such as a multi-day forecast or an official advisory."
    } else ""

private val WEATHER_WORDS = Regex("""\b(weather|temperature|temp|hot|cold|humid(ity)?|rain(ing|y)?|sunny|cloudy|mausam)\b""", RegexOption.IGNORE_CASE)

/**
 * Carries the precomputed `isOnDevicePrimary()` result from [ChatRepositoryImpl] into
 * [OrchestratorImpl] so the orchestrator does not re-probe the router on every turn.
 */
internal class OnDeviceHint(val isOnDevice: Boolean) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<OnDeviceHint>
}
