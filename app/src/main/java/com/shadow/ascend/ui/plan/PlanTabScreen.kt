package com.shadow.ascend.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.components.AscendCard
import com.shadow.ascend.ui.components.AscendIcons
import com.shadow.ascend.ui.components.Banner
import com.shadow.ascend.ui.components.ClampFontScale
import com.shadow.ascend.ui.components.ListGroup
import com.shadow.ascend.ui.components.ListRow
import com.shadow.ascend.ui.components.RiseArc
import com.shadow.ascend.ui.components.SectionLabel
import com.shadow.ascend.ui.components.SlateBackground
import com.shadow.ascend.ui.components.Stepper
import com.shadow.ascend.ui.components.TabTitleRow
import com.shadow.ascend.ui.components.Tag
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.Tone
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatDuration
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalUse24h

data class PlanTabActions(
    val edit: () -> Unit = {},
    val skipOnce: () -> Unit = {},
    val togglePause: () -> Unit = {},
    val reset: () -> Unit = {},
    val sleepNeed: (Int) -> Unit = {},
    val slowDownYes: () -> Unit = {},
    val slowDownKeep: () -> Unit = {},
)

@Composable
fun PlanTabScreen(state: PlanTabState, actions: PlanTabActions, modifier: Modifier = Modifier) {
    val use24h = LocalUse24h.current
    val plan = state.plan
    SlateBackground(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AscendSpace.screen)
                .padding(bottom = AscendSpace.xl),
        ) {
            TabTitleRow("Plan") { TextAction("Edit", actions.edit, color = AscendColors.textPrimary) }
            state.slowDownOffer?.let { slower ->
                Banner("Two rough mornings. Slow to ${slower.label}?", Tone.WARN, modifier = Modifier.padding(bottom = AscendSpace.m)) {
                    TextAction("Yes", actions.slowDownYes, color = AscendColors.textPrimary)
                    TextAction("Keep", actions.slowDownKeep)
                }
            }
            // 2. Summary card
            AscendCard(modifier = Modifier.fillMaxWidth()) {
                RiseArc(
                    progress = if (state.goalReached) 1f else state.progress,
                    steps = state.totalSteps,
                    width = 260.dp,
                    startLabel = formatClock(plan.startWakeMinute, use24h),
                    goalLabel = formatClock(plan.goalWakeMinute, use24h),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    description = "Step ${state.stepsDone} of ${state.totalSteps}. Now ${formatClock(state.currentMinute, use24h)}, goal ${formatClock(plan.goalWakeMinute, use24h)}.",
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ClampFontScale { Text(formatClock(state.currentMinute, use24h), style = AscendType.timeM, color = AscendColors.textPrimary) }
                        Text(if (state.goalReached) "goal reached" else "step ${state.stepsDone} of ${state.totalSteps}", style = AscendType.label, color = AscendColors.textSecondary, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(AscendSpace.l))
                Text(
                    when {
                        state.goalReached -> "Goal reached"
                        plan.paused -> "Paused"
                        state.finishDate != null -> "Goal by ${formatDate(state.finishDate)}"
                        else -> "Goal date unknown"
                    },
                    style = AscendType.heading,
                    color = AscendColors.textPrimary,
                )
                Text(
                    if (state.goalReached) "Holding ${formatClock(plan.goalWakeMinute, use24h)} every day. Same protection." else "Projected. Moves later if you miss days.",
                    style = AscendType.label,
                    color = AscendColors.textSecondary,
                )
                Spacer(Modifier.height(AscendSpace.m))
                Tag(state.paceLine, fill = AscendColors.surface2, color = AscendColors.textSecondary)
            }

            // 3. Schedule
            SectionLabel("Schedule")
            Column(
                modifier = Modifier.fillMaxWidth().clip(AscendShape.rL).background(AscendColors.surface1),
            ) {
                state.schedule.forEachIndexed { i, row ->
                    if (i > 0 && row.status != StepStatus.CURRENT && state.schedule[i - 1].status != StepStatus.CURRENT) {
                        Box(Modifier.fillMaxWidth().padding(start = AscendSpace.cardH).height(1.dp).background(AscendColors.hairline))
                    }
                    ScheduleRowView(row, use24h)
                }
            }

            // 4. Bedtime
            SectionLabel("Bedtime")
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    {
                        Stepper(
                            "Sleep need",
                            formatDuration(plan.sleepNeedMinutes.toLong()),
                            onMinus = { actions.sleepNeed(plan.sleepNeedMinutes - 15) },
                            onPlus = { actions.sleepNeed(plan.sleepNeedMinutes + 15) },
                            supporting = "Bedtime moves with the plan",
                            minusEnabled = plan.sleepNeedMinutes > 5 * 60,
                            plusEnabled = plan.sleepNeedMinutes < 11 * 60,
                        )
                    },
                ),
            )

            // 5. Actions
            Spacer(Modifier.height(AscendSpace.xl))
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    { ListRow("Skip once", supporting = "A one-off time for the next alarm", chevron = true, onClick = actions.skipOnce) },
                    {
                        ListRow(
                            if (plan.paused) "Resume plan" else "Pause plan",
                            supporting = if (plan.paused) "Pick up from ${formatClock(state.currentMinute, use24h)}" else "Hold ${formatClock(state.currentMinute, use24h)}. No progress, no step back.",
                            onClick = actions.togglePause,
                        )
                    },
                ),
            )
            Spacer(Modifier.height(AscendSpace.xl))
            TextAction("Reset plan", actions.reset, color = AscendColors.error, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun ScheduleRowView(row: ScheduleRow, use24h: Boolean) {
    val current = row.status == StepStatus.CURRENT
    val timeColor = when (row.status) {
        StepStatus.DONE -> AscendColors.textTertiary
        StepStatus.CURRENT -> AscendColors.textPrimary
        StepStatus.FUTURE -> AscendColors.textSecondary
    }
    val spoken = "${formatClock(row.minute, use24h)}, ${row.range}" + when (row.status) {
        StepStatus.DONE -> ", done"
        StepStatus.CURRENT -> ", current step"
        StepStatus.FUTURE -> ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 56.dp)
            .background(if (current) AscendColors.accentMuted else AscendColors.surface1)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(if (current) AscendColors.accent else AscendColors.surface1))
        Spacer(Modifier.width(AscendSpace.cardH - 2.dp))
        Text(formatClock(row.minute, use24h), style = AscendType.numeric, color = timeColor, modifier = Modifier.width(72.dp))
        Text(row.range, style = AscendType.label, color = if (current) AscendColors.textPrimary else timeColor, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = AscendSpace.l)) {
            if (row.hasHold) Tag("hold")
            when (row.status) {
                StepStatus.DONE -> Icon(AscendIcons.Check, contentDescription = null, tint = AscendColors.success, modifier = Modifier.size(16.dp))
                StepStatus.CURRENT -> Text("Now", style = AscendType.label, color = AscendColors.textPrimary)
                StepStatus.FUTURE -> Unit
            }
        }
    }
}
