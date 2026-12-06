package com.shadow.ascend.ui.history

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shadow.ascend.AppContainer
import com.shadow.ascend.data.db.EventEntity
import com.shadow.ascend.domain.Stats
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import com.shadow.ascend.ui.components.ScreenScaffold
import com.shadow.ascend.ui.components.Section
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatTime
import com.shadow.ascend.ui.theme.AscendColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HistoryViewModel(private val c: AppContainer) : ViewModel() {
    val records: StateFlow<List<WakeRecord>> = c.history.records().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val events: StateFlow<List<EventEntity>> = c.history.events(40).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch(Dispatchers.IO) { runCatching { c.history.flushPending() } }
    }

    suspend fun csv(): String = withContext(Dispatchers.IO) { Stats.toCsv(c.history.allRecords()) }
}

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val vm = appViewModel { HistoryViewModel(it) }
    val records by vm.records.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    val stats = remember(records) { Stats.summary(records, today) }
    val last30 = remember(records) { Stats.last30Days(records, today) }
    val zone = ZoneId.systemDefault()

    ScreenScaffold(title = "History", onBack = onBack) {
        item {
            Section("Stats") {
                Text("Clean streak ${stats.cleanStreak}, best ${stats.bestStreak}")
                Text("Average time to dismiss: ${stats.averageSecondsToDismiss?.let { "${it / 60}m ${it % 60}s" } ?: "none yet"}")
                Text("Snoozes in the last 7 days: ${stats.snoozesLast7Days}")
                Text("Last 30 days: ${stats.cleanLast30} clean, ${stats.failsLast30} failed")
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                    last30.forEach { (_, outcome) ->
                        val color = when (outcome) {
                            WakeOutcome.CLEAN -> AscendColors.success
                            WakeOutcome.SOFT_FAIL -> AscendColors.warn
                            WakeOutcome.FAIL -> AscendColors.error
                            null -> AscendColors.surface3
                        }
                        Box(modifier = Modifier.weight(1f).height(24.dp).background(color))
                    }
                }
                OutlinedButton(onClick = {
                    scope.launch {
                        val csv = vm.csv()
                        val send = Intent(Intent.ACTION_SEND).setType("text/csv")
                            .putExtra(Intent.EXTRA_SUBJECT, "Ascend history")
                            .putExtra(Intent.EXTRA_TEXT, csv)
                        context.startActivity(Intent.createChooser(send, "Export history"))
                    }
                }) { Text("Export CSV") }
            }
        }
        items(records, key = { it.epochDay }) { r ->
            Section(formatDate(LocalDate.ofEpochDay(r.epochDay))) {
                val color = when (r.outcome) {
                    WakeOutcome.CLEAN -> AscendColors.success
                    WakeOutcome.SOFT_FAIL -> AscendColors.warn
                    WakeOutcome.FAIL -> AscendColors.error
                }
                Text(r.outcome.label, color = color)
                Text(
                    buildString {
                        append("Alarm ").append(formatTime(Instant.ofEpochMilli(r.scheduledAtMs).atZone(zone).toLocalTime()))
                        r.secondsToDismiss?.let { append(", up in ${it / 60}m ${it % 60}s") }
                        if (r.snoozes > 0) append(", ${r.snoozes} snooze(s)")
                        if (r.wakeCheckMissed) append(", missed Wake-Up Check")
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (r.reason.isNotBlank() && r.reason != r.outcome.label) Text(r.reason, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Text("Engine log", style = MaterialTheme.typography.titleMedium) }
        items(events, key = { it.id }) { e ->
            val t = Instant.ofEpochMilli(e.atMs).atZone(zone)
            Text("${formatDate(t.toLocalDate())} ${formatTime(t.toLocalTime())}  ${e.type}: ${e.message}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
