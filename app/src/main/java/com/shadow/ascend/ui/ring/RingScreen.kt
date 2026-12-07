package com.shadow.ascend.ui.ring

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.domain.Feel
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.mission.MissionFallbackPolicy
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.ui.components.AscendIcons
import com.shadow.ascend.ui.components.BigTime
import com.shadow.ascend.ui.components.ClampFontScale
import com.shadow.ascend.ui.components.LightButton
import com.shadow.ascend.ui.components.MiniArc
import com.shadow.ascend.ui.components.Overline
import com.shadow.ascend.ui.components.StatusPill
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.Tone
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatOverlineDate
import com.shadow.ascend.ui.components.formatSeconds
import com.shadow.ascend.ui.components.minuteOf
import com.shadow.ascend.ui.missions.ItemProgress
import com.shadow.ascend.domain.mission.MathDifficulty
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.ui.missions.MathMissionView
import com.shadow.ascend.ui.missions.MissionFrame
import com.shadow.ascend.ui.missions.MissionView
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendMotion
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics
import com.shadow.ascend.ui.theme.LocalReduceMotion
import com.shadow.ascend.ui.theme.LocalUse24h
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private const val IDLE_MS = 30_000L

@Composable
fun RingRoute(vm: RingViewModel, onClose: () -> Unit, onMorningDone: () -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    LaunchedEffect(session) { vm.onSession(session) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(100) // dawn recomposes at most 10 fps
        }
    }
    val s = session
    val morning = vm.morning
    var showCheck by remember(morning) { mutableStateOf(morning != null) }
    LaunchedEffect(morning) {
        if (morning != null) {
            delay(900)
            showCheck = false
        }
    }
    when {
        // A live Wake-Up Check always wins, even over the Morning screen left open from earlier.
        s != null && s.phase == RingPhase.WAKE_CHECK_ACTIVE -> WakeCheckScreen(
            secondsLeft = ((vm.wakeCheckDeadline(s, now) - now) / 1000).toInt().coerceAtLeast(0),
            totalSeconds = vm.wakeCheckSeconds(),
            onUp = vm::passWakeCheck,
            onInteraction = vm::interaction,
        ).also { LaunchedEffect(s.id, s.wakeChecksPassed, s.ringSeq) { vm.checkShown() } }
        morning != null && showCheck -> SolvedScreen()
        morning != null -> MorningRoute(vm, morning, onMorningDone)
        s == null -> LaunchedEffect(Unit) { onClose() }
        s.phase == RingPhase.SNOOZED -> LaunchedEffect(s.phase) { onClose() }
        s.phase == RingPhase.WAKE_CHECK_PENDING -> PendingScreen(s, onClose)
        else -> RingingRoute(vm, s, now)
    }
}

@Composable
private fun RingingRoute(vm: RingViewModel, s: RingSession, now: Long) {
    val t = vm.dawnT(s, now)
    if (!vm.started && !vm.snoozing) {
        val left = vm.snoozesLeft(s)
        RingingScreen(
            date = LocalDate.now(),
            minute = minuteOf(LocalTime.now()),
            riseLine = vm.riseLine(s),
            chainLine = vm.chainLine(),
            dawn = t,
            snoozeLabel = if (vm.canSnooze(s)) "Hold to snooze ${vm.snoozeMinutes()} min" else null,
            snoozeLeft = if (left > 0) "$left left" else null,
            onStart = vm::start,
            onSnooze = vm::startSnooze,
        )
        return
    }
    val chain = vm.chain
    var items by remember(s.id, s.ringSeq, chain?.index, vm.snoozing) { mutableStateOf(0 to 0) }
    val idle = (1f - (now - com.shadow.ascend.alarm.RingController.lastInteractionAtMs).toFloat() / IDLE_MS).coerceIn(0f, 1f)
    DawnBackground(t, dim = 0.55f) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(horizontal = AscendSpace.xl),
        ) {
            if (vm.snoozing) {
                MissionFrame(index = 0, total = 1, itemsDone = items.first, itemsTotal = items.second, idleFraction = idle, trailing = {
                    TextAction("Back", vm::cancelSnooze, color = AscendColors.textSecondary)
                }) {
                    key("snooze-${s.snoozesUsed}") {
                        MissionView(
                            spec = MissionSpec.SNOOZE,
                            registeredCode = null,
                            onComplete = { vm.onSnoozeMissionDone() },
                            onFailed = { },
                            onInteraction = { vm.interaction() },
                            progress = ItemProgress { d, total -> items = d to total },
                        )
                    }
                }
                return@Column
            }
            val c = chain ?: return@Column
            val spec = c.current ?: return@Column
            if (spec.type == com.shadow.ascend.domain.mission.MissionType.QR) return@Column
            MissionChainFrame(vm, s, c, spec, items, idle, now) { d, total -> items = d to total }
        }
        // The scan mission is full bleed: camera under, frame header on top.
        val c = chain
        val spec = c?.current
        if (c != null && spec != null && spec.type == com.shadow.ascend.domain.mission.MissionType.QR && !vm.snoozing) {
            key(s.id, s.ringSeq, c.index, spec) {
                MissionView(
                    spec = spec,
                    registeredCode = vm.registeredCode,
                    codeLabel = vm.codeLabel,
                    onComplete = { vm.onMissionDone(c.index) },
                    onFailed = { reason -> vm.onMissionFailed(c.index, reason) },
                    onInteraction = { vm.interaction() },
                )
            }
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = AscendSpace.xl)) {
                MissionFrame(index = c.index, total = c.missions.size, itemsDone = 0, itemsTotal = 1, idleFraction = idle) { }
            }
        }
    }
}

@Composable
private fun MissionChainFrame(
    vm: RingViewModel,
    s: RingSession,
    c: com.shadow.ascend.domain.mission.MissionChainState,
    spec: MissionSpec,
    items: Pair<Int, Int>,
    idle: Float,
    now: Long,
    onItems: (Int, Int) -> Unit,
) {
    val index = c.index
    MissionFrame(
        index = index,
        total = c.missions.size,
        itemsDone = items.first,
        itemsTotal = items.second,
        idleFraction = idle,
        trailing = if (MissionFallbackPolicy.escapeHatchAvailable(spec, vm.missionStartedAt, now)) {
            { TextAction("Use maths instead", { vm.onMissionFailed(index, "Switched to maths") }, color = AscendColors.textSecondary) }
        } else {
            null
        },
    ) {
        vm.notice?.let { Text(it, style = AscendType.label, color = AscendColors.warn, modifier = Modifier.padding(top = AscendSpace.m)) }
        key(s.id, s.ringSeq, index, spec) {
            MissionView(
                spec = spec,
                registeredCode = vm.registeredCode,
                codeLabel = vm.codeLabel,
                onComplete = { vm.onMissionDone(index) },
                onFailed = { reason -> vm.onMissionFailed(index, reason) },
                onInteraction = { vm.interaction() },
                progress = ItemProgress { d, total -> onItems(d, total) },
            )
        }
    }
}

/** design.md 3.5. One decision, giant targets, no small text needed to act. */
@Composable
fun RingingScreen(
    date: LocalDate,
    minute: Int,
    riseLine: String,
    chainLine: String,
    dawn: Float,
    snoozeLabel: String?,
    snoozeLeft: String?,
    onStart: () -> Unit,
    onSnooze: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // Captions sit on the warm dawn: fade them to the dark bg colour (5.6:1 on dawn4).
    val k = ((dawn - 0.40f) / 0.20f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    val cap = androidx.compose.ui.graphics.lerp(AscendColors.textSecondary, AscendColors.bg, k)
    DawnBackground(dawn) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = AscendSpace.xl)
                .padding(bottom = AscendSpace.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
                Overline(formatOverlineDate(date))
            }
            Spacer(Modifier.weight(0.35f))
            BigTime(minute, AscendType.timeHero, AscendColors.textPrimary, pulseColon = true, roll = false)
            Spacer(Modifier.height(AscendSpace.m))
            Text(riseLine, style = AscendType.body, color = cap, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Text(chainLine, style = AscendType.label, color = cap, textAlign = TextAlign.Center)
            Spacer(Modifier.height(AscendSpace.m))
            LightButton("Start", onStart, modifier = Modifier.focusRequester(focus))
            Spacer(Modifier.height(AscendSpace.m))
            if (snoozeLabel != null) {
                HoldButton(snoozeLabel, snoozeLeft, onSnooze, contentColor = androidx.compose.ui.graphics.lerp(AscendColors.textPrimary, AscendColors.bg, k), trailingColor = cap, outlineColor = androidx.compose.ui.graphics.lerp(AscendColors.hairlineStrong, AscendColors.bg.copy(alpha = 0.55f), k))
            } else {
                Box(Modifier.fillMaxWidth().heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
                    Text("No snoozes left", style = AscendType.label, color = cap)
                }
            }
        }
    }
}

/** Mission complete: a 56dp check draws on (path trim, 420 ms, success). */
@Composable
fun SolvedScreen() {
    val reduce = LocalReduceMotion.current
    val trim = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) { trim.animateTo(1f, AscendMotion.emphasis()) }
    Box(Modifier.fillMaxSize().background(AscendColors.bg).semantics { contentDescription = "Mission complete" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(56.dp)) {
            val p = Path().apply {
                moveTo(size.width * 0.18f, size.height * 0.54f)
                lineTo(size.width * 0.42f, size.height * 0.76f)
                lineTo(size.width * 0.84f, size.height * 0.28f)
            }
            val m = PathMeasure()
            m.setPath(p, false)
            val seg = Path()
            m.getSegment(0f, m.length * trim.value, seg, true)
            drawPath(seg, AscendColors.success, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/**
 * Full-screen Wake-Up Check. Two medium sums must be solved; [onUp] returns false when the answer came in
 * too fast to count, and the challenge then starts again.
 */
@Composable
fun WakeCheckScreen(secondsLeft: Int, totalSeconds: Int, onUp: () -> Boolean, onInteraction: () -> Unit = {}) {
    var attempt by remember { mutableIntStateOf(0) }
    val fraction by animateFloatAsState(secondsLeft.toFloat() / totalSeconds, tween(900), label = "check")
    Box(
        Modifier
            .fillMaxSize()
            .background(AscendColors.bg)
            .sunriseGlowBottom(),
    ) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = AscendSpace.xl).padding(bottom = AscendSpace.l),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(AscendSpace.l))
            Text("Still up?", style = AscendType.title, color = AscendColors.textPrimary)
            Text("Solve 2 sums to prove it.", style = AscendType.body, color = AscendColors.textSecondary)
            Spacer(Modifier.height(AscendSpace.m))
            ProgressRing(fraction, 96.dp, 5.dp, AscendColors.textPrimary, modifier = Modifier.semantics { stateDescription = "$secondsLeft seconds left" }) {
                ClampFontScale { Text("$secondsLeft", style = AscendType.timeM, color = AscendColors.textPrimary) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                key(attempt) {
                    MathMissionView(
                        spec = MissionSpec(MissionType.MATH, MathDifficulty.MEDIUM, count = 2),
                        onComplete = { if (!onUp()) attempt++ },
                        onInteraction = onInteraction,
                    )
                }
            }
        }
    }
}

private fun Modifier.sunriseGlowBottom(): Modifier = this.then(
    Modifier.background(
        androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to androidx.compose.ui.graphics.Color.Transparent,
            0.7f to androidx.compose.ui.graphics.Color.Transparent,
            1f to AscendColors.dawn2.copy(alpha = 0.6f),
        ),
    ),
)

@Composable
private fun PendingScreen(s: RingSession, onClose: () -> Unit) {
    val use24h = LocalUse24h.current
    val at = s.nextAtMs?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime() }
    Column(
        Modifier.fillMaxSize().background(AscendColors.surface0).sunriseGlow(1f).windowInsetsPadding(WindowInsets.safeDrawing).padding(AscendSpace.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Up and out", style = AscendType.title, color = AscendColors.textPrimary)
        if (at != null) {
            Spacer(Modifier.height(AscendSpace.s))
            Text("Wake-Up Check at ${formatClock(at, use24h)}. Stay on your feet.", style = AscendType.body, color = AscendColors.textSecondary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(AscendSpace.xl))
        TextAction("Close", onClose, color = AscendColors.textPrimary)
    }
}

// ------------------------------------------------------------------ Morning

@Composable
private fun MorningRoute(vm: RingViewModel, m: MorningSnapshot, onDone: () -> Unit) {
    val ticked = remember { mutableStateListOf(false, false, false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    MorningScreen(
        m = m,
        lightMinutesLeft = (30 - ((now - m.wokeAtMs) / 60_000)).toInt().coerceAtLeast(0),
        ticked = ticked,
        onTick = { i -> ticked[i] = !ticked[i] },
        feel = vm.feel,
        onFeel = vm::saveFeel,
        onDone = {
            vm.saveChecklist(ticked.count { it })
            onDone()
        },
    )
}

@Composable
fun MorningScreen(
    m: MorningSnapshot,
    lightMinutesLeft: Int,
    ticked: List<Boolean>,
    onTick: (Int) -> Unit,
    feel: Feel?,
    onFeel: (Feel) -> Unit,
    onDone: () -> Unit,
) {
    val haptics = LocalHaptics.current
    val use24h = LocalUse24h.current
    val reduce = LocalReduceMotion.current
    val glow = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) { glow.animateTo(1f, AscendMotion.slow()) }
    LaunchedEffect(m.change) { if (m.change == StepChange.ADVANCE || m.change == StepChange.GOAL) haptics.stepAdvanced() }
    val zone = ZoneId.systemDefault()
    val woke = Instant.ofEpochMilli(m.wokeAtMs).atZone(zone)
    Box(Modifier.fillMaxSize().background(AscendColors.surface0).sunriseGlow(glow.value)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AscendSpace.screen)
                .padding(top = AscendSpace.xl, bottom = AscendSpace.xl),
        ) {
            Overline(formatOverlineDate(LocalDate.ofEpochDay(m.epochDay)))
            Spacer(Modifier.height(AscendSpace.xs))
            Text("Morning.", style = AscendType.title.copy(fontSize = AscendType.timeM.fontSize * 1.25f, lineHeight = AscendType.timeM.lineHeight * 1.25f, fontWeight = androidx.compose.ui.text.font.FontWeight.W300), color = AscendColors.textPrimary)
            Spacer(Modifier.height(AscendSpace.m))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BigTime(minuteOf(woke.toLocalTime()), AscendType.timeM, AscendColors.textPrimary, roll = false)
                Spacer(Modifier.width(AscendSpace.s))
                Text("Up in ${formatSeconds(m.secondsToDismiss)}", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.weight(1f))
                when {
                    m.isTest -> StatusPill("Test", Tone.NEUTRAL)
                    m.wakeCheckMissed -> StatusPill("Check missed", Tone.ERROR)
                    m.outcome == WakeOutcome.SOFT_FAIL -> StatusPill(if (m.snoozes == 1) "Snoozed once" else "Snoozed", Tone.WARN)
                    else -> StatusPill("Clean", Tone.SUCCESS)
                }
            }
            Spacer(Modifier.height(AscendSpace.l))
            StepCard(m, use24h)
            Spacer(Modifier.height(AscendSpace.xl))
            Overline("Next 30 minutes")
            Spacer(Modifier.height(AscendSpace.m))
            Column(Modifier.fillMaxWidth().clip(AscendShape.rL).background(AscendColors.surface1).border(1.dp, AscendColors.hairline, AscendShape.rL)) {
                val items = listOf(
                    Triple("Light", "Curtains open or step outside", "$lightMinutesLeft min"),
                    Triple("Glass of water", null, null),
                    Triple("Out of the bedroom", null, null),
                )
                items.forEachIndexed { i, (title, sub, trailing) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 64.dp).height(1.dp).background(AscendColors.hairline))
                    CheckItem(title, sub, trailing, ticked.getOrElse(i) { false }) {
                        haptics.segment()
                        onTick(i)
                    }
                }
            }
            Spacer(Modifier.height(AscendSpace.xl))
            Text("How did it feel?", style = AscendType.heading, color = AscendColors.textPrimary)
            Spacer(Modifier.height(AscendSpace.m))
            Row(horizontalArrangement = Arrangement.spacedBy(AscendSpace.s)) {
                Feel.entries.forEach { f ->
                    val sel = feel == f
                    val scale by animateFloatAsState(if (sel) 1.04f else 1f, AscendMotion.spring(), label = "feel")
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 64.dp)
                            .scale(scale)
                            .clip(AscendShape.rXL)
                            .background(if (sel) AscendColors.surface3 else AscendColors.surface1)
                            .border(if (sel) 1.5.dp else 1.dp, if (sel) AscendColors.textPrimary else AscendColors.hairline, AscendShape.rXL)
                            .selectable(selected = sel, role = Role.RadioButton) {
                                haptics.segment()
                                onFeel(f)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(f.label, style = if (sel) AscendType.bodyStrong else AscendType.body, color = if (sel) AscendColors.textPrimary else AscendColors.textSecondary)
                    }
                }
            }
            Spacer(Modifier.height(AscendSpace.s))
            Text("Shapes how fast the plan moves.", style = AscendType.label, color = AscendColors.textTertiary)
            Spacer(Modifier.height(AscendSpace.xl))
            TextAction("Done", onDone, color = AscendColors.textPrimary, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun StepCard(m: MorningSnapshot, use24h: Boolean) {
    val (headline, accentTime) = when (m.change) {
        StepChange.ADVANCE -> "Tomorrow moves to " to formatClock(m.tomorrowMinute, use24h)
        StepChange.GOAL -> "Goal reached. Holding " to formatClock(m.tomorrowMinute, use24h)
        StepChange.HOLD -> "Holding ${formatClock(m.tomorrowMinute, use24h)} one more day" to null
        StepChange.ROLLBACK -> "Back to ${formatClock(m.tomorrowMinute, use24h)} for now. You will get there" to null
        StepChange.NONE -> "Test passed. Nothing was recorded" to null
    }
    val reduce = LocalReduceMotion.current
    val total = m.totalSteps.coerceAtLeast(1)
    val from = if (m.change == StepChange.ADVANCE) (m.stepsDone - 1).coerceAtLeast(0) else m.stepsDone
    val anim = remember { Animatable(from.toFloat() / total) }
    LaunchedEffect(Unit) {
        if (!reduce) delay(300)
        if (reduce) anim.snapTo(m.stepsDone.toFloat() / total) else anim.animateTo(m.stepsDone.toFloat() / total, AscendMotion.emphasis())
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(AscendShape.rL)
            .background(AscendColors.surface1)
            .border(1.dp, AscendColors.hairline, AscendShape.rL)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniArc(anim.value, m.totalSteps)
        Spacer(Modifier.width(AscendSpace.l))
        Column(Modifier.weight(1f)) {
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append(headline)
                    if (accentTime != null) {
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = AscendColors.accent))
                        append(accentTime)
                        pop()
                    }
                    append(".")
                },
                style = AscendType.body,
                color = AscendColors.textPrimary,
            )
            if (!m.isTest) {
                Text(
                    "Step ${m.stepsDone} of ${m.totalSteps} · ${if (m.streak == 1) "1 day streak" else "${m.streak} day streak"}",
                    style = AscendType.label,
                    color = AscendColors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun CheckItem(title: String, sub: String?, trailing: String?, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(AscendShape.full)
                .background(if (checked) AscendColors.success else androidx.compose.ui.graphics.Color.Transparent)
                .border(1.5.dp, if (checked) AscendColors.success else AscendColors.hairlineStrong, AscendShape.full),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(AscendIcons.Check, contentDescription = null, tint = AscendColors.bg, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(AscendSpace.l))
        Column(Modifier.weight(1f)) {
            Text(title, style = AscendType.body, color = AscendColors.textPrimary)
            if (sub != null) Text(sub, style = AscendType.label, color = AscendColors.textSecondary)
        }
        if (trailing != null) Text(trailing, style = AscendType.numeric, color = AscendColors.textSecondary)
    }
}
