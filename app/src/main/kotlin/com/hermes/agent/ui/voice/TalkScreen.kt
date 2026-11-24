package com.hermes.agent.ui.voice

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun TalkScreen(
    onBack: () -> Unit,
    viewModel: TalkViewModel = hiltViewModel(),
    conversationId: String = java.util.UUID.randomUUID().toString(),
) {
    TalkScreen(
        onBack = onBack,
        controller = viewModel.controller,
        conversationId = conversationId,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TalkScreen(
    onBack: () -> Unit,
    controller: TalkSessionController,
    conversationId: String = java.util.UUID.randomUUID().toString(),
) {
    val isBt by controller.isBluetoothConnected.collectAsStateWithLifecycle()
    val start = rememberTalkStarter { controller.startSession(conversationId) }

    LaunchedEffect(Unit) { start() }

    DisposableEffect(Unit) {
        onDispose {
            controller.stopSession()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Talk Mode") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Exit Talk Mode")
                    }
                },
                actions = {
                    if (isBt) {
                        Icon(
                            imageVector = Icons.Default.Bluetooth,
                            contentDescription = "Bluetooth Headset Connected",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 16.dp),
                        )
                    }
                }
            )
        }
    ) { padding ->
        TalkPanel(
            controller = controller,
            onEnd = {
                controller.stopSession()
                onBack()
            },
            compact = false,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
        )
    }
}

/**
 * Asks for the microphone if needed, then runs [start]. Returns the function to call.
 * Shared by the Talk screen and the voice overlay in a chat.
 */
@Composable
fun rememberTalkStarter(start: () -> Unit): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val micLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) start() }
    return {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.RECORD_AUDIO,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) start() else micLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
    }
}

/**
 * The hands-free conversation itself: state, orb, what was heard and said, interrupt and end.
 * Full size on the Talk screen; [compact] in the voice overlay over a chat, where the chat
 * below already holds the conversation, so only the current turn is shown, briefly.
 */
@Composable
fun TalkPanel(
    controller: TalkSessionController,
    onEnd: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val transcript by controller.transcript.collectAsStateWithLifecycle()
    val reply by controller.assistantReply.collectAsStateWithLifecycle()
    val isBt by controller.isBluetoothConnected.collectAsStateWithLifecycle()
    val error by controller.error.collectAsStateWithLifecycle()

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )

    val stateText = when (state) {
        TalkState.IDLE -> "Standing by"
        TalkState.LISTENING -> "Listening…"
        TalkState.THINKING -> "Thinking…"
        TalkState.SPEAKING -> if (compact) "Speaking · talk to interrupt" else "Jeeves is speaking (talk to interrupt)"
    }
    val stateColor = when (state) {
        TalkState.IDLE -> MaterialTheme.colorScheme.outline
        TalkState.LISTENING -> MaterialTheme.colorScheme.primary
        TalkState.THINKING -> MaterialTheme.colorScheme.tertiary
        TalkState.SPEAKING -> MaterialTheme.colorScheme.secondary
    }
    val orbColor = when (state) {
        TalkState.IDLE -> MaterialTheme.colorScheme.surfaceVariant
        TalkState.LISTENING -> MaterialTheme.colorScheme.primaryContainer
        TalkState.THINKING -> MaterialTheme.colorScheme.tertiaryContainer
        TalkState.SPEAKING -> MaterialTheme.colorScheme.secondaryContainer
    }
    val orbScale = if (state == TalkState.LISTENING || state == TalkState.SPEAKING) pulseScale else 1.0f

    val orb: @Composable () -> Unit = {
        val box = if (compact) 72.dp else 200.dp
        val disc = if (compact) 56.dp else 160.dp
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(box)) {
            Box(
                modifier = Modifier
                    .size(disc)
                    .scale(orbScale)
                    .background(orbColor, CircleShape),
            )
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = null,
                modifier = Modifier.size(if (compact) 28.dp else 64.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }

    val controls: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state == TalkState.SPEAKING) {
                FilledTonalButton(
                    onClick = { controller.triggerBargeIn() },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Interrupt")
                }
            }
            Button(
                onClick = onEnd,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.CallEnd, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(if (compact) "End voice chat" else "End Session")
            }
        }
    }

    if (compact) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                orb()
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stateText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = stateColor)
                    // The live line: what is being heard while listening, else what is being said.
                    val live = when {
                        state == TalkState.LISTENING && transcript.isNotBlank() -> "“$transcript”"
                        state != TalkState.LISTENING && reply.isNotBlank() -> reply
                        else -> null
                    }
                    live?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (isBt) Text("Bluetooth headset", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
            }
            controls()
        }
        return
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stateText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = stateColor)
            if (isBt) {
                Text(
                    text = "Routing audio through Bluetooth headset",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            error?.let {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }

        orb()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (transcript.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                ) {
                    Text(text = "You: $transcript", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                }
            }
            if (reply.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                ) {
                    Text(text = "Jeeves: $reply", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                }
            }
        }

        controls()
    }
}
