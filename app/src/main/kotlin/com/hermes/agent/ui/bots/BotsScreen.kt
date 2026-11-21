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


/** Inside one bot's own tab: a regular chat thread, its PC jobs, and PC-wide approvals. */
private enum class BotDetailTab(val label: String) { CHAT("Chat"), JOBS("Scheduled Jobs"), APPROVALS("Approvals") }

/**
 * Top-level layout: Dashboard first, then one tab per bot — mirroring the desktop app's
 * bot list. Each bot's own tab nests Chat, Scheduled Jobs and Approvals; long-pressing a bot's tab
 * opens its menu (open chat, remove).
 */
@Composable
fun BotsScreen(
    onBack: () -> Unit,
    onOpenConnections: () -> Unit,
    viewModel: BotsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showDashboard by rememberSaveable { mutableStateOf(true) }
    var detailTab by rememberSaveable { mutableStateOf(BotDetailTab.CHAT) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showRenameChief by remember { mutableStateOf(false) }
    var noticeDismissed by rememberSaveable { mutableStateOf(false) }
    val pendingConfirmation by viewModel.pendingToolConfirmation.collectAsStateWithLifecycle()

    pendingConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.submitToolConfirmation(pending.id, false) },
            title = { Text("Approve Action") },
            text = {
                Column {
                    Text("This bot wants to run: ${pending.call.name}", fontWeight = FontWeight.Bold)
                    Text(
                        pending.call.arguments.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.submitToolConfirmation(pending.id, true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { viewModel.submitToolConfirmation(pending.id, false) }) { Text("Deny") } },
        )
    }

    // The tabs show who is online, so keep that fresh while the screen is up. Cancelled with the
    // composition, so nothing polls once the user has left.
    LaunchedEffect(Unit) {
        viewModel.refreshDashboard()
        while (true) {
            delay(AVAILABILITY_POLL_MS)
            viewModel.refreshDashboard(quiet = true)
        }
    }
    val hourOfDay = rememberHourOfDay()

    if (showAddDialog) {
        AddBotDialog(
            onDismiss = { showAddDialog = false },
            onAddDesktop = { name -> viewModel.addDesktopBot(name); showDashboard = false },
            onAddLocal = { name, prompt, chief -> viewModel.addLocalBot(name, prompt, chief); showDashboard = false },
        )
    }

    if (showRenameChief) {
        RenameChiefDialog(
            current = state.chiefName,
            onDismiss = { showRenameChief = false },
            onSave = { name -> viewModel.renameChief(name) },
        )
    }

    Scaffold(
        topBar = {
            SlimTopBar(
                title = "Bots",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add a bot")
                    }
                    IconButton(
                        onClick = {
                            if (showDashboard) viewModel.refreshDashboard() else viewModel.refresh()
                            viewModel.refreshRedditDrafts()
                        },
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
        // safeDrawing rather than the default systemBars: it folds the keyboard into the same
        // inset, so the composer rises above it. In landscape the IME is tall enough to cover
        // the composer completely, leaving no way to send. Using the one inset also avoids the
        // double-counting an extra imePadding() inside the content would cause.
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            if (!state.configured && !noticeDismissed) {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Box(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(16.dp).padding(end = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("The PC gateway is not set up yet.", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Add its URL and API key, then come back here. Local bots work without it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onOpenConnections) { Text("Open Connections") }
                        }
                        IconButton(
                            onClick = { noticeDismissed = true },
                            modifier = Modifier.align(Alignment.TopEnd),
                        ) {
                            Icon(Icons.Outlined.Cancel, contentDescription = "Dismiss", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            val selectedBotIndex = state.bots.indexOfFirst { it.id == state.selected }
            val selectedTabIndex = if (showDashboard) 0 else (selectedBotIndex + 1).coerceAtLeast(0)
            ScrollableTabRow(
                selectedTabIndex = selectedTabIndex,
                // The default indicator indexes tabPositions[selectedTabIndex] and crashes for a
                // frame when a bot is added (index one past the tabs measured so far).
                indicator = { positions ->
                    if (selectedTabIndex < positions.size) {
                        TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(positions[selectedTabIndex]))
                    }
                },
            ) {
                Tab(
                    selected = showDashboard,
                    onClick = { showDashboard = true; viewModel.refreshDashboard() },
                    text = { Text("Dashboard") },
                )
                state.bots.forEach { bot ->
                    BotTab(
                        bot = bot,
                        selected = !showDashboard && bot.id == state.selected,
                        online = state.online[bot.id],
                        thinking = state.sending && bot.id == state.selected,
                        hourOfDay = hourOfDay,
                        onSelect = {
                            showDashboard = false
                            viewModel.select(bot.id)
                        },
                        onOpenChat = {
                            showDashboard = false
                            viewModel.select(bot.id)
                            detailTab = BotDetailTab.CHAT
                        },
                        onRemove = { viewModel.removeBot(bot.id) },
                        onRename = { showRenameChief = true },
                    )
                }
            }

            if (showDashboard) {
                DashboardTab(entries = state.dashboard, loading = state.dashboardLoading)
            } else {
                val bot = state.bots.getOrNull(selectedBotIndex)
                if (bot != null) {
                    state.error?.let { message ->
                        Text(
                            message,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    TabRow(selectedTabIndex = detailTab.ordinal) {
                        Tab(
                            selected = detailTab == BotDetailTab.CHAT,
                            onClick = { detailTab = BotDetailTab.CHAT },
                            text = { Text(BotDetailTab.CHAT.label) },
                        )
                        Tab(
                            selected = detailTab == BotDetailTab.JOBS,
                            onClick = { detailTab = BotDetailTab.JOBS },
                            text = { Text(if (bot.isLocal) BotDetailTab.JOBS.label else "${BotDetailTab.JOBS.label} (${state.jobs.size})") },
                        )
                        Tab(
                            selected = detailTab == BotDetailTab.APPROVALS,
                            onClick = { detailTab = BotDetailTab.APPROVALS },
                            text = {
                                Text(
                                    if (!bot.isLocal && state.redditDrafts.isNotEmpty()) "${BotDetailTab.APPROVALS.label} (${state.redditDrafts.size})"
                                    else BotDetailTab.APPROVALS.label,
                                )
                            },
                        )
                    }

                    when (detailTab) {
                        BotDetailTab.CHAT -> ChatTab(
                            bot = bot,
                            turns = state.turns,
                            sending = state.sending,
                            isListening = state.isListening,
                            voiceChatActive = state.voiceChatActive,
                            inputPrefill = state.inputPrefill,
                            reasoningEffort = state.reasoningEffort,
                            pcOnline = state.configured && state.chiefPcOnline != false,
                            onSend = viewModel::send,
                            onCancel = viewModel::cancel,
                            onMicToggle = viewModel::toggleVoiceInput,
                            onVoiceChatToggle = viewModel::toggleVoiceChat,
                            onReasoningEffortChange = viewModel::setReasoningEffort,
                            onLeave = viewModel::stopVoice,
                            threads = state.threads,
                            onNewThread = viewModel::newThread,
                            onOpenThread = viewModel::openThread,
                            onDeleteThread = viewModel::deleteThread,
                        )
                        BotDetailTab.JOBS -> JobsTab(
                            jobs = state.jobs,
                            loading = state.loading,
                            isLocal = bot.isLocal,
                            configured = state.configured,
                            busyJobId = state.busyJobId,
                            onAction = { job, action -> viewModel.act(job, action) },
                        )
                        BotDetailTab.APPROVALS -> ApprovalsTab(
                            isLocal = bot.isLocal,
                            drafts = state.redditDrafts,
                            busyCode = state.busyRedditCode,
                            message = state.redditMessage,
                            onApprove = { draftItem, useRewrite -> viewModel.approveRedditDraft(draftItem, useRewrite) },
                            onSkip = { draftItem -> viewModel.skipRedditDraft(draftItem) },
                        )
                    }
                }
            }
        }
    }
}

private const val BOT_MANAGER_PROMPT =
    "You are this phone's bot manager: you help the user set up and organize the bots on it. " +
        "When they ask for a new bot, agree its purpose, then create it with the manage_bots tool " +
        "(action='create', a short name, and a focused system prompt). Use action='list' to review " +
        "the bots that exist and action='remove' to clean up ones they no longer want. " +
        "Only act when the user asks."

/**
 * One bot's tab: just its Bloub, with a badge — L for a bot on this phone, D for one on the PC, C
 * for the Chief of Bots, which is both — that is green while the bot is available and red while it
 * is not. Tap to open it, long-press for its menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotTab(
    bot: BotChip,
    selected: Boolean,
    online: Boolean?,
    thinking: Boolean,
    hourOfDay: Int,
    onSelect: () -> Unit,
    onOpenChat: () -> Unit,
    onRemove: () -> Unit,
    onRename: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    // A quick wink when the tab is tapped, so the Bloub acknowledges it.
    var winking by remember { mutableStateOf(false) }
    LaunchedEffect(winking) {
        if (winking) {
            delay(WINK_MS)
            winking = false
        }
    }
    val face = botFace(hourOfDay, bot.id, thinking, online).let { resting ->
        if (winking && !thinking) resting.copy(state = StateId.WINK) else resting
    }
    val kind = when (bot.kind) {
        BotKind.LOCAL -> "on-device"
        BotKind.DESKTOP -> "PC"
        BotKind.HYBRID -> "hybrid phone and PC"
    }
    val availability = when (online) {
        true -> "online"
        false -> "offline"
        null -> "checking"
    }

    Box {
        // No padding on this box: the badge below is placed against its corner, and the whole
        // box — badge included — is what a tap lands on.
        Box(
            modifier = Modifier
                .heightIn(min = TAB_MIN_HEIGHT)
                .widthIn(min = TAB_MIN_WIDTH)
                .combinedClickable(
                    role = Role.Tab,
                    onClick = {
                        winking = true
                        onSelect()
                    },
                    onLongClick = { menuOpen = true },
                )
                // The name is not drawn, so the tab has to say who it is to a screen reader.
                .semantics { contentDescription = "${bot.label}, $kind bot, $availability" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .alpha(if (selected) 1f else 0.65f),
            ) {
                BotAvatar(bot, size = TAB_BLOUB_SIZE, face = face)
            }
            TypeBadge(
                letter = when (bot.kind) {
                    BotKind.LOCAL -> "L"
                    BotKind.DESKTOP -> "D"
                    BotKind.HYBRID -> "C"
                },
                online = online,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text("Open ${bot.label} chat") }, onClick = { menuOpen = false; onOpenChat() })
            // Only the Chief has a name of its own to change; the others are called what they are.
            if (bot.isHybrid) {
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; onRename() })
            }
            if (bot.id != BotProfileStore.DEFAULT) {
                DropdownMenuItem(text = { Text("Remove bot") }, onClick = { menuOpen = false; onRemove() })
            }
        }
    }
}

/**
 * The small corner mark on a tab: L for a bot on this phone, D for one on the PC, C for the Chief
 * of Bots. Green when it can answer, red when it cannot, grey until the first check has finished.
 */
@Composable
private fun TypeBadge(letter: String, online: Boolean?, modifier: Modifier = Modifier) {
    val fill = when (online) {
        true -> Color(0xFF3DDC84)
        false -> Color(0xFFFF5252)
        null -> Color(0xFF9E9E9E)
    }
    Box(
        modifier = modifier.size(BADGE_SIZE).clip(CircleShape).background(fill),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter,
            // Dark on all three fills: it is the one ink that stays readable on each of them.
            color = Color(0xFF0A0A0C),
            // The line box has to be exactly as tall as the glyph and trimmed on both sides.
            // Left to the theme's body style (a 24sp line) the 10sp letter sat inside a box
            // taller than the badge, which is why it came out off-centre.
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                // Letter-spacing is added after every glyph, the last one included, so any of it
                // shifts a lone centred letter off to one side.
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
            ),
        )
    }
}

/** A bot's own shape and color, drawn as its avatar, wearing [face]. */
@Composable
private fun BotAvatar(bot: BotChip, size: androidx.compose.ui.unit.Dp, face: BotFace) {
    BloubBot(
        state = face.state,
        size = size,
        shape = bot.shape,
        expression = face.expression,
        ink = Color(bot.color.argb),
        paper = MaterialTheme.colorScheme.background,
        // Each Bloub turns once as it appears — when the screen opens, or a bot is added.
        arrival = true,
        label = null,
    )
}

/** The local hour, kept current so a bot's mood changes as the day does. */
@Composable
private fun rememberHourOfDay(): Int {
    var hour by remember { mutableIntStateOf(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(HOUR_CHECK_MS)
            hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        }
    }
    return hour
}

/** The Bloub is the whole tab now, so it is drawn large; its ball is about 0.63 of this. */
private val TAB_BLOUB_SIZE = 64.dp
private val TAB_MIN_HEIGHT = 76.dp
private val TAB_MIN_WIDTH = 80.dp
private val BADGE_SIZE = 18.dp

private const val AVAILABILITY_POLL_MS = 45_000L
private const val HOUR_CHECK_MS = 60_000L
private const val WINK_MS = 1_200L

@Composable
private fun AddBotDialog(
    onDismiss: () -> Unit,
    onAddDesktop: (String) -> Unit,
    onAddLocal: (name: String, systemPrompt: String, isChiefOfBots: Boolean) -> Unit,
) {
    var isLocal by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var botManager by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a bot") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isLocal, onClick = { isLocal = true }, label = { Text("Local") })
                    FilterChip(selected = !isLocal, onClick = { isLocal = false }, label = { Text("Desktop (PC)") })
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isLocal) {
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("System prompt") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = botManager,
                            onCheckedChange = { checked ->
                                botManager = checked
                                // Offer a sensible persona, but never overwrite one the user typed.
                                if (checked && prompt.isBlank()) prompt = BOT_MANAGER_PROMPT
                            },
                        )
                        // A bot of its own that manages the bots on this phone. The Chief of Bots
                        // does that too, as one of its two sides; this is for a dedicated one.
                        Text("Bot manager — can create and remove bots on this phone", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        "Runs on your phone's own model with this persona — no PC needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "Must match a profile that already exists on the PC gateway.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = {
                    if (isLocal) onAddLocal(name, prompt, botManager) else onAddDesktop(name)
                    onDismiss()
                },
                enabled = name.isNotBlank() && (!isLocal || prompt.isNotBlank()),
            ) { Text("Add") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Names the Chief of Bots. It answers to whatever it is called here. */
@Composable
private fun RenameChiefDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name your Chief of Bots") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(ChiefOfBots.MAX_NAME_LENGTH) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "It answers to this name, on the phone and on the PC. Leave it blank to go back to " +
                        "\"${ChiefOfBots.DEFAULT_NAME}\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            OutlinedButton(onClick = { onSave(name); onDismiss() }) { Text("Save") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
