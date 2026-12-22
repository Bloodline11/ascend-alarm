package com.shadow.ascend.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.AppContainer
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.CaffeineRules
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.Stats
import com.shadow.ascend.domain.TimeFormat
import com.shadow.ascend.ui.LocalSnackbar
import com.shadow.ascend.ui.components.Chip
import com.shadow.ascend.ui.components.ConfirmDialog
import com.shadow.ascend.ui.components.GroupFooter
import com.shadow.ascend.ui.components.ListGroup
import com.shadow.ascend.ui.components.ListRow
import com.shadow.ascend.ui.components.PushScreen
import com.shadow.ascend.ui.components.SectionLabel
import com.shadow.ascend.ui.components.SegmentedControl
import com.shadow.ascend.ui.components.SwitchRow
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatDuration
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings
    val issues = MutableStateFlow(0)

    fun refresh() {
        issues.value = c.reliability.check().count { it.required && !it.ok }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        c.settings.update(transform)
        c.scheduler.scheduleNext("settings")
    }

    /** "Reset everything": plan, alarm settings and progress back to defaults. History stays in Stats. */
    fun resetEverything() {
        c.settings.update { AppSettings(plan = PlanConfig(startEpochDay = LocalDate.now().toEpochDay())) }
        c.state.setProgress(ProgressState())
        c.state.log("settings", "Reset everything")
        c.scheduler.scheduleNext("reset everything")
    }

    suspend fun writeCsv(uri: Uri, context: android.content.Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val csv = Stats.toCsv(c.history.allRecords())
            context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray()) } ?: error("no stream")
        }.isSuccess
    }
}

data class SettingsActions(
    val back: () -> Unit = {},
    val openAlarm: () -> Unit = {},
    val openPlan: () -> Unit = {},
    val openReliability: () -> Unit = {},
    val update: ((AppSettings) -> AppSettings) -> Unit = {},
    val export: () -> Unit = {},
    val reset: () -> Unit = {},
)

@Composable
fun SettingsRoute(onBack: () -> Unit, openAlarm: () -> Unit, openPlan: () -> Unit, openReliability: () -> Unit, onReset: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val issues by vm.issues.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch { snackbar(if (vm.writeCsv(uri, context)) "Exported." else "Could not write the file.") }
    }
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0" }
    SettingsScreen(
        settings = settings,
        issues = issues,
        version = version,
        actions = SettingsActions(
            back = onBack,
            openAlarm = openAlarm,
            openPlan = openPlan,
            openReliability = openReliability,
            update = vm::update,
            export = { exporter.launch("ascend-stats-${LocalDate.now()}.csv") },
            reset = { confirmReset = true },
        ),
    )
    if (confirmReset) ResetDialog(onDismiss = { confirmReset = false }) {
        confirmReset = false
        vm.resetEverything()
        onReset()
    }
}

@Composable
private fun ResetDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var stage by remember { mutableIntStateOf(0) }
    if (stage == 0) {
        ConfirmDialog(
            title = "Reset everything?",
            text = "Your plan, alarm settings and missions go back to the start. Stats stay.",
            confirm = "Continue",
            destructive = true,
            onConfirm = { stage = 1 },
            onDismiss = onDismiss,
        )
    } else {
        ConfirmDialog(
            title = "Type RESET to confirm",
            confirm = "Reset",
            destructive = true,
            confirmEnabled = typed.trim() == "RESET",
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            body = {
                BasicTextField(
                    value = typed,
                    onValueChange = { typed = it.take(10) },
                    singleLine = true,
                    textStyle = AscendType.bodyStrong.copy(color = AscendColors.textPrimary),
                    cursorBrush = SolidColor(AscendColors.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AscendColors.surface2, AscendShape.rS)
                        .border(1.dp, AscendColors.hairlineStrong, AscendShape.rS)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                )
            },
        )
    }
}

@Composable
fun SettingsScreen(settings: AppSettings, issues: Int, version: String, actions: SettingsActions, modifier: Modifier = Modifier) {
    val a = settings.alarm
    val plan = settings.plan
    PushScreen(title = "Settings", onBack = actions.back, modifier = modifier) {
        item {
            SectionLabel("Alarm")
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    { ListRow("Alarm sound and missions", chevron = true, onClick = actions.openAlarm) },
                    { ListRow("Soft wake", value = if (a.preAlarmEnabled) "${a.safePreAlarmMinutes} min before" else "Off", chevron = true, onClick = actions.openAlarm) },
                    { ListRow("Wake-Up Check", value = if (a.safeWakeChecks == 0) "Off" else "+${a.safeWakeCheckInterval} min", chevron = true, onClick = actions.openAlarm) },
                ),
            )
        }
        item {
            SectionLabel("Plan")
            val leads = listOf(60, 45, 15)
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    { ListRow("Rise Plan", chevron = true, onClick = actions.openPlan) },
                    { ListRow("Sleep need", value = formatDuration(plan.sleepNeedMinutes.toLong()), chevron = true, onClick = actions.openPlan) },
                    {
                        SwitchRow("Bedtime reminder", a.bedtimeReminder, { v -> actions.update { it.copy(alarm = it.alarm.copy(bedtimeReminder = v)) } })
                    },
                    {
                        Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                            Text("Remind me", style = AscendType.body, color = AscendColors.textPrimary)
                            Text("Up to two reminders before bed", style = AscendType.label, color = AscendColors.textSecondary)
                            Spacer(Modifier.height(4.dp))
                            MultiChips(leads.map { "$it min" }, leads.map { it in a.bedtimeLeadMinutes }) { i ->
                                actions.update { s ->
                                    val cur = s.alarm.bedtimeLeadMinutes
                                    val v = leads[i]
                                    val next = if (v in cur) cur - v else (cur + v).sortedDescending().take(2)
                                    s.copy(alarm = s.alarm.copy(bedtimeLeadMinutes = next.ifEmpty { listOf(v) }))
                                }
                            }
                        }
                    },
                ),
            )
        }
        item {
            SectionLabel("Sleep science")
            val sc = settings.sleep
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    {
                        SwitchRow(
                            "Morning light reminder",
                            sc.lightReminder,
                            { v -> actions.update { it.copy(sleep = it.sleep.copy(lightReminder = v)) } },
                            supporting = "A nudge 20 minutes after your morning if the 30 minute light timer has not started.",
                        )
                    },
                    {
                        SwitchRow(
                            "Caffeine cut-off",
                            sc.caffeineReminder,
                            { v -> actions.update { it.copy(sleep = it.sleep.copy(caffeineReminder = v)) } },
                            supporting = "A reminder before bedtime. Caffeine 6 hours before bed cut sleep by over an hour in one study.",
                        )
                    },
                    {
                        Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                            Text("Cut-off before bed", style = AscendType.body, color = AscendColors.textPrimary)
                            Text("8 hours leaves a buffer", style = AscendType.label, color = AscendColors.textSecondary)
                            Spacer(Modifier.height(AscendSpace.s))
                            val hours = (CaffeineRules.MIN_HOURS..CaffeineRules.MAX_HOURS).toList()
                            SegmentedControl(
                                options = hours.map { "$it h" },
                                selected = hours.indexOf(sc.safeCaffeineHours),
                                onSelect = { i -> actions.update { it.copy(sleep = it.sleep.copy(caffeineHoursBeforeBed = hours[i])) } },
                            )
                        }
                    },
                ),
            )
            GroupFooter("Wind-down and lights-out reminders use the bedtime reminders above. Tap Lights out on Today to log bedtime.")
        }
        item {
            SectionLabel("Reliability")
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    {
                        ListRow(
                            "Reliability check",
                            value = if (issues == 0) "Protected" else if (issues == 1) "1 issue" else "$issues issues",
                            valueColor = if (issues == 0) AscendColors.textSecondary else AscendColors.error,
                            chevron = true,
                            onClick = actions.openReliability,
                        )
                    },
                    {
                        SwitchRow(
                            "Backup alarm in Clock",
                            a.backupClockAlarm,
                            { v -> actions.update { it.copy(alarm = it.alarm.copy(backupClockAlarm = v)) } },
                            supporting = "A Clock alarm 10 min later, in case Ascend is force stopped.",
                        )
                    },
                ),
            )
        }
        item {
            SectionLabel("Feel")
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    { SwitchRow("Haptics", settings.haptics, { v -> actions.update { it.copy(haptics = v) } }) },
                    {
                        Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                            Text("Time format", style = AscendType.body, color = AscendColors.textPrimary)
                            Spacer(Modifier.height(AscendSpace.s))
                            SegmentedControl(
                                options = TimeFormat.entries.map { it.label },
                                selected = settings.timeFormat.ordinal,
                                onSelect = { i -> actions.update { it.copy(timeFormat = TimeFormat.entries[i]) } },
                            )
                        }
                    },
                ),
            )
        }
        item {
            SectionLabel("Data")
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    { ListRow("Export CSV", supporting = "Every morning, for a spreadsheet", onClick = actions.export) },
                    { ListRow("Reset everything", titleColor = AscendColors.error, onClick = actions.reset) },
                ),
            )
        }
        item {
            SectionLabel("About")
            Text("Ascend $version", style = AscendType.label, color = AscendColors.textTertiary)
            GroupFooter("Built for one person.", Modifier.padding(0.dp))
        }
    }
}

@Composable
private fun MultiChips(options: List<String>, selected: List<Boolean>, onToggle: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(AscendSpace.s)) {
        options.forEachIndexed { i, o -> Chip(o, selected[i], { onToggle(i) }) }
    }
}
