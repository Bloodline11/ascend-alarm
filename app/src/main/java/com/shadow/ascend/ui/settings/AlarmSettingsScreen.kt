@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.shadow.ascend.ui.settings

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.AppContainer
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.VibrationPattern
import com.shadow.ascend.ui.components.ScreenScaffold
import com.shadow.ascend.ui.components.Section
import com.shadow.ascend.ui.components.SliderRow
import com.shadow.ascend.ui.components.SwitchRow
import com.shadow.ascend.ui.components.appViewModel
import kotlinx.coroutines.flow.StateFlow

class AlarmSettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings

    fun update(transform: (AlarmConfig) -> AlarmConfig) {
        c.settings.update { it.copy(alarm = transform(it.alarm)) }
        c.scheduler.scheduleNext("alarm settings")
    }
}

@Composable
fun AlarmSettingsScreen(onBack: () -> Unit) {
    val vm = appViewModel { AlarmSettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val a = settings.alarm
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
            vm.update { it.copy(soundUri = uri?.toString()) }
        }
    }

    ScreenScaffold(title = "Alarm settings", onBack = onBack) {
        item {
            Section("Sound") {
                Text(if (a.soundUri == null) "Ascend alarm sound" else "Custom sound selected")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        picker.launch(
                            Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true),
                        )
                    }) { Text("Choose sound") }
                    if (a.soundUri != null) TextButton(onClick = { vm.update { it.copy(soundUri = null) } }) { Text("Use default") }
                }
                SwitchRow("Rotate sounds weekly", a.rotateSounds, { v -> vm.update { it.copy(rotateSounds = v) } }, "Stops you getting used to one sound. Ignored when a custom sound is chosen.")
                SliderRow("Volume ramp", a.safeRampSeconds, 10..120, 5, { "$it s" }) { v -> vm.update { it.copy(rampSeconds = v) } }
                SwitchRow("Force alarm volume to max", a.forceMaxAlarmVolume, { v -> vm.update { it.copy(forceMaxAlarmVolume = v) } }, "Restored after the alarm. Plays through silent and Do Not Disturb.")
                SwitchRow("Full brightness when ringing", a.maxBrightness, { v -> vm.update { it.copy(maxBrightness = v) } })
            }
        }
        item {
            Section("Vibration") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VibrationPattern.entries.forEach { p ->
                        FilterChip(selected = a.vibration == p, onClick = { vm.update { it.copy(vibration = p) } }, label = { Text(p.label) })
                    }
                }
            }
        }
        item {
            Section("Pre-alarm") {
                SwitchRow("Gentle tone before the main alarm", a.preAlarmEnabled, { v -> vm.update { it.copy(preAlarmEnabled = v) } }, "Lifts you out of deep sleep first.")
                if (a.preAlarmEnabled) {
                    SliderRow("Minutes before", a.safePreAlarmMinutes, 10..20, 5, { "$it min" }) { v -> vm.update { it.copy(preAlarmMinutes = v) } }
                }
            }
        }
        item {
            Section("Snooze") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Off", 1 to "1 snooze", 2 to "2 snoozes").forEach { (n, label) ->
                        FilterChip(selected = a.safeMaxSnoozes == n, onClick = { vm.update { it.copy(maxSnoozes = n) } }, label = { Text(label) })
                    }
                }
                if (a.safeMaxSnoozes > 0) {
                    SliderRow("Snooze length", a.safeSnoozeMinutes, 5..9, 1, { "$it min" }) { v -> vm.update { it.copy(snoozeMinutes = v) } }
                }
                Text("Snoozing needs 3 quick sums and counts as a soft fail: the plan holds.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Section("Wake-Up Check") {
                SliderRow("Checks after dismissing", a.safeWakeChecks, 0..3, 1, { if (it == 0) "Off" else "$it" }) { v -> vm.update { it.copy(wakeChecks = v) } }
                if (a.safeWakeChecks > 0) {
                    SliderRow("Every", a.safeWakeCheckInterval, 5..15, 5, { "$it min" }) { v -> vm.update { it.copy(wakeCheckIntervalMinutes = v) } }
                }
                Text("Tap within ${a.wakeCheckResponseSeconds} s or the full alarm and mission start again, and the morning counts as a fail.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Section("Bedtime") {
                SwitchRow("Bedtime reminders", a.bedtimeReminder, { v -> vm.update { it.copy(bedtimeReminder = v) } }, "60 and 15 minutes before bedtime.")
            }
        }
        item {
            Section("Safety nets") {
                SwitchRow(
                    "Backup alarm in Clock",
                    a.backupClockAlarm,
                    { v -> vm.update { it.copy(backupClockAlarm = v) } },
                    "Sets a one-off alarm in your Clock app 10 minutes after Ascend, in case Ascend is force stopped. Set when you open the app; old ones may need deleting in Clock.",
                )
                SliderRow("Auto-stop after", a.autoStopMinutes.coerceIn(5, 60), 5..60, 5, { "$it min" }) { v -> vm.update { it.copy(autoStopMinutes = v) } }
            }
        }
    }
}
