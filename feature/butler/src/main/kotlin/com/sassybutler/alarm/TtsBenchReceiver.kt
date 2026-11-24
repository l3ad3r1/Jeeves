package com.sassybutler.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Voice engine benchmark, run over adb (the manifest requires the sender to hold DUMP, which only
 * the shell and the system have, so no app can trigger it):
 *
 *   adb shell am broadcast -n com.jeeves.app/com.sassybutler.alarm.TtsBenchReceiver \
 *       -a com.jeeves.app.TTS_BENCH --es voices "kitten_pico:eleanor,kitten_nano:eleanor,bm_daniel"
 *
 * Nothing is played. For each voice: model load time, then [RUNS] syntheses of the same sentences
 * (first sentence latency, total synthesis time, audio length, real-time factor), logged under
 * tag TtsBench as one "RESULT" line per voice, and the last run saved as a WAV in
 * Android/data/com.jeeves.app/files/tts-bench/ for listening. Ends with a "DONE" line.
 */
class TtsBenchReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val voices = (intent.getStringExtra("voices") ?: DEFAULT_VOICES).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val text = intent.getStringExtra("text") ?: DEFAULT_TEXT
        val app = context.applicationContext
        val pending = goAsync()
        // goAsync allows ~10 s on the main receiver timer only for the callback; the work itself
        // runs on its own scope and finishes the broadcast when done (a few model loads at most).
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                run(app, voices, text)
            } catch (t: Throwable) {
                Log.e(TAG, "bench failed", t)
            } finally {
                Log.i(TAG, "DONE")
                pending.finish()
            }
        }
    }

    private fun run(context: Context, voices: List<String>, text: String) {
        val sentences = SpeechChunks.split(text)
        val dir = File(context.getExternalFilesDir(null), "tts-bench").apply { mkdirs() }
        Log.i(TAG, "START ${voices.size} voices, ${sentences.size} sentences, $RUNS runs each")
        for (voice in voices) {
            val kitten = VoiceCatalog.kitten(voice)
            val t0 = System.nanoTime()
            val synth: (String) -> FloatArray?
            val closer: () -> Unit
            if (kitten != null) {
                val engine = KittenEngine(context, kitten.first)
                synth = { engine.synthesize(it, kitten.second, ButlerSpeech.KITTEN_SPEED) }
                closer = { engine.close() }
            } else {
                val engine = TtsEngine(context)
                synth = { engine.synthesize(it, voice, ButlerSpeech.REPLY_SPEED) }
                closer = { engine.close() }
            }
            val loadMs = ms(t0)
            // Warm-up (first inference allocates; the lexicon loads on first lookup).
            val w0 = System.nanoTime(); synth(sentences.first()); val warmMs = ms(w0)

            val firsts = mutableListOf<Long>(); val totals = mutableListOf<Long>()
            var audio = FloatArray(0)
            repeat(RUNS) {
                val parts = mutableListOf<FloatArray>()
                val r0 = System.nanoTime()
                sentences.forEachIndexed { i, s ->
                    val pcm = synth(s) ?: FloatArray(0)
                    if (i == 0) firsts += ms(r0)
                    parts += pcm
                }
                totals += ms(r0)
                audio = concat(parts)
            }
            closer()
            val audioMs = audio.size * 1000L / TtsEngine.SAMPLE_RATE
            val total = totals.sorted()[totals.size / 2]
            val first = firsts.sorted()[firsts.size / 2]
            val wav = File(dir, voice.replace(':', '_') + ".wav").also { writeWav(it, audio) }
            Log.i(TAG, "RESULT voice=$voice load=${loadMs}ms warmup=${warmMs}ms first_sentence=${first}ms " +
                "synth_total=${total}ms audio=${audioMs}ms rtf=${"%.3f".format(if (audioMs > 0) total.toDouble() / audioMs else 0.0)} " +
                "wav=${wav.name}")
        }
    }

    private fun ms(start: Long) = (System.nanoTime() - start) / 1_000_000

    private fun concat(parts: List<FloatArray>): FloatArray {
        val out = FloatArray(parts.sumOf { it.size }); var o = 0
        parts.forEach { it.copyInto(out, o); o += it.size }
        return out
    }

    /** 16-bit mono PCM WAV at the engines' 24 kHz. */
    private fun writeWav(file: File, samples: FloatArray) {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        val rate = TtsEngine.SAMPLE_RATE
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.capacity()); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(data.capacity())
        }
        RandomAccessFile(file, "rw").use { it.setLength(0); it.write(header.array()); it.write(data.array()) }
    }

    companion object {
        private const val TAG = "TtsBench"
        private const val RUNS = 3
        const val DEFAULT_VOICES = "kitten_pico:eleanor,kitten_nano:eleanor,bm_daniel"
        const val DEFAULT_TEXT = "Good evening, sir. Here are three tips for sleeping better tonight. " +
            "First, keep your bedroom cool, dark and quiet. Second, put your phone away an hour before bed. " +
            "Third, try to wake up at the same time every day, even at weekends."
    }
}
