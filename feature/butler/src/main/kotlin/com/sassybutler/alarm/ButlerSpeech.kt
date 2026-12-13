package com.sassybutler.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Butler's on-device ONNX voice, exposed as an injectable service so the Hermes agent can
 * speak its replies with it instead of the platform TextToSpeech engine.
 *
 * **Why this wrapper exists.** [KittenEngine]'s constructor reads its ONNX model with
 * `assets.open(...).readBytes()` and builds an ONNX Runtime session *synchronously*.
 * Constructing it from a Hilt `@Provides` would therefore load the model on whichever thread
 * first injected it — quite possibly the main thread. So [KittenEngine] is
 * deliberately not a Hilt binding; this class owns it and builds it exactly once, lazily, on
 * [Dispatchers.IO], behind a [Mutex] so two concurrent `speak` calls cannot both load the model.
 *
 * Playback mirrors [AudioEngine]'s `playPcmBuffer` (Float32 PCM, no int16 conversion loss, tail
 * drained before release) with one deliberate difference: the audio attributes use
 * `USAGE_ASSISTANT` rather than `USAGE_ALARM`, so an agent reply is not routed as an alarm and
 * does not blast through Do Not Disturb or the alarm volume stream.
 *
 * All public functions are safe to call from any thread.
 */
@Singleton
class ButlerSpeech @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Outcome of [speak]. A plain Boolean conflated "the engine could not speak" with
     * "the user stopped it", and callers that fall back to another engine on failure
     * would then re-speak the very text the user just silenced.
     */
    enum class SpeakResult {
        /** Audio was synthesized and played to completion. */
        SPOKEN,

        /** [stop] (or cancellation) interrupted the utterance. Do NOT speak this text another way. */
        STOPPED,

        /** No audio could be produced (model missing, synthesis or playback failure). Falling back is appropriate. */
        UNAVAILABLE,
    }

    private val engineMutex = Mutex()

    /** One utterance at a time, in call order; [stop] also voids the ones still queued. */
    private val turnstile = SpeechTurnstile()

    @Volatile private var track: AudioTrack? = null

    /** Set by [stop] to unblock an in-flight AudioTrack write and abort the drain loop. */
    private val stopped = AtomicBoolean(false)

    /** KittenTTS engines by family ("pico"), built on first use. */
    private val kittens = HashMap<String, KittenEngine>()

    /** True once a voice model has been loaded successfully. */
    val isLoaded: Boolean get() = kittens.isNotEmpty()

    /** The family's engine, loaded once, off the main thread, behind [engineMutex]. Null if it cannot load. */
    private suspend fun kitten(family: String): KittenEngine? = engineMutex.withLock {
        kittens[family] ?: withContext(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            runCatching { KittenEngine(context, family) }
                .onFailure { Log.e(TAG, "Kitten $family init failed: falling back to platform TTS", it) }
                .getOrNull()?.takeIf { it.isReady }
                ?.also { Log.d(TAG, "Kitten $family loaded in ${System.currentTimeMillis() - t0} ms") }
        }?.also { kittens[family] = it }
    }

    /** The voice's engine as one call per sentence. Null when it cannot load. */
    private suspend fun synthesizerFor(voice: String): ((String) -> FloatArray?)? {
        val (family, key) = VoiceCatalog.kittenOrDefault(voice)
        val engine = kitten(family) ?: return null
        return { sentence -> engine.synthesize(sentence, key, KITTEN_SPEED) }
    }

    /** Load the model ahead of time so the first spoken reply is not delayed. Safe to call twice. */
    suspend fun warmUp(): Boolean {
        val voice = withContext(Dispatchers.IO) { VoiceCatalog.selected(context) }
        return kitten(VoiceCatalog.kittenOrDefault(voice).first) != null
    }

    /**
     * Synthesize [text] and play it to completion. Suspends until playback finishes.
     *
     * @param voiceName null (the default) means "the voice the user picked in Butler's settings".
     *   It is resolved on [Dispatchers.IO], NOT as a Kotlin default argument: default arguments
     *   are evaluated at the call site, and `VoiceCatalog.selected()` reads SharedPreferences
     *   from disk — which would have run on the caller's thread, possibly the main thread.
     */
    suspend fun speak(
        text: String,
        voiceName: String? = null,
    ): SpeakResult {
        if (text.isBlank()) return SpeakResult.UNAVAILABLE

        // Queued behind any utterance already playing (two replies, or a reply and the agent's
        // `speak` tool, used to synthesize and play at the same time and talk over each other).
        return turnstile.take(SpeakResult.STOPPED) {
            // Cleared only once it is our turn, so a stop() meant for the previous one cannot
            // leak into this one, and one meant for this one is caught by the turnstile.
            stopped.set(false)
            speakNow(text, voiceName)
        }
    }

    private suspend fun speakNow(text: String, voiceName: String?): SpeakResult {
        return withContext(Dispatchers.IO) {
            val voice = voiceName ?: VoiceCatalog.selected(context)
            val synthesize = synthesizerFor(voice) ?: return@withContext SpeakResult.UNAVAILABLE
            var synthMs = 0L
            var audioSamples = 0L

            // Sentence by sentence, and the next one is synthesized while this one plays: speaking
            // one after the other left a silent gap of a whole synthesis between sentences.
            val sentences = SpeechChunks.split(text)
            var overallResult = SpeakResult.SPOKEN
            var played = 0
            val started = System.currentTimeMillis()

            coroutineScope {
                // One sentence ahead is enough: synthesis is faster than playback.
                val ready = Channel<FloatArray>(capacity = 1)
                val producer = launch {
                    try {
                        for (sentence in sentences) {
                            if (stopped.get()) break
                            val t0 = System.currentTimeMillis()
                            val pcm = runCatching { synthesize(sentence) }
                                .onFailure { if (it is CancellationException) throw it; Log.e(TAG, "synthesis threw", it) }
                                .getOrNull()
                            synthMs += System.currentTimeMillis() - t0
                            audioSamples += pcm?.size ?: 0
                            if (pcm == null || pcm.isEmpty()) {
                                Log.w(TAG, "synthesis produced no samples for sentence: $sentence")
                                continue
                            }
                            ready.send(pcm)
                        }
                    } finally {
                        ready.close()
                    }
                }

                // One AudioTrack for the whole reply, sentences written back to back, drained once
                // at the end. A track per sentence, each stopped and drained, added ~1 s of silence
                // after every sentence (the drain waited out its stall timeout).
                var t: AudioTrack? = null
                var written = 0
                try {
                    for (pcm in ready) {
                        if (stopped.get() || !currentCoroutineContext().isActive) {
                            overallResult = SpeakResult.STOPPED
                            break
                        }
                        val result = runCatching {
                            val tr = t ?: openTrack().also { t = it; it.play() }
                            if (played == 0) Log.d(TAG, "first sentence audible after ${System.currentTimeMillis() - started} ms")
                            written += writeAll(tr, pcm)
                        }
                        if (result.isFailure) {
                            Log.e(TAG, "playback failed", result.exceptionOrNull())
                            overallResult = SpeakResult.UNAVAILABLE
                            break
                        }
                        played++
                    }
                    t?.let { if (!stopped.get()) drain(it, written) }
                } finally {
                    producer.cancel()
                    t?.let { runCatching { it.stop() }; runCatching { it.release() } }
                    track = null
                }
                // Engine timings for comparing voices: synthesis time against the audio it made (RTF).
                val audioMs = audioSamples * 1000 / KittenEngine.SAMPLE_RATE
                Log.d(TAG, "ButlerSpeech playback complete ($played sentences, ${System.currentTimeMillis() - started} ms) " +
                    "voice=$voice synth=${synthMs} ms audio=${audioMs} ms rtf=${if (audioMs > 0) "%.3f".format(synthMs.toDouble() / audioMs) else "-"}")
            }
            if (stopped.get() && overallResult == SpeakResult.SPOKEN) overallResult = SpeakResult.STOPPED
            // Nothing could be synthesized at all: let the caller fall back to the phone's voice.
            if (played == 0 && overallResult == SpeakResult.SPOKEN) overallResult = SpeakResult.UNAVAILABLE

            overallResult
        }
    }

    /** Interrupt any in-flight playback and drop anything queued behind it. Idempotent. */
    fun stop() {
        turnstile.interrupt()
        stopped.set(true)
        track?.let { t ->
            runCatching {
                t.pause()   // unblocks a pending WRITE_BLOCKING
                t.flush()
                t.stop()
            }.onFailure { Log.w(TAG, "stop() on AudioTrack failed", it) }
        }
    }

    /**
     * Release the ONNX session and its weights. Call under memory pressure; the next
     * [speak] transparently reloads. Not called automatically — the engine is kept warm because
     * reloading costs seconds.
     */
    suspend fun release() {
        stop()
        engineMutex.withLock {
            kittens.values.forEach { k -> runCatching { k.close() } }
            kittens.clear()
        }
    }

    /** Float32 mono at the model's rate, as assistant speech (not the alarm stream). Not yet playing. */
    private fun openTrack(): AudioTrack {
        val sampleRate = KittenEngine.SAMPLE_RATE
        val channelMask = AudioFormat.CHANNEL_OUT_MONO
        val encoding = AudioFormat.ENCODING_PCM_FLOAT
        val minBufSize = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
            .coerceAtLeast(4096) * 4 // float = 4 bytes
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    // NOT USAGE_ALARM: an agent reply must not be routed to the alarm stream.
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setBufferSizeInBytes(minBufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { track = it }
    }

    /** Writes [samples] (blocking while the buffer is full); returns how many were written. */
    private fun writeAll(t: AudioTrack, samples: FloatArray): Int {
        val chunkSize = 4096
        var offset = 0
        while (offset < samples.size && !stopped.get()) {
            val end = minOf(offset + chunkSize, samples.size)
            val wrote = t.write(samples, offset, end - offset, AudioTrack.WRITE_BLOCKING)
            if (wrote < 0) error("AudioTrack.write error: $wrote")
            offset += wrote
        }
        return offset
    }

    /**
     * Waits while the track plays out what was written, so the last words aren't cut off. The track
     * keeps playing (no stop() first: once stopped, the head can stall short of the end and the wait
     * ran into its timeout). Ends when the head reaches the end or stops moving for [DRAIN_STALL_MS].
     */
    private suspend fun drain(t: AudioTrack, frames: Int) {
        try {
            // Never longer than the audio itself plus a margin, whatever the head reports.
            val deadline = System.currentTimeMillis() + frames * 1000L / KittenEngine.SAMPLE_RATE + 2_000
            var lastHead = -1
            var stalledMs = 0
            while (!stopped.get() && t.playbackHeadPosition < frames && stalledMs < DRAIN_STALL_MS &&
                System.currentTimeMillis() < deadline
            ) {
                val head = t.playbackHeadPosition
                // A head still at 0 hasn't started yet (a short reply fits in the buffer): not a stall.
                stalledMs = if (head == lastHead && head > 0) stalledMs + 10 else 0
                lastHead = head
                kotlinx.coroutines.delay(10)
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Error draining AudioTrack", e)
        }
    }

    companion object {
        private const val TAG = "ButlerSpeech"

        /** The head stopped moving this long while playing: the buffer has run dry, playback is over. */
        private const val DRAIN_STALL_MS = 150

        /** KittenTTS `speed`: 1.0 keeps the voice's trained pace (its character is part of the voice). */
        const val KITTEN_SPEED = 1.0f
    }
}
