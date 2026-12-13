package com.hermes.agent.ui.chat
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.CallEnd
import com.hermes.agent.domain.settings.*

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.statusBarsPadding
import com.hermes.agent.ui.chat.components.shortModelName
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.hermes.agent.R
import com.hermes.agent.ui.chat.components.ChatInputBar
import com.hermes.agent.ui.chat.components.MessageBubble
import com.hermes.agent.ui.chat.components.StreamingBubble
import com.hermes.agent.ui.components.PulsingDot
import com.jeeves.core.theme.GeistMono
import com.hermes.agent.data.terminal.HermesCliProbe

/**
 * Main chat screen. Renders the message list, the streaming bubble (when
 * active), the input bar, and surfaces errors via a Snackbar.
 *
 * Phase 2 additions:
 *   - Modal drawer showing the current execution plan + step status.
 *   - Streaming bubble now includes agent-role badge + tool-call cards.
 *
 * The list auto-scrolls to the bottom whenever a new message or streaming
 * token arrives.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    conversationId: String,
    onBack: () -> Unit,
    /** Open another conversation, e.g. the one produced by a fork. */
    onOpenConversation: (String) -> Unit = {},
    /** Opens the live browser; shows a "Browsing …" strip above the composer while a session is open. */
    onOpenBrowser: (() -> Unit)? = null,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val reasoning by viewModel.reasoning.collectAsStateWithLifecycle()
    val branches by viewModel.branches.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    var planDrawerOpen by remember { mutableStateOf(false) }
    var chatTab by remember { mutableStateOf(0) } // 0=Chat, 1=Terminal
    val pendingConfirmation by viewModel.pendingToolConfirmation.collectAsStateWithLifecycle()
    val chatOptions by viewModel.chatOptions.collectAsStateWithLifecycle()
    val stickToBottom = ChatDisplay.state(ChatDisplay.Pref.STICK_TO_BOTTOM)
    val showThinking = ChatDisplay.state(ChatDisplay.Pref.SHOW_THINKING)
    val hapticsEnabled = ChatDisplay.state(ChatDisplay.Pref.HAPTICS)
    val reduceMotion = ChatDisplay.state(ChatDisplay.Pref.REDUCE_MOTION)
    var optionsOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchIndex by remember { mutableStateOf(0) }
    // A reply's Info sheet: null while closed; open with the loaded info, which may itself be null.
    var infoSheet by remember { mutableStateOf<InfoSheetState?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val shareChat: () -> Unit = {
        viewModel.exportMarkdown { markdown ->
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                putExtra(android.content.Intent.EXTRA_TEXT, markdown)
                type = "text/plain"
            }
            context.startActivity(android.content.Intent.createChooser(send, "Share chat"))
        }
    }

    // Act on a pending intent-driven action (share-to-Jeeves, notification
    // reply, voice quick-tile) exactly once when this screen opens — see
    // MainActivity.handleIntent() / PendingChatIntent.
    LaunchedEffect(conversationId) {
        when (val action = PendingChatIntent.pending.value) {
            is PendingChatIntent.Action.PrefillText -> viewModel.prefillMessage(action.text)
            is PendingChatIntent.Action.ArmVoiceListen -> viewModel.toggleVoiceInput()
            null -> {}
        }
        PendingChatIntent.consume()
    }

    // Auto-scroll on initial load so a chat opens at the latest message, and afterwards
    // only when the user is already near the bottom of the list (to avoid pulling them
    // away from earlier messages they're reading).
    // Saved like the list position, so coming back to the chat keeps the reader's place.
    var hasScrolledInitial by rememberSaveable(conversationId) { mutableStateOf(false) }
    val isNearBottom = remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= (uiState.visibleItems.lastIndex - 1).coerceAtLeast(0)
        }
    }
    LaunchedEffect(conversationId, uiState.visibleItems.size, uiState.streamingText) {
        when (
            nextAutoScrollAction(
                hasScrolledInitial = hasScrolledInitial,
                stickToBottom = stickToBottom,
                searchOpen = searchOpen,
                itemCount = uiState.visibleItems.size,
                isNearBottom = isNearBottom.value,
                reduceMotion = reduceMotion,
            )
        ) {
            AutoScrollAction.JUMP -> {
                listState.scrollToItem(uiState.visibleItems.lastIndex)
                hasScrolledInitial = true
            }
            AutoScrollAction.ANIMATE -> {
                listState.animateScrollToItem(uiState.visibleItems.lastIndex)
            }
            AutoScrollAction.NONE -> Unit
        }
    }

    // A light buzz when a reply finishes (Settings → Chat → Haptic feedback).
    var wasSending by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.isSending) {
        if (wasSending && !uiState.isSending && hapticsEnabled) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        }
        wasSending = uiState.isSending
    }

    val matches = remember(uiState.visibleItems, searchQuery) { searchMatches(uiState.visibleItems, searchQuery) }
    LaunchedEffect(matches, searchIndex) {
        // Newest match first: what you are looking for is usually recent.
        if (matches.isEmpty()) return@LaunchedEffect
        val target = matches[matches.lastIndex - searchIndex.coerceIn(0, matches.lastIndex)]
        if (reduceMotion) listState.scrollToItem(target) else listState.animateScrollToItem(target)
    }

    // Surface errors as a Snackbar.
    // Voice chat that ended on an error (no recogniser, recogniser failure) says why, instead of
    // the overlay just disappearing.
    viewModel.talkController?.let { talk ->
        val talkError by talk.error.collectAsStateWithLifecycle()
        LaunchedEffect(talkError) { talkError?.let { snackbarHostState.showSnackbar("Voice chat: $it") } }
    }
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissError()
        }
    }

    // Confirmations (a completed rewind) use the same channel but are not errors.
    LaunchedEffect(uiState.notice) {
        uiState.notice?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissNotice()
        }
    }

    // The voice chat overlay sits over the whole chat (drawer, top bar, messages), so a Box holds both.
    val talkForOverlay = viewModel.talkController
    Box(modifier = Modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        // Frosted under the voice overlay: the conversation stays visible as shapes and light,
        // so it does not compete with the orb (Android 12+; older versions just dim).
        modifier = if (uiState.voiceChatActive && talkForOverlay != null) {
            Modifier.blur(12.dp)
        } else {
            Modifier
        },
        drawerContent = {
            PlanDrawer(
                plan = uiState.currentPlan,
                onClose = { planDrawerOpen = false },
            )
        },
        drawerState = rememberDrawerState(planDrawerOpen),
    ) {
        Scaffold(
            topBar = {
              Column {
                ReferenceChatTopBar(
                    title = uiState.title,
                    subtitle = listOf(
                        shortModelName(uiState.activeModel),
                        ContextMeter.label(uiState.estimatedTokens, uiState.activeModel),
                    ).filter { it.isNotBlank() }.joinToString("  ·  "),
                    onOpenChats = onBack,
                    onOpenPlan = if (uiState.currentPlan != null) {
                        { planDrawerOpen = true }
                    } else null,
                    terminalActive = chatTab == 1,
                    onToggleTerminal = { chatTab = if (chatTab == 1) 0 else 1 },
                    menuItems = listOf(
                        "Options for this chat" to { optionsOpen = true },
                        (if (chatTab == 1) "Back to chat" else "Terminal") to { chatTab = if (chatTab == 1) 0 else 1 },
                        "Search in chat" to { searchOpen = true },
                        "Rename" to { renameOpen = true },
                        "Regenerate title" to viewModel::regenerateTitle,
                        "Share" to shareChat,
                        "Delete chat" to { deleteOpen = true },
                    ),
                    optionsActive = !chatOptions.isDefault,
                )
                if (searchOpen) {
                    ChatSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it; searchIndex = 0 },
                        matchCount = matches.size,
                        current = searchIndex.coerceIn(0, (matches.size - 1).coerceAtLeast(0)),
                        onPrevious = { if (matches.isNotEmpty()) searchIndex = (searchIndex + 1) % matches.size },
                        onNext = { if (matches.isNotEmpty()) searchIndex = (searchIndex - 1 + matches.size) % matches.size },
                        onClose = { searchOpen = false; searchQuery = ""; searchIndex = 0 },
                    )
                }
              }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                // Wrapped in a Surface so the bar's colour fills edge-to-edge
                // behind the transparent system navigation bar (no black strip),
                // while navigationBarsPadding lifts the input above the nav bar.
                // imePadding here (not on the Scaffold) consumes the nav-bar inset
                // first, so keyboard + nav insets don't double-count.
                Surface(color = MaterialTheme.colorScheme.background) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .imePadding(),
                    ) {
                        val subagents by viewModel.subagents.collectAsState()
                        if (subagents.isNotEmpty()) {
                            SubagentsCard(
                                runs = subagents,
                                onSteer = { id, note -> viewModel.steerSubagent(id, note) },
                                onStop = { id -> viewModel.stopSubagent(id) },
                            )
                        }
                        uiState.rateLimitRetry?.let { retry ->
                            RateLimitRetryCard(
                                retry = retry,
                                onRetryNow = viewModel::retryNow,
                                onRetryLater = viewModel::scheduleRetry,
                                onCancelScheduled = viewModel::cancelScheduledRetry,
                                onDismiss = viewModel::dismissRateLimitRetry,
                            )
                        }
                        uiState.pendingClarification?.let { req ->
                            ClarificationCard(
                                request = req,
                                onAnswer = viewModel::answerClarification,
                            )
                        }
                        onOpenBrowser?.let { open ->
                            com.hermes.agent.ui.browser.BrowserSessionChip(
                                onOpen = open,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                        val queued by viewModel.queuedMessages.collectAsStateWithLifecycle()
                        val queuePaused by viewModel.queuePaused.collectAsStateWithLifecycle()
                        if (queued.isNotEmpty()) {
                            QueuedMessagesCard(
                                queued = queued,
                                paused = queuePaused,
                                onRemove = viewModel::removeQueued,
                                onSendNow = viewModel::sendQueuedNow,
                            )
                        }
                        val talk = viewModel.talkController
                        // Voice chat runs the Talk engine on this chat: ask for the microphone first.
                        val startVoiceChat = com.hermes.agent.ui.voice.rememberTalkStarter { viewModel.toggleVoiceChat() }
                        // In voice chat the composer gives way to the full-screen voice overlay.
                        if (!(uiState.voiceChatActive && talk != null)) ChatInputBar(
                            queueWhileSending = true,
                            isSending = uiState.isSending,
                            isListening = uiState.isListening,
                            onSend = viewModel::sendMessage,
                            onCancel = viewModel::cancel,
                            onMicToggle = viewModel::toggleVoiceInput,
                            onVoiceChatToggle = {
                                if (talk != null && !uiState.voiceChatActive) startVoiceChat() else viewModel.toggleVoiceChat()
                            },
                            prefillText = uiState.inputPrefill,
                            voiceChatActive = uiState.voiceChatActive,
                            onSendWithAttachment = { text, uri, mime ->
                                viewModel.sendMessage(text, uri, mime)
                            },
                            reasoningEffort = uiState.reasoningEffort,
                            onReasoningEffortChange = viewModel::setReasoningEffort,
                            modelName = uiState.activeModel,
                            onExportConversation = shareChat,
                        )
                    }
                }
            },
        ) { innerPadding ->
            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (chatTab == 0 && uiState.todos.isNotEmpty()) {
                    TodoPanel(todos = uiState.todos)
                }
                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (chatTab) {
                        1 -> TerminalPanel()
                        else ->
                            if (uiState.messages.isEmpty() && uiState.streamingText == null) {
                                EmptyChatState(
                                    onPromptSelected = viewModel::sendMessage,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                        vertical = 12.dp,
                                    ),
                                ) {
                                    items(
                                        items = uiState.visibleItems,
                                        key = { item ->
                                            when (item) {
                                                is ChatListItem.MessageItem -> item.message.id
                                                is ChatListItem.StreamingItem -> "streaming"
                                            }
                                        },
                                    ) { item ->
                                        when (item) {
                                            is ChatListItem.MessageItem -> MessageBubble(
                                                message = item.message,
                                                reasoning = reasoning[item.message.id],
                                                branch = branches[item.message.id],
                                                onSwitchBranch = viewModel::switchBranch,
                                                onEditMessage = viewModel::editMessage,
                                                onRetryWithAlias = viewModel::retryWithAlias,
                                                onRewindTo = viewModel::rewindTo,
                                                onForkFrom = { message ->
                                                    viewModel.forkFrom(message, onOpenConversation)
                                                },
                                                onShowInfo = { message ->
                                                    scope.launch {
                                                        infoSheet = InfoSheetState(viewModel.messageInfo(message.id), message.agentRole?.displayName)
                                                    }
                                                },
                                                searchQuery = if (searchOpen) searchQuery else "",
                                                showThinking = showThinking,
                                                hapticsEnabled = hapticsEnabled,
                                                reduceMotion = reduceMotion,
                                            )
                                            is ChatListItem.StreamingItem -> StreamingBubble(item = item)
                                        }
                                    }
                                    item { Spacer(modifier = Modifier.height(8.dp)) }
                                }
                            }
                    }
                }
            } // closes Column
        } // closes Scaffold
    } // closes ModalNavigationDrawer
        if (uiState.voiceChatActive && talkForOverlay != null) {
            VoiceChatOverlay(controller = talkForOverlay, onEnd = viewModel::toggleVoiceChat)
        }
    } // closes Box (chat + voice overlay)

    pendingConfirmation?.let { pending ->
        com.hermes.agent.ui.components.ToolApprovalDialog(pending, viewModel::submitToolConfirmation)
    }

    if (optionsOpen) {
        com.hermes.agent.ui.chat.components.ChatOptionsSheet(
            current = chatOptions,
            onSave = { viewModel.setChatOptions(it); optionsOpen = false },
            onDismiss = { optionsOpen = false },
        )
    }
    if (renameOpen) {
        RenameChatDialog(
            current = uiState.title,
            onRename = { viewModel.renameConversation(it); renameOpen = false },
            onDismiss = { renameOpen = false },
        )
    }
    if (deleteOpen) {
        DeleteChatDialog(
            title = uiState.title,
            onDelete = { deleteOpen = false; viewModel.deleteConversation(onBack) },
            onDismiss = { deleteOpen = false },
        )
    }
    infoSheet?.let { state ->
        MessageInfoSheet(info = state.info, type = state.type, onDismiss = { infoSheet = null })
    }
}

/** An open reply-Info sheet; [info] is null when nothing was recorded for that reply. */
private class InfoSheetState(val info: com.hermes.agent.data.chat.MessageInfo?, val type: String?)

/**
 * Two floating pills: the conversation (☰, title, and the active model beneath it) on the left,
 * this chat's ⋮ menu on the right. ☰ opens the chat list, where new chats start. Tapping the
 * title opens the plan when there is one, otherwise the chat list. Jeeves' face and Settings live
 * on Home: the bar is for the conversation.
 */
@Composable
private fun ReferenceChatTopBar(
    title: String,
    subtitle: String,
    onOpenChats: () -> Unit,
    onOpenPlan: (() -> Unit)?,
    terminalActive: Boolean,
    onToggleTerminal: () -> Unit,
    /** The ⋮ menu: label and action, in order. */
    menuItems: List<Pair<String, () -> Unit>> = emptyList(),
    /** This chat has its own options set; the ⋮ button is tinted so that is visible. */
    optionsActive: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onOpenPlan ?: onOpenChats,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(36.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The chat list has its own "New conversation" button, so ☰ just opens it.
                IconButton(onClick = onOpenChats, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.Menu, contentDescription = "All chats")
                }
                Spacer(Modifier.size(4.dp))
                Column {
                    Text(
                        text = title.ifBlank { "New conversation" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.size(10.dp))
        Surface(
            shape = RoundedCornerShape(36.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Terminal lives in the ⋮ menu so the title keeps its room; while it is open,
                // its icon stays here as the way back to the chat.
                if (terminalActive) {
                    TopBarActionIcon(
                        icon = Icons.Outlined.Terminal,
                        description = "Back to chat",
                        active = true,
                        onClick = onToggleTerminal,
                    )
                }
                if (menuItems.isNotEmpty()) {
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        TopBarActionIcon(
                            icon = Icons.Outlined.MoreVert,
                            description = if (optionsActive) "Chat menu (this chat has its own options)" else "Chat menu",
                            active = optionsActive,
                            onClick = { menuOpen = true },
                        )
                        androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            menuItems.forEach { (label, action) ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = { menuOpen = false; action() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBarActionIcon(
    icon: ImageVector,
    description: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(40.dp),
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp))
        }
    }
}
@Composable
private fun PlanDrawer(
    plan: PlanSummary?,
    onClose: () -> Unit,
) {
    ModalDrawerSheet {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Execution Plan",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (plan == null) {
                Text(
                    text = "No active plan.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            plan.steps.forEachIndexed { i, step ->
                NavigationDrawerItem(
                    label = {
                        Column {
                            Text(
                                text = step.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${step.agentRole.displayName} · ${step.status.name.lowercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    selected = i == plan.currentStepIndex,
                    onClick = onClose,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * Surfaced above the input bar when the agent's `clarify` tool is waiting on
 * the user. Predefined choices render as tappable buttons; a free-text field
 * covers the open-ended case. Answering resumes the suspended tool — note we
 * route through [ChatViewModel.answerClarification], not the normal input bar,
 * so we don't start a second turn while one is mid-flight.
 */
/**
 * Subagents `delegate` is running, shown live above the composer (upstream hermes-agent: "see and
 * steer your subagents live"): each one's task, elapsed time and latest activity, a box to steer
 * it and a button to stop it. Stopping one hands its partial work back to the parent turn.
 */
@Composable
private fun SubagentsCard(
    runs: List<com.hermes.agent.data.tools.SubagentMonitor.Run>,
    onSteer: (String, String) -> Unit,
    onStop: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(runs.isNotEmpty()) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000)
        }
    }
    androidx.compose.material3.Surface(
        color = scheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                text = if (runs.size == 1) "1 subagent working" else "${runs.size} subagents working",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = GeistMono,
                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            runs.forEach { run ->
                var note by remember(run.id) { mutableStateOf("") }
                val seconds = ((now - run.startedAtMillis) / 1_000).coerceAtLeast(0)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = run.goal,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "%d:%02d".format(seconds / 60, seconds % 60),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = GeistMono,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                run.lines.takeLast(3).forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = GeistMono,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Steer this subagent…") },
                        singleLine = true,
                        enabled = !run.stopping,
                        shape = MaterialTheme.shapes.medium,
                    )
                    Spacer(Modifier.size(6.dp))
                    androidx.compose.material3.TextButton(
                        onClick = {
                            onSteer(run.id, note)
                            note = ""
                        },
                        enabled = note.isNotBlank() && !run.stopping,
                    ) { Text("Steer") }
                    androidx.compose.material3.TextButton(
                        onClick = { onStop(run.id) },
                        enabled = !run.stopping,
                    ) { Text(if (run.stopping) "Stopping…" else "Stop") }
                }
            }
        }
    }
}

/**
 * Shown above the input bar when the last turn failed on a rate limit that said when it lifts
 * (upstream hermes-agent's actionable error cards). Offers to send the turn again now, or at the
 * reset time while this chat stays open.
 */
@Composable
private fun RateLimitRetryCard(
    retry: RateLimitRetry,
    onRetryNow: () -> Unit,
    onRetryLater: () -> Unit,
    onCancelScheduled: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val clock = remember(retry.retryAtMillis) {
        java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
            .format(java.time.Instant.ofEpochMilli(retry.retryAtMillis).atZone(java.time.ZoneId.systemDefault()))
    }
    androidx.compose.material3.Surface(
        color = scheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = if (retry.scheduled) "Retrying at $clock" else "Rate limit reached",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = GeistMono,
                color = scheme.onSecondaryContainer.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = retry.message,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSecondaryContainer,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (retry.scheduled) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = onCancelScheduled,
                        shape = MaterialTheme.shapes.medium,
                    ) { Text("Cancel retry") }
                } else {
                    androidx.compose.material3.Button(
                        onClick = onRetryLater,
                        shape = MaterialTheme.shapes.medium,
                    ) { Text("Retry at $clock") }
                    Spacer(Modifier.size(8.dp))
                    androidx.compose.material3.OutlinedButton(
                        onClick = onRetryNow,
                        shape = MaterialTheme.shapes.medium,
                    ) { Text("Retry now") }
                }
                Spacer(Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun ClarificationCard(
    request: ClarificationRequest,
    onAnswer: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var freeText by remember(request.question) { mutableStateOf("") }
    androidx.compose.material3.Surface(
        color = scheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = "Jeeves needs a quick answer",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = GeistMono,
                color = scheme.onPrimaryContainer.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = request.question,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(10.dp))
            request.choices.forEach { choice ->
                androidx.compose.material3.OutlinedButton(
                    onClick = { onAnswer(choice) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(choice, modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.OutlinedTextField(
                    value = freeText,
                    onValueChange = { freeText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(if (request.choices.isEmpty()) "Type your answer…" else "Or type another answer…")
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.size(8.dp))
                androidx.compose.material3.Button(
                    onClick = {
                        if (freeText.isNotBlank()) {
                            onAnswer(freeText)
                            freeText = ""
                        }
                    },
                    enabled = freeText.isNotBlank(),
                    shape = MaterialTheme.shapes.medium,
                ) { Text("Send") }
            }
        }
    }
}

/**
 * Compact, collapsible checklist showing the agent's live `todo` plan so the
 * user can track progress. Driven by [ChatUiState.todos] (backed by TodoStore).
 */
@Composable
private fun TodoPanel(todos: List<TodoItem>) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(true) }
    val done = todos.count { it.status == "completed" }
    androidx.compose.material3.Surface(
        color = scheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            ) {
                Text(
                    "PLAN",
                    fontFamily = GeistMono,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "$done/${todos.size}",
                    fontFamily = GeistMono,
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    todos.forEach { item -> TodoRow(item) }
                }
            }
        }
    }
}

@Composable
private fun TodoRow(item: TodoItem) {
    val scheme = MaterialTheme.colorScheme
    val (glyph, color) = when (item.status) {
        "completed" -> "✓" to scheme.tertiary
        "in_progress" -> "▸" to scheme.primary
        "cancelled" -> "✗" to scheme.onSurfaceVariant.copy(alpha = 0.5f)
        else -> "○" to scheme.onSurfaceVariant
    }
    val dim = item.status == "completed" || item.status == "cancelled"
    Row(verticalAlignment = Alignment.Top) {
        Text(glyph, fontFamily = GeistMono, fontSize = 13.sp, color = color)
        Spacer(Modifier.size(8.dp))
        Text(
            item.content,
            style = MaterialTheme.typography.bodyMedium,
            color = if (dim) scheme.onSurfaceVariant.copy(alpha = 0.6f) else scheme.onSurface,
        )
    }
}

@Composable
private fun EmptyChatState(
    onPromptSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prompts = listOf(
        QuickPrompt(Icons.Outlined.Today, "Plan my day", "Help me plan my day"),
        QuickPrompt(Icons.Outlined.Description, "Create a note", "Create a note for me"),
        QuickPrompt(Icons.Outlined.Public, "Look something up", "Look something up for me"),
    )
    Column(
        modifier = modifier.padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        prompts.forEach { prompt ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onPromptSelected(prompt.prompt) }
                    .padding(horizontal = 10.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = prompt.icon,
                    contentDescription = null,
                    modifier = Modifier.size(25.dp),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.size(18.dp))
                Text(
                    text = prompt.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

private data class QuickPrompt(
    val icon: ImageVector,
    val label: String,
    val prompt: String,
)
@Composable
private fun rememberDrawerState(open: Boolean): androidx.compose.material3.DrawerState {
    val state = androidx.compose.material3.rememberDrawerState(
        initialValue = if (open) androidx.compose.material3.DrawerValue.Open
        else androidx.compose.material3.DrawerValue.Closed,
    )
    LaunchedEffect(open) {
        if (open) state.open() else state.close()
    }
    return state
}

// ── Terminal panel ───────────────────────────────────────────────────

@Composable
private fun TerminalPanel() {
    val scheme = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val entryPoint = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            com.hermes.agent.ui.terminal.TerminalEntryPoint::class.java,
        )
    }
    val runner = remember { entryPoint.termuxCommandRunner() }
    val settings = remember { entryPoint.settingsRepository() }
    // null = not yet known. Seed from the persisted flag for an immediate correct
    // UI, then re-verify by probing Termux for the `hermes` CLI in the background.
    var hermesInstalled by remember { mutableStateOf<Boolean?>(null) }
    var probing by remember { mutableStateOf(false) }

    // Tri-state probe: only a definitive answer updates state + the persisted
    // flag. A timeout / plugin error / missing permission is INCONCLUSIVE and
    // must not clobber a previous "installed" verdict (that's why the install
    // button used to reappear even after a successful install).
    suspend fun probeHermes() {
        if (probing || !runner.isTermuxInstalled()) return
        probing = true
        val result = runner.run(
            HermesCliProbe.COMMAND,
            timeoutMs = HermesCliProbe.TIMEOUT_MS,
        )
        when {
            result.contains(HermesCliProbe.PRESENT) -> {
                hermesInstalled = true
                settings.setTermuxHermesInstalled(true)
            }
            result.contains(HermesCliProbe.ABSENT) -> {
                hermesInstalled = false
                settings.setTermuxHermesInstalled(false)
            }
            else -> Unit // inconclusive — keep the previous verdict
        }
        probing = false
    }

    LaunchedEffect(Unit) {
        hermesInstalled = settings.current().termuxHermesInstalled
        val permGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, runner.runCommandPermission,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (permGranted) probeHermes()
    }
    fun toast(msg: String) =
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()

    fun doLaunch(command: String) {
        runner.launchSession(command)?.let { toast(it) }
    }

    // Pending action while the RUN_COMMAND permission dialog is up:
    // a command to launch, or "" meaning re-run the install probe.
    var pendingCommand by remember { mutableStateOf<String?>(null) }
    val permLauncher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val cmd = pendingCommand
        pendingCommand = null
        when {
            cmd == null -> Unit
            !granted -> toast("Termux permission denied. Grant \"Run commands in Termux\" to continue.")
            cmd.isEmpty() -> scope.launch { probeHermes() }
            else -> doLaunch(cmd)
        }
    }

    fun checkInstallation() {
        if (!runner.isTermuxInstalled()) {
            toast("Termux not found. Install Termux from F-Droid (not the Play Store build).")
            return
        }
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, runner.runCommandPermission,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            scope.launch { probeHermes() }
        } else {
            pendingCommand = "" // sentinel: probe after grant
            permLauncher.launch(runner.runCommandPermission)
        }
    }

    fun launchInTermux(command: String) {
        if (!runner.isTermuxInstalled()) {
            toast("Termux not found. Install Termux from F-Droid (not the Play Store build).")
            return
        }
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, runner.runCommandPermission,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            doLaunch(command)
        } else {
            pendingCommand = command
            permLauncher.launch(runner.runCommandPermission)
        }
    }

    fun installHermes() {
        scope.launch {
            val script = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    context.assets.open("install-hermes-termux.sh")
                        .bufferedReader().use { it.readText() }
                }.getOrNull()
            }
            if (script == null) toast("Couldn't read installer script.")
            else launchInTermux(script)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulsingDot(color = scheme.tertiary, size = 6.dp)
            Spacer(Modifier.size(8.dp))
            Text(
                "Termux bridge",
                fontFamily = GeistMono,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Run the full Hermes Agent in a real Linux environment via the Termux app. " +
                "Install once, then start it — each action opens a Termux session you can watch.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        // Installation status: verified by probing Termux for the hermes CLI.
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (statusText, statusColor) = when {
                probing -> "Hermes CLI: checking…" to scheme.onSurfaceVariant
                hermesInstalled == true -> "Hermes CLI: installed ✓" to scheme.tertiary
                hermesInstalled == false -> "Hermes CLI: not installed" to scheme.onSurfaceVariant
                else -> "Hermes CLI: unknown" to scheme.onSurfaceVariant
            }
            Text(
                statusText,
                fontFamily = GeistMono,
                fontSize = 12.sp,
                color = statusColor,
            )
            Spacer(Modifier.weight(1f))
            if (!probing) {
                Text(
                    "Check",
                    fontFamily = GeistMono,
                    fontSize = 12.sp,
                    color = scheme.primary,
                    modifier = Modifier
                        .clickable { checkInstallation() }
                        .padding(4.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        // The installer button disappears once the Hermes CLI is verified
        // installed; a "Reinstall" affordance remains at the bottom.
        if (hermesInstalled != true) {
            androidx.compose.material3.Button(
                onClick = { installHermes() },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) { Text("Install Hermes in Termux") }
            Spacer(Modifier.height(10.dp))
        }
        androidx.compose.material3.OutlinedButton(
            onClick = { launchInTermux("hermes; echo; read -p 'press enter to close…' _") },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) { Text("Run hermes") }
        Spacer(Modifier.height(10.dp))
        androidx.compose.material3.OutlinedButton(
            onClick = { launchInTermux("echo 'Termux ready.'; bash") },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) { Text("Open Termux shell") }
        Spacer(Modifier.weight(1f))
        if (hermesInstalled == true) {
            Text(
                "Hermes CLI detected · Reinstall",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = GeistMono,
                color = scheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable { installHermes() }
                    .padding(vertical = 4.dp),
            )
        }
        Text(
            "Requires Termux (F-Droid) with allow-external-apps=true in ~/.termux/termux.properties.",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = GeistMono,
            color = scheme.outline,
        )
    }
}


/** Follow-ups typed during a reply, in send order. Paused after Stop or a failed turn. */
@Composable
private fun QueuedMessagesCard(
    queued: List<QueuedMessage>,
    paused: Boolean,
    onRemove: (String) -> Unit,
    onSendNow: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (paused) "Queued — paused" else "Queued — sends after this reply",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (paused) {
                    TextButton(onClick = onSendNow) { Text("Send queued") }
                }
            }
            queued.forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = q.text,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onRemove(q.id) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove queued message", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * Voice chat over a chat: a see-through layer over the whole chat, so the conversation stays
 * visible underneath and fills in as each spoken turn and reply is saved. In the middle, a large
 * [ThinkingOrb]: breathing while it listens, working its puzzle while it thinks, and in the
 * speaking colour while it talks. Below it, what is being heard or said, then Interrupt / End.
 * The layer takes the taps, so nothing in the chat below is pressed by accident.
 */
@Composable
private fun VoiceChatOverlay(
    controller: com.hermes.agent.ui.voice.TalkSessionController,
    onEnd: () -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val transcript by controller.transcript.collectAsStateWithLifecycle()
    val reply by controller.assistantReply.collectAsStateWithLifecycle()
    val isBt by controller.isBluetoothConnected.collectAsStateWithLifecycle()
    val error by controller.error.collectAsStateWithLifecycle()
    val micLevel by controller.micLevel.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val (label, orbColor) = when (state) {
        com.hermes.agent.ui.voice.TalkState.IDLE -> "Starting…" to scheme.outline
        com.hermes.agent.ui.voice.TalkState.LISTENING -> "Listening" to scheme.primary
        com.hermes.agent.ui.voice.TalkState.THINKING -> "Thinking" to scheme.tertiary
        com.hermes.agent.ui.voice.TalkState.SPEAKING -> "Speaking · talk to interrupt" to scheme.secondary
    }
    // What is being heard while listening, else what is being said.
    val live = when {
        state == com.hermes.agent.ui.voice.TalkState.LISTENING && transcript.isNotBlank() -> "“$transcript”"
        state != com.hermes.agent.ui.voice.TalkState.LISTENING && reply.isNotBlank() -> reply
        else -> null
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background.copy(alpha = 0.78f))
            // Swallow taps so the chat below cannot be pressed through the layer.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(1f))
            // One sphere throughout, the same size in a fixed frame so nothing jumps between states:
            // its dots rippling with the voice while listening, working its puzzle while thinking.
            Box(
                modifier = Modifier.size(260.dp).semantics { contentDescription = "Voice chat: $label" },
                contentAlignment = Alignment.Center,
            ) {
                if (state == com.hermes.agent.ui.voice.TalkState.LISTENING || state == com.hermes.agent.ui.voice.TalkState.IDLE) {
                    com.hermes.agent.ui.voice.ListeningOrb(level = micLevel, color = orbColor, diameter = 220.dp)
                } else {
                    com.hermes.agent.ui.chat.components.ThinkingOrb(diameter = 220.dp, color = orbColor, alwaysAnimate = true)
                }
            }
            Spacer(modifier = Modifier.height(28.dp))
            Text(label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = orbColor)
            Spacer(modifier = Modifier.height(12.dp))
            // Fixed height, so the orb does not jump as the line appears and goes.
            Box(modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp), contentAlignment = Alignment.TopCenter) {
                live?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        color = scheme.onBackground,
                    )
                }
            }
            if (isBt) Text("Bluetooth headset", style = MaterialTheme.typography.bodySmall, color = scheme.outline)
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error, textAlign = TextAlign.Center) }
            Spacer(modifier = Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state == com.hermes.agent.ui.voice.TalkState.SPEAKING) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { controller.triggerBargeIn() },
                        modifier = Modifier.weight(1f).height(52.dp),
                    ) { Text("Interrupt") }
                }
                androidx.compose.material3.Button(
                    onClick = onEnd,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = scheme.error),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(androidx.compose.material.icons.Icons.Default.CallEnd, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("End voice chat")
                }
            }
        }
    }
}

internal enum class AutoScrollAction { NONE, JUMP, ANIMATE }

internal fun nextAutoScrollAction(
    hasScrolledInitial: Boolean,
    stickToBottom: Boolean,
    searchOpen: Boolean,
    itemCount: Int,
    isNearBottom: Boolean,
    reduceMotion: Boolean,
): AutoScrollAction {
    if (itemCount <= 0 || searchOpen) return AutoScrollAction.NONE
    if (!hasScrolledInitial) return AutoScrollAction.JUMP
    if (!stickToBottom || !isNearBottom) return AutoScrollAction.NONE
    return if (reduceMotion) AutoScrollAction.JUMP else AutoScrollAction.ANIMATE
}
