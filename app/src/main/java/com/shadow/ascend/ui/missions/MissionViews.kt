package com.shadow.ascend.ui.missions

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.shadow.ascend.domain.mission.AccelStepDetector
import com.shadow.ascend.domain.mission.CodeMatcher
import com.shadow.ascend.domain.mission.MathMissionState
import com.shadow.ascend.domain.mission.MissionFallbackPolicy
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.domain.mission.ShakeDetector
import com.shadow.ascend.domain.mission.TypingMission
import com.shadow.ascend.ui.components.BarcodeScanner
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * One mission. [onComplete] is called once when it is solved, [onFailed] when its hardware fails
 * (the caller swaps in emergency maths), [onInteraction] on every input so the ring volume can duck.
 */
@Composable
fun MissionView(
    spec: MissionSpec,
    registeredCode: String?,
    onComplete: () -> Unit,
    onFailed: (String) -> Unit,
    onInteraction: () -> Unit,
) {
    when (spec.type) {
        MissionType.MATH -> MathMissionView(spec, onComplete, onInteraction)
        MissionType.TYPING -> TypingMissionView(spec, onComplete, onInteraction)
        MissionType.QR -> QrMissionView(registeredCode, onComplete, onFailed, onInteraction)
        MissionType.STEPS -> MotionMissionView(spec, steps = true, onComplete, onFailed, onInteraction)
        MissionType.SHAKE -> MotionMissionView(spec, steps = false, onComplete, onFailed, onInteraction)
    }
}

@Composable
fun MathMissionView(spec: MissionSpec, onComplete: () -> Unit, onInteraction: () -> Unit) {
    val random = remember { Random(System.nanoTime()) }
    var state by remember { mutableStateOf(MathMissionState.start(spec.difficulty, spec.safeCount, random)) }
    var input by remember { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${state.solved} of ${state.target} solved", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("${state.problem.text} =", fontSize = 34.sp)
        Text(input.ifEmpty { "?" }, fontSize = 44.sp)
        if (state.lastWrong) Text("Not quite. Try again.", color = MaterialTheme.colorScheme.error)
        NumberPad(
            onDigit = { d ->
                if (input.length < 7) input += d
                onInteraction()
            },
            onDelete = {
                input = input.dropLast(1)
                onInteraction()
            },
            onSubmit = {
                if (state.isComplete) return@NumberPad
                val next = state.submit(input.toIntOrNull(), random)
                input = ""
                state = next
                onInteraction()
                if (next.isComplete) onComplete()
            },
        )
    }
}

@Composable
fun NumberPad(onDigit: (Char) -> Unit, onDelete: () -> Unit, onSubmit: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { ch -> PadKey(ch.toString()) { onDigit(ch) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PadKey("Del", tonal = true, onClick = onDelete)
            PadKey("0") { onDigit('0') }
            PadKey("OK", onClick = onSubmit)
        }
    }
}

@Composable
private fun RowScope.PadKey(label: String, tonal: Boolean = false, onClick: () -> Unit) {
    val modifier = Modifier.weight(1f).height(64.dp)
    if (tonal) {
        FilledTonalButton(onClick = onClick, modifier = modifier) { Text(label, fontSize = 24.sp) }
    } else {
        Button(onClick = onClick, modifier = modifier) { Text(label, fontSize = 24.sp) }
    }
}

@Composable
fun TypingMissionView(spec: MissionSpec, onComplete: () -> Unit, onInteraction: () -> Unit) {
    val phrase = remember { TypingMission.pickPhrase(spec, Random(System.nanoTime())) }
    var input by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    val target = TypingMission.normalise(phrase)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Type this exactly", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(phrase, style = MaterialTheme.typography.headlineSmall)
        LinearProgressIndicator(
            progress = { if (target.isEmpty()) 1f else TypingMission.correctPrefix(phrase, input).toFloat() / target.length },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = input,
            onValueChange = { v ->
                input = v
                onInteraction()
                if (!done && TypingMission.matches(phrase, v)) {
                    done = true
                    onComplete()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
        )
    }
}

@Composable
fun QrMissionView(registeredCode: String?, onComplete: () -> Unit, onFailed: (String) -> Unit, onInteraction: () -> Unit) {
    val context = LocalContext.current
    val cameraOk = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    if (!cameraOk || registeredCode.isNullOrBlank()) {
        LaunchedEffect(Unit) {
            onFailed(if (!cameraOk) "Camera permission is off, switched to maths" else "No code registered, switched to maths")
        }
        return
    }
    var wrong by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Go and scan your registered code", style = MaterialTheme.typography.titleMedium)
        BarcodeScanner(
            modifier = Modifier.fillMaxWidth().height(320.dp),
            onCode = { code ->
                onInteraction()
                if (!done) {
                    if (CodeMatcher.matches(registeredCode, code)) {
                        done = true
                        onComplete()
                    } else {
                        wrong = true
                    }
                }
            },
            onError = { onFailed("Camera failed to start, switched to maths") },
        )
        if (wrong) Text("That is a different code.", color = MaterialTheme.colorScheme.error)
    }
}

/**
 * Steps (TYPE_STEP_DETECTOR when available and permitted, otherwise an accelerometer step
 * detector) or shakes (accelerometer). A continuous sensor going silent for 60 s is a failure.
 */
@Composable
fun MotionMissionView(
    spec: MissionSpec,
    steps: Boolean,
    onComplete: () -> Unit,
    onFailed: (String) -> Unit,
    onInteraction: () -> Unit,
) {
    val context = LocalContext.current
    val target = if (steps) spec.safeSteps else spec.safeShakes
    var count by remember { mutableIntStateOf(0) }
    var lastEventAt by remember { mutableLongStateOf(0L) }
    var usingAccelerometer by remember { mutableStateOf(true) }
    var done by remember { mutableStateOf(false) }
    val startedAt = remember { System.currentTimeMillis() }
    val latestInteraction by rememberUpdatedState(onInteraction)
    val latestFailed by rememberUpdatedState(onFailed)

    DisposableEffect(steps) {
        val sm = context.getSystemService(SensorManager::class.java)
        val permissionOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        val stepSensor = if (steps && permissionOk) sm?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) else null
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val stepDetector = AccelStepDetector()
        val shakeDetector = ShakeDetector()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = System.currentTimeMillis()
                lastEventAt = now
                val counted = when {
                    event.sensor.type == Sensor.TYPE_STEP_DETECTOR -> true
                    steps -> stepDetector.onSample(event.values[0], event.values[1], event.values[2], now)
                    else -> shakeDetector.onSample(event.values[0], event.values[1], event.values[2], now)
                }
                if (counted) {
                    count += 1
                    latestInteraction()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        usingAccelerometer = stepSensor == null
        val registered = when {
            sm == null -> false
            stepSensor != null -> sm.registerListener(listener, stepSensor, SensorManager.SENSOR_DELAY_FASTEST)
            accel != null -> sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)
            else -> false
        }
        if (!registered) latestFailed("No motion sensor available, switched to maths")
        onDispose { sm?.unregisterListener(listener) }
    }

    LaunchedEffect(count) {
        if (!done && count >= target) {
            done = true
            onComplete()
        }
    }

    LaunchedEffect(usingAccelerometer) {
        while (!done) {
            delay(5_000)
            val failed = MissionFallbackPolicy.shouldFallback(
                spec = spec,
                errored = false,
                expectsContinuousEvents = usingAccelerometer,
                startedAtMs = startedAt,
                lastEventAtMs = lastEventAt.takeIf { it > 0 },
                nowMs = System.currentTimeMillis(),
            )
            if (failed) {
                latestFailed("Motion sensor stopped responding, switched to maths")
                break
            }
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (steps) "Get up and walk $target steps" else "Shake the phone hard $target times", style = MaterialTheme.typography.titleMedium)
        Text("${count.coerceAtMost(target)}", fontSize = 64.sp)
        LinearProgressIndicator(progress = { (count.toFloat() / target).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        if (steps) {
            Text(
                if (usingAccelerometer) "Using the motion sensor. Hold the phone while you walk." else "Using the step sensor.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
