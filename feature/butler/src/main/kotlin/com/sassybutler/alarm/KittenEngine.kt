package com.sassybutler.alarm

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.zip.ZipInputStream

/**
 * KittenTTS 2 Pico / Nano (KittenML, Apache-2.0: assets/tts/kitten/LICENSE-kittentts.txt), English.
 *
 * These are small Kokoro-family models: the same 114-symbol misaki phoneme vocabulary with the same
 * ids (checked symbol by symbol; Kitten adds 5 symbols other languages use), and voice packs of
 * [510][256] style rows picked by token count. So [PhonemeEncoder] and its US lexicon feed them
 * unchanged. What differs, from kittenml's `kittentts2_tiny/model.py`:
 *   input `input_ids` (not `tokens`), tokens `[0] + phonemes + [10] + [0]` (10 = end token), the style
 *   row of `len(tokens) - 1`, outputs `waveform` and per-token `durations`; the end token's frames are
 *   cut and 5 ms fades applied.
 */
class KittenEngine(private val context: Context, val family: String) : Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession? = runCatching {
        val bytes = context.assets.open("$DIR/kitten_tts_2_${family}_en.onnx").readBytes()
        env.createSession(bytes, OrtSession.SessionOptions().apply {
            // CPU only, as for Kokoro (NNAPI partitions these models badly and is deprecated).
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        })
    }.onFailure { Log.e(TAG, "Kitten $family model failed to load", it) }.getOrNull()

    private val voices = HashMap<String, Array<FloatArray>>()
    private val encoder = PhonemeEncoder(KokoroLexicon(context)::lookup)

    val isReady: Boolean get() = session != null

    /** [voiceKey] is the pack entry ("eleanor"); an unknown one falls back to the pack's first voice. */
    fun synthesize(text: String, voiceKey: String, speed: Float = 1.0f): FloatArray? {
        val sess = session ?: return null
        val encoded = encoder.encode(text, PhonemeEncoder.Dialect.EN_US)     // [0, ids…, 0]
        if (encoded.size <= 2) return null
        val ids = encoded.copyOfRange(1, encoded.size - 1).let { if (it.size > MAX_IDS) it.copyOf(MAX_IDS) else it }
        val tokens = LongArray(ids.size + 3)
        ids.copyInto(tokens, 1)
        tokens[ids.size + 1] = END_TOKEN
        val table = voice(voiceKey) ?: return null
        val style = table[(tokens.size - 1).coerceIn(0, table.size - 1)]

        val idsT = OnnxTensor.createTensor(env, LongBuffer.wrap(tokens), longArrayOf(1L, tokens.size.toLong()))
        val styleT = OnnxTensor.createTensor(env, FloatBuffer.wrap(style), longArrayOf(1L, STYLE_DIM.toLong()))
        val speedT = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(speed)), longArrayOf(1L))
        return try {
            sess.run(mapOf("input_ids" to idsT, "style" to styleT, "speed" to speedT)).use { out ->
                val wav = (out[0] as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }
                val dur = (out[1] as OnnxTensor).longBuffer.let { b -> LongArray(b.remaining()).also { b.get(it) } }
                trimAndFade(wav, dur)
            }
        } catch (e: OrtException) {
            Log.e(TAG, "Kitten $family inference failed", e)
            null
        } finally {
            idsT.close(); styleT.close(); speedT.close()
        }
    }

    private fun voice(key: String): Array<FloatArray>? = synchronized(voices) {
        voices[key] ?: loadPack()[key] ?: voices.values.firstOrNull()
    }

    /** Reads every voice in the pack once (2–5 MB). */
    private fun loadPack(): Map<String, Array<FloatArray>> {
        if (voices.isNotEmpty()) return voices
        runCatching {
            context.assets.open("$DIR/kitten_tts_2_${family}_voices_en.npz").use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        if (e.name.endsWith(".npy")) parseNpy(zip.readBytes())?.let { voices[e.name.removeSuffix(".npy")] = it }
                        e = zip.nextEntry
                    }
                }
            }
            Log.d(TAG, "Kitten $family voices: ${voices.keys}")
        }.onFailure { Log.e(TAG, "Kitten $family voices failed to load", it) }
        return voices
    }

    override fun close() {
        session?.close()
    }

    companion object {
        private const val TAG = "KittenEngine"
        const val DIR = "tts/kitten"
        /** Output rate of every KittenTTS 2 model. */
        const val SAMPLE_RATE = 24_000
        /** The only family shipped: Pico (7M parameters, 8 MB int8). */
        const val FAMILY = "pico"
        const val END_TOKEN = 10L
        private const val STYLE_DIM = 256
        /** Style rows (510) minus the start, end and padding tokens. */
        private const val MAX_IDS = 507

        /** Cuts the end token's frames (the model's trailing silence) and fades 5 ms in and out. */
        internal fun trimAndFade(wav: FloatArray, durations: LongArray): FloatArray {
            var w = FloatArray(wav.size) { wav[it].coerceIn(-1f, 1f) }
            val total = durations.sum().coerceAtLeast(1)
            val spf = Math.round(w.size.toDouble() / total).toInt().coerceAtLeast(1)    // samples per frame
            val trail = ((durations.lastOrNull() ?: 0L) - 1).coerceAtLeast(0).toInt() * spf
            if (trail > 0 && trail + spf < w.size) w = w.copyOf(w.size - trail)
            val f = minOf(120, w.size / 8)
            for (i in 0 until f) {
                val g = i.toFloat() / f
                w[i] *= g
                w[w.size - 1 - i] *= g
            }
            return w
        }

        /** NumPy v1 .npy, float32 little-endian, rows of [STYLE_DIM]. */
        internal fun parseNpy(bytes: ByteArray): Array<FloatArray>? {
            if (bytes.size < 10 || bytes[0] != 0x93.toByte() || String(bytes, 1, 5, Charsets.US_ASCII) != "NUMPY") return null
            val headerLen = ((bytes[9].toInt() and 0xFF) shl 8) or (bytes[8].toInt() and 0xFF)
            val header = String(bytes, 10, headerLen, Charsets.US_ASCII)
            if (!header.contains("'<f4'")) return null
            val floats = ByteBuffer.wrap(bytes, 10 + headerLen, bytes.size - 10 - headerLen).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val rows = floats.remaining() / STYLE_DIM
            if (rows == 0) return null
            return Array(rows) { FloatArray(STYLE_DIM).also { floats.get(it) } }
        }
    }
}
