package com.hermes.agent.ui.bots

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.hermes.agent.data.local.BotThreads
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.local.LocalBot
import com.hermes.agent.data.local.LocalBotStore
import com.hermes.agent.data.llm.LocalLlmManager
import com.hermes.agent.data.remote.BotProfileStore
import com.hermes.agent.data.remote.ChiefOfBots
import com.hermes.agent.data.remote.GatewayApiClient
import com.hermes.agent.data.remote.GatewayEvent
import com.hermes.agent.data.remote.RedditDraft
import com.hermes.agent.data.remote.RemoteJob
import com.hermes.agent.data.remote.RemoteProfile
import com.hermes.agent.data.voice.VoiceInputEvent
import com.hermes.agent.data.voice.VoiceInputManager
import com.hermes.agent.data.voice.VoiceOutputEvent
import com.hermes.agent.data.voice.VoiceOutputManager
import com.hermes.agent.data.repository.ConversationRepositoryImpl
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.llm.ToolCall
import com.hermes.agent.domain.model.Message
import com.hermes.agent.domain.model.MessageRole
import com.hermes.agent.domain.repository.ChatRepository
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.ui.bloub.BloubBot
import com.hermes.agent.ui.bloub.ColorId
import com.hermes.agent.ui.bloub.ShapeId
import com.hermes.agent.ui.bloub.StateId
import com.hermes.agent.ui.chat.components.ChatInputBar
import com.hermes.agent.ui.components.RemoteJobCard
import com.hermes.agent.ui.components.SlimTopBar
import com.hermes.agent.util.IdGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Named
import java.util.Calendar


/**
 * A bot's chat: the thread, and the same composer as the main chat — pill field, `+` menu, mic
 * (tap for hands-free voice chat, long-press to dictate), model, reasoning effort, send and stop.
 *
 * A PC bot takes text alone and has no effort setting to change, so those two are left out for it
 * rather than shown and silently ignored.
 */
@Composable
internal fun ChatTab(
    bot: BotChip,
    turns: List<BotTurn>,
    sending: Boolean,
    isListening: Boolean,
    voiceChatActive: Boolean,
    inputPrefill: String,
    reasoningEffort: String,
    pcOnline: Boolean,
    onSend: (text: String, attachmentUri: String?, attachmentMimeType: String?) -> Unit,
    onCancel: () -> Unit,
    onMicToggle: () -> Unit,
    onVoiceChatToggle: () -> Unit,
    onReasoningEffortChange: (String) -> Unit,
    onLeave: () -> Unit,
    threads: List<BotThread>,
    onNewThread: () -> Unit,
    onOpenThread: (String) -> Unit,
    onDeleteThread: (String) -> Unit,
) {
    var showHistory by remember { mutableStateOf(false) }
    // The microphone must not stay open behind another tab.
    DisposableEffect(Unit) { onDispose(onLeave) }

    val listState = rememberLazyListState()
    // Open a restored thread at its newest turn, and follow a reply as it streams.
    LaunchedEffect(turns.size, turns.lastOrNull()?.reply) {
        if (turns.isNotEmpty()) listState.animateScrollToItem(turns.lastIndex)
    }
    Column(Modifier.fillMaxSize()) {
        // History and new chat, as the main chat has them.
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { showHistory = true }, enabled = !sending) {
                Icon(Icons.Outlined.History, contentDescription = "Chat history")
            }
            Text(
                threads.firstOrNull { it.current }?.let(::threadLabel) ?: "Chat",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onNewThread, enabled = !sending && turns.isNotEmpty()) {
                Icon(Icons.Filled.Add, contentDescription = "New chat")
            }
        }
        HorizontalDivider()
        if (showHistory) {
            ThreadHistoryDialog(
                threads = threads,
                onOpen = { showHistory = false; onOpenThread(it) },
                onDelete = onDeleteThread,
                onDismiss = { showHistory = false },
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(turns) { index, turn ->
                TurnCard(turn, waiting = sending && index == turns.lastIndex)
            }
        }

        // Outside the list, so the composer stays put however long the thread grows. Keyed on
        // the bot: what was typed for one bot must not follow you to another.
        key(bot.id) {
            ChatInputBar(
                isSending = sending,
                isListening = isListening,
                onSend = { onSend(it, null, null) },
                onCancel = onCancel,
                onMicToggle = onMicToggle,
                onVoiceChatToggle = onVoiceChatToggle,
                prefillText = inputPrefill,
                voiceChatActive = voiceChatActive,
                // An attachment goes to the phone side, so anything with one is offered it.
                onSendWithAttachment = onSend.takeIf { bot.hasPhone },
                reasoningEffort = reasoningEffort,
                onReasoningEffortChange = onReasoningEffortChange.takeIf { bot.hasPhone },
                // Which brain answers by default: a local bot always answers from this phone's model,
                // whatever the main chat is set to use, and the Chief answers on the PC while it can.
                modelName = when {
                    bot.isLocal -> "On-device"
                    bot.isHybrid && !pcOnline -> "On-device"
                    else -> "PC gateway"
                },
                attachmentsEnabled = bot.hasPhone,
                // Who you are talking to lives in the field; the tab shows only a Bloub.
                placeholder = "Talk to ${bot.label}",
            )
        }
    }
}

/** What a thread is called in the list: what it began with, or a plain name for the bot's first. */
private fun threadLabel(thread: BotThread): String = when {
    !BotThreads.isLater(thread.id) -> "Original chat"
    else -> thread.title.ifBlank { NEW_THREAD_TITLE }
}

@Composable
private fun ThreadHistoryDialog(
    threads: List<BotThread>,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val format = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    var confirming by remember { mutableStateOf<BotThread?>(null) }
    confirming?.let { thread ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text("Delete this chat?") },
            text = { Text("“${threadLabel(thread)}” will be removed from this phone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { onDelete(thread.id); confirming = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chat history") },
        text = {
            if (threads.isEmpty()) {
                Text("No chats yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(threads, key = { it.id }) { thread ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clickable { onOpen(thread.id) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                            ) {
                                Text(
                                    threadLabel(thread),
                                    fontWeight = if (thread.current) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    format.format(java.util.Date(thread.updatedAt)) + if (thread.current) " \u00b7 open now" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { confirming = thread }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete ${threadLabel(thread)}")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
internal fun JobsTab(jobs: List<RemoteJob>, loading: Boolean, isLocal: Boolean, configured: Boolean, busyJobId: String?, onAction: (RemoteJob, String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (isLocal) {
            item {
                Text(
                    "Local bots don't have PC jobs. Schedule on-device runs from the global CRON screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (jobs.isEmpty()) {
            item {
                Text(
                    when {
                        loading -> "Loading…"
                        !configured -> "The PC gateway is not set up yet, so this bot's scheduled jobs can't be loaded."
                        else -> "No scheduled bots on this profile."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(jobs, key = { it.id }) { job ->
            RemoteJobCard(job = job, busy = busyJobId == job.id, onAction = { action -> onAction(job, action) })
        }
    }
}

@Composable
internal fun ApprovalsTab(
    isLocal: Boolean,
    drafts: List<RedditDraft>,
    busyCode: String?,
    message: String?,
    onApprove: (RedditDraft, Boolean) -> Unit,
    onSkip: (RedditDraft) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        message?.let { text ->
            item { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (isLocal) {
            item {
                Text(
                    "Nothing is waiting for approval. When this bot wants to run a tool that needs your OK, you'll be asked here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (drafts.isEmpty()) {
            item {
                Text(
                    "No Reddit drafts waiting for approval.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(if (isLocal) emptyList() else drafts, key = { it.code }) { draft ->
            RedditDraftCard(
                draft = draft,
                busy = busyCode == draft.code,
                onApprove = { useRewrite -> onApprove(draft, useRewrite) },
                onSkip = { onSkip(draft) },
            )
        }
    }
}

@Composable
internal fun DashboardTab(entries: List<DashboardEntry>, loading: Boolean) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle("All bots", loading) }
        if (entries.isEmpty() && !loading) {
            item {
                Text(
                    "No bots yet. Tap + to add one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(entries) { entry -> DashboardCard(entry) }
    }
}

@Composable
private fun DashboardCard(entry: DashboardEntry) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(entry.label, fontWeight = FontWeight.SemiBold)
                Text(
                    when (entry.kind) {
                        BotKind.LOCAL -> "Local"
                        BotKind.DESKTOP -> "Desktop"
                        BotKind.HYBRID -> "Hybrid"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(entry.status, style = MaterialTheme.typography.bodyMedium)
            entry.detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, busy: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RedditDraftCard(draft: RedditDraft, busy: Boolean, onApprove: (useRewrite: Boolean) -> Unit, onSkip: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("r/${draft.sub}: ${draft.title}", fontWeight = FontWeight.SemiBold)
            if (draft.score != null) {
                Text(
                    "${draft.critic} score ${draft.score}/10" + (draft.issues?.let { " — $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("Draft (${draft.code}):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(draft.text, style = MaterialTheme.typography.bodyMedium)
            draft.rewrite?.let { rewrite ->
                Text(
                    "Rewrite (${draft.code}-R):",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(rewrite, style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider()
            // Tight enough that Post, Post rewrite and Skip share one row on a phone; if a narrower
            // screen still cannot fit them, the row wraps rather than breaking a label.
            val tight = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { onApprove(false) }, enabled = !busy, contentPadding = tight) { Text("Post", maxLines = 1, softWrap = false) }
                if (draft.rewrite != null) {
                    OutlinedButton(onClick = { onApprove(true) }, enabled = !busy, contentPadding = tight) { Text("Post rewrite", maxLines = 1, softWrap = false) }
                }
                OutlinedButton(onClick = onSkip, enabled = !busy, contentPadding = tight) { Text("Skip", maxLines = 1, softWrap = false) }
            }
        }
    }
}

/** One exchange as two chat bubbles, styled like the main chat: you on the right, the bot on the left. */
@Composable
private fun TurnCard(turn: BotTurn, waiting: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // A stored reply with no question before it has an empty `sent`; there is nothing to bubble.
        if (turn.sent.isNotBlank() || turn.attachment) {
            ChatBubble(turn.sent, fromUser = true, attachment = turn.attachment)
        }
        // A turn that was stopped before it answered has no reply to draw; only the turn being
        // waited on shows the placeholder, or a stopped one would read "…" forever.
        if (turn.reply.isNotBlank() || waiting) {
            ChatBubble(turn.reply.ifBlank { "…" }, fromUser = false, failed = turn.failed)
        }
    }
}

@Composable
private fun ChatBubble(text: String, fromUser: Boolean, failed: Boolean = false, attachment: Boolean = false) {
    val bubbleColor = if (fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val textColor = when {
        failed -> MaterialTheme.colorScheme.error
        fromUser -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (fromUser) Alignment.End else Alignment.Start,
    ) {
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        // The small corner sits on the speaker's side, as in the main chat.
                        bottomEnd = if (fromUser) 4.dp else 16.dp,
                        bottomStart = if (fromUser) 16.dp else 4.dp,
                    ),
                )
                .background(bubbleColor)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column {
                if (attachment) {
                    Text(
                        "Image attached",
                        color = textColor.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(bottom = if (text.isNotBlank()) 4.dp else 0.dp),
                    )
                }
                if (text.isNotBlank()) {
                    SelectionContainer {
                        Text(text, color = textColor, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
