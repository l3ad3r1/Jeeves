package com.hermes.agent.ui.chat.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How much of the brain is lit for a reasoning-effort level. */
enum class BrainLight {
    /** Minimal: nothing lit. */
    OFF,
    /** Low: the left half filled. */
    HALF,
    /** Medium: the outline lit. */
    OUTLINE,
    /** High: the whole brain filled. */
    FULL;

    companion object {
        fun forEffort(effort: String): BrainLight = when (effort.lowercase()) {
            "minimal" -> OFF
            "low" -> HALF
            "high" -> FULL
            else -> OUTLINE
        }
    }
}

/**
 * The reasoning-effort button's icon: a brain that lights up with the level. Drawn here rather
 * than taken from the icon set, so one half can light on its own. [lit] is the app accent,
 * [unlit] a dim ink; [ground] is the colour behind it, used for the folds over a filled half.
 */
@Composable
fun EffortBrain(
    light: BrainLight,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    lit: Color = MaterialTheme.colorScheme.primary,
    unlit: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
    ground: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / VIEW
        scale(s, s, pivot = Offset.Zero) {
            // Drawn in the 48-unit box, so the stroke is in those units too.
            val stroke48 = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (light) {
                BrainLight.OFF -> hemispheres { outline(it, unlit, stroke48) }
                BrainLight.OUTLINE -> hemispheres { outline(it, lit, stroke48) }
                BrainLight.FULL -> hemispheres { filled(it, lit, ground, stroke48) }
                BrainLight.HALF -> {
                    filled(left = true, lit, ground, stroke48)
                    outline(left = false, unlit, stroke48)
                }
            }
        }
    }
}

private const val VIEW = 48f

// One hemisphere in a 48×48 box (left side); the right is its mirror about x = 24.
private val HEMISPHERE: Path = PathParser().parsePathString(
    "M24 9 C21 6 15 6 14 10 C9 10 7 15 9 18 C5 20 5 26 9 28 C7 32 10 37 14 36 C15 40 21 42 24 39 Z",
).toPath()
private val FOLDS: Path = PathParser().parsePathString(
    "M14 10 C16 13 18 13 19 16 M9 18 C12 19 14 21 14 24 M9 28 C12 27 15 28 16 31 M24 9 L24 39",
).toPath()

private inline fun DrawScope.hemispheres(draw: DrawScope.(left: Boolean) -> Unit) {
    draw(true)
    draw(false)
}

private fun DrawScope.mirrored(left: Boolean, block: DrawScope.() -> Unit) {
    if (left) block() else scale(-1f, 1f, pivot = Offset(VIEW / 2, VIEW / 2)) { block() }
}

private fun DrawScope.outline(left: Boolean, color: Color, stroke: Stroke) = mirrored(left) {
    drawPath(HEMISPHERE, color, style = stroke)
    drawPath(FOLDS, color, style = stroke)
}

private fun DrawScope.filled(left: Boolean, color: Color, ground: Color, stroke: Stroke) = mirrored(left) {
    drawPath(HEMISPHERE, color)
    drawPath(HEMISPHERE, color, style = stroke)
    drawPath(FOLDS, ground, style = stroke)
}
