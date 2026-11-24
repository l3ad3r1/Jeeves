package com.hermes.agent.ui.voice

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.agent.ui.chat.components.ThinkingOrb

/**
 * Jeeves listening: the same dotted sphere as when it thinks, held still and flat in silence, with
 * circular ripples radiating out through its dots while the user speaks, stronger the louder they
 * are. When it starts thinking, the same sphere starts spinning and solving from that still pose.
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
    // The recogniser reports about ten levels a second: smooth them so the wave swells, not twitches.
    // (At animator scale 0 the spring snaps to each level instead: still a wave, only less smooth.)
    val lvl by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "voice-level",
    )
    // The frame clock, not an infinite transition, so the wave keeps moving with system
    // animations off (see ThinkingOrb's alwaysAnimate): this orb is how listening shows.
    val clockMs by com.hermes.agent.ui.chat.components.rememberFrameClockMs(running = true)
    val phase = com.hermes.agent.ui.chat.components.loopPhase(clockMs, WAVE_MS)

    ThinkingOrb(
        modifier = modifier,
        diameter = diameter,
        color = color,
        still = true,
        wavePhase = phase,
        // Flat in silence: below the noise gate there is no wave at all.
        waveAmp = ((lvl - NOISE_GATE) / (1f - NOISE_GATE)).coerceIn(0f, 1f),
        alwaysAnimate = true,
    )
}

/** One crest's trip from the centre to the rim. */
private const val WAVE_MS = 1400

/** Mic levels below this (room noise) make no wave: the sphere stays still until the user speaks. */
private const val NOISE_GATE = 0.25f
