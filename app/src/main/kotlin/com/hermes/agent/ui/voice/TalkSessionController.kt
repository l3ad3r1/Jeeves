package com.hermes.agent.ui.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.PowerManager
import com.hermes.agent.data.voice.VoiceOutputEvent
import com.hermes.agent.data.voice.VoiceOutputManager
import com.hermes.agent.domain.agent.ExecutionOrigin
import com.hermes.agent.domain.agent.Orchestrator
import com.hermes.agent.domain.agent.OrchestratorEvent
import com.hermes.agent.domain.model.VoiceTurnContext
import com.hermes.agent.domain.settings.SettingsRepository
import com.hermes.agent.data.agent.VoiceTurn
import com.sassybutler.alarm.SpeechChunks
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class TalkState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
}

/**
 * Controller for continuous hands-free voice conversation (Talk mode).
 *
 * Implements OpenClaw Talk specification (docs/nodes/talk.md):
 * - Continuous native loop: Listen -> Think -> Speak -> Listen ...
 * - Native barge-in: Stops TTS immediately if user interrupts while speaking,
 *   capturing `{ interrupted_at: <iso8601> }` for the next turn.
 * - Bluetooth SCO routing preference when headset is connected.
 * - Transient audio focus acquired per turn, abandoned between turns.
 * - Auto-read TTS for background/normal chat is suppressed while Talk session is active.
 * - Partial wake lock held only during active listening/speaking, never while idle.
 */
@Singleton
class TalkSessionController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val voiceOutputManager: VoiceOutputManager,
    private val orchestrator: com.hermes.agent.domain.agent.Orchestrator,
    private val chatRepository: com.hermes.agent.domain.repository.ChatRepository,
    private val settingsRepository: SettingsRepository,
    /** Warms the turn's context lookups as a session starts (the first one took 13 s cold). */
    private val contextWarmer: com.hermes.agent.data.agent.ContextWarmer? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var turnJob: Job? = null
    private var bargeInJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val vad = VoiceActivityDetector()
    private val recognizer = TalkSpeechRecognizer(context)

    private val _state = MutableStateFlow(TalkState.IDLE)
    val state = _state.asStateFlow()

    /** The user's voice level while listening, 0 (silence) to 1 (loud); 0 at other times. Drives the listening orb. */
    private val _micLevel = MutableStateFlow(0f)
    val micLevel = _micLevel.asStateFlow()

    private val _transcript = MutableStateFlow("")
    val transcript = _transcript.asStateFlow()

    private val _assistantReply = MutableStateFlow("")
    val assistantReply = _assistantReply.asStateFlow()

    private val _isBluetoothConnected = MutableStateFlow(false)
    val isBluetoothConnected = _isBluetoothConnected.asStateFlow()

    /** Surfaced to the Talk screen when a session ends for a reason the user should see. */
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private var activeConversationId = UUID.randomUUID().toString()
    private var lastInterruptionTimestamp: String? = null

    /** Rotates the reserve lines across turns, so the same acknowledgement is not said every time. */
    private var reserveTurn = 0

    /** The chat the running session writes into; null while idle. Lets a chat show its own session. */
    private val _conversation = MutableStateFlow<String?>(null)
    val conversation = _conversation.asStateFlow()

    companion object {
        @Volatile
        var isTalkActive: Boolean = false
            private set

        private const val VAD_SAMPLE_RATE = 16_000
        private const val VAD_FRAME_SAMPLES = 512

        /**
         * Consecutive frames above the echo threshold before playback is cut. A frame is a ~32 ms
         * read plus a 30 ms pause, so this is ~350 ms of sustained speech: a cough or a click, or
         * a burst of the assistant's own voice through the speaker, does not interrupt it.
         */
        private const val SPEECH_FRAMES_TO_TRIGGER = 6

        /** Frames (~60 ms each with the read pause) measured at the start of playback as its echo. */
        private const val CALIBRATION_FRAMES = 8

        /** The user must be this many times louder than Jeeves's echo to interrupt. */
        private const val ECHO_MARGIN = 2.5

        /** Never interrupt below this RMS, whatever the echo measured. */
        private const val MIN_BARGE_IN_RMS = 800.0

        /** Spoken thoughts per answer at most: enough to feel present, not a running commentary. */
        private const val MAX_THOUGHTS = 2

        /** Quiet this long while still working, and a reserve "still on it" line is said. */
        private const val SILENCE_MS = 6_000L

        /** Reserve "still on it" lines per answer at most. */
        private const val MAX_RESERVE = 3
    }

    /** This session's hold on [com.hermes.agent.data.agent.VoiceSession], while it runs. */
    @Volatile private var voiceHold: com.hermes.agent.data.agent.VoiceSession.Hold? = null

    fun startSession(conversationId: String = UUID.randomUUID().toString()) {
        android.util.Log.i("TalkMode", "startSession($conversationId), state=${_state.value}")
        if (_state.value != TalkState.IDLE) return
        activeConversationId = conversationId
        _conversation.value = conversationId
        isTalkActive = true
        voiceHold?.close()
        voiceHold = com.hermes.agent.data.agent.VoiceSession.open()
        contextWarmer?.warm()

        setupAudioRouting()
        acquireWakeLock()

        _transcript.value = ""
        _assistantReply.value = ""
        _error.value = null
        _state.value = TalkState.LISTENING

        startListeningTurn()
    }

    fun stopSession() {
        android.util.Log.i("TalkMode", "stopSession (was ${_state.value} for ${_conversation.value})")
        turnJob?.cancel()
        bargeInJob?.cancel()
        recognizer.stop()
        recognizer.release()
        voiceOutputManager.stop()

        releaseAudioRouting()
        releaseWakeLock()

        _state.value = TalkState.IDLE
        _conversation.value = null
        isTalkActive = false
        voiceHold?.close()
        voiceHold = null
    }

    fun onUserSpoke(text: String) {
        if (_state.value != TalkState.LISTENING || text.isBlank()) return
        _transcript.value = text
        submitUserTurn(text)
    }

    private fun startListeningTurn() {
        turnJob?.cancel()
        bargeInJob?.cancel()
        _state.value = TalkState.LISTENING
        requestAudioFocus()

        if (!recognizer.isAvailable) {
            Timber.tag("TalkMode").w("No speech recogniser on this device — ending Talk session")
            android.util.Log.w("TalkMode", "no speech recognizer on this device: ending Talk session")
            _error.value = "Speech recognition is unavailable on this device."
            stopSession()
            return
        }

        _transcript.value = ""
        recognizer.start(
            onSpeechStarted = { Timber.tag("TalkMode").d("User started speaking") },
            onPartial = { _transcript.value = it },
            // RMS dB from the recogniser, about -2 (silence) to 10 (loud speech), mapped to 0..1.
            onLevel = { db -> _micLevel.value = ((db + 2f) / 12f).coerceIn(0f, 1f) },
            onFinalTranscript = { text ->
                if (text.isNullOrBlank()) {
                    // Silence or an unintelligible turn: keep the session alive and
                    // listen again rather than ending it, matching OpenClaw's
                    // "Talk continues until manually stopped".
                    if (_state.value == TalkState.LISTENING) startListeningTurn()
                } else {
                    _transcript.value = text
                    submitUserTurn(text)
                }
            },
            onError = { code ->
                Timber.tag("TalkMode").w("Recogniser error %d — ending Talk session", code)
                android.util.Log.w("TalkMode", "recognizer error $code: ending Talk session")
                _error.value = "Voice input stopped (recogniser error $code)."
                stopSession()
            },
        )
    }

    private fun submitUserTurn(userText: String) {
        turnJob?.cancel()
        _micLevel.value = 0f
        turnJob = scope.launch {
            _state.value = TalkState.THINKING
            abandonAudioFocus()

            val voiceContext = VoiceTurnContext(
                interruptedAt = lastInterruptionTimestamp,
                mode = "talk",
            )
            lastInterruptionTimestamp = null

            val contextBlock = VoiceTurnContext.formatContextBlock(voiceContext)
            val augmentedPrompt = if (contextBlock != null) "$contextBlock\n$userText" else userText

            // Sentence by sentence: finished sentences are spoken while the rest of the reply is
            // still being written (a multi-step turn, or a gateway that streams), instead of
            // waiting for the whole reply.
            val responseAccumulator = StringBuilder()
            val speech = Channel<Utterance>(Channel.UNLIMITED)
            var spokenUpTo = 0
            var speaker: Job? = null
            var failed = false

            // Read from the silence watchdog's coroutine as well as this one.
            val isReplying = java.util.concurrent.atomic.AtomicBoolean(true)
            // When the speaker last went quiet (or the turn began): the watchdog's clock.
            val quietSince = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
            val pending = java.util.concurrent.atomic.AtomicInteger(0)
            // say() is called from this turn's collector and, for spoken thoughts, from inside the
            // agent loop on another thread: one lock keeps the queue and the speaker consistent.
            val sayLock = Any()
            var spokeAnything = false
            // answer = part of the reply (interruptible by voice); otherwise a filler (acknowledgement,
            // spoken thought, "still on it"), said while the turn is still working.
            fun say(text: String, answer: Boolean = false) = synchronized(sayLock) {
                spokeAnything = true
                pending.incrementAndGet()
                speech.trySend(Utterance(text, answer))
                if (speaker == null) speaker = launch {
                    speakQueued(speech, pending, { isReplying.get() }) { quietSince.set(System.currentTimeMillis()) }
                }
            }

            // Thinking out loud: at each tool step, say one short natural line drawn from what the
            // model wrote or reasoned (SpokenThought picks it, or stays with a tool-based line), at
            // most MAX_THOUGHTS per answer and never the same line twice.
            val thoughts = java.util.concurrent.atomic.AtomicInteger(0)
            val saidThoughts = java.util.Collections.synchronizedSet(mutableSetOf<String>())
            val narration = com.hermes.agent.data.agent.VoiceNarration { content, reasoning, tools ->
                val n = thoughts.get()
                if (n >= MAX_THOUGHTS) return@VoiceNarration
                val line = SpokenThought.pick(content, reasoning, tools, n)
                if (saidThoughts.add(line)) {
                    thoughts.incrementAndGet()
                    say(line)
                }
            }

            fun queue(text: String, final: Boolean) {
                // The final text can differ a little from the streamed one: never re-read what was said.
                if (text.length < spokenUpTo) spokenUpTo = text.length
                val (clips, upTo) = SpeechChunks.speakable(text, spokenUpTo, final)
                spokenUpTo = upTo
                if (clips.isEmpty()) return
                // One utterance per batch, so the voice can synthesize its next sentence while one plays.
                say(clips.joinToString(" "), answer = true)
            }


            // Reserve lines: acknowledge at once (the first model reply can take 15-20 s), then, while
            // still working, fill each SILENCE_MS of quiet with a "still on it" line, up to MAX_RESERVE.
            val turnNo = reserveTurn++
            say(SpokenThought.acknowledgement(turnNo))
            launch {
                var used = 0
                while (isActive && isReplying.get() && used < MAX_RESERVE) {
                    delay(500)
                    val quiet = pending.get() == 0 && System.currentTimeMillis() - quietSince.get() >= SILENCE_MS
                    if (quiet && isReplying.get()) {
                        say(SpokenThought.stillWorking(turnNo + used))
                        used++
                        quietSince.set(System.currentTimeMillis())
                    }
                }
            }

            // VoiceTurn: the orchestrator offers this turn a short voice toolset and asks for a
            // short spoken answer.
            withContext(VoiceTurn + narration) {
            chatRepository.sendMessageOrchestrated(
                conversationId = activeConversationId,
                content = augmentedPrompt,
                origin = ExecutionOrigin.INTERACTIVE,
            ).collect { event ->
                when (event) {
                    is OrchestratorEvent.ToolCallRequested -> {
                        // A tool step can take a while. The agent loop's spoken thought normally
                        // covers it; a path without one (e.g. a remote orchestrator) gets a line
                        // about the tool instead of a silence.
                        if (!synchronized(sayLock) { spokeAnything }) {
                            say(SpokenThought.forTools(listOf(event.call.name)))
                        }
                    }
                    is OrchestratorEvent.ReplyToken -> {
                        responseAccumulator.append(event.text)
                        _assistantReply.value = responseAccumulator.toString()
                        queue(responseAccumulator.toString(), final = false)
                    }
                    is OrchestratorEvent.ReplyComplete -> {
                        val replyText = event.finalText.ifBlank { responseAccumulator.toString() }
                        _assistantReply.value = replyText
                        queue(replyText, final = true)
                    }
                    is OrchestratorEvent.Failed -> {
                        Timber.tag("TalkMode").e("Orchestrator failed: %s", event.message)
                        failed = true
                    }
                    else -> Unit
                }
            }
            }
            isReplying.set(false)
            speech.close()
            if (failed) speaker?.cancel()
            speaker?.join()
            // Reached only when nothing interrupted the turn (barge-in and stop cancel this job).
            bargeInJob?.cancel()
            abandonAudioFocus()
            Timber.tag("TalkMode").d(if (speaker == null) "Nothing to say; listening again" else "Assistant finished speaking")
            startListeningTurn()
        }
    }

    /**
     * Speaks each queued batch in order. SPEAKING (with the barge-in monitor) while a batch plays,
     * back to THINKING while the agent is still working with nothing left to say.
     */
    private suspend fun speakQueued(
        speech: Channel<Utterance>,
        pending: java.util.concurrent.atomic.AtomicInteger,
        replying: () -> Boolean,
        onQuiet: () -> Unit,
    ) {
        var first = true
        for (u in speech) {
            if (first) { first = false; requestAudioFocus() }
            if (u.answer) {
                // The reply itself: SPEAKING, and the user can talk over it.
                _state.value = TalkState.SPEAKING
                startBargeInMonitoring()
            } else {
                // A filler while the turn still works: stays THINKING with no barge-in monitor. The
                // monitor heard these through the tablet's speaker as the user talking and cancelled
                // the whole turn, request and all (op8 saw it drop every 10-20 s).
                bargeInJob?.cancel()
            }
            // Waits for this batch to finish (Done or Error) before the next.
            voiceOutputManager.speak(u.text).collect { event ->
                if (event is VoiceOutputEvent.Error) Timber.tag("TalkMode").w("TTS error: %s", event.message)
            }
            val left = pending.decrementAndGet()
            if (left == 0) onQuiet()
            if (left == 0 && replying()) {
                bargeInJob?.cancel()
                _state.value = TalkState.THINKING
            }
        }
    }

    /**
     * Barge-in: sample the mic while the assistant speaks and cut playback the
     * moment the user starts talking (OpenClaw `docs/nodes/talk.md` — "playback
     * stops and the interruption timestamp is noted for the next prompt").
     *
     * A short RMS window is enough and far cheaper than a second recogniser.
     * [SPEECH_FRAMES_TO_TRIGGER] consecutive speech frames guard against the
     * assistant's own voice leaking back through the speaker.
     */
    private fun startBargeInMonitoring() {
        bargeInJob?.cancel()
        bargeInJob = scope.launch {
            val minBuffer = AudioRecord.getMinBufferSize(
                VAD_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(VAD_FRAME_SAMPLES * 2)

            var record: AudioRecord? = null
            var detected = false
            try {
                if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    Timber.tag("TalkMode").w("Barge-in VAD unavailable; RECORD_AUDIO permission missing")
                    return@launch
                }
                record = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    VAD_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer,
                )
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    Timber.tag("TalkMode").w("Barge-in VAD unavailable; assistant speech cannot be interrupted by voice")
                    return@launch
                }
                // The device's echo canceller and noise suppressor, where it has them: they take some of
                // Jeeves's own voice out of what the mic hears.
                val aec = if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                    android.media.audiofx.AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
                } else null
                val ns = if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                    android.media.audiofx.NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
                } else null
                record.startRecording()

                // Calibrate first: how loud Jeeves's own voice comes back into the mic while it plays.
                // Only sound well above that echo, held for a while, counts as the user talking over it.
                val frame = ShortArray(VAD_FRAME_SAMPLES)
                var speechFrames = 0
                var calibrated = 0
                var echo = 0.0
                var threshold = Double.MAX_VALUE
                var loudest = 0.0
                try {
                    while (isActive && _state.value == TalkState.SPEAKING && !detected) {
                        val read = record.read(frame, 0, frame.size)
                        if (read > 0) {
                            val rms = vad.computeRms(frame, read)
                            if (calibrated < CALIBRATION_FRAMES) {
                                echo = maxOf(echo, rms)
                                if (++calibrated == CALIBRATION_FRAMES) {
                                    threshold = maxOf(MIN_BARGE_IN_RMS, echo * ECHO_MARGIN)
                                }
                            } else if (rms >= threshold) {
                                loudest = maxOf(loudest, rms)
                                if (++speechFrames >= SPEECH_FRAMES_TO_TRIGGER) detected = true
                            } else {
                                speechFrames = 0
                            }
                        }
                        delay(30)
                    }
                } finally {
                    runCatching { aec?.release() }
                    runCatching { ns?.release() }
                }
                if (detected) {
                    android.util.Log.i("TalkMode", "barge-in: rms ${loudest.toInt()} over threshold ${threshold.toInt()} (echo ${echo.toInt()})")
                }
            } catch (t: Throwable) {
                Timber.tag("TalkMode").w(t, "Barge-in monitor failed; continuing without voice interruption")
            } finally {
                // Release the mic *before* handing it to the recogniser — starting
                // SpeechRecognizer while this AudioRecord still holds VOICE_COMMUNICATION
                // fails with ERROR_RECOGNIZER_BUSY on most devices.
                runCatching {
                    if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
                    record?.release()
                }
            }

            if (detected) triggerBargeIn()
        }
    }

    /**
     * Triggered when barge-in is detected during assistant speech.
     */
    fun triggerBargeIn() {
        if (_state.value != TalkState.SPEAKING) return

        val nowIso = Instant.now().toString()
        lastInterruptionTimestamp = nowIso
        Timber.tag("TalkMode").i("Barge-in detected at %s! Halting TTS playback.", nowIso)

        voiceOutputManager.stop()
        bargeInJob?.cancel()
        turnJob?.cancel()
        abandonAudioFocus()

        _state.value = TalkState.LISTENING
        startListeningTurn()
    }

    private fun setupAudioRouting() {
        audioManager?.let { am ->
            // isBluetoothScoAvailableOffCall is true on any device that *supports*
            // SCO, connected or not — routing on that alone lit the "Bluetooth
            // headset" banner with nothing paired. Only take the SCO path when a
            // BT audio output device is actually connected.
            if (hasConnectedBluetoothAudioDevice(am) && am.isBluetoothScoAvailableOffCall) {
                @Suppress("DEPRECATION")
                am.startBluetoothSco()
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = true
                _isBluetoothConnected.value = true
                Timber.tag("TalkMode").i("Bluetooth SCO routing enabled")
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = true
                _isBluetoothConnected.value = false
            }
        }
    }

    private fun hasConnectedBluetoothAudioDevice(am: AudioManager): Boolean =
        runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }.getOrDefault(false)

    private fun releaseAudioRouting() {
        audioManager?.let { am ->
            @Suppress("DEPRECATION")
            if (am.isBluetoothScoOn) {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            _isBluetoothConnected.value = false
        }
    }

    private fun requestAudioFocus() {
        audioManager?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                am.requestAudioFocus(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    private fun abandonAudioFocus() {
        audioManager?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).build()
                am.abandonAudioFocusRequest(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    private fun acquireWakeLock() {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hermes:talk_mode_wakelock")
        wakeLock?.acquire(10 * 60 * 1000L) // 10 min safeguard
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }
}

/** One line for the speaker: part of the reply ([answer], interruptible) or a filler said while working. */
private data class Utterance(val text: String, val answer: Boolean)
