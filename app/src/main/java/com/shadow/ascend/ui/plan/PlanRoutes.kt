package com.shadow.ascend.ui.plan

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.ui.LocalSnackbar
import com.shadow.ascend.ui.components.ConfirmDialog
import com.shadow.ascend.ui.components.PrimaryButton
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.TimeWheel
import com.shadow.ascend.ui.components.AscendSheet
import com.shadow.ascend.ui.components.ClampFontScale
import com.shadow.ascend.ui.components.TimeWheelSheet
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatDay
import com.shadow.ascend.ui.today.HomeViewModel
import com.shadow.ascend.ui.today.OverrideViewModel
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalUse24h
import java.time.LocalDate
import java.time.ZonedDateTime

@Composable
fun PlanTabRoute(onEdit: () -> Unit) {
    val vm = appViewModel { HomeViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val state = remember(ui.settings.plan, ui.progress, ui.settings.overrides) {
        PlanModel.tab(ui.settings.plan, ui.progress, RisePlanner.project(ui.settings.plan, ui.progress, today, ui.settings.overrides))
    }
    var skip by rememberSaveable { mutableStateOf(false) }
    var reset by rememberSaveable { mutableStateOf(false) }
    PlanTabScreen(
        state = state,
        actions = PlanTabActions(
            edit = onEdit,
            skipOnce = { skip = true },
            togglePause = { vm.setPaused(!ui.settings.plan.paused) },
            reset = { reset = true },
            sleepNeed = vm::setSleepNeed,
            slowDownYes = vm::acceptSlowDown,
            slowDownKeep = vm::dismissSlowDown,
        ),
    )
    if (skip) SkipOnceSheet(onDismiss = { skip = false })
    if (reset) {
        ConfirmDialog(
            title = "Reset the plan? Your stats stay.",
            confirm = "Reset",
            destructive = true,
            onConfirm = {
                vm.resetPlan()
                reset = false
            },
            onDismiss = { reset = false },
        )
    }
}

/** "Skip once": a one-off time for the next alarm date only (design.md 3.2). */
@Composable
fun SkipOnceSheet(onDismiss: () -> Unit) {
    val vm = appViewModel { OverrideViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val use24h = LocalUse24h.current
    val date = remember {
        val now = ZonedDateTime.now()
        val first = (0L..7L).map { now.toLocalDate().plusDays(it) }.firstOrNull { d ->
            val t = vm.plannedFor(d)
            t != null && t.atZone(now.zone).isAfter(now)
        }
        first ?: now.toLocalDate().plusDays(1)
    }
    val planned = vm.plannedFor(date)?.let { it.hour * 60 + it.minute }
    val existing = settings.overrides.firstOrNull { it.epochDay == date.toEpochDay() }
    var minute by remember { mutableStateOf(existing?.minuteOfDay ?: planned ?: settings.plan.startWakeMinute) }
    AscendSheet(onDismiss = onDismiss, title = "Skip once") {
        Text(
            "Only for ${formatDate(date)}." + (planned?.let { " The plan says ${formatClock(it, use24h)}." } ?: ""),
            style = AscendType.label,
            color = AscendColors.textSecondary,
        )
        Spacer(Modifier.height(AscendSpace.m))
        ClampFontScale { TimeWheel(minuteOfDay = minute, minuteStep = 1, onChange = { minute = it }) }
        Spacer(Modifier.height(AscendSpace.l))
        PrimaryButton("Set ${formatDay(date)} to ${formatClock(minute, use24h)}", onClick = {
            vm.set(date, minute)
            onDismiss()
        })
        TextAction("No alarm on ${formatDay(date)}", onClick = {
            vm.set(date, null)
            onDismiss()
        })
        if (existing != null) {
            TextAction("Back to the plan", onClick = {
                vm.clear(date)
                onDismiss()
            }, color = AscendColors.textPrimary)
        }
    }
}

@Composable
fun PlanSetupRoute(onBack: (() -> Unit)?, onSaved: (firstTime: Boolean) -> Unit, onOpenAlarm: () -> Unit, onboarding: Boolean = false) {
    val vm = appViewModel { PlanViewModel(it) }
    val snackbar = LocalSnackbar.current
    val use24h = LocalUse24h.current
    val draft = vm.draft
    val projection = remember(draft, vm.restartsPlan) { vm.projection(draft) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRestart by rememberSaveable { mutableStateOf(false) }
    var showCustom by rememberSaveable { mutableStateOf(false) }
    val startsLine = remember(draft, vm.restartsPlan) {
        val m = vm.nextAlarmMinuteAfterSave()
        val tomorrow = LocalDate.now().plusDays(1)
        if (vm.restartsPlan) "Tomorrow, ${formatDate(tomorrow)}" else (m?.let { "Next alarm ${formatClock(it, use24h)}" } ?: "Next alarm")
    }
    val doSave = {
        val restart = vm.restartsPlan
        if (vm.save()) {
            if (!vm.firstTime && !restart) {
                vm.nextAlarmMinuteAfterSave()?.let { snackbar("Plan updated. Tomorrow stays ${formatClock(it, use24h)}.") }
            }
            onSaved(vm.firstTime)
        }
    }
    PlanSetupScreen(
        state = PlanSetupState(
            draft = draft,
            title = if (onboarding || vm.firstTime) "Your Rise Plan" else "Rise Plan",
            error = vm.error,
            primaryLabel = if (vm.restartsPlan) "Start plan" else "Save changes",
            points = PlanModel.points(projection),
            finishDate = projection.finishDate,
            startsLine = startsLine,
            showCustom = showCustom,
        ),
        actions = PlanSetupActions(
            edit = vm::edit,
            save = { if (!vm.firstTime && vm.restartsPlan) confirmRestart = true else doSave() },
            back = onBack,
            pickStart = { picking = "start" },
            pickGoal = { picking = "goal" },
            openAlarm = onOpenAlarm,
            toggleCustom = { showCustom = !showCustom },
        ),
    )
    picking?.let { which ->
        val isStart = which == "start"
        TimeWheelSheet(
            title = if (isStart) "Now you wake" else "Goal",
            initialMinute = if (isStart) draft.startWakeMinute else draft.goalWakeMinute,
            minuteStep = 5,
            onDismiss = { picking = null },
            onDone = { m ->
                vm.edit { if (isStart) it.copy(startWakeMinute = m) else it.copy(goalWakeMinute = m) }
                picking = null
            },
        )
    }
    if (confirmRestart) {
        ConfirmDialog(
            title = "Restart the plan?",
            text = "New times start the plan again from ${formatClock(draft.startWakeMinute, use24h)} tomorrow. Your stats stay.",
            confirm = "Restart",
            onConfirm = {
                confirmRestart = false
                doSave()
            },
            onDismiss = { confirmRestart = false },
        )
    }
}
