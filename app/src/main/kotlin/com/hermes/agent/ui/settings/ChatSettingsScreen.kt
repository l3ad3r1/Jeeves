package com.hermes.agent.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hermes.agent.ui.chat.ChatDisplay

/**
 * Settings → Chat: how every chat looks and behaves. A single chat's prompt, temperature, reply
 * length and history budget are set from that chat's own ⋮ → Options instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chat") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Navigate back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionHeader(text = "Replies")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrefToggle(
                        ChatDisplay.Pref.STICK_TO_BOTTOM,
                        "Stick to bottom",
                        "Follow a reply as it comes in. Turn off to stay where you scrolled while Jeeves writes.",
                    )
                    PrefToggle(
                        ChatDisplay.Pref.SHOW_THINKING,
                        "Show thinking",
                        "Show the \"Thought for …\" chip above replies where the model worked something out first. " +
                            "Tap the chip to read it.",
                    )
                    PrefToggle(
                        ChatDisplay.Pref.READ_REPLIES_ALOUD,
                        "Read replies aloud",
                        "Speak each reply as it comes in. Voice chat always speaks, and Jeeves can still " +
                            "speak when it decides to.",
                    )
                    ToggleRow(
                        title = "Show tool call details",
                        subtitle = "See what Jeeves does mid-reply (web search, calendar, etc.) " +
                            "instead of just the final answer.",
                        checked = settings.showToolCalls,
                        onCheckedChange = viewModel::setShowToolCalls,
                    )
                }
            }

            SectionHeader(text = "Motion & feedback")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrefToggle(
                        ChatDisplay.Pref.HAPTICS,
                        "Haptic feedback",
                        "A light buzz when you tap a message and when a reply finishes.",
                    )
                    PrefToggle(
                        ChatDisplay.Pref.REDUCE_MOTION,
                        "Reduce motion",
                        "No sliding or animated scrolling in chats: message actions appear at once and the list jumps " +
                            "to new replies.",
                    )
                }
            }

            InfoNote(
                "Settings for one chat",
                "Open a chat, then ⋮ → Options to give it its own instructions, temperature, reply length " +
                    "and how much of the conversation is sent with each message.",
            )
        }
    }
}

@Composable
private fun PrefToggle(pref: ChatDisplay.Pref, title: String, subtitle: String) {
    val context = LocalContext.current
    ToggleRow(
        title = title,
        subtitle = subtitle,
        checked = ChatDisplay.state(pref),
        onCheckedChange = { ChatDisplay.set(context, pref, it) },
    )
}
