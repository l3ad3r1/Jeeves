package com.hermes.agent.ui.dashboard

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.jeeves.core.theme.jeevesColorScheme
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L-026: the Classic "on" tile is the inverted tile (fill = onSurface, ink = surface), so its
 * legibility is exactly the scheme's surface/onSurface pair, in both modes. The coloured styles
 * take their ink from the shared contrastInkOn, which agent-core pins.
 */
class HaTileContrastTest {
    private fun ratio(a: Color, b: Color): Float {
        val hi = maxOf(a.luminance(), b.luminance())
        val lo = minOf(a.luminance(), b.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test
    fun `classic on-tile ink reads on its fill in dark and light`() {
        for (dark in listOf(true, false)) {
            val scheme = jeevesColorScheme(dark)
            val r = ratio(scheme.onSurface, scheme.surface)
            println("classic on-tile ratio dark=$dark: $r")
            assertTrue("on-tile ratio $r (dark=$dark)", r >= 7f)
        }
    }

    @Test
    fun `classic off-tile ink reads on its surface in dark and light`() {
        for (dark in listOf(true, false)) {
            val scheme = jeevesColorScheme(dark)
            val r = ratio(scheme.onSurface, scheme.surfaceContainer)
            println("classic off-tile ratio dark=$dark: $r")
            assertTrue("off-tile ratio $r (dark=$dark)", r >= 7f)
        }
    }

    @Test
    fun `the on and off tiles differ without relying on hue`() {
        for (dark in listOf(true, false)) {
            val scheme = jeevesColorScheme(dark)
            // Fill (on) vs fill (off): the two tiles must be told apart by lightness alone.
            assertTrue(ratio(scheme.onSurface, scheme.surfaceContainer) >= 3f)
        }
    }
}
