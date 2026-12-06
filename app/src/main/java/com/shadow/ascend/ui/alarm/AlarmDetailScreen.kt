package com.shadow.ascend.ui.alarm

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.VibrationPattern
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.ui.LocalSnackbar
import com.shadow.ascend.ui.components.AscendIcons
import com.shadow.ascend.ui.components.AscendSheet
import com.shadow.ascend.ui.components.BigTime
import com.shadow.ascend.ui.components.ChipRow
import com.shadow.ascend.ui.components.GroupFooter
import com.shadow.ascend.ui.components.IconAction
import com.shadow.ascend.ui.components.ListGroup
import com.shadow.ascend.ui.components.ListRow
import com.shadow.ascend.ui.components.PushScreen
import com.shadow.ascend.ui.components.SectionLabel
import com.shadow.ascend.ui.components.SegmentedControl
import com.shadow.ascend.ui.components.Stepper
import com.shadow.ascend.ui.components.SwitchRow
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics
import com.shadow.ascend.ui.theme.LocalUse24h

data class AlarmDetailActions(
    val back: () -> Unit = {},
    val update: ((AlarmConfig) -> AlarmConfig) -> Unit = {},
    val openSound: () -> Unit = {},
    val openMission: (Int) -> Unit = {},
    val addMission: () -> Unit = {},
    val removeMission: (Int) -> Unit = {},
    val moveMission: (Int, Int) -> Unit = { _, _ -> },
)

@Composable
fun AlarmDetailRoute(onBack: () -> Unit, openMission: (Int) -> Unit, addMission: () -> Unit) {
    val vm = appViewModel { AlarmViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    val use24h = LocalUse24h.current
    var soundSheet by rememberSaveable { mutableStateOf(false) }
    val soundName = remember(settings.alarm.soundUri, settings.alarm.rotateSounds) {
        val uri = settings.alarm.soundUri
        when {
            uri == null -> if (settings.alarm.rotateSounds) "Ascend, rotating" else "Ascend"
            else -> runCatching { RingtoneManager.getRingtone(context, Uri.parse(uri))?.getTitle(context) }.getOrNull() ?: "Custom sound"
        }
    }
    val current = RisePlanner.currentWakeMinute(settings.plan, progress)
    AlarmDetailScreen(
        settings = settings,
        currentMinute = current,
        soundName = soundName,
        actions = AlarmDetailActions(
            back = onBack,
            update = { t ->
                val wasBackup = settings.alarm.backupClockAlarm
                vm.update(t)
                val now = vm.settings.value.alarm
                if (!wasBackup && now.backupClockAlarm) snackbar("Backup set for ${formatClock(current + 10, use24h)}")
            },
            openSound = { soundSheet = true },
            openMission = openMission,
            addMission = addMission,
            removeMission = vm::remove,
            moveMission = vm::move,
        ),
    )
    if (soundSheet) SoundSheet(settings.alarm, onDismiss = { soundSheet = false }, update = vm::update)
}

@Composable
fun AlarmDetailScreen(settings: AppSettings, currentMinute: Int, soundName: String, actions: AlarmDetailActions, modifier: Modifier = Modifier) {
    val a = settings.alarm
    val up = actions.update
    PushScreen(title = "Alarm", onBack = actions.back, modifier = modifier) {
        item {
            BigTime(currentMinute, AscendType.timeL, AscendColors.accent, roll = false)
            Text("Set by your Rise Plan. Change it in Plan.", style = AscendType.label, color = AscendColors.textSecondary)
        }
        item {
            SectionLabel("Sound")
            ListGroup(
                rows = listOf<@Composable () -> Unit>(
                    { ListRow("Sound", value = soundName, chevron = true, onClick = actions.openSound) },
                    { SwitchRow("Rotate sound weekly", a.rotateSounds, { v -> up { it.copy(rotateSounds = v) } }, supporting = "Stops you getting used to it.") },
                    {
                        Stepper(
                            "Rising volume",
                            "${a.safeRampSeconds} s",
                            onMinus = { up { it.copy(rampSeconds = (it.safeRampSeconds - 15).coerceIn(15, 90)) } },
                            onPlus = { up { it.copy(rampSeconds = (it.safeRampSeconds + 15).coerceIn(15, 90)) } },
                            supporting = "From quiet to full",
                            minusEnabled = a.safeRampSeconds > 15,
                            plusEnabled = a.safeRampSeconds < 90,
                        )
                    },
                    { SwitchRow("Full alarm volume", a.forceMaxAlarmVolume, { v -> up { it.copy(forceMaxAlarmVolume = v) } }, supporting = "Raised at ring time and put back after.") },
                    { SwitchRow("Full brightness", a.maxBrightness, { v -> up { it.copy(maxBrightness = v) } }, supporting = "The screen lights the room while it rings.") },
                ),
            )
            if (!a.forceMaxAlarmVolume) {
                Text("Low for a deep sleeper.", style = AscendType.label, color = AscendColors.warn, modifier = Modifier.padding(top = AscendSpace.s, start = 4.dp))
            }
        }
        item {
            SectionLabel("Vibration")
            val modes = listOf(VibrationPattern.OFF, VibrationPattern.CONTINUOUS, VibrationPattern.ESCALATING)
            SegmentedControl(
                options = listOf("Off", "Steady", "Escalating"),
                selected = modes.indexOf(a.vibration),
                onSelect = { i -> up { it.copy(vibration = modes[i]) } },
            )
        }
        item {
            SectionLabel("Soft wake")
            ListGroup(
                rows = buildList<@Composable () -> Unit> {
                    add { SwitchRow("Soft wake", a.preAlarmEnabled, { v -> up { it.copy(preAlarmEnabled = v) } }, supporting = "A gentle tone first so the main alarm meets lighter sleep.") }
                    if (a.preAlarmEnabled) {
                        add {
                            Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                                Text("Starts", style = AscendType.body, color = AscendColors.textPrimary)
                                val opts = listOf(10, 15, 20)
                                ChipRow(opts.map { "$it min" }, opts.indexOf(a.safePreAlarmMinutes), { i -> up { it.copy(preAlarmMinutes = opts[i]) } })
                            }
                        }
                    }
                },
            )
        }
        item {
            SectionLabel("Missions")
            MissionsGroup(settings.missions, settings.registeredCodeLabel, actions)
            GroupFooter("If a mission fails to load, you get maths instead. The alarm stops itself after ${a.autoStopMinutes} min.")
        }
        item {
            SectionLabel("Snooze")
            ListGroup(
                rows = buildList<@Composable () -> Unit> {
                    add {
                        Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                            Text("Snoozes", style = AscendType.body, color = AscendColors.textPrimary)
                            Spacer(Modifier.height(AscendSpace.s))
                            SegmentedControl(listOf("Off", "1", "2"), a.safeMaxSnoozes, { i -> up { it.copy(maxSnoozes = i) } })
                        }
                    }
                    if (a.safeMaxSnoozes > 0) {
                        add {
                            Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                                Text("Length", style = AscendType.body, color = AscendColors.textPrimary)
                                val opts = listOf(5, 7, 9)
                                ChipRow(opts.map { "$it min" }, opts.indexOf(a.safeSnoozeMinutes), { i -> up { it.copy(snoozeMinutes = opts[i]) } })
                            }
                        }
                    }
                },
            )
            GroupFooter("Snoozing needs a quick maths problem. A snooze holds the plan for that day.")
        }
        item {
            SectionLabel("Wake-Up Check")
            ListGroup(
                rows = buildList<@Composable () -> Unit> {
                    add {
                        SwitchRow(
                            "Wake-Up Check",
                            a.safeWakeChecks > 0,
                            { v -> up { it.copy(wakeChecks = if (v) 1 else 0) } },
                            supporting = "Proves you stayed up after the mission.",
                        )
                    }
                    if (a.safeWakeChecks > 0) {
                        add {
                            Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                                Text("Checks", style = AscendType.body, color = AscendColors.textPrimary)
                                Spacer(Modifier.height(AscendSpace.s))
                                SegmentedControl(listOf("1", "2", "3"), a.safeWakeChecks - 1, { i -> up { it.copy(wakeChecks = i + 1) } })
                            }
                        }
                        add {
                            Column(Modifier.padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m)) {
                                Text("First at", style = AscendType.body, color = AscendColors.textPrimary)
                                val opts = listOf(5, 10, 15)
                                ChipRow(opts.map { "+$it min" }, opts.indexOf(a.safeWakeCheckInterval), { i -> up { it.copy(wakeCheckIntervalMinutes = opts[i]) } })
                            }
                        }
                    }
                },
            )
            GroupFooter("Tap the notification within ${a.wakeCheckResponseSeconds} s or the alarm rings again.")
        }
        item {
            SectionLabel("Backup")
            ListGroup(
                rows = listOf<@Composable () -> Unit>({
                    SwitchRow(
                        "Backup alarm in Clock",
                        a.backupClockAlarm,
                        { v -> up { it.copy(backupClockAlarm = v) } },
                        supporting = "Sets a Clock alarm 10 min later in case Ascend is force stopped.",
                    )
                }),
            )
        }
    }
}

/** Mission chain rows: long-press the handle and drag to reorder (CLOCK_TICK per slot). */
@Composable
private fun MissionsGroup(missions: List<MissionSpec>, codeLabel: String?, actions: AlarmDetailActions) {
    val haptics = LocalHaptics.current
    val rowPx = with(LocalDensity.current) { 64.dp.toPx() }
    var dragging by remember { mutableIntStateOf(-1) }
    var offset by remember { mutableFloatStateOf(0f) }
    val latest by rememberUpdatedState(missions)
    Column(Modifier.fillMaxWidth().clip(AscendShape.rL).background(AscendColors.surface1)) {
        missions.forEachIndexed { i, m ->
            val isDragged = i == dragging
            Row(
                modifier = Modifier
                    .zIndex(if (isDragged) 1f else 0f)
                    .graphicsLayer { translationY = if (isDragged) offset else 0f }
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .background(if (isDragged) AscendColors.surface2 else AscendColors.surface1)
                    .clickable(onClickLabel = "Edit mission") { actions.openMission(i) }
                    .semantics {
                        customActions = buildList {
                            if (i > 0) add(CustomAccessibilityAction("Move up") { actions.moveMission(i, i - 1); true })
                            if (i < missions.lastIndex) add(CustomAccessibilityAction("Move down") { actions.moveMission(i, i + 1); true })
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .pointerInput(i) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    dragging = i
                                    offset = 0f
                                    haptics.tick()
                                },
                                onDragEnd = { dragging = -1; offset = 0f },
                                onDragCancel = { dragging = -1; offset = 0f },
                                onDrag = { change, amount ->
                                    change.consume()
                                    offset += amount.y
                                    val idx = dragging
                                    if (offset > rowPx / 2 && idx < latest.lastIndex) {
                                        actions.moveMission(idx, idx + 1)
                                        dragging = idx + 1
                                        offset -= rowPx
                                        haptics.tick()
                                    } else if (offset < -rowPx / 2 && idx > 0) {
                                        actions.moveMission(idx, idx - 1)
                                        dragging = idx - 1
                                        offset += rowPx
                                        haptics.tick()
                                    }
                                },
                            )
                        }
                        .semantics { contentDescription = "Reorder" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AscendIcons.Handle, contentDescription = null, tint = AscendColors.textTertiary, modifier = Modifier.size(20.dp))
                }
                Icon(MissionText.icon(m.type), contentDescription = null, tint = AscendColors.textSecondary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(AscendSpace.m))
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(MissionText.name(m.type), style = AscendType.body, color = AscendColors.textPrimary)
                    Text(MissionText.summary(m, codeLabel), style = AscendType.label, color = AscendColors.textSecondary)
                }
                if (missions.size > 1) {
                    IconAction(AscendIcons.Remove, "Remove ${MissionText.name(m.type)}", { actions.removeMission(i) }, tint = AscendColors.textTertiary)
                }
                Spacer(Modifier.width(4.dp))
            }
            Box(Modifier.fillMaxWidth().padding(start = AscendSpace.cardH).height(1.dp).background(AscendColors.hairline))
        }
        if (missions.size < AlarmViewModel.MAX_MISSIONS) {
            ListRow(
                "Add mission",
                titleColor = AscendColors.textSecondary,
                leading = { Icon(AscendIcons.Plus, contentDescription = null, tint = AscendColors.textSecondary, modifier = Modifier.size(22.dp)) },
                onClick = actions.addMission,
            )
        }
    }
}

/** Sound sheet: the bundled sound, a system alarm tone, or any audio file. */
@Composable
private fun SoundSheet(a: AlarmConfig, onDismiss: () -> Unit, update: ((AlarmConfig) -> AlarmConfig) -> Unit) {
    val context = LocalContext.current
    val ringtone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
            if (uri != null) update { it.copy(soundUri = uri.toString()) }
            onDismiss()
        }
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            update { it.copy(soundUri = uri.toString()) }
            onDismiss()
        }
    }
    AscendSheet(onDismiss = onDismiss, title = "Sound") {
        ListGroup(
            rows = listOf<@Composable () -> Unit>(
                {
                    ListRow(
                        "Ascend",
                        supporting = if (a.rotateSounds) "Rotates with your phone's alarm tones weekly" else "The built-in rising tone",
                        value = if (a.soundUri == null) "Selected" else null,
                        onClick = {
                            update { it.copy(soundUri = null) }
                            onDismiss()
                        },
                    )
                },
                {
                    ListRow("Phone alarm tones", chevron = true, onClick = {
                        ringtone.launch(
                            Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true),
                        )
                    })
                },
                { ListRow("Choose a file", chevron = true, onClick = { file.launch(arrayOf("audio/*")) }) },
            ),
        )
        Text(
            "Previews play when the alarm rings for real. Use Test alarm in Reliability to hear it.",
            style = AscendType.label,
            color = AscendColors.textTertiary,
            modifier = Modifier.padding(top = AscendSpace.m),
        )
    }
}
