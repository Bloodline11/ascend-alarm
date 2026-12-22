package com.shadow.ascend.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.components.AscendCard
import com.shadow.ascend.ui.components.AscendIcons
import com.shadow.ascend.ui.components.Banner
import com.shadow.ascend.ui.components.BigTime
import com.shadow.ascend.ui.components.CaptionValue
import com.shadow.ascend.ui.components.ClampFontScale
import com.shadow.ascend.ui.components.Dot
import com.shadow.ascend.ui.components.Hairline
import com.shadow.ascend.ui.components.IconAction
import com.shadow.ascend.ui.components.Overline
import com.shadow.ascend.ui.components.PrimaryButton
import com.shadow.ascend.ui.components.RiseArc
import com.shadow.ascend.ui.components.SlateBackground
import com.shadow.ascend.ui.components.Tag
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.Tone
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDuration
import com.shadow.ascend.ui.components.formatOverlineDate
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalUse24h

data class TodayActions(
    val openAlarm: () -> Unit = {},
    val openReliability: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val openPlan: () -> Unit = {},
    val createPlan: () -> Unit = {},
    val skipOnce: () -> Unit = {},
    val testAlarm: () -> Unit = {},
    val speedUp: () -> Unit = {},
    val slowDown: () -> Unit = {},
    val lightsOut: () -> Unit = {},
    val light: com.shadow.ascend.ui.components.LightActions = com.shadow.ascend.ui.components.LightActions(),
)

@Composable
fun TodayScreen(state: TodayState, actions: TodayActions, modifier: Modifier = Modifier) {
    val use24h = LocalUse24h.current
    SlateBackground(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AscendSpace.screen)
                .padding(bottom = AscendSpace.xl),
        ) {
            // 1. Header row
            Row(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                val bigText = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.15f
                Overline(
                    if (bigText) com.shadow.ascend.ui.components.formatDate(state.date).uppercase(java.util.Locale.UK) else formatOverlineDate(state.date),
                    Modifier.weight(1f),
                    maxLines = 1,
                )
                Box(Modifier.padding(start = 12.dp)) { ReliabilityPill(state.issues, actions.openReliability) }
                IconAction(AscendIcons.Gear, "Settings", actions.openSettings, modifier = Modifier.padding(start = 4.dp).padding(end = 0.dp))
            }
            if (state.issues > 0 && state.hasPlan) {
                Spacer(Modifier.height(AscendSpace.s))
                Banner(
                    text = "Alarms may not ring. Fix ${if (state.issues == 1) "1 setting" else "${state.issues} settings"}.",
                    tone = Tone.ERROR,
                ) {
                    TextAction("Fix", actions.openReliability, color = AscendColors.textPrimary)
                }
            }

            if (!state.hasPlan) {
                FirstRun(actions.createPlan)
            } else {
                Hero(state, actions.openAlarm, use24h)
                Spacer(Modifier.height(AscendSpace.xl))
                state.light?.let {
                    com.shadow.ascend.ui.components.LightCard(it, actions.light, compact = true)
                    Spacer(Modifier.height(AscendSpace.cardGap))
                }
                state.earlierBed?.let {
                    Banner(text = it, tone = Tone.WARN)
                    Spacer(Modifier.height(AscendSpace.cardGap))
                }
                ArcCard(state, actions, use24h)
                Spacer(Modifier.height(AscendSpace.cardGap))
                StreakRow(state)
                if (state.lightsOut.visible) {
                    Spacer(Modifier.height(AscendSpace.cardGap))
                    LightsOutRow(state.lightsOut, actions.lightsOut, use24h)
                }
                Spacer(Modifier.height(AscendSpace.s))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AscendSpace.s)) {
                    TextAction("Skip once", actions.skipOnce)
                    TextAction("Test alarm", actions.testAlarm)
                }
            }
        }
    }
}

@Composable
private fun LightsOutRow(l: com.shadow.ascend.domain.LightsOutUi, onClick: () -> Unit, use24h: Boolean) {
    val at = l.loggedAtMs?.let { formatClock(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime(), use24h) }
    AscendCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = AscendSpace.cardH, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text("Lights out", style = AscendType.body, color = AscendColors.textPrimary)
                Text(
                    if (at != null) "Logged at $at" else "Tap when you get into bed.",
                    style = AscendType.label,
                    color = AscendColors.textSecondary,
                )
            }
            if (at == null) com.shadow.ascend.ui.components.OutlineButton("Lights out", onClick) else TextAction("Log again", onClick)
        }
    }
}

@Composable
private fun ReliabilityPill(issues: Int, onClick: () -> Unit) {
    val ok = issues == 0
    val text = if (ok) "Protected" else if (issues == 1) "1 issue" else "$issues issues"
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(AscendShape.full)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Reliability: $text. Opens the reliability check." },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .height(28.dp)
                .clip(AscendShape.full)
                .background(if (ok) AscendColors.surface1 else AscendColors.errorMuted)
                .border(1.dp, if (ok) AscendColors.hairline else AscendColors.error.copy(alpha = 0.3f), AscendShape.full)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Dot(if (ok) AscendColors.success else AscendColors.error)
            Spacer(Modifier.width(8.dp))
            Text(text, style = AscendType.label, color = if (ok) AscendColors.textSecondary else AscendColors.error, maxLines = 1)
        }
    }
}

@Composable
private fun FirstRun(onCreate: () -> Unit) {
    Spacer(Modifier.height(AscendSpace.xl))
    Text("No plan yet", style = AscendType.title, color = AscendColors.textPrimary)
    Spacer(Modifier.height(AscendSpace.s))
    Text(
        "Set your current wake time and your goal. Ascend moves you there gradually.",
        style = AscendType.body,
        color = AscendColors.textSecondary,
    )
    Spacer(Modifier.height(AscendSpace.xl))
    PrimaryButton("Create Rise Plan", onCreate)
    Spacer(Modifier.height(AscendSpace.xl))
    AscendCard(modifier = Modifier.fillMaxWidth()) {
        RiseArc(progress = 0f, steps = 0, showHead = false, modifier = Modifier.align(Alignment.CenterHorizontally), description = "Empty Rise Arc. No plan yet.") {
            Text("Your climb\nstarts here", style = AscendType.label, color = AscendColors.textTertiary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Hero(state: TodayState, onClick: () -> Unit, use24h: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AscendSpace.xl)
            .clickable(onClickLabel = "Open alarm details", onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Overline(state.heroLabel)
            if (state.paused) {
                Spacer(Modifier.width(AscendSpace.s))
                Tag("Paused", fill = AscendColors.warnMuted, color = AscendColors.warn)
            }
            if (state.oneOff) {
                Spacer(Modifier.width(AscendSpace.s))
                Tag("One-off")
            }
        }
        val minute = state.alarmMinute
        if (minute != null) {
            val color = when {
                state.offTomorrow -> AscendColors.textTertiary
                state.paused -> AscendColors.textPrimary
                else -> AscendColors.accent
            }
            BigTime(minute, AscendType.timeXL, color, modifier = Modifier.padding(top = 2.dp))
        }
        val line1 = when {
            state.offTomorrow -> "Off tomorrow"
            else -> state.ringsIn
        }
        if (line1 != null) Text(line1, style = AscendType.body, color = AscendColors.textSecondary)
        val second = buildList {
            if (state.offTomorrow) state.nextLine?.let { add(it) }
            if (state.oneOff) state.resumesLine?.let { add(it) }
            if (!state.offTomorrow && !state.oneOff) {
                state.softWakeMinute?.let { add("Soft wake ${formatClock(it, use24h)}") }
                state.bedByMinute?.let { add("Bed by ${formatClock(it, use24h)}") }
            }
        }
        if (second.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 2.dp)) {
                second.forEach { Text(it, style = AscendType.label, color = AscendColors.textTertiary) }
            }
        }
    }
}

@Composable
private fun ArcCard(state: TodayState, actions: TodayActions, use24h: Boolean) {
    val desc = "Rise Plan: step ${state.stepsDone} of ${state.totalSteps}, ${state.earlierMinutes} minutes earlier than you started."
    AscendCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        Column(modifier = Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.cardV)) {
            RiseArc(
                progress = state.progress,
                steps = state.totalSteps,
                modifier = Modifier.align(Alignment.CenterHorizontally),
                description = desc,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state.goalReached) {
                        Text("Goal reached", style = AscendType.heading, color = AscendColors.textPrimary, textAlign = TextAlign.Center)
                    } else {
                        ClampFontScale { Text(formatDuration(state.earlierMinutes.toLong()), style = AscendType.timeM, color = AscendColors.textPrimary) }
                        Text("earlier than you started", style = AscendType.label, color = AscendColors.textSecondary, textAlign = TextAlign.Center)
                    }
                }
            }
            Spacer(Modifier.height(AscendSpace.s))
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                CaptionValue("Started", formatClock(state.startMinute, use24h), Modifier.weight(1f))
                CaptionValue("Step", "${state.stepsDone} of ${state.totalSteps}", Modifier.weight(1f), align = Alignment.CenterHorizontally)
                CaptionValue("Goal", formatClock(state.goalMinute, use24h), Modifier.weight(1f), align = Alignment.End)
            }
        }
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(onClickLabel = "Open plan", onClick = actions.openPlan)
                .padding(start = AscendSpace.cardH, end = AscendSpace.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(state.footer, style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            when (state.footerAction) {
                FooterAction.SPEED_UP -> TextAction("Yes", actions.speedUp, color = AscendColors.textPrimary)
                FooterAction.SLOW_DOWN -> TextAction("Yes", actions.slowDown, color = AscendColors.textPrimary)
                FooterAction.NONE -> Icon(AscendIcons.Chevron, contentDescription = null, tint = AscendColors.textTertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun StreakRow(state: TodayState) {
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(AscendSpace.cardGap)) {
        AscendCard(
            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 88.dp).semantics(mergeDescendants = true) {},
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text("Clean streak", style = AscendType.label, color = AscendColors.textSecondary)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                ClampFontScale { Text(state.streak.toString(), style = AscendType.timeM, color = AscendColors.textPrimary) }
                Spacer(Modifier.width(6.dp))
                Text(if (state.streak == 1) "day" else "days", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        val spoken = state.week.joinToString(", ") { d ->
            "${d.letter}: " + when (d.state) {
                DotState.CLEAN -> "clean"
                DotState.SOFT -> "snoozed"
                DotState.MISSED -> "missed"
                DotState.EMPTY -> "no alarm"
                DotState.FUTURE -> "to come"
            }
        }
        AscendCard(
            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 88.dp).semantics(mergeDescendants = true) { contentDescription = "This week. $spoken" },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text("This week", style = AscendType.label, color = AscendColors.textSecondary)
            Spacer(Modifier.weight(1f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                state.week.forEach { d -> WeekDotView(d) }
            }
        }
    }
}

@Composable
private fun WeekDotView(d: WeekDot) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val size = 8.dp
        val base = Modifier.size(size).clip(AscendShape.full)
        when (d.state) {
            DotState.CLEAN -> Box(base.background(AscendColors.success))
            DotState.SOFT -> Box(base.border(1.5.dp, AscendColors.warn, AscendShape.full))
            DotState.MISSED -> Box(
                base.background(AscendColors.error).drawWithContent {
                    drawContent()
                    val s = this.size
                    drawLine(AscendColors.surface1, Offset(s.width * 0.28f, s.height * 0.28f), Offset(s.width * 0.72f, s.height * 0.72f), 1.dp.toPx())
                    drawLine(AscendColors.surface1, Offset(s.width * 0.72f, s.height * 0.28f), Offset(s.width * 0.28f, s.height * 0.72f), 1.dp.toPx())
                },
            )
            DotState.EMPTY -> Box(base.background(AscendColors.surface3))
            DotState.FUTURE -> Box(base.border(1.dp, if (d.isToday) AscendColors.textSecondary else AscendColors.hairlineStrong, AscendShape.full))
        }
        Spacer(Modifier.height(6.dp))
        Text(d.letter, style = AscendType.label.copy(fontSize = AscendType.overline.fontSize), color = AscendColors.textTertiary)
    }
}
