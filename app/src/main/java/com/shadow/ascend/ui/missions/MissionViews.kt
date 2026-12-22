package com.shadow.ascend.ui.missions

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.shadow.ascend.domain.mission.AccelStepDetector
import com.shadow.ascend.domain.mission.CodeMatcher
import com.shadow.ascend.domain.mission.EARTH_GRAVITY
import com.shadow.ascend.domain.mission.MathMissionState
import com.shadow.ascend.domain.mission.MissionFallbackPolicy
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.domain.mission.ShakeDetector
import com.shadow.ascend.domain.mission.TypingMission
import com.shadow.ascend.ui.components.AscendIcons
import com.shadow.ascend.ui.components.ClampFontScale
import com.shadow.ascend.ui.ring.ProgressRing
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendMotion
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt
import kotlin.random.Random
import com.shadow.ascend.domain.StepPlausibility

/**
 * What the ring service needs to hear from a task: real PROGRESS (a correct answer, a counted step, a scan) and WRONG answers.
 * Touches are deliberately not here: tapping the screen half asleep must never keep the alarm quiet.
 */
class TaskSignals(val progress: () -> Unit = {}, val wrong: () -> Unit = {})

val LocalTaskSignals = androidx.compose.runtime.compositionLocalOf { TaskSignals() }

/** Items done / total within the current mission, reported up for the frame's dots. */
fun interface ItemProgress {
    fun report(done: Int, total: Int)
}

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
    codeLabel: String? = null,
    progress: ItemProgress = ItemProgress { _, _ -> },
) {
    when (spec.type) {
        MissionType.MATH -> MathMissionView(spec, onComplete, onInteraction, progress)
        MissionType.TYPING -> TypingMissionView(spec, onComplete, onInteraction)
        MissionType.QR -> QrMissionView(registeredCode, codeLabel, onComplete, onFailed, onInteraction)
        MissionType.STEPS -> MotionMissionView(spec, steps = true, onComplete, onFailed, onInteraction)
        MissionType.SHAKE -> MotionMissionView(spec, steps = false, onComplete, onFailed, onInteraction)
    }
}

/** Horizontal shake for wrong answers: 3 oscillations, 8dp, 300 ms. */
private fun keyframes300() = androidx.compose.animation.core.keyframes<Float> {
    durationMillis = 300
    8f at 50
    -8f at 100
    8f at 150
    -8f at 200
    8f at 250
    0f at 300
}

// ------------------------------------------------------------------ maths

@Composable
fun MathMissionView(spec: MissionSpec, onComplete: () -> Unit, onInteraction: () -> Unit, progress: ItemProgress = ItemProgress { _, _ -> }) {
    val random = remember { Random(System.nanoTime()) }
    var state by remember { mutableStateOf(MathMissionState.start(spec.difficulty, spec.safeCount, random)) }
    var input by remember { mutableStateOf("") }
    var errorFlash by remember { mutableStateOf(false) }
    val haptics = LocalHaptics.current
    val signals = LocalTaskSignals.current
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    LaunchedEffect(state.solved, state.target) { progress.report(state.solved, state.target) }
    LaunchedEffect(errorFlash) {
        if (errorFlash) {
            delay(600)
            errorFlash = false
        }
    }
    fun submit() {
        if (state.isComplete) return
        val next = state.submit(input.toIntOrNull(), random)
        input = ""
        onInteraction()
        if (next.solved > state.solved) {
            haptics.confirm()
            signals.progress()
        } else {
            haptics.reject()
            signals.wrong()
            errorFlash = true
            scope.launch {
                shake.snapTo(0f)
                shake.animateTo(0f, keyframes300())
            }
        }
        state = next
        if (next.isComplete) {
            haptics.solved()
            onComplete()
        }
    }
    MathLayout(
        problem = state.problem.text,
        input = input,
        errorFlash = errorFlash,
        shakeOffset = shake.value,
        onDigit = { d ->
            if (input.length < 7) input += d
            haptics.key()
            onInteraction()
            // Auto-submit when the digit count matches the answer and it is right.
            val answer = state.problem.answer.toString()
            if (input.length == answer.length && input == answer) submit()
        },
        onClear = {
            input = input.dropLast(1)
            haptics.key()
            onInteraction()
        },
        onDone = { submit() },
    )
}

/** Stateless maths layout (also used by previews and onboarding). */
@Composable
fun MathLayout(
    problem: String,
    input: String,
    errorFlash: Boolean,
    shakeOffset: Float,
    onDigit: (Char) -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: androidx.compose.ui.unit.Dp = 72.dp,
) {
    val shown = problem.replace(" - ", " − ").replace(" x ", " × ").replace(" * ", " × ")
    Column(modifier = modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(0.6f))
        ClampFontScale {
            Text(
                shown,
                style = AscendType.timeL,
                color = AscendColors.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.offset { IntOffset(shakeOffset.dp.roundToPx(), 0) }.semantics { contentDescription = "Solve $shown" },
            )
        }
        Spacer(Modifier.height(24.dp))
        AnswerField(input, errorFlash, Modifier.offset { IntOffset(shakeOffset.dp.roundToPx(), 0) })
        Spacer(Modifier.weight(1f))
        Keypad(onDigit, onClear, onDone, keyHeight)
    }
}

@Composable
private fun AnswerField(input: String, error: Boolean, modifier: Modifier) {
    val border by androidx.compose.animation.animateColorAsState(if (error) AscendColors.error else Color.Transparent, tween(120), label = "answerBorder")
    var caret by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(530)
            caret = !caret
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(AscendShape.rM)
            .background(AscendColors.surface2.copy(alpha = 0.8f))
            .border(1.5.dp, border, AscendShape.rM)
            .semantics { contentDescription = if (input.isEmpty()) "Answer, empty" else "Answer $input" },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClampFontScale { Text(input, style = AscendType.timeM, color = AscendColors.textPrimary) }
            Box(Modifier.padding(start = 2.dp).width(2.dp).height(30.dp).background(if (caret) AscendColors.textPrimary else Color.Transparent))
        }
    }
}

/** 3 x 4 keypad, 72dp keys, digits in the key style (design.md 3.6). */
@Composable
fun Keypad(onDigit: (Char) -> Unit, onClear: () -> Unit, onDone: () -> Unit, keyHeight: androidx.compose.ui.unit.Dp = 72.dp) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { ch -> Key(ch.toString(), keyHeight, onClick = { onDigit(ch) }) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Key(null, keyHeight, icon = AscendIcons.Backspace, description = "Delete", onClick = onClear)
            Key("0", keyHeight, onClick = { onDigit('0') })
            Key(null, keyHeight, icon = AscendIcons.Check, description = "Done", primary = true, onClick = onDone)
        }
    }
}

@Composable
private fun RowScope.Key(
    label: String?,
    height: androidx.compose.ui.unit.Dp,
    icon: ImageVector? = null,
    description: String? = null,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, AscendMotion.spring(), label = "key")
    val fill = when {
        primary -> AscendColors.textPrimary
        pressed -> AscendColors.surface3
        else -> AscendColors.surface2.copy(alpha = 0.85f)
    }
    Box(
        modifier = Modifier
            .weight(1f)
            .height(height)
            .scale(scale)
            .clip(AscendShape.rM)
            .background(fill)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (label != null) {
            ClampFontScale { Text(label, style = AscendType.key, color = AscendColors.textPrimary) }
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (primary) AscendColors.bg else AscendColors.textPrimary, modifier = Modifier.size(26.dp))
        }
    }
}

// ------------------------------------------------------------------ typing

@Composable
fun TypingMissionView(spec: MissionSpec, onComplete: () -> Unit, onInteraction: () -> Unit) {
    val phrase = remember { TypingMission.pickPhrase(spec, Random(System.nanoTime())) }
    var input by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    var credited by remember { mutableIntStateOf(0) }
    val haptics = LocalHaptics.current
    val signals = LocalTaskSignals.current
    TypingLayout(phrase, input, onInput = { v ->
        input = v
        onInteraction()
        // Progress is correct characters, not key presses: four more right ones in a row count.
        val prefix = TypingMission.correctPrefix(phrase, v)
        if (prefix >= credited + 4) {
            credited = prefix
            signals.progress()
        }
        if (!done && TypingMission.matches(phrase, v)) {
            done = true
            haptics.solved()
            onComplete()
        }
    })
}

@Composable
fun TypingLayout(phrase: String, input: String, onInput: (String) -> Unit, autoFocus: Boolean = true) {
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val typed = input.lowercase()
    Column(modifier = Modifier.fillMaxWidth().padding(top = 40.dp)) {
        Text("Type this exactly", style = AscendType.label, color = AscendColors.textSecondary)
        Spacer(Modifier.height(12.dp))
        Text(
            buildAnnotatedString {
                var j = 0
                phrase.forEach { ch ->
                    // Punctuation is ignored: it never turns red.
                    val skip = !ch.isLetterOrDigit() && ch != ' '
                    val t = if (!skip) typed.getOrNull(j) else null
                    val style = when {
                        skip -> SpanStyle(color = if (j < typed.length) AscendColors.textPrimary else AscendColors.textSecondary)
                        t == null -> SpanStyle(color = AscendColors.textSecondary)
                        t == ch.lowercaseChar() -> SpanStyle(color = AscendColors.textPrimary)
                        else -> SpanStyle(color = AscendColors.error, textDecoration = TextDecoration.Underline)
                    }
                    withStyle(style) { append(ch) }
                    if (!skip) j++
                }
            },
            style = AscendType.heading.copy(fontSize = 20.sp, lineHeight = 28.sp),
        )
        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(AscendShape.rM)
                .background(AscendColors.surface2)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = input,
                onValueChange = onInput,
                textStyle = AscendType.body.copy(color = AscendColors.textPrimary, fontSize = 18.sp),
                cursorBrush = SolidColor(AscendColors.textPrimary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).focusRequester(focus).semantics { contentDescription = "Type the phrase" },
            )
        }
    }
}

// ------------------------------------------------------------------ scan

@Composable
fun QrMissionView(registeredCode: String?, codeLabel: String?, onComplete: () -> Unit, onFailed: (String) -> Unit, onInteraction: () -> Unit) {
    val context = LocalContext.current
    val cameraOk = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    if (!cameraOk || registeredCode.isNullOrBlank()) {
        LaunchedEffect(Unit) {
            onFailed(if (!cameraOk) "Camera permission is off. Maths instead." else "No code registered. Maths instead.")
        }
        return
    }
    val haptics = LocalHaptics.current
    var frame by remember { mutableStateOf(FrameState.IDLE) }
    var done by remember { mutableStateOf(false) }
    val name = codeLabel ?: "your code"
    val signals = LocalTaskSignals.current
    LaunchedEffect(frame) {
        when (frame) {
            FrameState.WRONG -> {
                delay(600)
                frame = FrameState.IDLE
            }
            FrameState.MATCH -> {
                delay(420)
                onComplete()
            }
            FrameState.IDLE -> Unit
        }
    }
    ScanView(
        title = "Scan $name",
        hint = if (frame == FrameState.WRONG) "That is not $name" else "Walk to it and hold the code in the frame.",
        frameState = frame,
        onCode = { code ->
            onInteraction()
            if (!done) {
                if (CodeMatcher.matches(registeredCode, code)) {
                    done = true
                    haptics.solved()
                    signals.progress()
                    frame = FrameState.MATCH
                } else if (frame != FrameState.WRONG) {
                    haptics.reject()
                    signals.wrong()
                    frame = FrameState.WRONG
                }
            }
        },
        onError = { onFailed("Camera failed to start. Maths instead.") },
    )
}

enum class FrameState { IDLE, WRONG, MATCH }

/**
 * Full-bleed CameraX preview with a 50% bg overlay outside a centred 260dp frame, corners only
 * (design.md 3.6). [preview] false draws the overlay on a plain background (previews, tests).
 */
@Composable
fun ScanView(
    title: String,
    hint: String,
    frameState: FrameState,
    onCode: (String) -> Unit,
    onError: (Throwable) -> Unit,
    preview: Boolean = true,
) {
    var torch by remember { mutableStateOf(false) }
    val haptics = LocalHaptics.current
    val frameScale by animateFloatAsState(if (frameState == FrameState.MATCH) 1.04f else 1f, AscendMotion.spring(), label = "frame")
    val cornerColor = when (frameState) {
        FrameState.IDLE -> AscendColors.textPrimary
        FrameState.WRONG -> AscendColors.error
        FrameState.MATCH -> AscendColors.success
    }
    Box(Modifier.fillMaxSize()) {
        if (preview) {
            com.shadow.ascend.ui.components.BarcodeScanner(modifier = Modifier.fillMaxSize(), onCode = onCode, onError = onError, torchOn = torch)
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFF2A2F36)))
        }
        Canvas(Modifier.fillMaxSize()) {
            val side = 260.dp.toPx() * frameScale
            val left = (size.width - side) / 2
            val top = (size.height - side) / 2
            val overlay = AscendColors.bg.copy(alpha = 0.5f)
            drawRect(overlay, size = androidx.compose.ui.geometry.Size(size.width, top))
            drawRect(overlay, topLeft = Offset(0f, top + side), size = androidx.compose.ui.geometry.Size(size.width, size.height - top - side))
            drawRect(overlay, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(left, side))
            drawRect(overlay, topLeft = Offset(left + side, top), size = androidx.compose.ui.geometry.Size(size.width - left - side, side))
            val c = 32.dp.toPx()
            val r = 24.dp.toPx()
            val w = 2.dp.toPx()
            val corners = listOf(Offset(left, top) to (1f to 1f), Offset(left + side, top) to (-1f to 1f), Offset(left, top + side) to (1f to -1f), Offset(left + side, top + side) to (-1f to -1f))
            corners.forEach { (p, dir) ->
                val (dx, dy) = dir
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(p.x, p.y + dy * c)
                    lineTo(p.x, p.y + dy * r)
                    quadraticTo(p.x, p.y, p.x + dx * r, p.y)
                    lineTo(p.x + dx * c, p.y)
                }
                drawPath(path, cornerColor, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Text(title, style = AscendType.heading, color = AscendColors.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.height(290.dp))
            Text(hint, style = AscendType.label, color = if (frameState == FrameState.WRONG) AscendColors.error else AscendColors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.weight(1f))
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(24.dp)
                .size(56.dp)
                .clip(AscendShape.full)
                .background(if (torch) AscendColors.textPrimary else AscendColors.surface2.copy(alpha = 0.85f))
                .clickable(role = Role.Switch) {
                    torch = !torch
                    haptics.segment()
                }
                .semantics { contentDescription = if (torch) "Torch on" else "Torch off" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(AscendIcons.Torch, contentDescription = null, tint = if (torch) AscendColors.bg else AscendColors.textPrimary, modifier = Modifier.size(24.dp))
        }
    }
}

// ------------------------------------------------------------------ steps and shake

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
    val haptics = LocalHaptics.current
    val target = if (steps) spec.safeSteps else spec.safeShakes
    var count by remember { mutableIntStateOf(0) }
    var lastEventAt by remember { mutableLongStateOf(0L) }
    var lastCountAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var magnitude by remember { mutableFloatStateOf(0f) }
    var usingAccelerometer by remember { mutableStateOf(true) }
    var done by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val startedAt = remember { System.currentTimeMillis() }
    val latestInteraction by rememberUpdatedState(onInteraction)
    val latestFailed by rememberUpdatedState(onFailed)
    val signals = LocalTaskSignals.current
    val plausibility = remember { StepPlausibility(target = Int.MAX_VALUE) }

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
                val t = System.currentTimeMillis()
                lastEventAt = t
                if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    val (x, y, z) = Triple(event.values[0], event.values[1], event.values[2])
                    magnitude = sqrt(x * x + y * y + z * z) / EARTH_GRAVITY
                }
                val counted = when {
                    event.sensor.type == Sensor.TYPE_STEP_DETECTOR -> true
                    steps -> stepDetector.onSample(event.values[0], event.values[1], event.values[2], t)
                    else -> shakeDetector.onSample(event.values[0], event.values[1], event.values[2], t)
                }
                if (counted) {
                    count += 1
                    lastCountAt = t
                    haptics.tick()
                    latestInteraction()
                    // Only steps that look like walking (1 to 3 a second) quieten the alarm; shaking the phone does not.
                    if (if (steps) plausibility.onStep(t) else true) signals.progress()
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
        if (!registered) latestFailed(if (steps) "No step sensor. Maths instead." else "No motion sensor. Maths instead.")
        onDispose { sm?.unregisterListener(listener) }
    }

    LaunchedEffect(count) {
        if (!done && count >= target) {
            done = true
            haptics.solved()
            onComplete()
        }
    }

    LaunchedEffect(usingAccelerometer) {
        while (!done) {
            delay(1_000)
            now = System.currentTimeMillis()
            if ((now - startedAt) % 5_000 < 1_000) {
                val failed = MissionFallbackPolicy.shouldFallback(
                    spec = spec,
                    errored = false,
                    expectsContinuousEvents = usingAccelerometer,
                    startedAtMs = startedAt,
                    lastEventAtMs = lastEventAt.takeIf { it > 0 },
                    nowMs = now,
                )
                if (failed) {
                    latestFailed("Motion sensor stopped responding. Maths instead.")
                    break
                }
            }
        }
    }

    MotionLayout(
        count = count.coerceAtMost(target),
        target = target,
        steps = steps,
        idleWarning = steps && now - lastCountAt > 20_000,
        magnitude = if (steps) null else magnitude,
        threshold = 2.2f,
    )
}

/** Stateless ring layout for steps and shakes. */
@Composable
fun MotionLayout(count: Int, target: Int, steps: Boolean, idleWarning: Boolean, magnitude: Float?, threshold: Float) {
    val pulse by animateFloatAsState(if (count % 2 == 0) 1f else 1.02f, AscendMotion.spring(), label = "pulse")
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        ProgressRing(
            fraction = count.toFloat() / target,
            size = 240.dp,
            stroke = 10.dp,
            color = AscendColors.textPrimary,
            modifier = Modifier.scale(if (steps) 1f else pulse).semantics { contentDescription = "$count of $target ${if (steps) "steps" else "shakes"}" },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ClampFontScale { Text("$count", style = AscendType.timeL, color = AscendColors.textPrimary) }
                Text("of $target ${if (steps) "steps" else "shakes"}", style = AscendType.label, color = AscendColors.textSecondary)
            }
        }
        Spacer(Modifier.height(32.dp))
        if (magnitude != null) {
            IntensityBar(magnitude, threshold)
            Spacer(Modifier.height(16.dp))
            Text("Shake the phone hard.", style = AscendType.body, color = AscendColors.textSecondary)
        } else {
            Text("Get out of bed and walk.", style = AscendType.body, color = AscendColors.textSecondary)
            if (idleWarning) {
                Spacer(Modifier.height(12.dp))
                Text("Not moving. Walk with the phone in your hand.", style = AscendType.label, color = AscendColors.warn, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun IntensityBar(g: Float, threshold: Float) {
    val max = threshold * 1.6f
    val over = g >= threshold
    Box(
        Modifier
            .width(120.dp)
            .height(6.dp)
            .clip(AscendShape.full)
            .background(AscendColors.surface2)
            .semantics { contentDescription = if (over) "Hard enough" else "Shake harder" },
    ) {
        Box(Modifier.fillMaxWidth((g / max).coerceIn(0f, 1f)).height(6.dp).background(if (over) AscendColors.textPrimary else AscendColors.textTertiary))
        Box(Modifier.offset(x = 120.dp * (threshold / max)).width(2.dp).height(6.dp).background(AscendColors.textSecondary))
    }
}

/**
 * Shared mission frame (design.md 3.6): "Mission 1 of 2", item dots, a 3dp idle bar that drains
 * over 30 s of inactivity, and the mission content.
 */
@Composable
fun MissionFrame(
    index: Int,
    total: Int,
    itemsDone: Int,
    itemsTotal: Int,
    idleFraction: Float,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val idle by animateFloatAsState(idleFraction.coerceIn(0f, 1f), tween(240), label = "idle")
    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (total > 1) "Mission ${index + 1} of $total" else "Mission", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.weight(1f))
            trailing?.invoke()
            if (itemsTotal > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "$itemsDone of $itemsTotal done" }) {
                    repeat(itemsTotal) { i ->
                        val m = Modifier.size(10.dp).clip(AscendShape.full)
                        when {
                            i < itemsDone -> Box(m.background(AscendColors.textPrimary))
                            i == itemsDone -> Box(m.border(1.5.dp, AscendColors.textPrimary, AscendShape.full))
                            else -> Box(m.background(AscendColors.hairlineStrong))
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(3.dp).clip(AscendShape.full).background(AscendColors.surface2.copy(alpha = 0.6f))) {
            Box(Modifier.fillMaxWidth(idle).height(3.dp).background(AscendColors.textTertiary))
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp), content = content)
    }
}
