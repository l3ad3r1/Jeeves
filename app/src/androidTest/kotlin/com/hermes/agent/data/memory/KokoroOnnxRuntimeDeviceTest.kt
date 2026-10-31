package com.hermes.agent.data.memory

import androidx.test.core.app.ApplicationProvider
import com.sassybutler.alarm.TtsEngine
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * Guards the ONNX Runtime upgrade made for EmbeddingGemma: the alarm voice (Kokoro) shares the
 * runtime, so synthesize real samples on the device with it. Nothing is played aloud.
 */
class KokoroOnnxRuntimeDeviceTest {

    @Test
    fun kokoro_still_synthesizes_audible_samples() {
        TtsEngine(ApplicationProvider.getApplicationContext()).use { engine ->
            val samples = engine.synthesize("Good morning. The runtime upgrade is working.")
            assertNotNull("synthesize returned null: the Kokoro session failed to load or run", samples)
            val s = samples!!
            assertTrue("expected over half a second of 24 kHz audio, got ${s.size} samples", s.size > 12_000)
            val rms = sqrt(s.sumOf { (it * it).toDouble() } / s.size)
            assertTrue("audio is silent (rms=$rms)", rms > 0.005)
            assertTrue("audio has NaN/Inf", s.none { it.isNaN() || it.isInfinite() })
        }
    }
}
