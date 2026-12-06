@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.shadow.ascend.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.Pace
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.WeekendMode
import com.shadow.ascend.ui.components.ScreenScaffold
import com.shadow.ascend.ui.components.Section
import com.shadow.ascend.ui.components.SliderRow
import com.shadow.ascend.ui.components.TimeButton
import com.shadow.ascend.ui.components.TimePickerDialog
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatDuration
import com.shadow.ascend.ui.components.formatTime

private enum class PickTarget { START, GOAL }

@Composable
fun PlanScreen(onBack: () -> Unit, onSaved: (firstTime: Boolean) -> Unit) {
    val vm = appViewModel { PlanViewModel(it) }
    val draft = vm.draft
    var picking by remember { mutableStateOf<PickTarget?>(null) }
    val projection = remember(draft, vm.restartsPlan) { vm.projection(draft) }

    ScreenScaffold(title = if (vm.firstTime) "Your Rise Plan" else "Edit plan", onBack = onBack) {
        item {
            Section("Times") {
                TimeButton("I wake up now at", draft.startWakeMinute) { picking = PickTarget.START }
                TimeButton("I want to wake at", draft.goalWakeMinute) { picking = PickTarget.GOAL }
                vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!vm.firstTime && vm.restartsPlan) {
                    Text("Changing these times restarts the plan from today.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Section("Pace") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pace.entries.forEach { p ->
                        FilterChip(selected = draft.pace == p, onClick = { vm.edit { it.copy(pace = p) } }, label = { Text(p.label) })
                    }
                }
                Text("${draft.stepMinutes} min earlier after ${draft.holdDays} clean wake(s) in a row")
                if (draft.pace.needsWarning) {
                    Text("Aggressive moves faster than the evidence supports without bright morning light. Expect fails.", color = MaterialTheme.colorScheme.error)
                }
                if (draft.pace == Pace.CUSTOM) {
                    SliderRow("Minutes per step", draft.customStepMinutes, 5..60, 5, { "$it min" }) { v -> vm.edit { it.copy(customStepMinutes = v) } }
                    SliderRow("Clean days per step", draft.customHoldDays, 1..7, 1, { "$it" }) { v -> vm.edit { it.copy(customHoldDays = v) } }
                }
            }
        }
        item {
            Section("Weekends") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeekendMode.entries.forEach { m ->
                        FilterChip(selected = draft.weekendMode == m, onClick = { vm.edit { it.copy(weekendMode = m) } }, label = { Text(m.label) })
                    }
                }
                if (draft.weekendMode == WeekendMode.SLEEP_IN) {
                    SliderRow("Sleep-in", draft.sleepInMinutes.coerceIn(0, PlanConfig.MAX_SLEEP_IN_MINUTES), 0..PlanConfig.MAX_SLEEP_IN_MINUTES, 15, { "+$it min" }) { v ->
                        vm.edit { it.copy(sleepInMinutes = v) }
                    }
                }
                Text(
                    if (draft.weekendMode == WeekendMode.SAME_AS_WEEKDAYS) "Weekends count like any other day." else "Weekends hold your step. Fails still count.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Section("Sleep") {
                SliderRow("Sleep need", draft.sleepNeedMinutes, 360..600, 15, { formatDuration(it.toLong()) }) { v -> vm.edit { it.copy(sleepNeedMinutes = v) } }
                Text("Bedtime moves earlier with your wake time. Reminders come 60 and 15 minutes before.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Section("Projection") {
                Text(projection.finishDate?.let { "Goal on ${formatDate(it)} if every wake is clean" } ?: "No finish date")
                val changes = projection.days.filterIndexed { i, d -> i == 0 || d.alarm?.toLocalTime() != projection.days[i - 1].alarm?.toLocalTime() }
                changes.take(30).forEach { d ->
                    val kind = if (d.kind == DayKind.HOLD) " (weekend)" else ""
                    Text("${formatDate(d.date)}: ${d.alarm?.let { formatTime(it.toLocalTime()) } ?: "off"}$kind", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Button(onClick = { if (vm.save()) onSaved(vm.firstTime) }, enabled = vm.error == null, modifier = Modifier.fillMaxWidth()) {
                Text(if (vm.restartsPlan) "Start plan" else "Save")
            }
        }
    }

    picking?.let { target ->
        TimePickerDialog(
            initialMinute = if (target == PickTarget.START) draft.startWakeMinute else draft.goalWakeMinute,
            title = if (target == PickTarget.START) "Current wake time" else "Goal wake time",
            onDismiss = { picking = null },
            onConfirm = { m ->
                vm.edit { if (target == PickTarget.START) it.copy(startWakeMinute = m) else it.copy(goalWakeMinute = m) }
                picking = null
            },
        )
    }
}
