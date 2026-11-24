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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.agent.ui.chat.components.ThinkingOrb

/**
 * Jeeves listening: the same dotted sphere as when it thinks, held still, its dots rippling outward
 * in a wave that follows the user's voice: a gentle wave in silence, so it is clearly listening,
 * surging as they speak. One character throughout: waving while it listens, working its puzzle
 * (the spinning ThinkingOrb) while it thinks of the answer.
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

    // The recogniser reports about ten levels a second: smooth them so the wave swells, not twitches.
    val lvl by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "voice-level",
    )
    val phase by rememberInfiniteTransition(label = "listening-wave").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(WAVE_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )

    ThinkingOrb(
        modifier = modifier,
        diameter = diameter,
        color = color,
        still = true,
        wavePhase = if (reducedMotion) 0f else phase,
        waveAmp = if (reducedMotion) 0f else IDLE_WAVE + (1f - IDLE_WAVE) * lvl,
    )
}

/** One crest's trip from the centre to the rim. */
private const val WAVE_MS = 1400

/** The wave's strength in silence: alive, but clearly quieter than when the user speaks. */
private const val IDLE_WAVE = 0.25f
