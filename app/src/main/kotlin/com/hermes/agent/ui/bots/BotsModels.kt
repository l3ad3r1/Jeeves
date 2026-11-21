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
 * Namespaces a desktop bot's local copy of its thread, so a PC profile called "Poet" can never
 * collide with a local bot's own conversation.
 */
internal const val DESKTOP_BOT_CONVERSATION_PREFIX = "desktopbot_"

/** What a new thread is called until its first message names it. */
internal const val NEW_THREAD_TITLE = "New chat"

/**
 * Pairs a stored thread back into the turns this screen shows.
 *
 * Room keeps one row per message; a turn is a user message and the reply that follows it.
 * Tool traffic is skipped — the user asked the bot something, not its tools.
 */
internal fun List<Message>.toTurns(): List<BotTurn> {
    val turns = mutableListOf<BotTurn>()
    forEach { message ->
        when (message.role) {
            MessageRole.USER -> turns += BotTurn(message.content, attachment = message.attachmentUri != null)
            MessageRole.ASSISTANT -> {
                val open = turns.lastOrNull()?.takeIf { it.reply.isEmpty() }
                if (open == null) turns += BotTurn("", message.content)
                else turns[turns.lastIndex] = open.copy(reply = message.content)
            }
            else -> Unit
        }
    }
    return turns
}

/** One of a bot's chat threads, for the history list. */
data class BotThread(val id: String, val title: String, val updatedAt: Long, val current: Boolean)

/** One exchange with a bot: what was sent, and what it answered (filled in as it streams). */
data class BotTurn(
    val sent: String,
    val reply: String = "",
    val failed: Boolean = false,
    /** The question carried an image or document. */
    val attachment: Boolean = false,
)

/** Names tried on a gateway that cannot list its bots. */
internal val COMMON_PROFILE_NAMES = listOf("redditbot", "research", "coder", "writer", "assistant")

/** Where a bot runs. */
enum class BotKind {
    /** An on-device persona, answering from this phone's own model. */
    LOCAL,

    /** A profile on the PC gateway. */
    DESKTOP,

    /** The Chief of Bots: the PC's default agent and the phone's own model, in one thread. */
    HYBRID,
}

/** One chip in the bot list. */
data class BotChip(val id: String, val label: String, val kind: BotKind, val shape: ShapeId, val color: ColorId) {
    val isLocal: Boolean get() = kind == BotKind.LOCAL
    val isHybrid: Boolean get() = kind == BotKind.HYBRID

    /** Whether it can take an attachment and be given a reasoning effort: it has a phone side. */
    val hasPhone: Boolean get() = kind != BotKind.DESKTOP
}

/** One bot's roundup for the Dashboard tab: what it's doing, done, or about to do. */
data class DashboardEntry(val label: String, val kind: BotKind, val status: String, val detail: String? = null)

/** The kind of a PC profile: the gateway's `default` agent is the Chief of Bots. */
internal fun kindOfProfile(profile: String) = if (profile == ChiefOfBots.PROFILE) BotKind.HYBRID else BotKind.DESKTOP

/** The message that is sent to the PC failed to start, so the Chief's phone side takes it. */
internal class PcUnreachable(message: String?) : Exception(message)

/**
 * A stable shape/color for a desktop bot, which — unlike a [LocalBot] — has nowhere of its
 * own to persist one. Derived from the profile name so it stays the same across restarts
 * without needing new storage.
 */
internal fun visualFor(name: String): Pair<ShapeId, ColorId> {
    val shapes = ShapeId.entries
    val colors = ColorId.entries
    val h = kotlin.math.abs(name.hashCode())
    return shapes[h % shapes.size] to colors[(h / shapes.size) % colors.size]
}

data class BotsUiState(
    val bots: List<BotChip> = listOf(
        visualFor(BotProfileStore.DEFAULT).let { (shape, color) ->
            BotChip(ChiefOfBots.PROFILE, ChiefOfBots.DEFAULT_NAME, kind = BotKind.HYBRID, shape = shape, color = color)
        },
    ),
    val selected: String = BotProfileStore.DEFAULT,
    val jobs: List<RemoteJob> = emptyList(),
    val loading: Boolean = false,
    val busyJobId: String? = null,
    val sending: Boolean = false,
    /** Turns read back from the bot's stored thread. */
    val stored: List<BotTurn> = emptyList(),
    /**
     * The turn being sent right now. It has to live beside [stored] rather than in it: the
     * reply is only written down once the turn ends, so a stored snapshot taken mid-turn
     * would otherwise blank the reply the user is watching arrive.
     */
    val pending: BotTurn? = null,
    val error: String? = null,
    val configured: Boolean = true,
    // Reddit drafts are PC-wide state, not tied to the selected bot chip.
    val redditDrafts: List<RedditDraft> = emptyList(),
    val busyRedditCode: String? = null,
    val redditMessage: String? = null,
    val dashboard: List<DashboardEntry> = emptyList(),
    val dashboardLoading: Boolean = false,
    /**
     * Whether each bot can answer right now, by bot id. A bot is absent until the first check
     * has finished, which is different from being offline.
     */
    val online: Map<String, Boolean> = emptyMap(),
    /** Text for the composer, from dictation; the composer resets to it whenever it changes. */
    val inputPrefill: String = "",
    /** The microphone is open. */
    val isListening: Boolean = false,
    /** The hands-free listen/answer-aloud loop is running. */
    val voiceChatActive: Boolean = false,
    /** The app-wide reasoning effort, as the main chat's composer shows it. */
    val reasoningEffort: String = "medium",
    /** What the Chief of Bots is called; it answers to this name. */
    val chiefName: String = ChiefOfBots.DEFAULT_NAME,
    /** Whether the Chief's PC side answered its last check; null until the first has finished. */
    val chiefPcOnline: Boolean? = null,
    /** Which thread each bot is showing, where it is not its first. */
    val threadIds: Map<String, String> = emptyMap(),
    /** The selected bot's threads, newest first. */
    val threads: List<BotThread> = emptyList(),
) {
    val selectedLabel: String get() = bots.firstOrNull { it.id == selected }?.label ?: selected
    val selectedIsLocal: Boolean get() = bots.firstOrNull { it.id == selected }?.isLocal == true

    /** What the chat shows: the stored thread, with the in-flight turn laid over its tail. */
    val turns: List<BotTurn> get() = when {
        pending == null -> stored
        // The question has already been stored; only its reply is still on its way.
        stored.lastOrNull()?.sent == pending.sent -> stored.dropLast(1) + pending
        else -> stored + pending
    }
}
