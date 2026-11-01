package com.hermes.agent.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.agent.ui.bloub.HermesBot
import com.hermes.agent.ui.bloub.botInk
import com.hermes.agent.ui.bloub.rememberBotAppearance
import com.hermes.agent.ui.home.HermesPersona.Mood

/**
 * Jeeves as the butler: Bloub's live face (moods, customised shape and colour) above the torso
 * of the launcher icon: bow tie, two lapels closing into a round body under a V-neck, and three
 * buttons. The torso is drawn in the face's own ink, so the pair reads as one figure in either
 * theme, the way the icon does.
 *
 * [size] is the face's viewBox, as for [HermesBot]; the torso is about as wide.
 */
@Composable
fun JeevesInCoat(
    mood: Mood,
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    arrival: Boolean = false,
) {
    val appearance = rememberBotAppearance()
    val ink = botInk(appearance)
    Column(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "Jeeves, your butler" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The thinking state draws three dots instead of a face, which leaves a headless torso;
        // here Jeeves keeps his face and looks focused (the status line says he is busy).
        val faceMood = if (mood == Mood.THINKING) Mood.FOCUSED else mood
        HermesBot(mood = faceMood, size = size, arrival = arrival, appearance = appearance, label = null)
        // The face's viewBox leaves room under the ball for its orbit rings; tuck the bow tie up
        // into part of that margin so the head floats a little above it, as in the icon.
        Canvas(
            modifier = Modifier
                .offset(y = -(size * 0.13f))
                .size(width = size * 0.92f, height = size * 0.92f * TORSO_H / TORSO_W),
        ) {
            scale(this.size.width / TORSO_W, this.size.height / TORSO_H, pivot = Offset.Zero) {
                translate(-TORSO_X, -TORSO_Y) { drawPath(TORSO, ink) }
            }
        }
    }
}

// The torso part of res/drawable/ic_launcher_foreground.xml (viewport 108), kept in step with it:
// bow tie, both lapels (arcs of the jacket circle, centre 54,55 r33) and the three buttons.
private const val TORSO_X = 21f
private const val TORSO_Y = 23f
private const val TORSO_W = 66f
private const val TORSO_H = 65f

private val TORSO = PathParser().parsePathString(
    "M 44,23 L 44,35 L 52,32 L 52,26 Z " +
        "M 52,26 L 56,26 L 56,32 L 52,32 Z " +
        "M 64,23 L 64,35 L 56,32 L 56,26 Z " +
        "M 38,31 L 32,30 A 33,33 0 0 0 54,88 Z " +
        "M 70,31 L 76,30 A 33,33 0 0 1 54,88 Z " +
        "M 51.4,52 A 2.6,2.6 0 1 1 56.6,52 A 2.6,2.6 0 1 1 51.4,52 Z " +
        "M 51.4,62 A 2.6,2.6 0 1 1 56.6,62 A 2.6,2.6 0 1 1 51.4,62 Z " +
        "M 51.4,72 A 2.6,2.6 0 1 1 56.6,72 A 2.6,2.6 0 1 1 51.4,72 Z",
).toPath()
