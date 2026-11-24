package com.hermes.agent.ui.voice

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Jeeves listening: a glowing core that swells with the user's voice, a halo that brightens as
 * they speak, and rings rippling outward, more visible and thicker the louder they are. Still and
 * calm in silence, so it reads at a glance as "I can hear you", unlike the spinning thinking orb.
 *
 * [level] is the mic level, 0 (silence) to 1 (loud), from [TalkSessionController.micLevel].
 */
@Composable
fun ListeningOrb(
    level: Float,
    modifier: Modifier = Modifier,
    diameter: Dp = 220.dp,
    color: Color,
) {
    val context = LocalContext.current
    val reducedMotion = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    // The recogniser reports about ten levels a second: smooth them so the orb moves, not twitches.
    val lvl by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "voice-level",
    )
    val ripple by rememberInfiniteTransition(label = "listening-orb").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "ripple",
    )

    Canvas(modifier = modifier.size(diameter)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val outer = size.minDimension / 2f
        val core = outer * 0.30f * (1f + 0.35f * lvl)

        // Rings: three, a third of a cycle apart, born at the core and fading as they reach the edge.
        if (!reducedMotion) {
            for (i in 0 until RINGS) {
                val p = (ripple + i.toFloat() / RINGS) % 1f
                val r = core + (outer - core) * p
                val alpha = (1f - p) * (0.18f + 0.62f * lvl)
                drawCircle(color.copy(alpha = alpha), radius = r, center = c, style = Stroke(width = (1.5f + 3f * lvl).dp.toPx()))
            }
        }

        // Halo: a soft glow just around the core, brighter while the user speaks.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.22f + 0.33f * lvl), Color.Transparent),
                center = c,
                radius = core * 2.1f,
            ),
            radius = core * 2.1f,
            center = c,
        )

        // Core: lit from the middle, so it reads as a sphere rather than a flat dot.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(color, color.copy(alpha = 0.75f)),
                center = Offset(c.x - core * 0.25f, c.y - core * 0.25f),
                radius = core * 1.2f,
            ),
            radius = core,
            center = c,
        )
    }
}

private const val RINGS = 3
