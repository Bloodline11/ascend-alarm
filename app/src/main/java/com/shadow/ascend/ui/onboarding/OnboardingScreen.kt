package com.shadow.ascend.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.components.BigTime
import com.shadow.ascend.ui.components.PrimaryButton
import com.shadow.ascend.ui.components.RiseArc
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Page(val title: String, val body: String)

private val pages = listOf(
    Page("Wake earlier, a little at a time.", "Your alarm moves 10 to 30 minutes earlier every few days until you hit your goal."),
    Page("Get out of bed, not just awake.", "Missions, steps and a check 10 minutes later. Snoozing holds the plan."),
    Page("Miss a day and it waits for you.", "Clean wakes move you on. Bad days hold. No ads, no account, nothing leaves your phone."),
)

/** design.md 3.12: three pages, a 3-segment progress line, Next / Set it up, Skip. */
@Composable
fun OnboardingScreen(onFinish: () -> Unit, initialPage: Int = 0) {
    val pager = rememberPagerState(initialPage = initialPage) { pages.size }
    val scope = rememberCoroutineScope()
    Column(
        Modifier
            .fillMaxSize()
            .background(AscendColors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = AscendSpace.screen),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(pages.size) { i ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(2.dp)
                            .clip(AscendShape.full)
                            .background(if (i <= pager.currentPage) AscendColors.textPrimary else AscendColors.hairlineStrong),
                    )
                }
            }
            Spacer(Modifier.width(AscendSpace.l))
            TextAction("Skip", onFinish)
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (page) {
                        0 -> ArcVisual(active = pager.currentPage == 0)
                        1 -> KeypadVisual(active = pager.currentPage == 1)
                        else -> AdaptVisual()
                    }
                }
                Text(pages[page].title, style = AscendType.title, color = AscendColors.textPrimary)
                Spacer(Modifier.height(AscendSpace.s))
                Text(pages[page].body, style = AscendType.body, color = AscendColors.textSecondary)
                Spacer(Modifier.height(AscendSpace.xxl))
            }
        }
        PrimaryButton(
            if (pager.currentPage == pages.lastIndex) "Set it up" else "Next",
            onClick = {
                if (pager.currentPage == pages.lastIndex) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            },
        )
        Spacer(Modifier.height(AscendSpace.l))
    }
}

/** The Rise Arc animating 08:30 to 06:00 over 2.4 s, once. */
@Composable
private fun ArcVisual(active: Boolean) {
    val reduce = LocalReduceMotion.current
    val p = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(active) {
        if (active && !reduce) {
            p.snapTo(0f)
            delay(300)
            p.animateTo(1f, tween(2400, easing = LinearEasing))
        }
    }
    val minute = 8 * 60 + 30 - (150 * p.value).toInt() / 15 * 15
    RiseArc(
        progress = p.value,
        steps = 10,
        width = 240.dp,
        animate = false,
        startLabel = "08:30",
        goalLabel = "06:00",
        description = "The Rise Arc moving from 08:30 to 06:00",
    ) {
        BigTime(minute, AscendType.timeM, AscendColors.textPrimary, roll = false)
    }
}

/** The maths keypad in miniature, keys lighting in sequence to type 85. */
@Composable
private fun KeypadVisual(active: Boolean) {
    var lit by remember { mutableIntStateOf(-1) }
    var typed by remember { mutableIntStateOf(0) }
    val reduce = LocalReduceMotion.current
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        if (reduce) {
            typed = 2
            return@LaunchedEffect
        }
        while (true) {
            typed = 0
            delay(700)
            lit = 8; delay(260); lit = -1; typed = 1; delay(420)
            lit = 5; delay(260); lit = -1; typed = 2; delay(1800)
        }
    }
    Column(
        Modifier.width(200.dp).semantics { contentDescription = "A small keypad typing 85" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("37 + 48", style = AscendType.timeM, color = AscendColors.textPrimary)
        Spacer(Modifier.height(AscendSpace.s))
        Box(
            Modifier.fillMaxWidth().height(40.dp).clip(AscendShape.rS).background(AscendColors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Text("85".take(typed), style = AscendType.heading, color = AscendColors.textPrimary)
        }
        Spacer(Modifier.height(AscendSpace.m))
        val rows = listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.forEach { n ->
                        val on = n == lit
                        Box(
                            Modifier.size(width = 60.dp, height = 36.dp).clip(AscendShape.rS)
                                .background(if (on) AscendColors.textPrimary else AscendColors.surface2),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("$n", style = AscendType.bodyStrong, color = if (on) AscendColors.bg else AscendColors.textPrimary)
                        }
                    }
                }
            }
        }
    }
}

/** Three dots (clean, clean, held) under a stepped line. */
@Composable
private fun AdaptVisual() {
    Column(Modifier.width(240.dp).semantics { contentDescription = "Two clean days move the line up, a held day keeps it level" }, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(0f, h * 0.85f)
                lineTo(w * 0.33f, h * 0.85f)
                lineTo(w * 0.33f, h * 0.5f)
                lineTo(w * 0.66f, h * 0.5f)
                lineTo(w * 0.66f, h * 0.2f)
                lineTo(w, h * 0.2f)
            }
            drawPath(p, AscendColors.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(AscendColors.hairline, Offset(0f, h - 1f), Offset(w, h - 1f), 1.dp.toPx())
        }
        Spacer(Modifier.height(AscendSpace.l))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Clean" to 0, "Clean" to 0, "Held" to 1).forEach { (label, kind) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val m = Modifier.size(12.dp).clip(AscendShape.full)
                    if (kind == 0) Box(m.background(AscendColors.success)) else Box(m.border(1.5.dp, AscendColors.warn, AscendShape.full))
                    Spacer(Modifier.height(6.dp))
                    Text(label, style = AscendType.label, color = AscendColors.textTertiary, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
