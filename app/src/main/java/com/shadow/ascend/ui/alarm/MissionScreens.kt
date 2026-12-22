package com.shadow.ascend.ui.alarm

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.mission.MathDifficulty
import com.shadow.ascend.domain.mission.MathGenerator
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.ui.components.AscendCard
import com.shadow.ascend.ui.components.ChipRow
import com.shadow.ascend.ui.components.ListGroup
import com.shadow.ascend.ui.components.ListRow
import com.shadow.ascend.ui.components.PrimaryButton
import com.shadow.ascend.ui.components.PushScreen
import com.shadow.ascend.ui.components.SectionLabel
import com.shadow.ascend.ui.components.SegmentedControl
import com.shadow.ascend.ui.components.Stepper
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.missions.ScanView
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import kotlin.random.Random

@Composable
fun MissionAddRoute(onBack: () -> Unit, onAdded: (Int) -> Unit) {
    val vm = appViewModel { AlarmViewModel(it) }
    MissionAddScreen(onBack = onBack, onPick = { type ->
        val i = vm.add(type)
        if (i >= 0) onAdded(i) else onBack()
    })
}

@Composable
fun MissionAddScreen(onBack: () -> Unit, onPick: (MissionType) -> Unit, modifier: Modifier = Modifier) {
    PushScreen(title = "Add mission", onBack = onBack, modifier = modifier) {
        item {
            Spacer(Modifier.height(AscendSpace.s))
            ListGroup(
                rows = MissionType.entries.map<MissionType, @Composable () -> Unit> { t ->
                    {
                        ListRow(
                            MissionText.name(t),
                            supporting = MissionText.description(t),
                            leading = { Icon(MissionText.icon(t), contentDescription = null, tint = AscendColors.textSecondary, modifier = Modifier.size(24.dp)) },
                            chevron = true,
                            onClick = { onPick(t) },
                            modifier = Modifier.heightIn(min = 72.dp),
                        )
                    }
                },
            )
        }
    }
}

/** Opens straight into the scanner (asking for the camera first). Used by the Reliability Fix button. */
@Composable
fun RegisterCodeRoute(onBack: () -> Unit) {
    val vm = appViewModel { AlarmViewModel(it) }
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) onBack()
    }
    LaunchedEffect(Unit) { if (!granted) camera.launch(Manifest.permission.CAMERA) }
    if (granted) {
        ScanRegisterScreen(
            onCancel = onBack,
            onSaved = { code, label ->
                vm.registerCode(code, label)
                onBack()
            },
        )
    }
}

@Composable
fun MissionConfigRoute(index: Int, onBack: () -> Unit) {
    val vm = appViewModel { AlarmViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    var registering by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) registering = true }
    val spec = settings.missions.getOrNull(index)
    if (spec == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    if (registering) {
        ScanRegisterScreen(
            onCancel = { registering = false },
            onSaved = { code, label ->
                vm.registerCode(code, label)
                registering = false
            },
        )
        return
    }
    MissionConfigScreen(
        spec = spec,
        settings = settings,
        onBack = onBack,
        onChange = { vm.replace(index, it) },
        onRegister = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                registering = true
            } else {
                camera.launch(Manifest.permission.CAMERA)
            }
        },
        onRename = vm::renameCode,
    )
}

@Composable
fun MissionConfigScreen(
    spec: MissionSpec,
    settings: AppSettings,
    onBack: () -> Unit,
    onChange: (MissionSpec) -> Unit,
    onRegister: () -> Unit,
    onRename: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val needsCode = spec.type == MissionType.QR && settings.registeredCode.isNullOrBlank()
    PushScreen(
        title = MissionText.name(spec.type),
        onBack = onBack,
        modifier = modifier,
        bottomBar = { PrimaryButton("Done", onBack, enabled = !needsCode) },
    ) {
        item {
            Text(MissionText.description(spec.type), style = AscendType.body, color = AscendColors.textSecondary)
        }
        when (spec.type) {
            MissionType.MATH -> item {
                SectionLabel("Difficulty")
                val levels = MathDifficulty.entries
                SegmentedControl(levels.map { it.label }, levels.indexOf(spec.difficulty), { i -> onChange(spec.copy(difficulty = levels[i])) })
                Spacer(Modifier.height(AscendSpace.m))
                val example = remember(spec.difficulty) { MathGenerator.generate(spec.difficulty, Random(7)).text.replace("-", "−") }
                AscendCard(modifier = Modifier.fillMaxWidth(), shape = AscendShape.rM) {
                    Text("Example", style = AscendType.label, color = AscendColors.textSecondary)
                    Text(example, style = AscendType.timeM, color = AscendColors.textPrimary)
                }
                Spacer(Modifier.height(AscendSpace.m))
                ListGroup(
                    rows = listOf<@Composable () -> Unit>({
                        Stepper(
                            "Problems", "${spec.safeCount}",
                            onMinus = { onChange(spec.copy(count = (spec.safeCount - 1).coerceIn(1, 5))) },
                            onPlus = { onChange(spec.copy(count = (spec.safeCount + 1).coerceIn(1, 5))) },
                            minusEnabled = spec.safeCount > 1, plusEnabled = spec.safeCount < 5,
                        )
                    }),
                )
            }
            MissionType.TYPING -> item {
                SectionLabel("Phrase")
                val custom = spec.phrase != null
                SegmentedControl(listOf("Built-in", "My phrase"), if (custom) 1 else 0, { i -> onChange(spec.copy(phrase = if (i == 0) null else spec.phrase ?: "")) })
                if (custom) {
                    Spacer(Modifier.height(AscendSpace.m))
                    InputField(spec.phrase.orEmpty(), { onChange(spec.copy(phrase = it.take(120))) }, "I left for a reason. Get up.")
                    Text("Autocorrect is off. Case and punctuation do not matter.", style = AscendType.label, color = AscendColors.textTertiary, modifier = Modifier.padding(top = AscendSpace.s))
                } else {
                    Text("A plain sentence from a built-in list, different each morning.", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(top = AscendSpace.s))
                }
            }
            MissionType.QR -> item {
                SectionLabel("Registered code")
                if (settings.registeredCode.isNullOrBlank()) {
                    Text("Register a code first.", style = AscendType.label, color = AscendColors.error)
                    Spacer(Modifier.height(AscendSpace.m))
                    PrimaryButton("Register a code", onRegister)
                } else {
                    var label by remember { mutableStateOf(settings.registeredCodeLabel.orEmpty()) }
                    InputField(label, { label = it.take(24); onRename(label) }, "Kettle")
                    Text("Name it after where it lives, so the alarm can say \"Scan Kettle\".", style = AscendType.label, color = AscendColors.textTertiary, modifier = Modifier.padding(top = AscendSpace.s))
                    TextAction("Register a different code", onRegister, color = AscendColors.textPrimary)
                }
            }
            MissionType.STEPS -> item {
                SectionLabel("Steps")
                val opts = listOf(20, 40, 60)
                ChipRow(opts.map { "$it" }, opts.indexOf(spec.safeSteps), { i -> onChange(spec.copy(targetSteps = opts[i])) })
                Text("Uses the step sensor, or motion if your phone has none.", style = AscendType.label, color = AscendColors.textSecondary)
            }
            MissionType.SHAKE -> item {
                SectionLabel("Shakes")
                val opts = listOf(30, 50, 80)
                ChipRow(opts.map { "$it" }, opts.indexOf(spec.safeShakes), { i -> onChange(spec.copy(targetShakes = opts[i])) })
            }
        }
    }
}

@Composable
fun InputField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(AscendColors.surface2, AscendShape.rS)
            .border(1.dp, AscendColors.hairlineStrong, AscendShape.rS)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, style = AscendType.body, color = AscendColors.textTertiary)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = AscendType.body.copy(color = AscendColors.textPrimary),
            cursorBrush = SolidColor(AscendColors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        )
    }
}

/** Register a code: the camera with the scan frame, then "Saved. Name it". */
@Composable
fun ScanRegisterScreen(onCancel: () -> Unit, onSaved: (String, String) -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var label by remember { mutableStateOf("") }
    val scanned = code
    if (scanned == null) {
        Box(Modifier.fillMaxSize().background(AscendColors.bg)) {
            ScanView(
                title = "Scan your code",
                hint = "Hold the barcode or QR code in the frame. Pick one you can scan reliably in the kitchen or bathroom (the kettle, a tin), away from the bed.",
                frameState = com.shadow.ascend.ui.missions.FrameState.IDLE,
                onCode = { code = it },
                onError = { onCancel() },
            )
            TextAction("Cancel", onCancel, color = AscendColors.textPrimary, modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp))
        }
    } else {
        PushScreen(title = "Saved. Name it", onBack = onCancel, bottomBar = { PrimaryButton("Save", { onSaved(scanned, label) }) }) {
            item {
                Text("Where is it? The alarm will say \"Scan ${label.ifBlank { "Kettle" }}\".", style = AscendType.body, color = AscendColors.textSecondary)
                Spacer(Modifier.height(AscendSpace.l))
                InputField(label, { label = it.take(24) }, "Kettle")
            }
        }
    }
}
