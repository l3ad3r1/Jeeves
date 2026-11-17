package com.hermes.agent.ui.dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermes.agent.data.homeassistant.HaChartData
import com.hermes.agent.data.homeassistant.HaChartSeries
import com.hermes.agent.data.homeassistant.HaGraphKind
import com.hermes.agent.data.homeassistant.HaPoint
import com.jeeves.core.theme.GeistMono
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Series colours from the active theme, so a chart follows light, dark and the accent. `error` is never used: it means a fault. */
@Composable
internal fun haChartColors(): List<Color> {
    val s = MaterialTheme.colorScheme
    return listOf(s.primary, s.tertiary, s.secondary, s.outline)
}

/** "85.3", "1,204", "0.07": enough digits to read, no more. */
internal fun chartNumber(v: Double): String = when {
    abs(v) >= 1000 -> String.format(Locale.US, "%,.0f", v)
    abs(v) >= 100 -> String.format(Locale.US, "%.0f", v)
    abs(v) >= 10 -> String.format(Locale.US, "%.1f", v).trimEnd('0').trimEnd('.')
    else -> String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}

private fun timeText(t: Long, spanMs: Long, zone: ZoneId): String {
    val pattern = if (spanMs > 36 * 3_600_000L) "EEE d" else "HH:mm"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).withZone(zone).format(Instant.ofEpochMilli(t))
}

/**
 * A line, band or bar chart on a Canvas: three y labels (low, middle, high), three time labels, theme
 * colours, and a scrubber (drag along it, or tap) that reads out the value and time under the
 * finger. The scrubber listens for horizontal drags only, so the list around it still scrolls. With
 * reduced motion the chart simply appears; otherwise it fades in once.
 */
@Composable
internal fun HaChart(
    data: HaChartData,
    colors: List<Color>,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    onScrubStart: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val label = TextStyle(fontSize = 10.sp, fontFamily = GeistMono, color = scheme.onSurfaceVariant)
    var scrubX by remember(data) { mutableStateOf<Float?>(null) }
    var canvasW by remember { mutableFloatStateOf(0f) }
    // Fades in once per chart; with reduced motion it is simply there.
    var shown by remember(data.series.size) { mutableStateOf(reduceMotion) }
    LaunchedEffect(data.series.size) { shown = true }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(if (reduceMotion) 0 else 350), label = "chart-fade")

    val series = data.series
    val all = series.flatMap { it.points + it.lo + it.hi }.filter { !it.isGap }
    val bars = data.kind == HaGraphKind.BARS
    var lo = if (bars) 0.0 else all.minOfOrNull { it.v } ?: 0.0
    var hi = all.maxOfOrNull { it.v } ?: 1.0
    if (hi - lo < 1e-9) { hi += 1.0; if (!bars) lo -= 1.0 }
    val pad = if (bars) (hi - lo) * 0.05 else (hi - lo) * 0.08
    val yLo = if (bars) 0.0 else lo - pad
    val yHi = hi + pad
    val span = (data.toMs - data.fromMs).coerceAtLeast(1)

    val padL = with(density) { 46.dp.toPx() }
    val padR = with(density) { 8.dp.toPx() }
    val padT = with(density) { 6.dp.toPx() }
    val padB = with(density) { 20.dp.toPx() }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // The readout is the scrubber's answer; at rest it says how to use it.
        ScrubReadout(data, scrubX, canvasW, padL, padR, zone, span)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .onSizeChanged { canvasW = it.width.toFloat() }
                .pointerInput(data) { detectTapGestures(onTap = { scrubX = it.x; onScrubStart() }) }
                .pointerInput(data) {
                    detectHorizontalDragGestures(
                        onDragStart = { scrubX = it.x; onScrubStart() },
                        onDragEnd = { scrubX = null },
                        onDragCancel = { scrubX = null },
                        onHorizontalDrag = { change, _ -> scrubX = change.position.x },
                    )
                },
        ) {
            val plotW = size.width - padL - padR
            val plotH = size.height - padT - padB
            if (plotW <= 0f || plotH <= 0f) return@Canvas
            fun x(t: Long) = padL + (t - data.fromMs).toFloat() / span * plotW
            fun y(v: Double) = padT + (1f - ((v - yLo) / (yHi - yLo)).toFloat()) * plotH

            // grid and y labels
            for (i in 0..2) {
                val v = yLo + (yHi - yLo) * i / 2.0
                val gy = y(v)
                drawLine(scheme.outline.copy(alpha = 0.22f), Offset(padL, gy), Offset(size.width - padR, gy), strokeWidth = 1f)
                val text = measurer.measure(chartNumber(v), label)
                drawText(text, topLeft = Offset(padL - text.size.width - 6f, gy - text.size.height / 2f))
            }
            // time labels
            for (i in 0..2) {
                val t = data.fromMs + span * i / 2
                val text = measurer.measure(timeText(t, span, zone), label)
                val tx = when (i) { 0 -> padL; 1 -> padL + plotW / 2 - text.size.width / 2f; else -> size.width - padR - text.size.width }
                drawText(text, topLeft = Offset(tx, size.height - padB + 4f))
            }

            series.forEachIndexed { index, s ->
                val color = colors[index % colors.size].copy(alpha = alpha)
                when (data.kind) {
                    HaGraphKind.BARS -> {
                        val step = s.points.zipWithNext { a, b -> b.t - a.t }.minOrNull()?.takeIf { it > 0 } ?: 3_600_000L
                        val w = (step.toFloat() / span * plotW * 0.72f).coerceAtLeast(2f)
                        for (p in s.points) {
                            if (p.isGap) continue
                            val top = y(p.v)
                            drawRect(color, Offset(x(p.t) + (step.toFloat() / span * plotW - w) / 2f, top), Size(w, y(0.0) - top))
                        }
                    }
                    HaGraphKind.BAND -> {
                        if (s.lo.isNotEmpty() && s.hi.isNotEmpty()) {
                            val band = Path()
                            s.hi.forEachIndexed { i, p -> if (i == 0) band.moveTo(x(p.t), y(p.v)) else band.lineTo(x(p.t), y(p.v)) }
                            s.lo.asReversed().forEach { band.lineTo(x(it.t), y(it.v)) }
                            band.close()
                            drawPath(band, color.copy(alpha = 0.16f * alpha))
                        }
                        drawSeriesLine(s.points, color, ::x, ::y)
                    }
                    HaGraphKind.LINE -> drawSeriesLine(s.points, color, ::x, ::y)
                }
            }

            scrubX?.let { sx ->
                val cx = sx.coerceIn(padL, size.width - padR)
                drawLine(scheme.onSurface.copy(alpha = 0.5f), Offset(cx, padT), Offset(cx, padT + plotH), strokeWidth = 1.5f)
                val t = data.fromMs + ((cx - padL) / plotW * span).toLong()
                series.forEachIndexed { index, s ->
                    nearest(s.points, t)?.let { p ->
                        drawCircle(colors[index % colors.size], 4.5f, Offset(x(p.t).coerceIn(padL, size.width - padR), y(p.v)))
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeriesLine(
    points: List<HaPoint>,
    color: Color,
    x: (Long) -> Float,
    y: (Double) -> Float,
) {
    val path = Path()
    var open = false
    var lone: HaPoint? = null
    for (p in points) {
        if (p.isGap) { open = false; continue }
        if (!open) { path.moveTo(x(p.t), y(p.v)); open = true; lone = p } else { path.lineTo(x(p.t), y(p.v)); lone = null }
    }
    drawPath(path, color, style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    // A single reading is a dot, not an empty chart.
    lone?.let { drawCircle(color, 3f, Offset(x(it.t), y(it.v))) }
    points.lastOrNull { !it.isGap }?.let { drawCircle(color, 3.2f, Offset(x(it.t), y(it.v))) }
}

private fun nearest(points: List<HaPoint>, t: Long): HaPoint? =
    points.filter { !it.isGap }.minByOrNull { abs(it.t - t) }

/** Time and values under the scrubber, or a hint at rest. */
@Composable
private fun ScrubReadout(data: HaChartData, scrubX: Float?, width: Float, padL: Float, padR: Float, zone: ZoneId, span: Long) {
    val scheme = MaterialTheme.colorScheme
    val text = if (scrubX == null) {
        "Touch the chart to read a value"
    } else {
        val plotW = (width - padL - padR).coerceAtLeast(1f)
        val t = data.fromMs + (((scrubX - padL) / plotW).coerceIn(0f, 1f) * span).toLong()
        val parts = data.series.mapNotNull { s ->
            nearest(s.points, t)?.let { p -> (if (data.series.size > 1) "${s.label}: " else "") + chartNumber(p.v) + (if (data.unit.isNotEmpty()) " ${data.unit}" else "") }
        }
        timeText(t, span, zone) + "   " + parts.joinToString("   ")
    }
    Box(Modifier.fillMaxWidth().height(18.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = if (scrubX == null) null else GeistMono,
            color = if (scrubX == null) scheme.outline else scheme.onSurface,
            maxLines = 1,
        )
    }
}

/** A tiny line for a fence header: the shape of the last while, no axes. */
@Composable
internal fun HaSparkline(points: List<HaPoint>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val valid = points.filter { !it.isGap }
        if (valid.size < 2) return@Canvas
        val t0 = valid.first().t
        val t1 = valid.last().t.coerceAtLeast(t0 + 1)
        val lo = valid.minOf { it.v }
        val hi = valid.maxOf { it.v }.let { if (it - lo < 1e-9) lo + 1 else it }
        fun x(t: Long) = (t - t0).toFloat() / (t1 - t0) * size.width
        fun y(v: Double) = size.height * (1f - ((v - lo) / (hi - lo)).toFloat()) * 0.84f + size.height * 0.08f
        val path = Path()
        var open = false
        for (p in points) {
            if (p.isGap) { open = false; continue }
            if (!open) { path.moveTo(x(p.t), y(p.v)); open = true } else path.lineTo(x(p.t), y(p.v))
        }
        drawPath(path, color, style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, 3f, Offset(x(valid.last().t), y(valid.last().v)))
    }
}

/** The colour key under a multi-series chart. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun HaLegend(series: List<HaChartSeries>, colors: List<Color>) {
    if (series.size < 2) return
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        series.forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(colors[i % colors.size]))
                androidx.compose.foundation.layout.Spacer(Modifier.size(5.dp))
                Text(s.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
