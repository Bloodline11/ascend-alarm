package com.shadow.ascend.ui.reliability

import android.media.AudioManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import com.shadow.ascend.ui.components.AscendIcons
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.AppContainer
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.Oem
import com.shadow.ascend.reliability.CheckId
import com.shadow.ascend.reliability.CheckRow
import com.shadow.ascend.reliability.Fix
import com.shadow.ascend.reliability.OemSettings
import com.shadow.ascend.ui.components.AscendCard
import com.shadow.ascend.ui.components.Dot
import com.shadow.ascend.ui.components.ListGroup
import com.shadow.ascend.ui.components.OutlineButton
import com.shadow.ascend.ui.components.PrimaryButton
import com.shadow.ascend.ui.components.PushScreen
import com.shadow.ascend.ui.components.SectionLabel
import com.shadow.ascend.ui.components.StatusIcon
import com.shadow.ascend.ui.components.SwitchRow
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.Tone
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDay
import com.shadow.ascend.ui.components.formatMinSec
import com.shadow.ascend.ui.components.formatShortDate
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics
import com.shadow.ascend.ui.theme.LocalUse24h
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

data class RelRow(val id: CheckId, val title: String, val supporting: String, val ok: Boolean, val required: Boolean, val fixable: Boolean)

data class OemTip(val key: String, val title: String, val body: String, val done: Boolean, val canOpen: Boolean)

sealed interface TestStatus {
    data object Idle : TestStatus
    data class Pending(val ringsAtMs: Long) : TestStatus
    data object Ringing : TestStatus
    data class Passed(val atMs: Long) : TestStatus
    data object Failed : TestStatus
}

data class ReliabilityState(
    val title: String,
    val rows: List<RelRow>,
    val optional: List<RelRow>,
    val oemName: String?,
    val tips: List<OemTip>,
    val backupOn: Boolean,
    val test: TestStatus,
    val nowMs: Long,
    val onboarding: Boolean,
    /** The last ~20 engine log lines, oldest first, already formatted. */
    val log: List<String> = emptyList(),
) {
    val issues: Int get() = rows.count { !it.ok }
}

data class ReliabilityActions(
    val back: (() -> Unit)? = null,
    val fix: (CheckId) -> Unit = {},
    val fixAll: () -> Unit = {},
    val openTip: (Int) -> Unit = {},
    val toggleTip: (String) -> Unit = {},
    val backup: (Boolean) -> Unit = {},
    val test: () -> Unit = {},
    val cancelTest: () -> Unit = {},
    val next: () -> Unit = {},
    val copyLog: () -> Unit = {},
)

class ReliabilityViewModel(private val c: AppContainer) : ViewModel() {
    private val rowsState = MutableStateFlow<List<CheckRow>>(emptyList())
    val rows: StateFlow<List<CheckRow>> = rowsState.asStateFlow()
    val settings: StateFlow<AppSettings> = c.settings.settings

    fun refresh() {
        // Coming back from a permission screen: re-arm the next alarm (and any pending test) straight away.
        c.wakeFlow.rearmAfterChange("reliability refresh")
        rowsState.value = c.reliability.check()
        logState.value = lastAlarmLog()
    }

    private val logState = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = logState.asStateFlow()

    fun lastAlarmLog(): List<String> {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm:ss", Locale.UK)
        return c.state.recentLog(20).map { e ->
            "${Instant.ofEpochMilli(e.atMs).atZone(ZoneId.systemDefault()).format(fmt)}  ${e.type}: ${e.message}"
        }
    }

    fun guide(context: android.content.Context) = OemSettings.guide(context)

    fun testAlarm(): Long = c.wakeFlow.scheduleTest()

    fun cancelTest() = c.wakeFlow.cancelTest()

    fun rearm() {
        c.wakeFlow.reconcile("manual re-arm")
        refresh()
    }

    fun systemNextAlarmMs(): Long? = c.scheduler.systemNextAlarmClockMs()

    fun testStatus(now: Long): TestStatus {
        val scheduled = c.state.testScheduledAtMs
        val finished = c.state.testFinishedAtMs
        val session = c.state.session.value
        return when {
            session != null && session.isTest && session.phase == RingPhase.RINGING -> TestStatus.Ringing
            scheduled > now -> TestStatus.Pending(scheduled)
            scheduled > 0 && finished >= scheduled - 5_000 -> TestStatus.Passed(finished)
            scheduled > 0 && now > scheduled + 5 * 60_000 -> TestStatus.Failed
            scheduled > 0 -> TestStatus.Ringing
            finished > 0 -> TestStatus.Passed(finished)
            else -> TestStatus.Idle
        }
    }

    fun setBackup(on: Boolean) {
        c.settings.update { it.copy(alarm = it.alarm.copy(backupClockAlarm = on)) }
        c.scheduler.scheduleNext("backup toggled")
    }

    fun toggleTip(key: String) {
        c.settings.update { s -> s.copy(oemTipsDone = if (key in s.oemTipsDone) s.oemTipsDone - key else s.oemTipsDone + key) }
    }
}

/** design.md 3.10 copy for each check; detail from the checker where the design has none. */
fun relRow(row: CheckRow, systemNext: String?): RelRow {
    val (title, supporting) = when (row.id) {
        CheckId.EXACT_ALARM -> "Exact alarms" to "On time, even in battery saver."
        CheckId.FULL_SCREEN -> "Full-screen alerts" to "Shows over the lock screen."
        CheckId.NOTIFICATIONS -> "Notifications" to "Needed for the Wake-Up Check."
        CheckId.BATTERY -> "Battery: unrestricted" to (if (row.ok) "Android won't put Ascend to sleep." else "May stop the alarm.")
        CheckId.BACKGROUND -> "Background activity" to (if (row.ok) "Allowed." else "Restricted. This can stop the alarm.")
        CheckId.ALARM_AUDIBLE -> "Alarm volume" to row.detail
        CheckId.ALARM_ARMED -> "Next alarm is set" to (if (row.ok) (systemNext?.let { "System shows $it." } ?: row.detail) else "Not registered. Fix re-arms it now.")
        else -> row.title to row.detail
    }
    return RelRow(row.id, title, supporting, row.ok, row.required, row.fix != null)
}

@Composable
fun ReliabilityRoute(onBack: (() -> Unit)?, onboarding: Boolean = false, onNext: () -> Unit = {}, onRegisterCode: () -> Unit = {}) {
    val vm = appViewModel { ReliabilityViewModel(it) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val use24h = LocalUse24h.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var fixingAll by rememberSaveable { mutableStateOf(false) }
    var attempted by rememberSaveable { mutableStateOf(listOf<String>()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refresh() }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val guide = remember { vm.guide(context) }
    val systemNext = vm.systemNextAlarmMs()?.let {
        val t = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
        "${formatDay(t.toLocalDate())} ${formatClock(t.toLocalTime(), use24h)}"
    }
    val mapped = rows.map { relRow(it, systemNext) }

    fun fix(id: CheckId) {
        val row = rows.firstOrNull { it.id == id } ?: return
        if (id == CheckId.ALARM_AUDIBLE) {
            val audio = context.getSystemService(AudioManager::class.java)
            val vol = runCatching { audio?.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrNull()
            if (audio != null && vol == 0) {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, (max * 0.8f).toInt().coerceAtLeast(1), 0) }
                vm.refresh()
                return
            }
        }
        when (val f = row.fix) {
            is Fix.Permission -> permission.launch(f.permission)
            is Fix.OpenSettings -> OemSettings.openFirst(context, f.intents)
            Fix.Rearm -> vm.rearm()
            Fix.RegisterCode -> onRegisterCode()
            null -> Unit
        }
    }

    // "Fix all" walks through the failing required rows one after another, once each.
    LaunchedEffect(rows, fixingAll) {
        if (!fixingAll) return@LaunchedEffect
        val nextRow = rows.firstOrNull { it.required && !it.ok && it.fix != null && it.id.name !in attempted }
        if (nextRow == null) {
            fixingAll = false
        } else {
            attempted = attempted + nextRow.id.name
            fix(nextRow.id)
        }
    }

    val tips = if (guide.oem == Oem.PIXEL || guide.oem == Oem.OTHER) {
        emptyList()
    } else {
        guide.steps.mapIndexed { i, step ->
            val key = "${guide.oem.name}:$i"
            val title = step.substringBefore(':').substringAfterLast('>').trim().ifEmpty { step }
            OemTip(key, title, step, key in settings.oemTipsDone, i < guide.shortcuts.size)
        }
    }
    ReliabilityScreen(
        state = ReliabilityState(
            title = if (onboarding) "Make sure it rings" else "Reliability",
            rows = mapped.filter { it.required },
            optional = mapped.filter { !it.required },
            oemName = if (tips.isEmpty()) null else guide.oem.label.substringBefore(' ').uppercase(Locale.UK),
            tips = tips,
            backupOn = settings.alarm.backupClockAlarm,
            test = vm.testStatus(now),
            nowMs = now,
            onboarding = onboarding,
            log = vm.log.collectAsStateWithLifecycle().value.ifEmpty { vm.lastAlarmLog() },
        ),
        actions = ReliabilityActions(
            back = onBack,
            fix = ::fix,
            fixAll = {
                attempted = emptyList()
                fixingAll = true
            },
            openTip = { i -> guide.shortcuts.getOrNull(i)?.let { OemSettings.launch(context, it) } },
            toggleTip = vm::toggleTip,
            backup = vm::setBackup,
            test = { vm.testAlarm(); now = System.currentTimeMillis() },
            cancelTest = { vm.cancelTest(); now = System.currentTimeMillis() },
            next = onNext,
            copyLog = {
                val text = vm.lastAlarmLog().joinToString("\n").ifEmpty { "No alarm activity yet." }
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Ascend last alarm", text))
            },
        ),
    )
}

@Composable
fun ReliabilityScreen(state: ReliabilityState, actions: ReliabilityActions, modifier: Modifier = Modifier) {
    val haptics = LocalHaptics.current
    val previous = remember { mutableMapOf<CheckId, Boolean>() }
    LaunchedEffect(state.rows) {
        val turnedGreen = state.rows.any { r -> previous[r.id] == false && r.ok }
        state.rows.forEach { previous[it.id] = it.ok }
        if (turnedGreen) haptics.confirm()
    }
    PushScreen(
        title = state.title,
        onBack = actions.back,
        modifier = modifier,
        bottomBar = if (state.onboarding) {
            {
                if (state.issues > 0) {
                    PrimaryButton("Fix all", actions.fixAll)
                    TextAction("Continue anyway", actions.next, modifier = Modifier.align(Alignment.CenterHorizontally))
                } else {
                    PrimaryButton("Continue", actions.next)
                }
            }
        } else {
            null
        },
    ) {
        item { Summary(state.issues) }
        if (!state.onboarding && state.issues > 0) {
            item {
                val first = state.rows.firstOrNull { !it.ok }
                if (first != null) {
                    Spacer(Modifier.height(AscendSpace.m))
                    PrimaryButton("Fix next: ${first.title}", { actions.fix(first.id) })
                    Text(
                        "One step at a time. The alarm is re-armed after each one.",
                        style = AscendType.label,
                        color = AscendColors.textTertiary,
                        modifier = Modifier.padding(top = AscendSpace.s, start = 4.dp),
                    )
                }
            }
        }
        item {
            Spacer(Modifier.height(AscendSpace.m))
            ListGroup(rows = state.rows.map<RelRow, @Composable () -> Unit> { r -> { CheckRowView(r, actions.fix) } })
        }
        if (state.optional.isNotEmpty()) {
            item {
                SectionLabel("Optional")
                ListGroup(rows = state.optional.map<RelRow, @Composable () -> Unit> { r -> { CheckRowView(r, actions.fix) } })
            }
        }
        if (state.oemName != null && state.tips.isNotEmpty()) {
            item {
                SectionLabel(state.oemName)
                ListGroup(rows = state.tips.mapIndexed<OemTip, @Composable () -> Unit> { i, tip -> { TipRow(tip, { actions.openTip(i) }, { actions.toggleTip(tip.key) }) } })
                Text(
                    "Your phone can't report these. Tick each one once it's done.",
                    style = AscendType.label,
                    color = AscendColors.textTertiary,
                    modifier = Modifier.padding(top = AscendSpace.s, start = 4.dp),
                )
            }
        }
        item {
            Spacer(Modifier.height(AscendSpace.xl))
            ListGroup(
                rows = listOf<@Composable () -> Unit>({
                    SwitchRow(
                        "Backup alarm in Clock",
                        state.backupOn,
                        actions.backup,
                        supporting = "Sets a Google Clock alarm 10 min later in case Ascend is force stopped.",
                    )
                }),
            )
        }
        if (!state.onboarding) {
            item {
                Spacer(Modifier.height(AscendSpace.xl))
                TestCard(state.test, state.nowMs, actions)
            }
        }
        item {
            SectionLabel("Last alarm")
            LastAlarmCard(state.log, actions.copyLog)
        }
    }
}

@Composable
private fun Summary(issues: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = AscendSpace.s).semantics(mergeDescendants = true) {}) {
        StatusIcon(if (issues == 0) Tone.SUCCESS else Tone.ERROR, size = 40.dp)
        Spacer(Modifier.width(AscendSpace.l))
        Column {
            Text(
                if (issues == 0) "Ascend will ring" else if (issues == 1) "1 setting needs fixing" else "$issues settings need fixing",
                style = AscendType.heading,
                color = AscendColors.textPrimary,
            )
            Text(if (issues == 0) "Checked just now" else "Each one can stop the alarm.", style = AscendType.label, color = AscendColors.textSecondary)
        }
    }
}

@Composable
private fun CheckRowView(r: RelRow, onFix: (CheckId) -> Unit) {
    val tone = when {
        r.ok -> Tone.SUCCESS
        r.required -> Tone.ERROR
        else -> Tone.WARN
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .semantics(mergeDescendants = true) { stateDescription = if (r.ok) "on" else if (r.fixable) "off, fix available" else "off" }
            .padding(start = AscendSpace.l, end = AscendSpace.s, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(targetState = tone, label = "status") { t -> StatusIcon(t) }
        Spacer(Modifier.width(AscendSpace.l))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = AscendType.body, color = AscendColors.textPrimary)
            Text(r.supporting, style = AscendType.label, color = AscendColors.textSecondary)
        }
        Spacer(Modifier.width(AscendSpace.s))
        if (r.ok) {
            Text("On", style = AscendType.label, color = AscendColors.success, modifier = Modifier.padding(end = AscendSpace.m))
        } else if (r.fixable) {
            OutlineButton("Fix", { onFix(r.id) }, contentDescription = "Fix ${r.title}")
        }
    }
}

@Composable
private fun TipRow(tip: OemTip, onOpen: () -> Unit, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = AscendSpace.l, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (tip.done) AscendColors.success else AscendColors.warn)
            Spacer(Modifier.width(AscendSpace.m))
            Text(tip.title, style = AscendType.body, color = AscendColors.textPrimary)
        }
        Text(tip.body, style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(start = 20.dp, top = 2.dp))
        Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tip.canOpen) {
                OutlineButton("Open", onOpen, contentDescription = "Open ${tip.title}")
                Spacer(Modifier.width(AscendSpace.s))
            }
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .toggleable(value = tip.done, role = Role.Checkbox, onValueChange = { onToggle() })
                    .padding(horizontal = AscendSpace.s)
                    .semantics { contentDescription = "Done: ${tip.title}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tip.done) {
                    Icon(AscendIcons.Check, contentDescription = null, tint = AscendColors.success, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (tip.done) "Done" else "Mark done", style = AscendType.label, color = if (tip.done) AscendColors.success else AscendColors.textSecondary)
            }
        }
    }
}

@Composable
private fun TestCard(test: TestStatus, now: Long, actions: ReliabilityActions) {
    val use24h = LocalUse24h.current
    AscendCard(modifier = Modifier.fillMaxWidth()) {
        when (test) {
            is TestStatus.Pending -> {
                Text("Rings in ${formatMinSec((test.ringsAtMs - now) / 1000)}", style = AscendType.timeM, color = AscendColors.textPrimary)
                Text("Lock your phone and wait. It uses your real sound and missions.", style = AscendType.label, color = AscendColors.textSecondary)
                TextAction("Cancel test", actions.cancelTest, modifier = Modifier.padding(top = 4.dp))
            }
            TestStatus.Ringing -> {
                Text("Test ringing", style = AscendType.heading, color = AscendColors.textPrimary)
                Text("Finish the mission to stop it.", style = AscendType.label, color = AscendColors.textSecondary)
            }
            is TestStatus.Passed, TestStatus.Failed, TestStatus.Idle -> {
                if (test is TestStatus.Passed) {
                    val t = Instant.ofEpochMilli(test.atMs).atZone(ZoneId.systemDefault())
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = AscendSpace.m)) {
                        StatusIcon(Tone.SUCCESS)
                        Spacer(Modifier.width(AscendSpace.m))
                        Text("Test passed ${formatShortDate(t.toLocalDate())}, ${formatClock(t.toLocalTime(), use24h)}", style = AscendType.body, color = AscendColors.textPrimary)
                    }
                }
                if (test == TestStatus.Failed) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = AscendSpace.m)) {
                        StatusIcon(Tone.ERROR)
                        Spacer(Modifier.width(AscendSpace.m))
                        Text("The test did not ring on time. Check the rows above and your phone's tips.", style = AscendType.body, color = AscendColors.error)
                    }
                }
                PrimaryButton(if (test == TestStatus.Idle) "Test alarm in 2 min" else "Test again", actions.test)
                Spacer(Modifier.height(AscendSpace.s))
                Text("Lock your phone and wait. It uses your real sound and missions.", style = AscendType.label, color = AscendColors.textSecondary)
            }
        }
    }
}

/** The newest engine log lines in a dark slate card, so a failed alarm explains itself. */
@Composable
private fun LastAlarmCard(lines: List<String>, onCopy: () -> Unit) {
    AscendCard(modifier = Modifier.fillMaxWidth()) {
        if (lines.isEmpty()) {
            Text("Nothing yet. Run a test alarm and the steps appear here.", style = AscendType.body, color = AscendColors.textSecondary)
        } else {
            lines.forEach { line ->
                Text(
                    line,
                    style = AscendType.label,
                    color = if (line.contains(" error:")) AscendColors.error else AscendColors.textSecondary,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
        TextAction("Copy", onCopy, modifier = Modifier.padding(top = AscendSpace.s))
    }
}
