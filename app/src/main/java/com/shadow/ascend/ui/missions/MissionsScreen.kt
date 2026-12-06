@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.shadow.ascend.ui.missions

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.AppContainer
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.mission.MathDifficulty
import com.shadow.ascend.domain.mission.MissionChainState
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.ui.components.BarcodeScanner
import com.shadow.ascend.ui.components.ScreenScaffold
import com.shadow.ascend.ui.components.Section
import com.shadow.ascend.ui.components.SliderRow
import com.shadow.ascend.ui.components.appViewModel
import kotlinx.coroutines.flow.StateFlow

class MissionsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings

    fun replace(index: Int, spec: MissionSpec) = edit { list -> list.also { it[index] = spec } }

    fun add() = edit { list -> list.also { if (it.size < MissionSpec.MAX_CHAIN) it += MissionSpec() } }

    fun remove(index: Int) = edit { list -> list.also { if (it.size > 1) it.removeAt(index) } }

    fun registerCode(code: String) {
        c.settings.update { it.copy(registeredCode = code.trim()) }
        c.state.log("mission", "Registered a new QR / barcode")
    }

    fun capabilities() = c.reliability.capabilities()

    private fun edit(transform: (MutableList<MissionSpec>) -> MutableList<MissionSpec>) {
        c.settings.update { it.copy(missions = transform(it.missions.toMutableList()).toList()) }
    }
}

@Composable
fun MissionsScreen(onBack: () -> Unit, onPreview: () -> Unit) {
    val vm = appViewModel { MissionsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanning = true
    }
    val startScan: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scanning = true
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    ScreenScaffold(title = "Missions", onBack = onBack) {
        item {
            Text(
                "Every mission in the chain must be finished to stop the alarm. If a camera or sensor fails, it switches to hard maths so you are never trapped.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        settings.missions.forEachIndexed { index, spec ->
            item(key = "mission-$index") {
                MissionEditor(
                    index = index,
                    spec = spec,
                    canRemove = settings.missions.size > 1,
                    onChange = { vm.replace(index, it) },
                    onRemove = { vm.remove(index) },
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (settings.missions.size < MissionSpec.MAX_CHAIN) OutlinedButton(onClick = vm::add) { Text("Add to chain") }
                Button(onClick = onPreview) { Text("Try it now") }
            }
        }
        item {
            Section("QR / barcode") {
                Text(
                    if (settings.registeredCode.isNullOrBlank()) {
                        "No code registered. Stick a QR code or use any barcode away from your bed (kettle, bathroom)."
                    } else {
                        "Code registered (${settings.registeredCode?.take(24)})"
                    },
                )
                OutlinedButton(onClick = startScan) { Text(if (settings.registeredCode.isNullOrBlank()) "Register a code" else "Register a different code") }
                val qrUsed = settings.missions.any { it.type == MissionType.QR }
                if (qrUsed && settings.registeredCode.isNullOrBlank()) {
                    Text("Your chain has a QR mission but no code: it will fall back to hard maths.", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (scanning) {
        AlertDialog(
            onDismissRequest = { scanning = false },
            title = { Text("Scan the code to register") },
            text = {
                BarcodeScanner(
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                    onCode = { code ->
                        vm.registerCode(code)
                        scanning = false
                    },
                    onError = { scanning = false },
                )
            },
            confirmButton = { TextButton(onClick = { scanning = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MissionEditor(index: Int, spec: MissionSpec, canRemove: Boolean, onChange: (MissionSpec) -> Unit, onRemove: () -> Unit) {
    Section("Mission ${index + 1}") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MissionType.entries.forEach { t ->
                FilterChip(selected = spec.type == t, onClick = { onChange(spec.copy(type = t)) }, label = { Text(t.label) })
            }
        }
        when (spec.type) {
            MissionType.MATH -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MathDifficulty.entries.forEach { d ->
                        FilterChip(selected = spec.difficulty == d, onClick = { onChange(spec.copy(difficulty = d)) }, label = { Text(d.label) })
                    }
                }
                SliderRow("Problems", spec.safeCount, 1..10, 1, { "$it" }) { onChange(spec.copy(count = it)) }
            }
            MissionType.TYPING -> {
                OutlinedTextField(
                    value = spec.phrase.orEmpty(),
                    onValueChange = { onChange(spec.copy(phrase = it.take(120))) },
                    label = { Text("Phrase (blank for a random one)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            MissionType.QR -> Text("Scan the code you registered below.")
            MissionType.STEPS -> SliderRow("Steps", spec.safeSteps, 20..100, 10, { "$it" }) { onChange(spec.copy(targetSteps = it)) }
            MissionType.SHAKE -> SliderRow("Shakes", spec.safeShakes, 10..80, 5, { "$it" }) { onChange(spec.copy(targetShakes = it)) }
        }
        if (canRemove) TextButton(onClick = onRemove) { Text("Remove") }
    }
}

@Composable
fun MissionPreviewScreen(onBack: () -> Unit) {
    val vm = appViewModel { MissionsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    var chain by remember {
        mutableStateOf(MissionChainState.of(MissionChainState.resolve(settings.missions, vm.capabilities(), settings.registeredCode)))
    }
    var notice by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(title = "Try missions", onBack = onBack) {
        item { Text("Practice run. No alarm, nothing recorded.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        notice?.let { n -> item { Text(n, color = MaterialTheme.colorScheme.error) } }
        val spec = chain.current
        if (spec == null) {
            item { Text("All done. That is what stops the alarm.", style = MaterialTheme.typography.titleLarge) }
            item { Button(onClick = onBack) { Text("Back") } }
        } else {
            item { Text("Mission ${chain.position}: ${spec.type.label}", style = MaterialTheme.typography.titleMedium) }
            item(key = "preview-${chain.index}-${spec.hashCode()}") {
                val index = chain.index
                MissionView(
                    spec = spec,
                    registeredCode = settings.registeredCode,
                    onComplete = { if (chain.index == index) chain = chain.completeCurrent() },
                    onFailed = { reason ->
                        if (chain.index == index) {
                            chain = chain.fallbackCurrent()
                            notice = reason
                        }
                    },
                    onInteraction = { },
                )
            }
        }
    }
}
