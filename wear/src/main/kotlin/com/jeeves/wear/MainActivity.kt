package com.jeeves.wear

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.input.RemoteInputIntentHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The watch app: tap the mic, speak, and Jeeves answers on the wrist (read aloud when that's on).
// Speech recognition runs on the watch; the question and answer travel through the phone, which runs the agent.

/** Jeeves is monochrome: white on black, like the phone app. */
private val Accent = Color(0xFFF7F7F7)
private val Muted = Color(0xFFB8B8B8)
private val ErrorRed = Color(0xFFFF6B6B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                var speak by remember { mutableStateOf(Prefs.speak(this@MainActivity)) }
                val scope = rememberCoroutineScope()
                fun send(text: String) {
                    WatchState.question = text; WatchState.reply = ""; WatchState.error = null; WatchState.acked = false; WatchState.busy = true
                    Speaker.reset()
                    scope.launch {
                        if (!Phone.ask(this@MainActivity, text)) { WatchState.busy = false; WatchState.error = getString(R.string.phone_not_connected) }
                    }
                }
                val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
                    val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                        ?: RemoteInput.getResultsFromIntent(r.data ?: Intent())?.getCharSequence("q")?.toString()
                    if (r.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) send(text)
                }
                fun typed() = RemoteInputIntentHelper.createActionRemoteInputIntent().also {
                    RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(RemoteInput.Builder("q").setLabel(getString(R.string.question)).build()))
                }
                fun ask() {
                    val voice = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.ask_prompt, WatchState.name))
                    // Google's recognizer straight away (a Galaxy Watch otherwise asks every time, next to the keyboard).
                    val google = Intent(voice).setPackage("com.google.android.tts")
                    when {
                        google.resolveActivity(packageManager) != null -> listen.launch(google)
                        voice.resolveActivity(packageManager) != null -> listen.launch(voice)
                        else -> listen.launch(typed())
                    }
                }
                LaunchedEffect(Unit) { Phone.loadStatus(this@MainActivity) }
                // Each launch intent once, also when the app was already open (the tile's mic, a typed question).
                LaunchedEffect(launches) {
                    if (intent.getBooleanExtra(EXTRA_LISTEN, false)) { intent.removeExtra(EXTRA_LISTEN); ask() }
                    // `adb shell am start -n com.jeeves.app.debug/com.jeeves.wear.MainActivity --es ask "…"` tests without speaking.
                    intent.getStringExtra(EXTRA_ASK)?.takeIf { it.isNotBlank() }?.let { intent.removeExtra(EXTRA_ASK); send(it) }
                }
                // The phone never answered (Jeeves killed, or the link dropped mid-turn): say so instead of spinning forever.
                // Before the phone confirms it has the question that's a short wait; after, a turn may run minutes.
                LaunchedEffect(WatchState.busy, WatchState.acked, WatchState.question) {
                    if (!WatchState.busy) return@LaunchedEffect
                    delay(if (WatchState.acked) WORKING_MS else UNHEARD_MS)
                    if (WatchState.busy) { WatchState.busy = false; WatchState.error = getString(R.string.no_answer) }
                }
                // Answers that land while the app is closed come as notifications (Wear OS 4+ asks first).
                val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                LaunchedEffect(Unit) {
                    if (android.os.Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                Screen(
                    speak = speak,
                    onSpeak = { speak = it; Prefs.setSpeak(this@MainActivity, it); if (!it) Speaker.reset() },
                    onAsk = { Speaker.reset(); ask() },
                    onType = { Speaker.reset(); listen.launch(typed()) },
                )
            }
        }
    }

    /** Bumped by every launch, so an intent that reaches an open app is acted on too. */
    private var launches by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); launches++ }
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { super.onPause(); visible = false }

    companion object {
        @Volatile var visible = false
        const val EXTRA_LISTEN = "listen"
        const val EXTRA_ASK = "ask"
        /** No word from the phone at all: the message never got there. */
        private const val UNHEARD_MS = 30_000L
        /** The phone has it but went silent: past the compute relay's 190 s attempt plus a retry. */
        private const val WORKING_MS = 420_000L
    }
}

@Composable
private fun Screen(speak: Boolean, onSpeak: (Boolean) -> Unit, onAsk: () -> Unit, onType: () -> Unit) {
    val list = rememberScalingLazyListState()
    Scaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(Modifier.fillMaxWidth(), state = list, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Text(WatchState.name, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(top = 18.dp)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onAsk, modifier = Modifier.size(64.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Accent)) {
                        Icon(Icons.Filled.Mic, stringResource(R.string.ask), tint = Color.Black, modifier = Modifier.size(30.dp))
                    }
                    Button(onClick = onType, modifier = Modifier.size(40.dp), colors = ButtonDefaults.secondaryButtonColors()) {
                        Icon(Icons.Filled.Keyboard, stringResource(R.string.type), modifier = Modifier.size(20.dp))
                    }
                }
            }
            WatchState.question?.let { q -> item { Text(stringResource(R.string.heard, q), fontSize = 12.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp)) } }
            if (WatchState.busy && WatchState.reply.isEmpty()) item { CircularProgressIndicator(indicatorColor = Accent, modifier = Modifier.size(24.dp)) }
            if (WatchState.reply.isNotEmpty()) item { Text(WatchState.reply, fontSize = 14.sp, textAlign = TextAlign.Start, modifier = Modifier.padding(horizontal = 14.dp)) }
            WatchState.error?.let { e -> item { Text(e, fontSize = 12.sp, color = ErrorRed, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp)) } }
            if (WatchState.question == null) WatchState.nextTitle?.let { t ->
                item { Text(stringResource(R.string.next, nextLine(t, WatchState.nextAt)), fontSize = 12.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 16.dp)) }
            }
            item {
                ToggleChip(checked = speak, onCheckedChange = onSpeak, label = { Text(stringResource(R.string.read_aloud), fontSize = 12.sp) },
                    toggleControl = { Switch(checked = speak) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            }
        }
    }
}

fun nextLine(title: String, at: Long) =
    if (at > 0L) "$title · ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at))}"
    else title

/** A finished answer while the app is closed. */
object Notify {
    fun answer(context: Context, text: String) {
        if (text.isBlank()) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("answers", context.getString(R.string.answers_channel), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(1, NotificationCompat.Builder(context, "answers").setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle(WatchState.name)
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build())
    }
}
