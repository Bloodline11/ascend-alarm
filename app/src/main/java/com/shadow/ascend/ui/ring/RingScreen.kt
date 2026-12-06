package com.shadow.ascend.ui.ring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.domain.mission.MissionFallbackPolicy
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.ui.components.formatTime
import com.shadow.ascend.ui.missions.MissionView
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun RingRoute(vm: RingViewModel, onClose: () -> Unit, onMorningDone: () -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    LaunchedEffect(session) { vm.onSession(session) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(formatTime(LocalTime.now()), fontSize = 72.sp)
            val s = session
            if (vm.finishedDay != null) {
                MorningChecklist(isTest = vm.finishedWasTest) { done ->
                    vm.saveChecklist(done)
                    onMorningDone()
                }
            } else if (s == null) {
                LaunchedEffect(Unit) { onClose() }
            } else {
                when (s.phase) {
                    RingPhase.RINGING -> Ringing(vm, s, now)
                    RingPhase.WAKE_CHECK_ACTIVE -> {
                        Text("Wake-Up Check", style = MaterialTheme.typography.headlineMedium)
                        Text("Still up? Confirm now or the alarm starts again.")
                        Button(onClick = { vm.passWakeCheck() }, modifier = Modifier.fillMaxWidth().height(72.dp)) {
                            Text("I'm awake", fontSize = 24.sp)
                        }
                    }
                    RingPhase.WAKE_CHECK_PENDING -> {
                        val at = s.nextAtMs?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime() }
                        Text("Up and out", style = MaterialTheme.typography.headlineMedium)
                        if (at != null) Text("Wake-Up Check at ${formatTime(at)}. Stay on your feet.")
                        OutlinedButton(onClick = onClose) { Text("Close") }
                    }
                    RingPhase.SNOOZED -> LaunchedEffect(s.phase) { onClose() }
                }
            }
        }
    }
}

@Composable
private fun Ringing(vm: RingViewModel, s: RingSession, now: Long) {
    Text(
        when {
            s.isTest -> "Test alarm"
            s.wakeCheckMissed -> "Back up. You fell asleep again."
            else -> "Time to rise"
        },
        style = MaterialTheme.typography.headlineMedium,
    )
    vm.notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }

    if (vm.snoozing) {
        Text("Solve these to snooze for ${vm.snoozeMinutes()} minutes", style = MaterialTheme.typography.titleMedium)
        key("snooze-${s.snoozesUsed}") {
            MissionView(
                spec = MissionSpec.SNOOZE,
                registeredCode = null,
                onComplete = { vm.onSnoozeMissionDone() },
                onFailed = { },
                onInteraction = { vm.interaction() },
            )
        }
        TextButton(onClick = { vm.cancelSnooze() }) { Text("Back to the mission") }
        return
    }

    val chain = vm.chain ?: return
    val spec = chain.current ?: return
    val index = chain.index
    if (chain.missions.size > 1) Text("Mission ${chain.position}: ${spec.type.label}", color = MaterialTheme.colorScheme.onSurfaceVariant)
    key(s.id, s.ringSeq, index, spec) {
        MissionView(
            spec = spec,
            registeredCode = vm.registeredCode,
            onComplete = { vm.onMissionDone(index) },
            onFailed = { reason -> vm.onMissionFailed(index, reason) },
            onInteraction = { vm.interaction() },
        )
    }
    if (MissionFallbackPolicy.escapeHatchAvailable(spec, vm.missionStartedAt, now)) {
        TextButton(onClick = { vm.onMissionFailed(index, "Switched to emergency maths") }) {
            Text("Can't finish this one? Do hard maths instead")
        }
    }
    if (vm.canSnooze(s)) {
        OutlinedButton(onClick = { vm.startSnooze() }, modifier = Modifier.fillMaxWidth()) {
            Text("Snooze ${vm.snoozeMinutes()} min (${vm.snoozesLeft(s)} left, counts as a soft fail)")
        }
    }
}

@Composable
private fun MorningChecklist(isTest: Boolean, onDone: (Int) -> Unit) {
    val items = remember { listOf("Curtains open or outside within 30 minutes", "Glass of water", "Out of the bedroom") }
    val ticked = remember { mutableStateListOf(false, false, false) }
    Text(if (isTest) "Test passed" else "Good morning", style = MaterialTheme.typography.headlineMedium)
    Text("Light first. It moves your body clock earlier.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    items.forEachIndexed { i, label ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(checked = ticked[i], onCheckedChange = { ticked[i] = it })
            Text(label)
        }
    }
    Button(onClick = { onDone(ticked.count { it }) }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Done") }
}
