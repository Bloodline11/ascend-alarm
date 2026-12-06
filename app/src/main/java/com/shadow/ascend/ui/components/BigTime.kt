package com.shadow.ascend.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadow.ascend.ui.theme.AscendMotion
import com.shadow.ascend.ui.theme.LocalReduceMotion
import com.shadow.ascend.ui.theme.LocalUse24h

/** Caps font scale for time styles at 1.15 so the hero time never wraps (design.md 1.2). */
@Composable
fun ClampFontScale(max: Float = 1.15f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    if (d.fontScale <= max) {
        content()
    } else {
        CompositionLocalProvider(LocalDensity provides Density(d.density, max), content = content)
    }
}

/**
 * A big time: hours, a receding colon (alpha 0.55, nudged up 8%), minutes, and in 12-hour mode a
 * small am/pm at 40% size (design.md 4.6). [roll] animates changed digits upwards (4.4).
 */
@Composable
fun BigTime(
    minuteOfDay: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    pulseColon: Boolean = false,
    roll: Boolean = true,
    use24h: Boolean = LocalUse24h.current,
) {
    val parts = timeParts(minuteOfDay, use24h)
    val reduce = LocalReduceMotion.current
    val spoken = formatClock(minuteOfDay, use24h)
    ClampFontScale {
        Row(
            modifier = modifier.clearAndSetSemantics { contentDescription = spoken },
            verticalAlignment = Alignment.Bottom,
        ) {
            val digits = parts.hours + parts.minutes
            val hoursLen = parts.hours.length
            digits.forEachIndexed { i, ch ->
                if (i == hoursLen) Colon(style, color, pulseColon && !reduce)
                Digit(ch, style, color, staggerIndex = digits.length - 1 - i, animate = roll && !reduce)
            }
            if (parts.suffix != null) {
                Text(
                    parts.suffix,
                    style = style.copy(fontSize = style.fontSize * 0.4f, letterSpacing = 0.sp),
                    color = color,
                    modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun Colon(style: TextStyle, color: Color, pulse: Boolean) {
    val alpha = if (pulse) {
        val t = rememberInfiniteTransition(label = "colon")
        val a by t.animateFloat(
            initialValue = 0.55f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Reverse),
            label = "colonAlpha",
        )
        a
    } else {
        0.55f
    }
    Text(
        ":",
        style = style.copy(baselineShift = BaselineShift(0.08f), letterSpacing = 0.sp),
        color = color,
        modifier = Modifier.padding(horizontal = 2.dp).alpha(alpha),
    )
}

@Composable
private fun Digit(ch: Char, style: TextStyle, color: Color, staggerIndex: Int, animate: Boolean) {
    if (!animate) {
        Text(ch.toString(), style = style, color = color)
        return
    }
    AnimatedContent(
        targetState = ch,
        transitionSpec = {
            val delay = staggerIndex * 40
            (slideInVertically(tween(AscendMotion.EMPHASIS, delay, AscendMotion.emphasis)) { (it * 0.4f).toInt() } +
                fadeIn(tween(AscendMotion.EMPHASIS, delay))) togetherWith
                (slideOutVertically(tween(AscendMotion.EMPHASIS, delay, AscendMotion.emphasis)) { -(it * 0.4f).toInt() } +
                    fadeOut(tween(AscendMotion.EMPHASIS / 2, delay)))
        },
        label = "digit",
    ) { c ->
        Text(c.toString(), style = style, color = color)
    }
}
