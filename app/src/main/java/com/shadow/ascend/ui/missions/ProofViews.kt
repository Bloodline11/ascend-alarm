package com.shadow.ascend.ui.missions

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shadow.ascend.domain.ProofRules
import com.shadow.ascend.domain.ProofType
import com.shadow.ascend.domain.StepPlausibility
import com.shadow.ascend.domain.mission.AccelStepDetector
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics

/**
 * The awake proof. [onComplete] fires once, only when the whole challenge was passed. [onUnavailable] fires when the camera or
 * sensor genuinely cannot work, and the caller moves to the next proof type (he is never locked out, and there is no timer bypass).
 */
@Composable
fun ProofView(
    type: ProofType,
    registeredCode: String?,
    codeLabel: String?,
    onUnavailable: (String) -> Unit,
    onInteraction: () -> Unit,
    onComplete: () -> Unit,
) {
    when (type) {
        ProofType.SCAN -> QrMissionView(registeredCode, codeLabel, onComplete, onUnavailable, onInteraction)
        ProofType.STEPS -> StepsProofView(onUnavailable, onInteraction, onComplete)
        ProofType.TYPING -> CodeEntryView(rounds = ProofRules.TYPING_ONLY_CODES, onInteraction = onInteraction, onComplete = onComplete)
    }
}

/** 30 real steps (plausibility filtered against shaking), then one random code to type. */
@Composable
fun StepsProofView(onUnavailable: (String) -> Unit, onInteraction: () -> Unit, onComplete: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHaptics.current
    val signals = LocalTaskSignals.current
    val plausibility = remember { StepPlausibility() }
    var count by remember { mutableIntStateOf(0) }
    var walked by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var lastCountAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val latestUnavailable by rememberUpdatedState(onUnavailable)
    val latestInteraction by rememberUpdatedState(onInteraction)

    DisposableEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java)
        val permissionOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        val stepSensor = if (permissionOk) sm?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) else null
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val accelDetector = AccelStepDetector()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (walked) return
                val t = System.currentTimeMillis()
                val stepEvent = when (event.sensor.type) {
                    Sensor.TYPE_STEP_DETECTOR -> true
                    else -> accelDetector.onSample(event.values[0], event.values[1], event.values[2], t)
                }
                if (!stepEvent) return
                val before = plausibility.rejected
                if (plausibility.onStep(t)) {
                    count = plausibility.count
                    lastCountAt = t
                    notice = null
                    haptics.tick()
                    signals.progress()
                    latestInteraction()
                    if (plausibility.complete) {
                        if (plausibility.accepted()) {
                            walked = true
                        } else {
                            plausibility.reset()
                            count = 0
                            notice = "That did not look like walking. Walk again."
                            signals.wrong()
                        }
                    }
                } else if (plausibility.rejected > before) {
                    count = plausibility.count
                    notice = "Too fast. Walk, do not shake."
                    signals.wrong()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val registered = when {
            sm == null -> false
            stepSensor != null -> sm.registerListener(listener, stepSensor, SensorManager.SENSOR_DELAY_FASTEST)
            accel != null -> sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)
            else -> false
        }
        if (!registered) latestUnavailable("No step sensor")
        onDispose { sm?.unregisterListener(listener) }
    }

    if (!walked) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                MotionLayout(count = count, target = ProofRules.STEP_TARGET, steps = true, idleWarning = false, magnitude = null, threshold = 2.2f)
            }
            notice?.let {
                Text(it, style = AscendType.label, color = AscendColors.warn, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp))
            }
        }
    } else {
        CodeEntryView(rounds = 1, onInteraction = onInteraction, onComplete = onComplete, heading = "Now type the code")
    }
}

/** [rounds] random 6 character codes, each shown fresh. A wrong code is replaced by a new one. Nothing is accepted too fast. */
@Composable
fun CodeEntryView(rounds: Int, onInteraction: () -> Unit, onComplete: () -> Unit, heading: String? = null) {
    val signals = LocalTaskSignals.current
    val haptics = LocalHaptics.current
    var round by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf(ProofRules.newCode()) }
    var shownAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var input by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }

    fun next() {
        code = ProofRules.newCode()
        shownAt = System.currentTimeMillis()
        input = ""
    }

    Column(Modifier.fillMaxSize()) {
        if (rounds > 1) Text("Code ${round + 1} of $rounds", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(top = 16.dp))
        heading?.let { Text(it, style = AscendType.bodyStrong, color = AscendColors.textPrimary, modifier = Modifier.padding(top = 16.dp)) }
        TypingLayout(phrase = code, input = input, onInput = { v ->
            if (done) return@TypingLayout
            val cleaned = v.filter { it.isLetterOrDigit() }.uppercase().take(ProofRules.CODE_LENGTH)
            input = cleaned
            onInteraction()
            if (cleaned.length == ProofRules.CODE_LENGTH) {
                val tooQuick = System.currentTimeMillis() - shownAt < ProofRules.MIN_CODE_MS
                if (ProofRules.codeMatches(code, cleaned) && !tooQuick) {
                    haptics.confirm()
                    signals.progress()
                    notice = null
                    if (round + 1 >= rounds) {
                        done = true
                        haptics.solved()
                        onComplete()
                    } else {
                        round++
                        next()
                    }
                } else {
                    haptics.reject()
                    signals.wrong()
                    notice = if (tooQuick) "Too quick. A new code." else "Not right. A new code."
                    next()
                }
            }
        })
        notice?.let { Text(it, style = AscendType.label, color = AscendColors.warn, modifier = Modifier.padding(top = 12.dp)) }
    }
}
