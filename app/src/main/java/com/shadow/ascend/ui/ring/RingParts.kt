package com.shadow.ascend.ui.ring

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Bottom colour of the dawn at ramp position [t] (design.md 4.2). */
fun dawnBottom(t: Float): Color {
    val x = t.coerceIn(0f, 1f)
    return when {
        x < 0.35f -> lerp(AscendColors.dawn1, AscendColors.dawn2, x / 0.35f)
        x < 0.70f -> lerp(AscendColors.dawn2, AscendColors.dawn3, (x - 0.35f) / 0.35f)
        else -> lerp(AscendColors.dawn3, AscendColors.dawn4, (x - 0.70f) / 0.30f)
    }
}

/**
 * The Ringing background: dawn0 at the top warming to C(t) at the bottom, plus a sun below the
 * bottom edge. At t = 1 dawn4 owns the bottom 30% and fades up to 65% height. [dim] lays bg on
 * top for missions (55%) so content stays readable.
 */
@Composable
fun DawnBackground(t: Float, modifier: Modifier = Modifier, dim: Float = 0f, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AscendColors.dawn0)
            .drawBehind {
                val bottom = dawnBottom(t)
                val start = 0.35f + (1f - t) * 0.15f // stop moves up as the sun rises
                val solid = 1f - 0.30f * t
                drawRect(
                    Brush.verticalGradient(
                        0f to AscendColors.dawn0,
                        start to AscendColors.dawn0,
                        solid.coerceAtLeast(start + 0.05f) to bottom,
                        1f to bottom,
                    ),
                )
                val r = size.width * 0.9f
                drawCircle(
                    Brush.radialGradient(
                        listOf(AscendColors.dawn4.copy(alpha = 0.5f * t), Color.Transparent),
                        center = Offset(size.width / 2, size.height * 1.12f),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(size.width / 2, size.height * 1.12f),
                )
                if (dim > 0f) drawRect(AscendColors.bg.copy(alpha = dim))
            },
        content = content,
    )
}

/** Morning sunrise glow: radial at (50%, -10%), radius 140% width, dawn4 at 18% (design.md 3.8). */
fun Modifier.sunriseGlow(alpha: Float): Modifier = this.drawBehind {
    val c = Offset(size.width / 2, -size.height * 0.10f)
    val r = size.width * 1.4f
    drawCircle(
        Brush.radialGradient(listOf(AscendColors.dawn4.copy(alpha = 0.18f * alpha), Color.Transparent), center = c, radius = r),
        radius = r,
        center = c,
    )
}

/**
 * Hold to snooze (design.md 4.3): 1 s press-and-hold fills left to right with surface3,
 * SEGMENT_FREQUENT_TICK every 10%, retracts in 200 ms if released early.
 */
@Composable
fun HoldButton(
    label: String,
    trailing: String?,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    contentColor: Color = AscendColors.textPrimary,
    trailingColor: Color = AscendColors.textSecondary,
    outlineColor: Color = AscendColors.hairlineStrong,
) {
    val haptics = LocalHaptics.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onComplete)
    LaunchedEffect(Unit) {
        snapshotFlow { (progress.value * 10).toInt() }.distinctUntilChanged().collect { step ->
            if (step in 1..9) haptics.frequentTick()
        }
    }
    val holding = progress.value > 0f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(AscendShape.rXL)
            .border(1.5.dp, outlineColor, AscendShape.rXL)
            .semantics {
                role = Role.Button
                contentDescription = "$label. ${trailing ?: ""}. Press and hold for one second."
                onClick(label = "Snooze") {
                    done()
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val fill = scope.launch {
                            progress.animateTo(1f, tween(1000, easing = LinearEasing))
                            haptics.confirm()
                            done()
                            progress.snapTo(0f)
                        }
                        tryAwaitRelease()
                        if (progress.value < 1f && fill.isActive) {
                            fill.cancel()
                            scope.launch { progress.animateTo(0f, tween(200)) }
                        }
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.matchParentSize().drawBehind { drawRect(AscendColors.surface3, size = Size(size.width * progress.value, size.height)) })
        Row(modifier = Modifier.fillMaxWidth().align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(if (holding) "Keep holding" else label, style = AscendType.bodyStrong, color = contentColor)
            if (trailing != null && !holding) {
                Spacer(Modifier.width(10.dp))
                Text(trailing, style = AscendType.label, color = trailingColor)
            }
        }
    }
}

/** A draining ring (Wake-Up Check countdown) or a filling one (steps, shakes). */
@Composable
fun ProgressRing(fraction: Float, size: Dp, stroke: Dp, color: Color, modifier: Modifier = Modifier, track: Color = AscendColors.surface2, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val s = stroke.toPx()
            val d = this.size.minDimension - s
            val tl = Offset((this.size.width - d) / 2, (this.size.height - d) / 2)
            drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(s))
            drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, tl, Size(d, d), style = Stroke(s, cap = StrokeCap.Round))
        }
        content()
    }
}
