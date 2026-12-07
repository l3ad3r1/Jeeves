package com.hermes.agent.data.repository

import com.hermes.agent.util.runCatchingCancellable
import com.hermes.agent.data.llm.RoutingContext
import com.hermes.agent.data.llm.ContextWindowPlanner
import com.hermes.agent.data.llm.rateLimitRetryAtMillis
import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.data.llm.LlmRouter
import com.hermes.agent.domain.llm.LlmStreamChunk
import com.hermes.agent.data.llm.RoutingDecision
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.Orchestrator
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.model.AgentRole
import com.hermes.agent.domain.model.ChatStreamEvent
import com.hermes.agent.domain.model.Message
import com.hermes.agent.domain.model.MessageRole
import com.hermes.agent.domain.repository.ChatRepository
import com.hermes.agent.domain.repository.ConversationRepository
import com.hermes.agent.util.DispatcherProvider
import com.hermes.agent.util.IdGenerator
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import com.jeeves.core.util.runCatchingCancellable

/**
 * Default [ChatRepository] implementation.
 *
 * Phase 2 adds [sendMessageOrchestrated], which delegates to
 * [Orchestrator.run] and surfaces the full event stream (plan, tool
 * calls, per-step transitions) to the UI. The Phase 1 [sendMessage]
 * path is retained for backward compatibility and internal callers
 * (title generation, intent probes).
 */
@Singleton
class ChatRepositoryImpl @Inject constructor(
    private val conversationRepository: ConversationRepository,
    private val memoryRepository: com.hermes.agent.domain.repository.MemoryRepository,
    private val router: LlmRouter,
    private val orchestrator: Orchestrator,
    private val compressor: com.hermes.agent.data.llm.ConversationCompressor,
    private val dispatchers: DispatcherProvider,
    private val reasoningStore: com.hermes.agent.data.chat.ReasoningStore,
    private val imageAttachments: com.hermes.agent.data.tools.ImageAttachments? = null,
    private val chatOptionsStore: com.hermes.agent.data.chat.ChatOptionsStore? = null,
    private val messageInfoStore: com.hermes.agent.data.chat.MessageInfoStore? = null,
    private val localBotStore: com.hermes.agent.data.local.LocalBotStore? = null,
) : ChatRepository {

    /**
     * A stored turn as the model gets it. An attached image is kept as a phone-local
     * content:// URI, which no provider can open: it goes out as a downscaled data URL,
     * or, if it can no longer be read, as a note in the text instead of a broken link.
     */
    private suspend fun toModelMessage(m: Message): LlmMessage {
        val uri = m.attachmentUri
        val encoded = when {
            uri == null || uri.startsWith("data:") || uri.startsWith("http://") || uri.startsWith("https://") -> uri
            else -> imageAttachments?.let { images ->
                runCatching { images.toDataUrl(uri) }
                    .onFailure { Timber.tag("ChatRepo").w(it, "attachment could not be read") }
                    .getOrNull()
            }
        }
        val note = if (uri != null && encoded == null) "\n[An attached image could not be read.]" else ""
        return LlmMessage(
            role = m.role.wireName,
            content = m.content + note,
            attachmentUri = encoded,
            attachmentMimeType = if (encoded != null) encoded.substringAfter("data:", "").substringBefore(";").ifBlank { m.attachmentMimeType } else null,
        )
    }

    // Summarization must outlive the ViewModel that requests it: onCleared()
    // runs AFTER viewModelScope is cancelled, so launching there never
    // executes. This singleton's own supervisor scope actually survives.
    private val backgroundScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + dispatchers.io
    )

    // Message count at last summarization, per conversation — reopening and
    // closing an unchanged chat must not add a duplicate summary to memory.
    private val lastSummarizedCount = java.util.concurrent.ConcurrentHashMap<String, Int>()

    companion object {
        const val CONTEXT_WINDOW_MESSAGES = 20

        /**
         * A bigger budget is only worth having if more turns may fill it: twenty one-liners
         * never reach 32K. Scale the count with the budget, within what was scanned.
         */
        fun historyMessageLimit(budgetTokens: Int?): Int = when {
            budgetTokens == null || budgetTokens <= ContextWindowPlanner.DEFAULT_BUDGET_TOKENS -> CONTEXT_WINDOW_MESSAGES
            else -> (CONTEXT_WINDOW_MESSAGES * budgetTokens / ContextWindowPlanner.DEFAULT_BUDGET_TOKENS)
                .coerceAtMost(COMPRESSION_SCAN_MESSAGES)
        }

        /** How far back to look for older turns to fold into the brief. */
        const val COMPRESSION_SCAN_MESSAGES = 120
        const val SYSTEM_PROMPT =
            "You are Jeeves, a privacy-first AI agent for Android. " +
                "Be concise, helpful, and privacy-conscious. " +
                "When asked about device features, check what is available on this device."
    }

    override fun sendMessage(
        conversationId: String,
        content: String,
        attachmentUri: String?,
        attachmentMimeType: String?,
    ): Flow<ChatStreamEvent> = flow {
        // 1. Persist the user message.
        val now = System.currentTimeMillis()
        val userMessage = Message(
            id = IdGenerator.newId(),
            conversationId = conversationId,
            role = MessageRole.USER,
            content = content,
            agentRole = null,
            timestamp = now,
            tokens = (content.length / 4).coerceAtLeast(1),
            isOnDevice = true,
            attachmentUri = attachmentUri,
            attachmentMimeType = attachmentMimeType,
        )
        // The new-chat flow navigates to a client-generated id before any
        // conversation row exists — create it here so the message insert below
        // doesn't fail the message→conversation foreign key (SQLITE 787).
        conversationRepository.ensureConversation(conversationId)
        conversationRepository.addMessage(conversationId, userMessage)

        // 2. Build the LLM prompt: system + recent window + current user message.
        val recent = conversationRepository.getRecentMessages(
            conversationId,
            limit = CONTEXT_WINDOW_MESSAGES,
        )
        val llmMessages = buildList {
            add(LlmMessage(role = "system", content = SYSTEM_PROMPT))
            recent.forEach { m ->
                add(
                    toModelMessage(m),
                )
            }
        }

        // 3. Route to a provider.
        val decision = router.route(llmMessages)
        val provider = when (decision) {
            is RoutingDecision.Ready -> decision.provider
            is RoutingDecision.Unavailable -> {
                emit(ChatStreamEvent.Error(IllegalStateException(decision.reason)))
                return@flow
            }
        }

        // 4. Stream tokens, accumulating into the final assistant message.
        val accumulator = StringBuilder()
        var consumedTokens = 0
        provider.stream(llmMessages).collect { chunk ->
            when (chunk) {
                is LlmStreamChunk.Delta -> {
                    accumulator.append(chunk.text)
                    emit(ChatStreamEvent.Token(chunk.text))
                }
                is LlmStreamChunk.Error -> {
                    emit(ChatStreamEvent.Error(RuntimeException(chunk.message)))
                    return@collect
                }
                LlmStreamChunk.Done -> {
                    consumedTokens = (accumulator.length / 4).coerceAtLeast(1)
                }
                is LlmStreamChunk.ToolCallDelta -> { /* no-op */ }
            }
        }

        // 5. Persist the assistant message.
        val assistantMessage = Message(
            id = IdGenerator.newId(),
            conversationId = conversationId,
            role = MessageRole.ASSISTANT,
            content = accumulator.toString(),
            agentRole = AgentRole.DEFAULT,
            timestamp = System.currentTimeMillis(),
            tokens = consumedTokens,
            isOnDevice = provider.isOnDevice,
        )
        conversationRepository.addMessage(conversationId, assistantMessage)

        emit(ChatStreamEvent.Complete(assistantMessage))
    }
        .catch { t ->
            Timber.tag("ChatRepo").w(t, "sendMessage failed")
            emit(ChatStreamEvent.Error(t))
        }
        .flowOn(dispatchers.io)

    override fun sendMessageOrchestrated(
        conversationId: String,
        content: String,
        origin: ExecutionOrigin,
        attachmentUri: String?,
        attachmentMimeType: String?,
    ): Flow<OrchestratorEvent> = flow {
        // 1. Persist the user message first so the orchestrator can see it
        //    in the recent window.
        val now = System.currentTimeMillis()
        val userMessage = Message(
            id = IdGenerator.newId(),
            conversationId = conversationId,
            role = MessageRole.USER,
            content = content,
            agentRole = null,
            timestamp = now,
            tokens = (content.length / 4).coerceAtLeast(1),
            isOnDevice = true,
            attachmentUri = attachmentUri,
            attachmentMimeType = attachmentMimeType,
        )
        // The new-chat flow navigates to a client-generated id before any
        // conversation row exists — create it here so the message insert below
        // doesn't fail the message→conversation foreign key (SQLITE 787).
        conversationRepository.ensureConversation(conversationId)
        conversationRepository.addMessage(conversationId, userMessage)

        // 2. Build the window for the orchestrator: the newest
        //    CONTEXT_WINDOW_MESSAGES turns verbatim, and — when the thread is
        //    longer — a short brief of everything before them so older context
        //    isn't just silently dropped.
        val scanned = conversationRepository.getRecentMessages(
            conversationId,
            limit = COMPRESSION_SCAN_MESSAGES,
        )
        // By size, not count: twenty pasted documents are not twenty one-liners.
        // A chat can send more (or less) of itself than the default (its Options sheet).
        val historyBudget = chatOptionsStore?.get(conversationId)?.historyBudgetTokens
        val (older, recent) = ContextWindowPlanner.split(
            scanned,
            tokensOf = { ContextWindowPlanner.estimateTokens(it.tokens, it.content) },
            budgetTokens = historyBudget ?: ContextWindowPlanner.DEFAULT_BUDGET_TOKENS,
            maxMessages = historyMessageLimit(historyBudget),
        )
        val isBotThread = localBotStore?.isLocalBot(conversationId) == true ||
            localBotStore?.isChiefOfBots(conversationId) == true
        val onDevice = runCatchingCancellable { router.isOnDevicePrimary() }.getOrDefault(false)
        // On the phone's own model, a greeting or thank-you is answered from the last few turns
        // only (the orchestrator drops the brief), and writing it was a whole model call ahead of "Hi".
        // On the phone's own model, a summary for other turns is a second slow inference: answer from
        // what is already summarised and bring the summary up to date after the reply.
        val skipBrief = onDevice && !isBotThread && com.hermes.agent.data.agent.isSmallTalk(content)
        val olderMessages = older.map { LlmMessage(role = it.role.wireName, content = it.content) }
        val briefAfterReply = onDevice && !skipBrief
        val brief = when {
            skipBrief -> null
            briefAfterReply -> compressor.briefWithoutInference(conversationId, olderMessages)
            else -> compressor.brief(conversationId, olderMessages)
        }
        val llmMessages = buildList {
            // Orchestrator supplies its own system prompt per agent, so we
            // only include conversation turns (plus the earlier-context brief).
            brief?.let { add(LlmMessage(role = "system", content = "## Earlier in this conversation\n$it")) }
            recent.forEach { m ->
                add(
                    toModelMessage(m),
                )
            }
        }

        // 3. Run the orchestrator and forward its events. Accumulate the
        //    final reply so we can persist a single assistant Message at
        //    the end.
        val accumulator = StringBuilder()
        var finalIsOnDevice: Boolean = true
        var replyCompleted = false
        var failureMessage: String? = null

        try {
            orchestrator.run(conversationId, content, llmMessages, origin)
                .flowOn(com.hermes.agent.data.agent.OnDeviceHint(onDevice))
                .collect { event ->
                when (event) {
                    is OrchestratorEvent.ReplyToken -> accumulator.append(event.text)
                    is OrchestratorEvent.ReplyComplete -> {
                        replyCompleted = true
                        finalIsOnDevice = event.isOnDevice
                        val assistantMessage = Message(
                            id = IdGenerator.newId(),
                            conversationId = conversationId,
                            role = MessageRole.ASSISTANT,
                            content = event.finalText,
                            agentRole = event.agentRole,
                            timestamp = System.currentTimeMillis(),
                            tokens = (event.finalText.length / 4).coerceAtLeast(1),
                            isOnDevice = event.isOnDevice,
                        )
                        conversationRepository.addMessage(conversationId, assistantMessage)
                        reasoningStore.save(assistantMessage.id, event.reasoning, event.reasoningMillis)
                        messageInfoStore?.save(
                            assistantMessage.id,
                            com.hermes.agent.data.chat.MessageInfo(
                                model = event.model,
                                onDevice = event.isOnDevice,
                                contextTokens = event.contextTokens,
                                replyTokens = assistantMessage.tokens,
                                elapsedMillis = event.elapsedMillis,
                                finishedAt = assistantMessage.timestamp,
                            ),
                        )
                    }
                    is OrchestratorEvent.Failed -> {
                        Timber.tag("ChatRepo").w("orchestration failed: %s", event.message)
                        failureMessage = event.message
                    }
                    else -> { /* forward as-is */ }
                }
                emit(event)
            }
        } finally {
            // The turn is never left with no assistant message at all — whether
            // it Failed mid-stream, or the collector was cancelled (K21: the
            // user navigated away, the ViewModel was cleared). A cancelled
            // coroutine can still finish this write under NonCancellable.
            if (!replyCompleted) {
                withContext(NonCancellable) {
                    val text = accumulator.toString().ifBlank { failureMessage }
                        ?: "⏸ This reply was interrupted before it finished. Send your message again to retry."
                    if (text.isNotBlank()) {
                        conversationRepository.addMessage(
                            conversationId,
                            Message(
                                id = IdGenerator.newId(),
                                conversationId = conversationId,
                                role = MessageRole.ASSISTANT,
                                content = text,
                                agentRole = AgentRole.DEFAULT,
                                timestamp = System.currentTimeMillis(),
                                tokens = (text.length / 4).coerceAtLeast(1),
                                isOnDevice = finalIsOnDevice,
                            ),
                        )
                    }
                }
            }
        }

        if (briefAfterReply && replyCompleted) {
            backgroundScope.launch { runCatchingCancellable { compressor.brief(conversationId, olderMessages) } }
        }
    }
        .catch { t ->
            Timber.tag("ChatRepo").w(t, "sendMessageOrchestrated failed")
            emit(OrchestratorEvent.Failed(t.message ?: "unknown error", t.rateLimitRetryAtMillis()))
        }
        .flowOn(dispatchers.io)
    override fun summarizeConversation(conversationId: String) {
        backgroundScope.launch {
            runCatching { doSummarize(conversationId) }
                .onFailure { Timber.tag("ChatRepo").w(it, "summarization failed") }
        }
    }

    private suspend fun doSummarize(conversationId: String) {
        // Held while a voice chat runs, so it never queues ahead of a spoken question.
        com.hermes.agent.data.agent.VoiceSession.awaitIdle()
        val messages = conversationRepository.getRecentMessages(conversationId, limit = 50)
        if (messages.size < 4) return // Too short to summarize
        if (lastSummarizedCount[conversationId] == messages.size) return // Nothing new since last summary

        val conversationText = messages.joinToString("\n") { "${it.role.wireName}: ${it.content}" }

        val systemPrompt = """
            You are a summarization assistant. 
            Summarize the following conversation into a concise 1-2 sentence overview of what was discussed, 
            focusing on the user's intent, the context, and any key facts or outcomes. 
            Write the summary in the third person (e.g. "The user asked for...", "Jeeves explained...").
            Do not include pleasantries.
        """.trimIndent()

        val llmMessages = listOf(
            LlmMessage(role = "system", content = systemPrompt),
            LlmMessage(role = "user", content = conversationText)
        )

        val decision = router.route(llmMessages)
        if (decision is RoutingDecision.Ready) {
            val response = runCatchingCancellable { decision.provider.complete(llmMessages) }.getOrNull()
            if (response != null && response.content.isNotBlank()) {
                val summary = "Conversation Summary: ${response.content.trim()}"
                memoryRepository.addMemory(summary)
                lastSummarizedCount[conversationId] = messages.size
                Timber.tag("ChatRepo").i("Summarized conversation %s: %s", conversationId.take(8), summary.take(50))
            }
        }
    }
}
