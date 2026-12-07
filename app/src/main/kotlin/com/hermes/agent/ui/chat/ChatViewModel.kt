package com.hermes.agent.ui.chat

import kotlinx.coroutines.delay
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.agent.ClarificationBus
import com.hermes.agent.data.agent.TodoStore
import com.hermes.agent.data.remote.RemoteChatRepository
import com.hermes.agent.data.voice.VoiceInputEvent
import com.hermes.agent.data.voice.VoiceInputManager
import com.hermes.agent.data.voice.VoiceOutputEvent
import com.hermes.agent.data.voice.VoiceOutputManager
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.domain.settings.UserSettings
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.repository.ChatRepository
import com.hermes.agent.domain.repository.ConversationRepository
import com.hermes.agent.domain.repository.ExecutionPlanRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import com.hermes.agent.domain.model.Message
import com.hermes.agent.domain.model.MessageRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Chat ViewModel.
 *
 * Supports voice input via [VoiceInputManager] and voice output via
 * [VoiceOutputManager].
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val conversationRepository: ConversationRepository,
    private val chatRepository: ChatRepository,
    private val voiceInputManager: VoiceInputManager,
    private val voiceOutputManager: VoiceOutputManager,
    private val clarificationBus: ClarificationBus,
    private val todoStore: TodoStore,
    private val settingsRepository: SettingsRepository,
    private val reasoningStore: com.hermes.agent.data.chat.ReasoningStore,
    private val branchStore: com.hermes.agent.data.chat.BranchStore,
    private val toolConfirmationService: com.hermes.agent.domain.tool.ToolConfirmationService,
    private val executionPlanRepository: ExecutionPlanRepository,
    private val ultraSkillInterceptor: com.hermes.agent.domain.agent.UltraSkillInterceptor,
    private val sessionRepository: com.hermes.agent.data.repository.SessionRepository,
    private val chatOptionsStore: com.hermes.agent.data.chat.ChatOptionsStore? = null,
    private val messageInfoStore: com.hermes.agent.data.chat.MessageInfoStore? = null,
    private val chatTitler: com.hermes.agent.data.chat.ChatTitler? = null,
    private val modelPreloader: com.hermes.agent.data.chat.ChatModelPreloader? = null,
    private val subagentMonitor: com.hermes.agent.data.tools.SubagentMonitor =
        com.hermes.agent.data.tools.SubagentMonitor(),
    private val readAloud: ChatReadAloud? = null,
    /**
     * Hands-free voice chat runs on the Talk engine, writing into this chat (barge-in, Bluetooth,
     * sentence-by-sentence speech, the voice toolset). Null (tests) keeps the older built-in loop.
     */
    private val talk: com.hermes.agent.ui.voice.TalkSessionController? = null,
) : ViewModel() {

    /** For the voice overlay over this chat; null when voice chat uses the older built-in loop. */
    val talkController: com.hermes.agent.ui.voice.TalkSessionController? get() = talk

    /** Subagents `delegate` is running for this turn, for the live card above the composer. */
    val subagents: kotlinx.coroutines.flow.StateFlow<List<com.hermes.agent.data.tools.SubagentMonitor.Run>> =
        subagentMonitor.runs

    fun steerSubagent(id: String, note: String): Boolean = subagentMonitor.steer(id, note)

    /** Stop one subagent; the parent turn carries on with what it had found so far. */
    fun stopSubagent(id: String): Boolean = subagentMonitor.stop(id)

    val conversationId: String = checkNotNull(savedStateHandle["conversationId"])

    val pendingToolConfirmation = toolConfirmationService.pendingRequest

    /** This conversation as Markdown, for the /export share sheet (same format as the chat list's export). */
    fun exportMarkdown(onResult: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { sessionRepository.exportToMarkdown(conversationId) }
                .onSuccess(onResult)
                .onFailure { timber.log.Timber.w(it, "could not export conversation %s", conversationId) }
        }
    }

    /** This chat's own options (its Options sheet); defaults when nothing is set. */
    val chatOptions: StateFlow<com.hermes.agent.data.chat.ChatOptions> =
        (chatOptionsStore?.observe(conversationId) ?: kotlinx.coroutines.flow.flowOf(com.hermes.agent.data.chat.ChatOptions()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.hermes.agent.data.chat.ChatOptions())

    fun setChatOptions(options: com.hermes.agent.data.chat.ChatOptions) {
        val store = chatOptionsStore ?: return
        runCatching { store.set(conversationId, options) }
            .onSuccess { _ephemeral.value = _ephemeral.value.copy(notice = "Options saved for this chat") }
            .onFailure {
                Timber.tag("Chat").w(it, "could not save chat options")
                _ephemeral.value = _ephemeral.value.copy(errorMessage = "Could not save this chat's options.")
            }
    }

    /** How a reply was made (model, size, time) for its Info sheet; null when it was not recorded. */
    suspend fun messageInfo(messageId: String): com.hermes.agent.data.chat.MessageInfo? =
        messageInfoStore?.load(messageId)

    /** Ask the model for a better title than the first line of the first message. */
    fun regenerateTitle() {
        val titler = chatTitler ?: return
        viewModelScope.launch {
            _ephemeral.value = _ephemeral.value.copy(notice = "Thinking of a title…")
            titler.suggest(uiState.value.messages)
                .onSuccess { title ->
                    runCatching { conversationRepository.renameConversation(conversationId, title) }
                        .onSuccess { _ephemeral.value = _ephemeral.value.copy(notice = "Renamed to \"$title\"") }
                        .onFailure { _ephemeral.value = _ephemeral.value.copy(errorMessage = "Could not rename this chat.") }
                }
                .onFailure { t ->
                    Timber.tag("Chat").w(t, "title suggestion failed")
                    _ephemeral.value = _ephemeral.value.copy(
                        errorMessage = "Could not suggest a title: ${t.message ?: "no model available"}",
                    )
                }
        }
    }

    /** Delete this chat for good (the screen asks first), then leave it. */
    fun deleteConversation(onDeleted: () -> Unit) {
        if (_ephemeral.value.isSending) cancel()
        viewModelScope.launch {
            runCatching { conversationRepository.deleteConversation(conversationId) }
                .onSuccess {
                    runCatching { chatOptionsStore?.clear(conversationId) }
                    onDeleted()
                }
                .onFailure {
                    Timber.tag("Chat").w(it, "could not delete conversation %s", conversationId)
                    _ephemeral.value = _ephemeral.value.copy(errorMessage = "Could not delete this chat.")
                }
        }
    }

    fun submitToolConfirmation(requestId: String, approved: Boolean) {
        toolConfirmationService.submitConfirmation(requestId, approved)
    }

    private val _ephemeral = MutableStateFlow(ChatEphemeralState())

    private val _branchPoints = MutableStateFlow<List<com.hermes.agent.data.chat.BranchPoint>>(emptyList())

    /** Where this chat went more than one way, keyed by the message the `‹ 2 / 3 ›` switcher sits on. */
    val branches: StateFlow<Map<String, com.hermes.agent.data.chat.BranchInfo>> =
        combine(conversationRepository.observeMessages(conversationId), _branchPoints) { messages, points ->
            com.hermes.agent.data.chat.BranchLogic.switchers(points, messages)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        viewModelScope.launch { _branchPoints.value = branchStore.load(conversationId) }
        modelPreloader?.preload()
    }

    private val followUps = FollowUpQueue()

    /** The first turn's auto-title, applied again once that turn has created the conversation row. */
    private var pendingAutoTitle: String? = null

    /** Messages sent while a reply was streaming, in the order they will go out. */
    val queuedMessages: StateFlow<List<QueuedMessage>> = followUps.items

    /** True after Stop or a failed turn: the queue waits for [sendQueuedNow]. */
    val queuePaused: StateFlow<Boolean> = followUps.paused

    init {
        // Send the next queued message each time a turn ends (sending -> not sending).
        viewModelScope.launch {
            var wasSending = false
            _ephemeral.collect { state ->
                if (wasSending && !state.isSending) {
                    // A chat opened by a fresh id (Talk's main thread, "new chat") has no row
                    // until the turn stores its first message, so the rename made when sending
                    // changed nothing and the chat stayed "New conversation". Repeat it now.
                    pendingAutoTitle?.let { title ->
                        pendingAutoTitle = null
                        launch { runCatching { conversationRepository.renameConversation(conversationId, title) } }
                    }
                    val failed = state.errorMessage != null || state.rateLimitRetry != null
                    followUps.onTurnEnded(failed)?.let { sendMessage(it.text) }
                }
                wasSending = state.isSending
            }
        }
    }

    fun removeQueued(id: String) = followUps.remove(id)

    /** Resume a paused queue: send the oldest message now, the rest after each reply. */
    fun sendQueuedNow() {
        followUps.resume()
        if (!_ephemeral.value.isSending) followUps.takeNext()?.let { sendMessage(it.text) }
    }

    /**
     * Editing or re-running a turn removes it and everything after it. Before that happens, keep
     * what is about to go as a branch, so the earlier version of the conversation can be brought back.
     */
    private suspend fun keepBranchBefore(message: Message) {
        val messages = uiState.value.messages
        val index = messages.indexOfFirst { it.id == message.id }
        if (index < 0) return
        val parentId = if (index == 0) "" else messages[index - 1].id
        val points = com.hermes.agent.data.chat.BranchLogic.fork(
            _branchPoints.value,
            parentId,
            messages.drop(index).map(com.hermes.agent.data.chat.Snap::of),
        )
        _branchPoints.value = points
        branchStore.save(conversationId, points)
    }

    /** Show another branch of this chat: the current one is set aside and the chosen one put in its place. */
    fun switchBranch(info: com.hermes.agent.data.chat.BranchInfo, targetPosition: Int) {
        if (_ephemeral.value.isSending) return
        viewModelScope.launch {
            val messages = uiState.value.messages
            val parentIndex = if (info.parentId.isEmpty()) -1 else messages.indexOfFirst { it.id == info.parentId }
            if (parentIndex < 0 && info.parentId.isNotEmpty()) return@launch
            val liveTail = messages.drop(parentIndex + 1)
            val switch = com.hermes.agent.data.chat.BranchLogic.switchTo(
                _branchPoints.value, info.parentId, targetPosition - 1,
                liveTail.map(com.hermes.agent.data.chat.Snap::of),
            ) ?: return@launch
            // The rewind below deletes the live tail and the branch points are what keep
            // it. Save them first, and put the tail back if the install fails part way.
            val before = _branchPoints.value
            runCatching { branchStore.save(conversationId, switch.points) }
                .onFailure { t ->
                    Timber.tag("Chat").w(t, "could not save branches")
                    _ephemeral.value = _ephemeral.value.copy(errorMessage = "Could not switch to that branch.")
                    return@launch
                }
            runCatching {
                liveTail.firstOrNull()?.let { conversationRepository.rewindTo(conversationId, it) }
                switch.install.forEach { conversationRepository.addMessage(conversationId, it.toMessage(conversationId)) }
            }.onSuccess {
                _branchPoints.value = switch.points
            }.onFailure { t ->
                Timber.tag("Chat").w(t, "could not switch branch")
                runCatching {
                    switch.install.firstOrNull()?.let { conversationRepository.rewindTo(conversationId, it.toMessage(conversationId)) }
                    liveTail.forEach { conversationRepository.addMessage(conversationId, it) }
                    branchStore.save(conversationId, before)
                }.onFailure { Timber.tag("Chat").w(it, "could not restore the live branch") }
                _ephemeral.value = _ephemeral.value.copy(errorMessage = "Could not switch to that branch.")
            }
        }
    }

    /** The saved reasoning behind each reply that has some, keyed by message id, for the "Thought for" chip. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val reasoning: StateFlow<Map<String, com.hermes.agent.data.chat.StoredReasoning>> =
        conversationRepository.observeMessages(conversationId)
            .map { messages -> messages.filter { it.role == MessageRole.ASSISTANT }.map { it.id } }
            .distinctUntilChanged()
            .mapLatest { ids -> reasoningStore.load(ids) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Phase 3: text that should prefill the input bar (e.g. from voice). */
    private val _inputPrefill = MutableStateFlow("")

    /** Phase 3: true while voice input is listening. */
    private val _isListening = MutableStateFlow(false)

    /** True while the hands-free voice session is running. */
    private val _voiceChatActive = MutableStateFlow(false)

    private var sendJob: Job? = null
    private var listenJob: Job? = null
    private var speakJob: Job? = null

    /** Consecutive voice turns that produced nothing; guards a spin loop. */
    private var emptyVoiceTurns = 0

    init {
        // Mirror the agent's pending `clarify` question into UI state so the
        // chat screen can render it and collect the user's answer.
        viewModelScope.launch {
            clarificationBus.pending.collect { req ->
                _ephemeral.value = _ephemeral.value.copy(
                    pendingClarification = req?.let {
                        ClarificationRequest(it.question, it.choices)
                    },
                )
            }
        }
    }

    val uiState: StateFlow<ChatUiState> =
        combine(
            conversationRepository.observeMessages(conversationId),
            conversationRepository.observeConversation(conversationId),
            _ephemeral,
            _inputPrefill,
            _isListening,
        ) { messages, conversation, ephemeral, prefill, isListening ->
            ChatUiState(
                messages = messages,
                streamingText = ephemeral.streamingText,
                streamingIsOnDevice = ephemeral.streamingIsOnDevice,
                streamingAgentRole = ephemeral.streamingAgentRole,
                isSending = ephemeral.isSending,
                errorMessage = ephemeral.errorMessage,
                notice = ephemeral.notice,
                title = conversation?.title ?: "New conversation",
                currentPlan = ephemeral.plan,
                toolCalls = ephemeral.toolCalls,
                inputPrefill = prefill,
                isListening = isListening,
                estimatedTokens = messages.sumOf { it.content.length } / 4,
                activeModel = ephemeral.activeModel,
                isOnDevice = ephemeral.streamingIsOnDevice,
                pendingClarification = ephemeral.pendingClarification,
                rateLimitRetry = ephemeral.rateLimitRetry,
            )
        }.combine(voiceChatOn()) { state, active ->
            state.copy(voiceChatActive = active)
        }.combine(executionPlanRepository.observeLatest(conversationId)) { state, persistedPlan ->
            // Room is the source of truth once a plan has been persisted. The
            // ephemeral event copy remains a fallback for tests/legacy flows.
            state.copy(currentPlan = persistedPlan?.toSummary() ?: state.currentPlan)
        }.combine(todoStore.items) { state, todos ->
            // The todo plan persists across turns (it survives _ephemeral
            // resets), so it's merged in from its own store here.
            state.copy(todos = todos.map { TodoItem(it.id, it.content, it.status) })
        }.combine(settingsRepository.observe()) { state, settings ->
            state.copy(
                showToolCalls = settings.showToolCalls,
                reasoningEffort = settings.reasoningEffort,
                activeModel = state.activeModel.ifBlank { settings.displayModelName() },
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ChatUiState(),
        )

    val state: StateFlow<ChatUiState> get() = uiState

    fun setReasoningEffort(effort: String) = viewModelScope.launch {
        settingsRepository.setReasoningEffort(effort)
    }

    /**
     * Edit a turn in place.
     *
     * The original turn is removed first. Prefilling the composer alone left
     * the old message sitting above its own replacement, so an edited turn
     * appeared twice and the model saw both — an edit is meant to change a
     * message, not add one.
     */
    fun editMessage(message: Message) {
        if (_ephemeral.value.isSending) return
        viewModelScope.launch {
            runCatching { keepBranchBefore(message) }
                .onFailure { Timber.tag("Chat").w(it, "could not keep the earlier version as a branch") }
            runCatching { conversationRepository.rewindTo(conversationId, message) }
                .onFailure { Timber.tag("Chat").w(it, "could not clear the turn being edited") }
            _inputPrefill.value = message.content
        }
    }

    /**
     * Rewind: drop this message and everything after it. Destructive by
     * definition, so the UI confirms first; the text is handed back to the
     * composer so the turn can be retried without retyping it.
     */
    fun rewindTo(message: Message) {
        if (_ephemeral.value.isSending) return
        viewModelScope.launch {
            runCatching { conversationRepository.rewindTo(conversationId, message) }
                .onSuccess { removed ->
                    if (message.role == MessageRole.USER) _inputPrefill.value = message.content
                    _ephemeral.value = _ephemeral.value.copy(
                        errorMessage = null,
                        notice = "Rewound $removed message${if (removed == 1) "" else "s"}",
                    )
                }
                .onFailure { t ->
                    Timber.tag("Chat").w(t, "rewind failed")
                    _ephemeral.value = _ephemeral.value.copy(errorMessage = "Could not rewind this chat.")
                }
        }
    }

    /**
     * Fork: copy the transcript up to this message into a new conversation and
     * hand back its id so the caller can navigate there. Non-destructive, which
     * is what makes it the safe counterpart to rewind.
     */
    fun forkFrom(message: Message, onForked: (String) -> Unit) {
        viewModelScope.launch {
            val title = message.content.take(40).ifBlank { "Forked chat" }
            runCatching { conversationRepository.forkFrom(conversationId, message, title) }
                .onSuccess(onForked)
                .onFailure { t ->
                    Timber.tag("Chat").w(t, "fork failed")
                    _ephemeral.value = _ephemeral.value.copy(errorMessage = "Could not fork this chat.")
                }
        }
    }

    /**
     * Re-run a turn against a different model.
     *
     * Like [editMessage], this replaces the turn rather than appending one:
     * retrying used to leave "Update to high" and "[ultrabrain] Update to high"
     * stacked in the transcript, which reads as the user asking twice.
     */
    fun retryWithAlias(message: Message, alias: String) {
        if (_ephemeral.value.isSending) return
        val cleanContent = message.content
            .removePrefix("[ultrabrain] ")
            .removePrefix("[quick] ")
            .trim()
        viewModelScope.launch {
            runCatching { keepBranchBefore(message) }
                .onFailure { Timber.tag("Chat").w(it, "could not keep the earlier version as a branch") }
            runCatching { conversationRepository.rewindTo(conversationId, message) }
                .onFailure { Timber.tag("Chat").w(it, "could not clear the turn being retried") }
            sendMessage("[$alias] $cleanContent")
        }
    }

    fun sendMessage(
        content: String,
        attachmentUri: String? = null,
        attachmentMimeType: String? = null,
    ) {
        val trimmed = content.trim()
        if (trimmed.isEmpty() && attachmentUri.isNullOrBlank()) return
        if (_ephemeral.value.isSending) {
            // A follow-up typed during a reply waits its turn instead of vanishing. Attachments
            // are not queued; the input bar keeps that draft instead of submitting it.
            if (attachmentUri.isNullOrBlank()) followUps.add(trimmed)
            return
        }
        lastSent = Triple(trimmed, attachmentUri, attachmentMimeType)
        retryJob?.cancel()
        retryJob = null

        sendJob?.cancel()
        _ephemeral.value = ChatEphemeralState(
            streamingText = "",
            streamingIsOnDevice = true,
            isSending = true,
            errorMessage = null,
        )
        _inputPrefill.value = ""

        // Name a fresh conversation after its opening message.
        val isFirstTurn = uiState.value.messages.isEmpty()
        val titleIsDefault = uiState.value.title.isBlank() || uiState.value.title == "New conversation"

        // Each turn is spoken from its own start. A cancelled or failed turn never
        // reaches ReplyComplete, so the offset is reset here, not only there.
        spokenTextLength = 0
        // A new turn never talks over the last one: silence what is still being read.
        stopReplySpeech()
        sendJob = viewModelScope.launch {
            try {
                if (isFirstTurn && titleIsDefault && trimmed.isNotEmpty()) {
                    val firstLine = trimmed.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    val autoTitle = if (firstLine.length > 60) firstLine.take(59).trimEnd() + "…" else firstLine
                    if (autoTitle.isNotEmpty()) {
                        runCatching { conversationRepository.renameConversation(conversationId, autoTitle) }
                        pendingAutoTitle = autoTitle
                    }
                }
                if (ultraSkillInterceptor.intercept(conversationId, trimmed)) {
                    _ephemeral.value = ChatEphemeralState()
                    // No reply event will come to re-open the mic in voice chat.
                    if (_voiceChatActive.value) listenForNextTurn()
                    return@launch
                }

                // Voice chat: a spoken turn gets the short voice toolset and a short-answer
                // instruction, like Talk mode (see VoiceTurn).
                val voice = if (_voiceChatActive.value) com.hermes.agent.data.agent.VoiceTurn
                else kotlin.coroutines.EmptyCoroutineContext
                kotlinx.coroutines.withContext(voice) {
                    chatRepository.sendMessageOrchestrated(
                        conversationId = conversationId,
                        content = trimmed,
                        origin = ExecutionOrigin.INTERACTIVE,
                        attachmentUri = attachmentUri,
                        attachmentMimeType = attachmentMimeType,
                    ).collect { event ->
                        handleOrchestratorEvent(event)
                    }
                }
            } catch (cancelled: CancellationException) {
                // Stopping a reply, or sending the next one while this is still
                // streaming, cancels this job. Swallowing that here would
                // overwrite the state [cancel] just cleared and show the user
                // "StandaloneCoroutine was cancelled" as if the turn failed.
                throw cancelled
            } catch (t: Throwable) {
                Timber.tag("ChatVM").w(t, "sendMessageOrchestrated failed")
                _ephemeral.value = _ephemeral.value.copy(
                    isSending = false,
                    errorMessage = t.message ?: "Unknown error",
                )
                // Failed never arrives on this path, so voice chat would stay silent.
                if (_voiceChatActive.value) listenForNextTurn()
            }
        }
    }

    /** Accept text from a share/deep-link surface without executing it. */
    fun prefillMessage(content: String) {
        if (!_ephemeral.value.isSending) _inputPrefill.value = content
    }

    private var spokenTextLength = 0
    private val sentenceRegex = Regex("(?<=[.!?])\\s+")

    private fun handleOrchestratorEvent(event: OrchestratorEvent) {
        when (event) {
            is OrchestratorEvent.PlanReady -> {
                val summary = PlanSummary(
                    steps = event.plan.steps.map {
                        PlanStepSummary(
                            id = it.id,
                            description = it.description,
                            agentRole = it.agentRole,
                            status = StepStatus.PENDING,
                        )
                    },
                    currentStepIndex = 0,
                )
                _ephemeral.value = _ephemeral.value.copy(plan = summary)
            }
            is OrchestratorEvent.StepStarted -> {
                val updated = _ephemeral.value.plan?.let { plan ->
                    val activeIndex = plan.steps.indexOfFirst { it.id == event.stepId }
                    val newSteps = plan.steps.map { s ->
                        if (s.id == event.stepId) s.copy(status = StepStatus.RUNNING) else s
                    }
                    plan.copy(
                        steps = newSteps,
                        currentStepIndex = activeIndex.takeIf { it >= 0 } ?: plan.currentStepIndex,
                    )
                }
                _ephemeral.value = _ephemeral.value.copy(plan = updated)
            }
            is OrchestratorEvent.StepFinished -> {
                val updated = _ephemeral.value.plan?.let { plan ->
                    val idx = plan.steps.indexOfFirst { it.id == event.stepId }
                    val newSteps = plan.steps.map { s ->
                        if (s.id == event.stepId) {
                            s.copy(status = if (event.success) StepStatus.SUCCEEDED else StepStatus.FAILED)
                        } else {
                            s
                        }
                    }
                    val nextIndex = if (idx >= 0) {
                        (idx + 1).coerceAtMost(plan.steps.lastIndex)
                    } else {
                        plan.currentStepIndex
                    }
                    plan.copy(steps = newSteps, currentStepIndex = nextIndex)
                }
                _ephemeral.value = _ephemeral.value.copy(plan = updated)
            }
            is OrchestratorEvent.ToolCallRequested -> {
                val summary = ToolCallSummary(
                    callId = event.call.id,
                    name = event.call.name,
                    argumentsPreview = event.call.arguments.entries.joinToString { "${it.key}=${it.value}" },
                    status = ToolCallStatus.RUNNING,
                    outputPreview = null,
                )
                _ephemeral.value = _ephemeral.value.copy(
                    toolCalls = _ephemeral.value.toolCalls + summary,
                )
            }
            is OrchestratorEvent.ToolCallResult -> {
                val updated = _ephemeral.value.toolCalls.map {
                    if (it.callId == event.call.id && it.status == ToolCallStatus.RUNNING) {
                        it.copy(
                            status = if (event.success) ToolCallStatus.SUCCEEDED else ToolCallStatus.FAILED,
                            outputPreview = event.output.take(200),
                        )
                    } else it
                }
                _ephemeral.value = _ephemeral.value.copy(toolCalls = updated)
            }
            is OrchestratorEvent.ReplyToken -> {
                val acc = _ephemeral.value.streamingText.orEmpty() + event.text
                _ephemeral.value = _ephemeral.value.copy(streamingText = acc)

                // If voice is active and we have new complete sentences, speak them
                // immediately. Offsets are tracked against the REAL accumulated
                // string: rebuilding the text with joinToString(" ") replaced the
                // original separators (newlines, double spaces), so the byte count
                // drifted and later substrings repeated or swallowed words.
                // Not in voice chat: there the whole reply is spoken once at
                // ReplyComplete, so the loop knows when the utterance ends and
                // can safely take the microphone back. Speaking here as well
                // would say everything twice and give no such signal.
                val alreadySpoke = _ephemeral.value.toolCalls.any { it.name == "speak" }
                if (!alreadySpoke && !_voiceChatActive.value && readAloud?.enabled() == true &&
                    voiceOutputManager.isAvailable()
                ) {
                    val unreadText = acc.substring(spokenTextLength.coerceAtMost(acc.length))
                    val lastBoundary = sentenceRegex.findAll(unreadText).lastOrNull()
                    if (lastBoundary != null) {
                        val completeEnd = lastBoundary.range.last + 1
                        val toSpeak = unreadText.substring(0, completeEnd).trim()
                        if (toSpeak.isNotBlank()) speakReply(toSpeak)
                        spokenTextLength += completeEnd
                    }
                }
            }
            is OrchestratorEvent.ReplyComplete -> {
                // If the agent already used the `speak` tool this turn, it has
                // chosen exactly what to say aloud — don't auto-read the reply
                // on top of it (that caused the text to be spoken twice).
                val alreadySpoke = _ephemeral.value.toolCalls.any { it.name == "speak" }
                _ephemeral.value = ChatEphemeralState()

                if (_voiceChatActive.value) {
                    // Hands-free: read the reply, then hand the turn back to the
                    // microphone. If the agent used the `speak` tool it has
                    // already said its piece, so just listen.
                    if (alreadySpoke) listenForNextTurn() else speakThenListen(event.finalText)
                } else if (!alreadySpoke && readAloud?.enabled() == true) {
                    val unreadText = event.finalText.substring(spokenTextLength.coerceAtMost(event.finalText.length))
                    if (unreadText.isNotBlank()) {
                        speakReply(unreadText)
                    }
                }
                spokenTextLength = 0
            }
            is OrchestratorEvent.Failed -> {
                Timber.tag("ChatVM").w("orchestration failed: %s", event.message)
                val retryAt = event.retryAtMillis?.takeIf { lastSent != null }
                _ephemeral.value = ChatEphemeralState(
                    // A rate limit with a known reset gets the retry card instead of a toast.
                    errorMessage = if (retryAt == null) event.message else null,
                    rateLimitRetry = retryAt?.let { RateLimitRetry(event.message, it) },
                )
                // Hand the turn back rather than leaving voice chat dead after a
                // failed reply.
                if (_voiceChatActive.value) listenForNextTurn()
                spokenTextLength = 0
            }
            is OrchestratorEvent.StateChanged -> { /* no-op */ }
        }
    }

    fun cancel() {
        // Stop ends this reply; queued follow-ups wait until the user resumes them.
        followUps.pause()
        clarificationBus.cancel()
        // Remote (thin-client) mode: cancelling the local stream alone would
        // leave the run executing (and spending) on the PC - stop it there too.
        (chatRepository as? RemoteChatRepository)?.stopActiveRun()
        sendJob?.cancel()
        sendJob = null
        retryJob?.cancel()
        retryJob = null
        stopReplySpeech()
        _ephemeral.value = ChatEphemeralState()
        // Stop ends the reply, not hands-free mode: listen for the next turn.
        if (_voiceChatActive.value) listenForNextTurn()
    }

    /** What the last [sendMessage] sent, so a rate-limited turn can be sent again. */
    private var lastSent: Triple<String, String?, String?>? = null
    private var retryJob: Job? = null

    /** Send the rate-limited turn again now. */
    fun retryNow() {
        val (text, uri, mime) = lastSent ?: return
        retryJob?.cancel()
        retryJob = null
        _ephemeral.value = ChatEphemeralState()
        sendMessage(text, uri, mime)
    }

    /**
     * Send the rate-limited turn again when the limit lifts. Runs while this chat is open; leaving
     * the chat or pressing Stop drops it (upstream: "usage-limit cards ... can schedule a retry").
     */
    fun scheduleRetry() {
        val card = _ephemeral.value.rateLimitRetry ?: return
        val (text, uri, mime) = lastSent ?: return
        _ephemeral.value = _ephemeral.value.copy(rateLimitRetry = card.copy(scheduled = true))
        retryJob?.cancel()
        retryJob = viewModelScope.launch {
            // A second past the stated reset, so the first request is not refused again.
            delay((card.retryAtMillis - System.currentTimeMillis()).coerceAtLeast(0) + 1_000)
            retryJob = null
            _ephemeral.value = ChatEphemeralState()
            sendMessage(text, uri, mime)
        }
    }

    fun cancelScheduledRetry() {
        retryJob?.cancel()
        retryJob = null
        _ephemeral.value.rateLimitRetry?.let { card ->
            _ephemeral.value = _ephemeral.value.copy(rateLimitRetry = card.copy(scheduled = false))
        }
    }

    fun dismissRateLimitRetry() {
        retryJob?.cancel()
        retryJob = null
        _ephemeral.value = _ephemeral.value.copy(rateLimitRetry = null)
    }

    /** Answer the agent's pending `clarify` question, resuming the tool. */
    fun answerClarification(answer: String) {
        val trimmed = answer.trim()
        if (trimmed.isEmpty()) return
        clarificationBus.answer(trimmed)
    }

    fun dismissNotice() {
        _ephemeral.value = _ephemeral.value.copy(notice = null)
    }

    fun dismissError() {
        _ephemeral.value = _ephemeral.value.copy(errorMessage = null)
    }

    fun renameConversation(newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            conversationRepository.renameConversation(conversationId, trimmed)
        }
    }

    // --- Phase 3: Voice I/O ---

    /**
     * Hands-free voice chat: speak, and Jeeves answers aloud and listens again.
     *
     * Distinct from [toggleVoiceInput], which is dictation — one utterance typed
     * into the input bar for the user to edit and send. This one sends for them
     * and reads the answer back.
     */
    fun toggleVoiceChat() {
        val t = talk
        if (t == null) {
            if (_voiceChatActive.value) stopVoiceChat() else startVoiceChat()
            return
        }
        if (talkIsHere(t)) {
            t.stopSession()
        } else {
            // One session at a time: a Talk session elsewhere (the Talk screen, another chat) ends.
            if (t.state.value != com.hermes.agent.ui.voice.TalkState.IDLE) t.stopSession()
            if (_isListening.value) stopVoiceInput()
            t.startSession(conversationId)
        }
    }

    /** Whether the Talk engine is running for this chat. */
    private fun talkIsHere(t: com.hermes.agent.ui.voice.TalkSessionController) =
        t.state.value != com.hermes.agent.ui.voice.TalkState.IDLE && t.conversation.value == conversationId

    /** Voice chat is on: the Talk engine running for this chat, or the older loop. */
    private fun voiceChatOn(): kotlinx.coroutines.flow.Flow<Boolean> {
        val t = talk ?: return _voiceChatActive
        return combine(_voiceChatActive, t.state, t.conversation) { legacy, state, conv ->
            legacy || (state != com.hermes.agent.ui.voice.TalkState.IDLE && conv == conversationId)
        }
    }

    private fun startVoiceChat() {
        if (!voiceInputManager.isAvailable()) {
            _ephemeral.value = _ephemeral.value.copy(
                errorMessage = "Speech recognition not available on this device",
            )
            return
        }
        _voiceChatActive.value = true
        emptyVoiceTurns = 0
        // Warm the engine now: the first speak() otherwise arrives before it is
        // ready and is dropped, so the first reply is silent and the loop never
        // gets the Done it listens on.
        voiceOutputManager.initialize()
        startVoiceInput()
    }

    private fun stopVoiceChat() {
        _voiceChatActive.value = false
        speakJob?.cancel()
        speakJob = null
        voiceOutputManager.stop()
        stopVoiceInput()
    }

    /**
     * Listen again for the user's next turn, if voice chat is still on.
     *
     * Gives up after [MAX_EMPTY_VOICE_TURNS] turns that produced nothing. The
     * loop restarts the recogniser the instant it finishes, so a recogniser that
     * fails immediately — no microphone permission, no recognition service —
     * would otherwise spin as fast as the CPU allows, forever.
     */
    private fun listenForNextTurn() {
        if (!_voiceChatActive.value) return
        if (emptyVoiceTurns >= MAX_EMPTY_VOICE_TURNS) {
            stopVoiceChat()
            _ephemeral.value = _ephemeral.value.copy(
                errorMessage = "Voice chat stopped — I couldn't hear anything.",
            )
            return
        }
        startVoiceInput()
    }

    /**
     * Read [text] aloud, then hand the turn back to the microphone.
     *
     * Listening only resumes once the engine reports the utterance finished.
     * Starting the recogniser earlier would capture Jeeves's own voice.
     */
    private fun speakThenListen(text: String) {
        if (text.isBlank()) {
            listenForNextTurn()
            return
        }
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            if (!voiceOutputManager.isAvailable()) {
                // No engine: skip the speaking half rather than stall the loop.
                listenForNextTurn()
                return@launch
            }
            voiceOutputManager.speak(text).collect { event ->
                when (event) {
                    // Both terminal states hand the turn back — a TTS failure
                    // should not silently end the conversation.
                    VoiceOutputEvent.Done -> listenForNextTurn()
                    is VoiceOutputEvent.Error -> listenForNextTurn()
                    VoiceOutputEvent.Start -> Unit
                }
            }
        }
    }

    /** Dictation: fills the input bar, leaving the user to send. */
    fun toggleVoiceInput() {
        if (_isListening.value) {
            stopVoiceInput()
        } else {
            startVoiceInput()
        }
    }

    private fun startVoiceInput() {
        if (!voiceInputManager.isAvailable()) {
            _ephemeral.value = _ephemeral.value.copy(
                errorMessage = "Speech recognition not available on this device",
            )
            return
        }
        listenJob?.cancel()
        _isListening.value = true
        listenJob = viewModelScope.launch {
            voiceInputManager.listen().collect { event ->
                when (event) {
                    is VoiceInputEvent.Partial -> _inputPrefill.value = event.text
                    is VoiceInputEvent.Final -> {
                        _isListening.value = false
                        if (_voiceChatActive.value) {
                            // Hands-free: send it rather than parking it in the
                            // input bar for a tap that will never come.
                            _inputPrefill.value = ""
                            if (event.text.isNotBlank()) {
                                emptyVoiceTurns = 0
                                sendMessage(event.text)
                            } else {
                                emptyVoiceTurns++
                                listenForNextTurn()
                            }
                        } else {
                            _inputPrefill.value = event.text
                        }
                    }
                    is VoiceInputEvent.Error -> {
                        _isListening.value = false
                        // Recogniser errors are routine in a hands-free loop —
                        // silence times out. Surfacing them would bury the chat
                        // in snackbars, so just take the turn again.
                        if (_voiceChatActive.value) {
                            emptyVoiceTurns++
                            listenForNextTurn()
                        } else {
                            _ephemeral.value = _ephemeral.value.copy(errorMessage = event.message)
                        }
                    }
                    VoiceInputEvent.Ready -> { /* no-op */ }
                }
            }
        }
    }

    private fun stopVoiceInput() {
        listenJob?.cancel()
        listenJob = null
        _isListening.value = false
    }

    /**
     * Reply chunks are spoken one at a time, in order. Each chunk used to start its own coroutine,
     * so the sentences of one reply (and the next reply) could play on top of each other.
     */
    private val replySpeech = Channel<String>(Channel.UNLIMITED)
    private var replySpeechJob: Job? = null

    private fun speakReply(text: String) {
        if (text.isBlank()) return
        replySpeech.trySend(text)
        if (replySpeechJob?.isActive == true) return
        replySpeechJob = viewModelScope.launch {
            for (chunk in replySpeech) {
                val ready = suspendCancellableCoroutine { cont ->
                    voiceOutputManager.initialize { ok -> if (cont.isActive) cont.resume(ok) }
                }
                if (ready) voiceOutputManager.speak(chunk).collect { /* UI could track playing state here */ }
            }
        }
    }

    /** Silence a reply being read and forget the chunks still waiting behind it. */
    private fun stopReplySpeech() {
        replySpeechJob?.cancel()
        replySpeechJob = null
        while (replySpeech.tryReceive().isSuccess) { /* drop queued chunks */ }
        voiceOutputManager.stop()
    }

    fun stopSpeech() {
        stopReplySpeech()
    }

    private companion object {
        /** Turns of silence or recogniser failure before voice chat gives up. */
        const val MAX_EMPTY_VOICE_TURNS = 3
    }

    override fun onCleared() {
        super.onCleared()
        android.util.Log.i("TalkMode", "ChatViewModel cleared for $conversationId")
        // Leaving the chat ends its voice chat: the Talk engine would otherwise keep listening.
        talk?.let { if (talkIsHere(it)) it.stopSession() }
        sendJob?.cancel()
        listenJob?.cancel()
        speakJob?.cancel()
        voiceOutputManager.stop()
        
        // Trigger summarization when the chat session ends. Plain call, not
        // viewModelScope.launch: onCleared() runs after viewModelScope is
        // already cancelled, so a coroutine launched here would never run.
        // The repository does the work on its own singleton scope.
        chatRepository.summarizeConversation(conversationId)
    }
}

private fun com.hermes.agent.domain.model.ExecutionPlan.toSummary(): PlanSummary {
    val summaries = steps.map { step ->
        PlanStepSummary(
            id = step.id,
            description = step.description,
            agentRole = step.agentRole,
            status = StepStatus.valueOf(step.status.name),
        )
    }
    val currentIndex = summaries.indexOfFirst { it.status == StepStatus.RUNNING }
        .takeIf { it >= 0 }
        ?: summaries.indexOfFirst { it.status == StepStatus.PENDING }.takeIf { it >= 0 }
        ?: summaries.lastIndex.coerceAtLeast(0)
    return PlanSummary(summaries, currentIndex)
}

/** Best-effort label for the model the router will most likely use this turn. */
private fun UserSettings.displayModelName(): String {
    // Mirror HybridLlmRouter: provider profiles are only routed to while the master
    // Cloud routing switch is on. Checking profiles first showed "Hermes Relay" in the
    // chip and header while every turn was actually answered on-device.
    if (!cloudEnabled) return "On-device"
    cloudProviderProfiles.firstOrNull { it.enabled && it.hasCredentials }?.let { return it.model }
    if (cloudApiKey.isNotBlank()) return cloudModel
    return "On-device"
}

private data class ChatEphemeralState(
    val streamingText: String? = null,
    val streamingIsOnDevice: Boolean = true,
    val streamingAgentRole: com.hermes.agent.domain.model.AgentRole? = null,
    val isSending: Boolean = false,
    val errorMessage: String? = null,
    val notice: String? = null,
    val plan: PlanSummary? = null,
    val toolCalls: List<ToolCallSummary> = emptyList(),
    val activeModel: String = "",
    val pendingClarification: ClarificationRequest? = null,
    val rateLimitRetry: RateLimitRetry? = null,
)
