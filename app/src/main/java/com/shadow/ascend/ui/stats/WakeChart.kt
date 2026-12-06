package com.shadow.ascend.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDay
import com.shadow.ascend.ui.components.formatShortDate
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalUse24h
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val PLOT_HEIGHT = 200.dp
private val GUTTER = 40.dp

/**
 * design.md 3.9: wake time over the range. Earlier is higher, so improvement climbs. Target is
 * an amber step line; wakes are dots (clean), hollow warn rings (snoozed), error crosses at the
 * target height (missed). Tap or drag for a crosshair and a tooltip.
 */
@Composable
fun WakeChart(days: List<ChartDay>, planTarget: Int, description: String, modifier: Modifier = Modifier) {
    val use24h = LocalUse24h.current
    val measurer = rememberTextMeasurer()
    var selected by remember(days) { mutableStateOf<Int?>(null) }
    val values = days.flatMap { listOfNotNull(it.target, it.actual) }.ifEmpty { listOf(planTarget) }
    val lo = floor((values.min() - 15) / 30.0).toInt() * 30
    val hi = ceil((values.max() + 15) / 30.0).toInt() * 30
    val span = (hi - lo).coerceAtLeast(30)
    val hasData = days.any { it.target != null }

    Column(modifier = modifier) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(PLOT_HEIGHT)) {
            val density = LocalDensity.current
            val plotWidthPx = with(density) { (maxWidth - GUTTER).toPx() }
            val n = days.size.coerceAtLeast(1)
            fun indexAt(x: Float) = ((x / plotWidthPx) * n).toInt().coerceIn(0, n - 1)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PLOT_HEIGHT)
                    .semantics { contentDescription = description }
                    .pointerInput(days) {
                        detectTapGestures { o -> selected = if (o.x <= plotWidthPx) indexAt(o.x) else null }
                    }
                    .pointerInput(days) {
                        detectDragGestures(onDragEnd = { }, onDrag = { change, _ -> selected = indexAt(change.position.x.coerceIn(0f, plotWidthPx)) })
                    },
            ) {
                val w = plotWidthPx
                val h = size.height
                val top = 8.dp.toPx()
                val bottom = h - 8.dp.toPx()
                fun y(m: Int) = top + (m - lo).toFloat() / span * (bottom - top)
                fun x(i: Int) = (i + 0.5f) / n * w
                // gridlines and labels every 30 min
                var g = lo
                while (g <= hi) {
                    val yy = y(g)
                    drawLine(AscendColors.hairline, Offset(0f, yy), Offset(w, yy), 1.dp.toPx())
                    val layout = measurer.measure(formatClock(Math.floorMod(g, 1440), use24h), AscendType.label.copy(color = AscendColors.textTertiary, fontSize = AscendType.overline.fontSize))
                    drawText(layout, topLeft = Offset(size.width - layout.size.width, yy - layout.size.height / 2f))
                    g += if (span > 240) 60 else 30
                }
                if (!hasData) {
                    val yy = y(planTarget)
                    drawLine(
                        AscendColors.accent.copy(alpha = 0.5f), Offset(0f, yy), Offset(w, yy), 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
                    )
                    return@Canvas
                }
                drawTarget(days, ::x, ::y)
                days.forEachIndexed { i, d -> drawMarker(d, Offset(x(i), 0f), ::y) }
                selected?.let { i ->
                    drawLine(AscendColors.hairlineStrong, Offset(x(i), top), Offset(x(i), bottom), 1.dp.toPx())
                }
            }
            if (!hasData) {
                val lineY = 8.dp + (PLOT_HEIGHT - 16.dp) * ((planTarget - lo).toFloat() / span)
                val copyY = if (lineY < PLOT_HEIGHT / 2) lineY + 24.dp else lineY - 24.dp - 20.dp
                Text(
                    "Your first wake will appear here.",
                    style = AscendType.label,
                    color = AscendColors.textSecondary,
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = copyY).padding(end = GUTTER)
                        .background(AscendColors.surface1).padding(horizontal = 8.dp),
                )
            }
            selected?.let { i ->
                val d = days.getOrNull(i) ?: return@let
                val xPx = (i + 0.5f) / n * plotWidthPx
                val tooltipW = with(density) { 132.dp.toPx() }
                val left = (xPx - tooltipW / 2).coerceIn(0f, (plotWidthPx - tooltipW).coerceAtLeast(0f))
                Tooltip(d, use24h, Modifier.offset { IntOffset(left.roundToInt(), 0) })
            }
        }
        Spacer(Modifier.height(6.dp))
        if (days.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().padding(end = GUTTER)) {
                Text(formatShortDate(days.first().date), style = AscendType.label, color = AscendColors.textTertiary, modifier = Modifier.weight(1f))
                Text(formatShortDate(days[days.size / 2].date), style = AscendType.label, color = AscendColors.textTertiary)
                Spacer(Modifier.weight(1f))
                Text(formatShortDate(days.last().date), style = AscendType.label, color = AscendColors.textTertiary)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (hasData) Legend()
    }
}

private fun DrawScope.drawTarget(days: List<ChartDay>, x: (Int) -> Float, y: (Int) -> Float) {
    val path = Path()
    var started = false
    var lastY = 0f
    days.forEachIndexed { i, d ->
        val t = d.target ?: return@forEachIndexed
        val left = x(i) - (x(1) - x(0)) / 2
        if (!started) {
            path.moveTo(left, y(t))
            started = true
        } else {
            path.lineTo(left, lastY)
            path.lineTo(left, y(t))
        }
        lastY = y(t)
        path.lineTo(x(i) + (x(1) - x(0)) / 2, lastY)
    }
    drawPath(path, AscendColors.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
}

private fun DrawScope.drawMarker(d: ChartDay, at: Offset, y: (Int) -> Float) {
    val r = 4.dp.toPx()
    when (d.outcome) {
        WakeOutcome.CLEAN -> {
            val m = d.actual ?: d.target ?: return
            val c = Offset(at.x, y(m))
            drawCircle(AscendColors.surface1, radius = r + 2.dp.toPx(), center = c)
            drawCircle(AscendColors.textPrimary, radius = r, center = c)
        }
        WakeOutcome.SOFT_FAIL -> {
            val m = d.actual ?: d.target ?: return
            val c = Offset(at.x, y(m))
            drawCircle(AscendColors.surface1, radius = r + 2.dp.toPx(), center = c)
            drawCircle(AscendColors.warn, radius = r - 1.dp.toPx(), center = c, style = Stroke(2.dp.toPx()))
        }
        WakeOutcome.FAIL -> {
            val m = d.target ?: return
            val c = Offset(at.x, y(m))
            val s = r
            drawCircle(AscendColors.surface1, radius = r + 2.dp.toPx(), center = c)
            drawLine(AscendColors.error, Offset(c.x - s, c.y - s), Offset(c.x + s, c.y + s), 2.dp.toPx(), cap = StrokeCap.Round)
            drawLine(AscendColors.error, Offset(c.x + s, c.y - s), Offset(c.x - s, c.y + s), 2.dp.toPx(), cap = StrokeCap.Round)
        }
        null -> Unit
    }
}

@Composable
private fun Tooltip(d: ChartDay, use24h: Boolean, modifier: Modifier) {
    Column(
        modifier = modifier
            .widthIn(min = 132.dp)
            .clip(AscendShape.rS)
            .background(AscendColors.surface4)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text("${formatDay(d.date)} ${d.date.dayOfMonth} ${d.date.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }}", style = AscendType.label, color = AscendColors.textPrimary)
        d.target?.let { Text("Target ${formatClock(Math.floorMod(it, 1440), use24h)}", style = AscendType.label, color = AscendColors.textSecondary) }
        d.actual?.let { Text("Woke ${formatClock(Math.floorMod(it, 1440), use24h)}", style = AscendType.label, color = AscendColors.textSecondary) }
        Text(
            when (d.outcome) {
                WakeOutcome.CLEAN -> "Clean"
                WakeOutcome.SOFT_FAIL -> "Snoozed"
                WakeOutcome.FAIL -> "Missed"
                null -> "No alarm"
            },
            style = AscendType.label,
            color = when (d.outcome) {
                WakeOutcome.CLEAN -> AscendColors.success
                WakeOutcome.SOFT_FAIL -> AscendColors.warn
                WakeOutcome.FAIL -> AscendColors.error
                null -> AscendColors.textTertiary
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LegendItem("Target") { drawLine(AscendColors.accent, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx()) }
        LegendItem("Woke") { drawCircle(AscendColors.textPrimary, radius = size.height / 2) }
        LegendItem("Snoozed") { drawCircle(AscendColors.warn, radius = size.height / 2 - 1.dp.toPx(), style = Stroke(1.5.dp.toPx())) }
        LegendItem("Missed") {
            val o = (size.width - size.height) / 2
            drawLine(AscendColors.error, Offset(o, 0f), Offset(o + size.height, size.height), 1.5.dp.toPx())
            drawLine(AscendColors.error, Offset(o + size.height, 0f), Offset(o, size.height), 1.5.dp.toPx())
        }
    }
}

@Composable
private fun LegendItem(text: String, draw: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
        Canvas(Modifier.width(14.dp).height(8.dp), onDraw = draw)
        Spacer(Modifier.width(6.dp))
        Text(text, style = AscendType.label, color = AscendColors.textSecondary, maxLines = 1)
    }
}

