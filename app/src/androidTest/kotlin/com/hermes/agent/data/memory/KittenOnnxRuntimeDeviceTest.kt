package com.hermes.agent.data.memory

import androidx.test.core.app.ApplicationProvider
import com.sassybutler.alarm.KittenEngine
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * The voice (KittenTTS 2 Pico) shares ONNX Runtime with EmbeddingGemma: synthesize real samples on
 * the device so a runtime upgrade that breaks it fails here. Nothing is played aloud.
 */
class KittenOnnxRuntimeDeviceTest {

    @Test
    fun kitten_pico_synthesizes_audible_samples() {
        KittenEngine(ApplicationProvider.getApplicationContext(), KittenEngine.FAMILY).use { engine ->
            assertTrue("the Pico model did not load", engine.isReady)
            val samples = engine.synthesize("Good morning, Kevin. The runtime upgrade is working.", "otis")
            assertNotNull("synthesize returned null", samples)
            val s = samples!!
            assertTrue("expected over half a second of 24 kHz audio, got ${s.size} samples", s.size > 12_000)
            val rms = sqrt(s.sumOf { (it * it).toDouble() } / s.size)
            assertTrue("audio is silent (rms=$rms)", rms > 0.005)
            assertTrue("audio has NaN/Inf", s.none { it.isNaN() || it.isInfinite() })
        }
    }
}
