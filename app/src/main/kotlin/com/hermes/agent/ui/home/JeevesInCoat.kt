package com.hermes.agent.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.agent.ui.bloub.HermesBot
import com.hermes.agent.ui.home.HermesPersona.Mood

/**
 * Jeeves as the butler: Bloub's face above a tailcoat, white shirt, bow tie and three studs, after
 * the app icon. The face is the live [HermesBot] (moods, customised shape and colour); the coat is
 * drawn here and never changes, so the butler reads the same in every theme.
 *
 * [size] is the face's viewBox, as for [HermesBot]; the coat is drawn about 1.1× as wide.
 */
@Composable
fun JeevesInCoat(
    mood: Mood,
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    arrival: Boolean = false,
) {
    // On a dark background the navy coat all but vanishes; a faint outline keeps its shape (L-011).
    val outline = if (MaterialTheme.colorScheme.background.luminance() < 0.2f) Color.White.copy(alpha = 0.28f) else null
    Column(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "Jeeves, your butler" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The thinking state draws three dots instead of a face, which leaves a headless coat;
        // in the coat Jeeves keeps his face and looks focused (the status line says he is busy).
        val faceMood = if (mood == Mood.THINKING) Mood.FOCUSED else mood
        HermesBot(mood = faceMood, size = size, arrival = arrival, label = null)
        // The face's viewBox leaves room under the ball for its orbit rings; tuck the collar up
        // into that margin so the head sits just above the collar, as in the icon.
        Canvas(
            modifier = Modifier
                .offset(y = -(size * 0.2f))
                .size(width = size * 1.1f, height = size * 0.8f),
        ) { drawCoat(outline) }
    }
}

private val COAT = Color(0xFF151A2D)
private val LAPEL = Color(0xFF262D40)
private val SHIRT = Color(0xFFFFFFFF)
private val INK = Color(0xFF0B0B0B)

/**
 * The coat in unit coordinates (0..1 across, 0..1 down), traced from the icon: rounded shoulders,
 * sides that taper to a curved hem meeting at the centre, a V of shirt from the collar points down
 * to that meeting, satin lapels either side of the V.
 */
private fun DrawScope.drawCoat(outline: Color?) {
    fun p(u: Float, v: Float) = Offset(u * size.width, v * size.height)

    val coat = Path().apply {
        moveTo(p(0.26f, 0f).x, p(0.26f, 0f).y)
        lineTo(p(0.08f, 0.10f).x, p(0.08f, 0.10f).y)
        quadraticTo(p(0f, 0.14f).x, p(0f, 0.14f).y, p(0.01f, 0.28f).x, p(0.01f, 0.28f).y)
        lineTo(p(0.07f, 0.66f).x, p(0.07f, 0.66f).y)
        quadraticTo(p(0.16f, 0.98f).x, p(0.16f, 0.98f).y, p(0.5f, 1f).x, p(0.5f, 1f).y)
        quadraticTo(p(0.84f, 0.98f).x, p(0.84f, 0.98f).y, p(0.93f, 0.66f).x, p(0.93f, 0.66f).y)
        lineTo(p(0.99f, 0.28f).x, p(0.99f, 0.28f).y)
        quadraticTo(p(1f, 0.14f).x, p(1f, 0.14f).y, p(0.92f, 0.10f).x, p(0.92f, 0.10f).y)
        lineTo(p(0.74f, 0f).x, p(0.74f, 0f).y)
        close()
    }
    drawPath(coat, COAT)
    outline?.let { drawPath(coat, it, style = Stroke(width = 1.5.dp.toPx())) }

    // Lapels: from the collar point out to the notch, then down to where the coat closes.
    listOf(1f, -1f).forEach { side ->
        fun m(u: Float) = if (side > 0) u else 1f - u
        val lapel = Path().apply {
            moveTo(p(m(0.26f), 0f).x, 0f)
            lineTo(p(m(0.165f), 0.34f).x, p(0f, 0.34f).y)
            lineTo(p(0.5f, 1f).x, p(0f, 1f).y)
            close()
        }
        drawPath(lapel, LAPEL)
    }

    // The shirt front: a V from the two collar points to where the coat closes.
    val shirt = Path().apply {
        moveTo(p(0.30f, 0f).x, 0f)
        lineTo(p(0.70f, 0f).x, 0f)
        lineTo(p(0.5f, 0.99f).x, p(0f, 0.99f).y)
        close()
    }
    drawPath(shirt, SHIRT)

    // Bow tie: two wings meeting at a knot just under the collar.
    val bowY = 0.10f
    listOf(0.375f, 0.625f).forEach { tip ->
        val wing = Path().apply {
            moveTo(p(0.5f, bowY).x, p(0f, bowY).y)
            lineTo(p(tip, bowY - 0.085f).x, p(0f, bowY - 0.085f).y)
            lineTo(p(tip, bowY + 0.115f).x, p(0f, bowY + 0.115f).y)
            close()
        }
        drawPath(wing, INK)
    }
    drawRect(INK, topLeft = p(0.475f, bowY - 0.045f), size = Size(0.05f * size.width, 0.09f * size.height))

    // Three studs down the shirt.
    val r = 0.032f * size.width
    listOf(0.50f, 0.66f, 0.82f).forEach { v -> drawCircle(INK, radius = r, center = p(0.5f, v)) }
}
