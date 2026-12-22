package com.shadow.ascend.ui.stats

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shadow.ascend.AppContainer
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.Stats
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import com.shadow.ascend.ui.LocalSnackbar
import com.shadow.ascend.ui.components.AscendCard
import com.shadow.ascend.ui.components.AscendSheet
import com.shadow.ascend.ui.components.ClampFontScale
import com.shadow.ascend.ui.components.Chip
import com.shadow.ascend.ui.components.Hairline
import com.shadow.ascend.ui.components.SectionLabel
import com.shadow.ascend.ui.components.SlateBackground
import com.shadow.ascend.ui.components.StatusPill
import com.shadow.ascend.ui.components.TabTitleRow
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.Tone
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatSeconds
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalUse24h
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class StatsViewModel(private val c: AppContainer) : ViewModel() {
    val records: StateFlow<List<WakeRecord>> = c.history.records().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), c.state.ledger.value)
    val settings: StateFlow<AppSettings> = c.settings.settings
    val progress: StateFlow<ProgressState> = c.state.progress
    val sleepLog: StateFlow<com.shadow.ascend.data.SleepLog> = com.shadow.ascend.data.SleepLogStore.get(c.appContext).log

    init {
        viewModelScope.launch(Dispatchers.IO) { runCatching { c.history.flushPending() } }
    }

    suspend fun writeCsv(uri: Uri, context: android.content.Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val csv = Stats.toCsv(c.history.allRecords())
            context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray()) } ?: error("no stream")
        }.isSuccess
    }
}

data class StatsActions(
    val range: (StatsRange) -> Unit = {},
    val openDay: (DayRow) -> Unit = {},
    val export: () -> Unit = {},
)

@Composable
fun StatsRoute() {
    val vm = appViewModel { StatsViewModel(it) }
    val records by vm.records.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableStateOf(StatsRange.D30) }
    var day by remember { mutableStateOf<DayRow?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch { snackbar(if (vm.writeCsv(uri, context)) "Exported." else "Could not write the file.") }
    }
    val today = LocalDate.now()
    val sleepLog by vm.sleepLog.collectAsStateWithLifecycle()
    val state = remember(records, settings.plan, progress, range, sleepLog) {
        StatsModel.build(records, settings.plan, progress, range, today, ZoneId.systemDefault(), sleepLog.bedtimes)
    }
    StatsScreen(state, StatsActions(range = { range = it }, openDay = { day = it }, export = { exporter.launch("ascend-stats-$today.csv") }))
    day?.let { DayDetailSheet(it) { day = null } }
}

@Composable
fun StatsScreen(state: StatsState, actions: StatsActions, modifier: Modifier = Modifier) {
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
            TabTitleRow("Stats") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatsRange.entries.forEach { r -> Chip(r.label, state.range == r, { actions.range(r) }) }
                }
            }
            Spacer(Modifier.height(AscendSpace.s))
            // KPI row
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(AscendSpace.s)) {
                Kpi("Clean streak", state.streak.toString(), "Best ${state.best}", Modifier.weight(1f))
                Kpi("Success", state.successPercent?.let { "$it%" } ?: "0%", state.successLine, Modifier.weight(1f))
                Kpi("To dismiss", state.avgDismiss, "avg, min:s", Modifier.weight(1f))
            }
            Spacer(Modifier.height(AscendSpace.cardGap))
            AscendCard(modifier = Modifier.fillMaxWidth()) {
                Text("Wake time", style = AscendType.heading, color = AscendColors.textPrimary)
                Text("Target step and when you got up", style = AscendType.label, color = AscendColors.textSecondary)
                Spacer(Modifier.height(AscendSpace.l))
                WakeChart(state.days, state.planTarget, state.chartDescription)
            }
            Spacer(Modifier.height(AscendSpace.cardGap))
            AscendCard(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Row {
                    Text("Step ${state.stepsDone} of ${state.totalSteps}", style = AscendType.label, color = AscendColors.textPrimary, modifier = Modifier.weight(1f))
                    Text("Goal ${formatClock(state.goalMinute, use24h)}", style = AscendType.label, color = AscendColors.textSecondary)
                }
                Spacer(Modifier.height(AscendSpace.m))
                val f = if (state.totalMinutes == 0) 0f else state.doneMinutes.toFloat() / state.totalMinutes
                Box(Modifier.fillMaxWidth().height(8.dp).clip(AscendShape.rS).background(AscendColors.surface2)) {
                    Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().clip(AscendShape.rS).background(AscendColors.accent))
                }
                Spacer(Modifier.height(AscendSpace.m))
                Text("${state.doneMinutes} of ${state.totalMinutes} min done", style = AscendType.label, color = AscendColors.textSecondary)
            }
            Spacer(Modifier.height(AscendSpace.cardGap))
            ConsistencyCard(state, use24h)
            Spacer(Modifier.height(AscendSpace.cardGap))
            SleepOpportunityCard(state)
            SectionLabel("Last 7 days")
            Column(Modifier.fillMaxWidth().clip(AscendShape.rL).background(AscendColors.surface1)) {
                state.week.forEachIndexed { i, row ->
                    if (i > 0) Hairline(Modifier.padding(start = AscendSpace.cardH))
                    WeekRow(row, use24h) { actions.openDay(row) }
                }
            }
            Spacer(Modifier.height(AscendSpace.l))
            TextAction("Export CSV", actions.export, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun ConsistencyCard(state: StatsState, use24h: Boolean) {
    val c = state.consistency
    AscendCard(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text("Wake time consistency", style = AscendType.heading, color = AscendColors.textPrimary)
        Text("Last 14 mornings, from when you proved you were awake", style = AscendType.label, color = AscendColors.textSecondary)
        Spacer(Modifier.height(AscendSpace.m))
        if (c == null) {
            Text("Needs 4 mornings with a proven wake time.", style = AscendType.body, color = AscendColors.textSecondary)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                ClampFontScale { Text("within ${c.withinMinutes}", style = AscendType.timeM, color = AscendColors.textPrimary, maxLines = 1) }
                Spacer(Modifier.width(6.dp))
                Text("min", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(bottom = 4.dp))
                Spacer(Modifier.weight(1f))
                StatusPill(if (c.onTarget) "On target" else "Spread out", if (c.onTarget) Tone.SUCCESS else Tone.WARN)
            }
            Text(
                "Usual time ${formatClock(c.usualMinute, use24h)}. Target: about 30 minutes either side, weekends included.",
                style = AscendType.label,
                color = AscendColors.textSecondary,
            )
            Spacer(Modifier.height(AscendSpace.s))
            Text(state.consistencyInsight, style = AscendType.label, color = AscendColors.textTertiary)
        }
    }
}

@Composable
private fun SleepOpportunityCard(state: StatsState) {
    AscendCard(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text("Time in bed", style = AscendType.heading, color = AscendColors.textPrimary)
        Text("From Lights out to your proven wake time", style = AscendType.label, color = AscendColors.textSecondary)
        Spacer(Modifier.height(AscendSpace.m))
        val avg = state.sleepAverageMinutes
        if (avg == null) {
            Text("Tap Lights out on Today when you get into bed. Nights without it are skipped.", style = AscendType.body, color = AscendColors.textSecondary)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                ClampFontScale { Text(hoursMinutes(avg), style = AscendType.timeM, color = AscendColors.textPrimary, maxLines = 1) }
                Spacer(Modifier.weight(1f))
                Text("need ${hoursMinutes(state.sleepNeedMinutes)}", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(bottom = 4.dp))
            }
            Text(
                "Average over ${state.nightsLogged} logged ${if (state.nightsLogged == 1) "night" else "nights"}. This is time in bed, not time asleep.",
                style = AscendType.label,
                color = AscendColors.textTertiary,
            )
        }
    }
}

private fun hoursMinutes(minutes: Int): String = "${minutes / 60} h ${minutes % 60} min"

@Composable
private fun Kpi(caption: String, value: String, delta: String, modifier: Modifier) {
    AscendCard(
        modifier = modifier.fillMaxHeight().heightIn(min = 96.dp).semantics(mergeDescendants = true) { contentDescription = "$caption $value, $delta" },
        shape = AscendShape.rM,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(caption, style = AscendType.label, color = AscendColors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        ClampFontScale { Text(value, style = AscendType.timeM, color = AscendColors.textPrimary, maxLines = 1) }
        Text(delta, style = AscendType.label, color = AscendColors.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WeekRow(row: DayRow, use24h: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = row.record != null, onClickLabel = "Open day", onClick = onClick)
            .padding(horizontal = AscendSpace.cardH, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(formatDate(row.date), style = AscendType.body, color = AscendColors.textPrimary, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = AscendSpace.m)) {
            Text(row.target?.let { formatClock(Math.floorMod(it, 1440), use24h) } ?: "Off", style = AscendType.numeric, color = AscendColors.textSecondary)
            row.actual?.let { Text("up ${formatClock(Math.floorMod(it, 1440), use24h)}", style = AscendType.label, color = AscendColors.textTertiary) }
        }
        OutcomeTag(row.outcome)
    }
}

@Composable
fun OutcomeTag(outcome: WakeOutcome?) {
    when (outcome) {
        WakeOutcome.CLEAN -> StatusPill("Clean", Tone.SUCCESS)
        WakeOutcome.SOFT_FAIL -> StatusPill("Snoozed", Tone.WARN)
        WakeOutcome.FAIL -> StatusPill("Missed", Tone.ERROR)
        null -> Text("No alarm", style = AscendType.label, color = AscendColors.textTertiary, modifier = Modifier.width(76.dp))
    }
}

@Composable
private fun DayDetailSheet(row: DayRow, onDismiss: () -> Unit) {
    val r = row.record ?: return
    val use24h = LocalUse24h.current
    val zone = ZoneId.systemDefault()
    fun t(ms: Long?) = ms?.let { formatClock(Instant.ofEpochMilli(it).atZone(zone).toLocalTime(), use24h) }
    AscendSheet(onDismiss = onDismiss, title = formatDate(row.date)) {
        OutcomeTag(r.outcome)
        Spacer(Modifier.height(AscendSpace.m))
        val lines = buildList {
            add("Alarm set for" to t(r.scheduledAtMs))
            t(r.firstRingAtMs)?.let { add("Rang" to it) }
            if (r.snoozes > 0) add("Snoozed" to if (r.snoozes == 1) "Once" else "${r.snoozes} times")
            t(r.dismissedAtMs)?.let { add("Mission done" to it) }
            r.secondsToDismiss?.let { add("Time to dismiss" to formatSeconds(it)) }
            add("Wake-Up Check" to if (r.wakeCheckMissed) "Missed" else if (r.wakeChecksPassed > 0) "Passed" else "Off")
            add("Morning items" to "${r.checklistDone} of 3")
            if (r.reason.isNotBlank() && r.reason != r.outcome.label) add("Note" to r.reason)
        }
        lines.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(k, style = AscendType.body, color = AscendColors.textSecondary, modifier = Modifier.weight(1f))
                Text(v ?: "None", style = AscendType.numeric, color = AscendColors.textPrimary)
            }
        }
    }
}
