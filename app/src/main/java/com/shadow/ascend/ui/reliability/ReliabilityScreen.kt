package com.shadow.ascend.ui.reliability

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.AppContainer
import com.shadow.ascend.reliability.CheckRow
import com.shadow.ascend.reliability.Fix
import com.shadow.ascend.reliability.OemGuide
import com.shadow.ascend.reliability.OemSettings
import com.shadow.ascend.ui.components.ScreenScaffold
import com.shadow.ascend.ui.components.Section
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatTime
import com.shadow.ascend.ui.theme.AscendColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId

class ReliabilityViewModel(private val c: AppContainer) : ViewModel() {
    private val rowsState = MutableStateFlow<List<CheckRow>>(emptyList())
    val rows: StateFlow<List<CheckRow>> = rowsState.asStateFlow()
    private val testState = MutableStateFlow<String?>(null)
    val testMessage: StateFlow<String?> = testState.asStateFlow()

    fun refresh() {
        rowsState.value = c.reliability.check()
    }

    fun guide(context: android.content.Context): OemGuide = OemSettings.guide(context)

    fun testAlarm() {
        val at = c.wakeFlow.scheduleTest()
        testState.value = "Test alarm at ${formatTime(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime())}. Lock the phone now and wait."
    }

    fun rearm() {
        c.wakeFlow.reconcile("manual re-arm")
        refresh()
    }
}

@Composable
fun ReliabilityScreen(onBack: () -> Unit) {
    val vm = appViewModel { ReliabilityViewModel(it) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val testMessage by vm.testMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refresh() }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    val guide = vm.guide(context)

    ScreenScaffold(title = "Reliability", onBack = onBack) {
        item {
            Text("Every required row needs a tick, or the alarm may not ring.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(rows, key = { it.id.name }) { row ->
            Section {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (row.ok) "OK" else if (row.required) "FIX" else "Optional",
                        color = when {
                            row.ok -> AscendColors.success
                            row.required -> AscendColors.error
                            else -> AscendColors.warn
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(row.title, style = MaterialTheme.typography.titleMedium)
                        Text(row.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val fix = row.fix
                if (!row.ok && fix != null) {
                    OutlinedButton(onClick = {
                        when (fix) {
                            is Fix.Permission -> permission.launch(fix.permission)
                            is Fix.OpenSettings -> OemSettings.openFirst(context, fix.intents)
                            Fix.Rearm -> vm.rearm()
                        }
                    }) { Text("Fix") }
                }
            }
        }
        item {
            Section("Your phone: ${guide.oem.label}") {
                guide.steps.forEach { Text("- $it") }
                guide.shortcuts.forEach { s ->
                    OutlinedButton(onClick = { OemSettings.launch(context, s) }, modifier = Modifier.fillMaxWidth()) { Text(s.label) }
                }
            }
        }
        item {
            Section("Test it") {
                Text("Run this with the screen locked. It rings in full with your missions but is not recorded.")
                Button(onClick = vm::testAlarm, modifier = Modifier.fillMaxWidth()) { Text("Test alarm in 2 minutes") }
                testMessage?.let { Text(it) }
                OutlinedButton(onClick = vm::rearm, modifier = Modifier.fillMaxWidth()) { Text("Re-check and re-arm now") }
            }
        }
    }
}
