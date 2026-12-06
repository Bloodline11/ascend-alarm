package com.shadow.ascend.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendMotion
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalReduceMotion
import kotlin.math.cos
import kotlin.math.sin

private const val START_ANGLE = 160f
private const val SWEEP = 220f
private val SIN20 = sin(Math.toRadians(20.0)).toFloat()

/**
 * The Rise Arc (design.md 4.1): a 220 degree track open at the bottom, one dot per step,
 * an amber progress stroke and a breathing head with a soft glow.
 */
@Composable
fun RiseArc(
    progress: Float,
    steps: Int,
    modifier: Modifier = Modifier,
    width: Dp = 220.dp,
    stroke: Dp = 6.dp,
    startLabel: String? = null,
    goalLabel: String? = null,
    showHead: Boolean = true,
    animate: Boolean = true,
    description: String? = null,
    center: @Composable () -> Unit = {},
) {
    val reduce = LocalReduceMotion.current
    val target = progress.coerceIn(0f, 1f)
    val anim = remember { Animatable(if (reduce || !animate) target else 0f) }
    LaunchedEffect(target, reduce, animate) {
        if (reduce || !animate) anim.snapTo(target) else anim.animateTo(target, AscendMotion.emphasis())
    }
    val breathe = if (reduce || !showHead) {
        1f
    } else {
        val t = rememberInfiniteTransition(label = "arcHead")
        val s by t.animateFloat(1f, 1.08f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse), label = "breathe")
        s
    }
    val pad = stroke * 2.33f
    val radius = width / 2 - pad
    val arcHeight = pad + radius + radius * SIN20 + pad
    Column(modifier = modifier.semantics { if (description != null) contentDescription = description }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier = Modifier.width(width).height(arcHeight)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = radius.toPx()
                val c = Offset(size.width / 2, pad.toPx() + r)
                drawRise(c, r, stroke.toPx(), if (animate) anim.value else target, steps, if (showHead) breathe else 0f)
            }
            Box(
                modifier = Modifier.align(Alignment.TopCenter).offset(y = pad + radius * 0.42f).width(radius * 1.5f),
                contentAlignment = Alignment.Center,
            ) { center() }
        }
        if (startLabel != null || goalLabel != null) {
            Box(modifier = Modifier.width(width).padding(horizontal = pad - 4.dp)) {
                if (startLabel != null) Text(startLabel, style = AscendType.label, color = AscendColors.textTertiary, modifier = Modifier.align(Alignment.CenterStart))
                if (goalLabel != null) Text(goalLabel, style = AscendType.label, color = AscendColors.accent, modifier = Modifier.align(Alignment.CenterEnd), textAlign = TextAlign.End)
            }
        }
    }
}

private fun DrawScope.drawRise(c: Offset, r: Float, strokePx: Float, progress: Float, steps: Int, headScale: Float) {
    val topLeft = Offset(c.x - r, c.y - r)
    val arcSize = Size(r * 2, r * 2)
    drawArc(AscendColors.surface3, START_ANGLE, SWEEP, false, topLeft, arcSize, style = Stroke(strokePx, cap = StrokeCap.Round))
    if (progress > 0f) {
        drawArc(AscendColors.accent, START_ANGLE, SWEEP * progress, false, topLeft, arcSize, style = Stroke(strokePx, cap = StrokeCap.Round))
    }
    if (steps > 1) {
        for (i in 1 until steps) {
            val f = i.toFloat() / steps
            if (f <= progress + 0.0001f) continue
            drawCircle(AscendColors.hairlineStrong, radius = strokePx / 3f, center = pointOn(c, r, f))
        }
    }
    if (headScale > 0f) {
        val head = pointOn(c, r, progress)
        val glow = strokePx * 3.4f * headScale
        drawCircle(Brush.radialGradient(listOf(AscendColors.accentGlow, Color.Transparent), center = head, radius = glow), radius = glow, center = head)
        drawCircle(AscendColors.accent, radius = strokePx * 1.17f * headScale, center = head)
        drawCircle(AscendColors.surface1, radius = strokePx * 0.5f, center = head)
    }
}

private fun pointOn(c: Offset, r: Float, fraction: Float): Offset {
    val a = Math.toRadians((START_ANGLE + SWEEP * fraction).toDouble())
    return Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
}

/** A small arc for the Morning step card. */
@Composable
fun MiniArc(progress: Float, steps: Int, modifier: Modifier = Modifier) {
    RiseArc(progress = progress, steps = steps, width = 56.dp, stroke = 4.dp, showHead = true, animate = false, modifier = modifier)
}
