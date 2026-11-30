package com.hermes.agent.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BargeInDetectorTest {

    private fun feed(d: BargeInDetector, rms: Double, frames: Int): Boolean =
        (1..frames).fold(false) { hit, _ -> hit or d.onFrame(rms) }

    @Test fun `Jeeves's own voice after a silent start does not interrupt it`() {
        // What the S24U logged: silence while the first sentence is synthesised, then the voice at ~7,500.
        val d = BargeInDetector()
        assertFalse(feed(d, 2.0, 10))
        assertFalse(d.isCalibrated)
        assertFalse(feed(d, 7_500.0, 40))
        assertTrue(d.isCalibrated)
        assertEquals(18_750.0, d.threshold, 0.1)
    }

    @Test fun `the user talking well over the echo interrupts`() {
        val d = BargeInDetector()
        feed(d, 7_500.0, 8)
        assertTrue(feed(d, 20_000.0, 6))
    }

    @Test fun `a short burst does not interrupt`() {
        val d = BargeInDetector()
        feed(d, 3_000.0, 8)
        assertFalse(feed(d, 20_000.0, 5))
        assertFalse(d.onFrame(3_000.0))
        assertFalse(feed(d, 20_000.0, 5))
    }

    @Test fun `quiet playback falls back to the floor after a while`() {
        val d = BargeInDetector()
        feed(d, 50.0, 80)
        assertTrue(d.isCalibrated)
        assertEquals(800.0, d.threshold, 0.1)
        assertTrue(feed(d, 900.0, 6))
    }
}
