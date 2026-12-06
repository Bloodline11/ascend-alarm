@file:OptIn(ExperimentalMaterial3Api::class)

package com.shadow.ascend.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.domain.BedtimePlanner
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.Stats
import com.shadow.ascend.ui.Routes
import com.shadow.ascend.ui.components.ScreenScaffold
import com.shadow.ascend.ui.components.Section
import com.shadow.ascend.ui.components.SwitchRow
import com.shadow.ascend.ui.components.TimePickerDialog
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatDuration
import com.shadow.ascend.ui.components.formatMinute
import com.shadow.ascend.ui.components.formatTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun WelcomeScreen(onStart: () -> Unit) {
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("Ascend", fontSize = 44.sp)
            Text("One alarm that moves earlier only when you have earned it. Clean wakes move you forward, snoozes hold you, falling back asleep rolls you back.")
            Text("Set your plan, then run the reliability check so it rings every morning.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Set up my plan") }
        }
    }
}

@Composable
fun HomeScreen(onNavigate: (String) -> Unit) {
    val vm = appViewModel { HomeViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.refreshIssues()
        onPauseOrDispose { }
    }
    val zone = ZoneId.systemDefault()
    val plan = ui.settings.plan
    val today = LocalDate.now()
    val projection = remember(plan, ui.progress, ui.settings.overrides) {
        RisePlanner.project(plan, ui.progress, today, ui.settings.overrides)
    }
    val stats = remember(ui.records) { Stats.summary(ui.records, today) }

    ScreenScaffold(title = "Ascend", onBack = null) {
        item {
            Section {
                val armed = ui.armed
                if (armed == null || !plan.enabled) {
                    Text("No alarm set", fontSize = 40.sp)
                } else {
                    val at = Instant.ofEpochMilli(armed.triggerAtMs).atZone(zone)
                    Text(formatTime(at.toLocalTime()), fontSize = 64.sp)
                    val minutes = ((armed.triggerAtMs - ui.nowMs) / 60_000).coerceAtLeast(0)
                    Text("${formatDate(at.toLocalDate())}, in ${formatDuration(minutes)}")
                    if (ui.settings.alarm.preAlarmEnabled) {
                        Text("Pre-alarm ${formatTime(at.minusMinutes(ui.settings.alarm.safePreAlarmMinutes.toLong()).toLocalTime())}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val bed = BedtimePlanner.bedtime(at, plan.sleepNeedMinutes)
                    Text("Bed by ${formatTime(bed.toLocalTime())} for ${formatDuration(plan.sleepNeedMinutes.toLong())} of sleep", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SwitchRow("Alarm on", plan.enabled, vm::setEnabled)
            }
        }
        if (ui.issues > 0) {
            item {
                Section("Reliability") {
                    Text("${ui.issues} check(s) need attention before you can trust tomorrow's alarm.", color = MaterialTheme.colorScheme.error)
                    Button(onClick = { onNavigate(Routes.RELIABILITY) }) { Text("Fix now") }
                }
            }
        }
        if (ui.progress.speedUpSuggested && plan.pace.faster() != null) {
            item {
                Section("You are waking easily") {
                    Text("Five quick clean wakes in a row. Move from ${plan.pace.label} to ${plan.pace.faster()?.label}?")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = vm::acceptSpeedUp) { Text("Speed up") }
                        TextButton(onClick = vm::dismissSpeedUp) { Text("Not now") }
                    }
                }
            }
        }
        item {
            Section("Rise Plan") {
                val total = RisePlanner.totalSteps(plan)
                val done = RisePlanner.stepsDone(plan, ui.progress)
                val reached = RisePlanner.isGoalReached(plan, ui.progress)
                Text("${formatMinute(RisePlanner.currentWakeMinute(plan, ui.progress))} now, goal ${formatMinute(plan.goalWakeMinute)}")
                Text(if (reached) "Goal reached. Holding your time every day." else "Step $done of $total, ${plan.pace.label} pace (${plan.stepMinutes} min every ${plan.holdDays} clean day(s))")
                LinearProgressIndicator(progress = { if (total == 0) 1f else done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                if (!reached) {
                    Text(
                        projection.finishDate?.let { "Projected finish ${formatDate(it)} if every wake is clean" } ?: "Paused: no finish date",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Clean streak at this step: ${ui.progress.cleanStreak} of ${plan.holdDays}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SwitchRow("Pause plan", plan.paused, vm::setPaused, "Holds the current time, no progress or rollback")
                OutlinedButton(onClick = { onNavigate(Routes.PLAN) }) { Text("Edit plan") }
            }
        }
        item {
            Section("Streak") {
                Text("${stats.cleanStreak} clean wake(s) in a row, best ${stats.bestStreak}")
                Text("Last 30 days: ${stats.cleanLast30} clean, ${stats.failsLast30} failed. Snoozes this week: ${stats.snoozesLast7Days}")
            }
        }
        val links = listOf(
            "Alarm settings" to Routes.ALARM,
            "Missions" to Routes.MISSIONS,
            "One-off change" to Routes.OVERRIDE,
            "Reliability check" to Routes.RELIABILITY,
            "History and stats" to Routes.HISTORY,
        )
        items(links) { (label, route) ->
            OutlinedButton(onClick = { onNavigate(route) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        }
    }
}

@Composable
fun OverrideScreen(onBack: () -> Unit) {
    val vm = appViewModel { OverrideViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<LocalDate?>(null) }
    val today = LocalDate.now()
    val days = (0L..7L).map { today.plusDays(it) }

    ScreenScaffold(title = "One-off change", onBack = onBack) {
        item {
            Text(
                "Change or skip a single day (early start, late night). That day is neutral: the plan neither advances nor rolls back.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(days) { date ->
            val override = settings.overrides.firstOrNull { it.epochDay == date.toEpochDay() }
            val planned = vm.plannedFor(date)
            Section(formatDate(date)) {
                val plannedText = planned?.let { formatTime(it.toLocalTime()) } ?: "off"
                Text(
                    when {
                        override == null -> "Planned $plannedText"
                        override.minuteOfDay == null -> "No alarm (planned $plannedText)"
                        else -> "Changed to ${formatMinute(override.minuteOfDay)} (planned $plannedText)"
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editing = date }) { Text("Set time") }
                    OutlinedButton(onClick = { vm.set(date, null) }) { Text("Skip") }
                    if (override != null) TextButton(onClick = { vm.clear(date) }) { Text("Clear") }
                }
            }
        }
    }

    editing?.let { date ->
        val initial = vm.plannedFor(date)?.let { it.hour * 60 + it.minute } ?: settings.plan.startWakeMinute
        TimePickerDialog(
            initialMinute = initial,
            title = "Alarm on ${formatDate(date)}",
            onDismiss = { editing = null },
            onConfirm = { m ->
                vm.set(date, m)
                editing = null
            },
        )
    }
}
