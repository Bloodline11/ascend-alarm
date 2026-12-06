package com.shadow.ascend.ui.plan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.shadow.ascend.domain.Pace
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.WeekendMode
import com.shadow.ascend.ui.components.AscendCard
import com.shadow.ascend.ui.components.AscendIcons
import com.shadow.ascend.ui.components.BigTime
import com.shadow.ascend.ui.components.ChipRow
import com.shadow.ascend.ui.components.ListGroup
import com.shadow.ascend.ui.components.ListRow
import com.shadow.ascend.ui.components.PaceCard
import com.shadow.ascend.ui.components.PrimaryButton
import com.shadow.ascend.ui.components.PushScreen
import com.shadow.ascend.ui.components.SectionLabel
import com.shadow.ascend.ui.components.SegmentedControl
import com.shadow.ascend.ui.components.Stepper
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatDurationCompact
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalUse24h
import java.time.LocalDate

data class PlanSetupState(
    val draft: PlanConfig,
    val title: String,
    val error: String?,
    val primaryLabel: String,
    val points: List<ProjectionPoint>,
    val finishDate: LocalDate?,
    val startsLine: String,
    val showCustom: Boolean = draft.pace == Pace.CUSTOM,
)

data class PlanSetupActions(
    val edit: ((PlanConfig) -> PlanConfig) -> Unit = {},
    val save: () -> Unit = {},
    val back: (() -> Unit)? = null,
    val pickStart: () -> Unit = {},
    val pickGoal: () -> Unit = {},
    val openAlarm: () -> Unit = {},
    val toggleCustom: () -> Unit = {},
)

@Composable
fun PlanSetupScreen(state: PlanSetupState, actions: PlanSetupActions, modifier: Modifier = Modifier) {
    val d = state.draft
    val use24h = LocalUse24h.current
    PushScreen(
        title = state.title,
        onBack = actions.back,
        modifier = modifier,
        bottomBar = { PrimaryButton(state.primaryLabel, actions.save, enabled = state.error == null) },
    ) {
        item {
            Text("Two times and a pace. Ascend does the rest.", style = AscendType.body, color = AscendColors.textSecondary)
            Spacer(Modifier.height(AscendSpace.l))
            TimesBlock(d, actions, use24h)
            state.error?.let {
                Text(it, style = AscendType.label, color = AscendColors.error, modifier = Modifier.padding(top = AscendSpace.s, start = 4.dp))
            }
        }
        item {
            SectionLabel("Pace")
            val presets = listOf(Pace.GENTLE, Pace.STANDARD, Pace.FAST, Pace.AGGRESSIVE)
            Column(verticalArrangement = Arrangement.spacedBy(AscendSpace.s)) {
                presets.chunked(if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.15f) 1 else 2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(AscendSpace.s), modifier = Modifier.height(IntrinsicSize.Min)) {
                        row.forEach { p ->
                            PaceCard(
                                title = p.label,
                                subtitle = PlanModel.paceSubtitle(p),
                                selected = d.pace == p,
                                onClick = { actions.edit { it.copy(pace = p) } },
                                tag = if (p == Pace.STANDARD) "Best" else null,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(d.pace == Pace.AGGRESSIVE) {
                Row(modifier = Modifier.padding(top = AscendSpace.m), verticalAlignment = Alignment.Top) {
                    Icon(AscendIcons.Warn, contentDescription = null, tint = AscendColors.warn, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(AscendSpace.s))
                    Text("Hard to sustain without bright morning light. Expect more held days.", style = AscendType.label, color = AscendColors.warn)
                }
            }
            TextAction(
                if (d.pace == Pace.CUSTOM) "Custom: ${d.stepMinutes} min every ${d.holdDays} clean ${if (d.holdDays == 1) "day" else "days"}" else "Custom",
                onClick = {
                    if (d.pace != Pace.CUSTOM) actions.edit { it.copy(pace = Pace.CUSTOM) }
                    actions.toggleCustom()
                },
                color = if (d.pace == Pace.CUSTOM) AscendColors.textPrimary else AscendColors.textSecondary,
                modifier = Modifier.padding(top = 4.dp).offset(x = (-12).dp),
            )
            AnimatedVisibility(state.showCustom && d.pace == Pace.CUSTOM) {
                ListGroup(
                    rows = listOf<@Composable () -> Unit>(
                        {
                            Stepper(
                                "Minutes per step", "${d.customStepMinutes} min",
                                onMinus = { actions.edit { it.copy(customStepMinutes = (it.customStepMinutes - 5).coerceIn(5, 30)) } },
                                onPlus = { actions.edit { it.copy(customStepMinutes = (it.customStepMinutes + 5).coerceIn(5, 30)) } },
                                minusEnabled = d.customStepMinutes > 5, plusEnabled = d.customStepMinutes < 30,
                            )
                        },
                        {
                            Stepper(
                                "Clean days per step", "${d.customHoldDays}",
                                onMinus = { actions.edit { it.copy(customHoldDays = (it.customHoldDays - 1).coerceIn(1, 5)) } },
                                onPlus = { actions.edit { it.copy(customHoldDays = (it.customHoldDays + 1).coerceIn(1, 5)) } },
                                minusEnabled = d.customHoldDays > 1, plusEnabled = d.customHoldDays < 5,
                            )
                        },
                    ),
                )
            }
        }
        item {
            Spacer(Modifier.height(AscendSpace.m))
            ProjectionCard(state, use24h)
        }
        item {
            SectionLabel("Weekends")
            val modes = listOf(WeekendMode.HOLD, WeekendMode.SLEEP_IN, WeekendMode.SAME_AS_WEEKDAYS)
            SegmentedControl(
                options = listOf("Hold step", "Sleep in", "As weekdays"),
                selected = modes.indexOf(d.weekendMode).coerceAtLeast(0),
                onSelect = { i -> actions.edit { it.copy(weekendMode = modes[i]) } },
            )
            AnimatedVisibility(d.weekendMode == WeekendMode.SLEEP_IN) {
                ChipRow(
                    options = listOf("+30 min", "+60 min"),
                    selected = if (d.cappedSleepInMinutes >= 60) 1 else 0,
                    onSelect = { i -> actions.edit { it.copy(sleepInMinutes = if (i == 0) 30 else 60) } },
                    modifier = Modifier.padding(top = AscendSpace.s),
                )
            }
            Text(
                if (d.weekendMode == WeekendMode.SAME_AS_WEEKDAYS) "Weekends count as plan days." else "Weekends never move the plan forward.",
                style = AscendType.label,
                color = AscendColors.textSecondary,
                modifier = Modifier.padding(top = AscendSpace.s, start = 4.dp),
            )
        }
        item {
            Spacer(Modifier.height(AscendSpace.xl))
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    {
                        ListRow(
                            "Adaptive pacing",
                            supporting = "Moves on after clean wakes, holds after a snooze, steps back after two misses.",
                            value = "On",
                        )
                    },
                    { ListRow("Starts", value = state.startsLine) },
                    { ListRow("Sound, missions and snooze", chevron = true, onClick = actions.openAlarm) },
                ),
            )
        }
    }
}

@Composable
private fun TimesBlock(d: PlanConfig, actions: PlanSetupActions, use24h: Boolean) {
    val distance = RisePlanner.distanceMinutes(d)
    val bigText = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.15f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(AscendShape.rL)
            .background(AscendColors.surface1)
            .border(1.dp, AscendColors.hairline, AscendShape.rL),
    ) {
        TimeCell(
            label = { Text("Now you wake", style = AscendType.label, color = AscendColors.textSecondary, maxLines = 1) },
            minute = d.startWakeMinute,
            color = AscendColors.textPrimary,
            description = "Now you wake ${formatClock(d.startWakeMinute, use24h)}. Change",
            onClick = actions.pickStart,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(AscendColors.hairline))
        TimeCell(
            label = {
                Text(
                    buildAnnotatedString {
                        append("Goal")
                        if (distance > 0) withStyle(SpanStyle(color = AscendColors.textTertiary)) { append(if (bigText) "\n${formatDurationCompact(distance)} earlier" else " · ${formatDurationCompact(distance)} earlier") }
                    },
                    style = AscendType.label,
                    color = AscendColors.textSecondary,
                    maxLines = if (bigText) 2 else 1,
                )
            },
            minute = d.goalWakeMinute,
            color = AscendColors.accent,
            description = "Goal ${formatClock(d.goalWakeMinute, use24h)}. Change",
            onClick = actions.pickGoal,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TimeCell(label: @Composable () -> Unit, minute: Int, color: Color, description: String, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        label()
        Spacer(Modifier.height(2.dp))
        BigTime(minute, AscendType.timeL.copy(fontSize = AscendType.timeL.fontSize * 0.82f), color, roll = false)
    }
}

@Composable
private fun ProjectionCard(state: PlanSetupState, use24h: Boolean) {
    val d = state.draft
    AscendCard(modifier = Modifier.fillMaxWidth(), shape = AscendShape.rM, contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(formatClock(d.startWakeMinute, use24h), style = AscendType.label, color = AscendColors.textTertiary, modifier = Modifier.weight(1f))
            Text(formatClock(d.goalWakeMinute, use24h), style = AscendType.label, color = AscendColors.accent)
        }
        Crossfade(targetState = state.points, label = "projection") { pts ->
            StepChart(pts, d.startWakeMinute, d.goalWakeMinute, Modifier.fillMaxWidth().padding(vertical = AscendSpace.s).height(44.dp))
        }
        val finish = state.finishDate
        Text(
            buildAnnotatedString {
                if (finish != null && state.error == null) {
                    append("Goal by ")
                    withStyle(SpanStyle(color = AscendColors.textPrimary)) { append(formatDate(finish)) }
                    append(" if every weekday is clean.")
                } else {
                    append("Pick two valid times to see when you get there.")
                }
            },
            style = AscendType.label,
            color = AscendColors.textSecondary,
        )
    }
}

@Composable
fun StepChart(points: List<ProjectionPoint>, startMinute: Int, goalMinute: Int, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.semantics { contentDescription = "Projected plan, rising from start to goal" }) {
        val w = size.width
        val h = size.height
        drawLine(AscendColors.hairline, Offset(0f, h - 1f), Offset(w, h - 1f), 1.dp.toPx())
        if (points.size < 2) return@Canvas
        val maxX = points.last().dayIndex.coerceAtLeast(1).toFloat()
        val span = (startMinute - goalMinute).coerceAtLeast(1).toFloat()
        fun x(i: Int) = i / maxX * w
        fun y(m: Int) = h - 6.dp.toPx() - ((startMinute - m) / span).coerceIn(0f, 1f) * (h - 10.dp.toPx())
        val path = Path()
        path.moveTo(x(points.first().dayIndex), y(points.first().minute))
        for (k in 1 until points.size) {
            val p = points[k]
            path.lineTo(x(p.dayIndex), y(points[k - 1].minute))
            path.lineTo(x(p.dayIndex), y(p.minute))
        }
        path.lineTo(w, y(points.last().minute))
        drawPath(path, AscendColors.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
