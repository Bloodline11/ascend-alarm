package com.shadow.ascend.ui.ring

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.shadow.ascend.AppContainer
import com.shadow.ascend.alarm.RingController
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.domain.Feel
import com.shadow.ascend.domain.OutcomeClassifier
import com.shadow.ascend.domain.PacingEngine
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.Stats
import com.shadow.ascend.domain.VolumeRamp
import com.shadow.ascend.domain.ProofCaps
import com.shadow.ascend.domain.ProofPolicy
import com.shadow.ascend.domain.ProofType
import com.shadow.ascend.domain.WakeCheckRules
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.mission.MissionChainState
import com.shadow.ascend.ui.alarm.MissionText
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

/** What the Morning screen shows, captured the moment the last mission is solved. */
data class MorningSnapshot(
    val epochDay: Long,
    val isTest: Boolean,
    val wokeAtMs: Long,
    val secondsToDismiss: Long,
    val outcome: WakeOutcome,
    val snoozes: Int,
    val wakeCheckMissed: Boolean,
    val change: StepChange,
    val tomorrowMinute: Int,
    val previousMinute: Int,
    val stepsDone: Int,
    val totalSteps: Int,
    val streak: Int,
)

enum class StepChange { ADVANCE, HOLD, ROLLBACK, GOAL, NONE }

class RingViewModel(private val c: AppContainer) : ViewModel() {
    val session: StateFlow<RingSession?> = c.state.session

    var chain by mutableStateOf<MissionChainState?>(null)
        private set
    var snoozing by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var missionStartedAt by mutableLongStateOf(0L)
        private set

    /** Start pressed on the Ringing screen for this ring; missions show from then on. */
    var started by mutableStateOf(false)
        private set

    /** Set once the mission chain is finished; the screen then shows the Morning screen. */
    var finishedDay by mutableStateOf<Long?>(null)
        private set
    var finishedWasTest by mutableStateOf(false)
        private set
    var morning by mutableStateOf<MorningSnapshot?>(null)
        private set
    var feel by mutableStateOf<Feel?>(null)
        private set

    private var chainKey: String? = null

    private val sleepLogStore = com.shadow.ascend.data.SleepLogStore.get(c.appContext)
    val sleepLog: StateFlow<com.shadow.ascend.data.SleepLog> = sleepLogStore.log

    fun lightDoneDays(now: Long): Set<Long> = sleepLogStore.doneDays(now)

    fun lightAction(day: Long, change: (com.shadow.ascend.domain.LightDay, Long) -> com.shadow.ascend.domain.LightDay) {
        val now = System.currentTimeMillis()
        sleepLogStore.changeLight(day, now) { change(it, now) }
        c.scheduler.cancel(com.shadow.ascend.data.AlarmKind.LIGHT_NUDGE)
    }

    val registeredCode: String? get() = c.settings.current.registeredCode
    val codeLabel: String? get() = c.settings.current.registeredCodeLabel

    fun onSession(s: RingSession?) {
        if (s == null || s.phase != RingPhase.RINGING) return
        val key = "${s.id}:${s.ringSeq}"
        if (key == chainKey) return
        chainKey = key
        val settings = c.settings.current
        val missions = MissionChainState.resolve(settings.missions, c.reliability.capabilities(), settings.registeredCode)
        chain = MissionChainState.of(missions, s.missionIndex)
        snoozing = false
        started = s.missionIndex > 0
        notice = if (s.wakeCheckMissed) "Missed a check. Full alarm. One more go." else null
        missionStartedAt = System.currentTimeMillis()
        finishedDay = null
        morning = null
    }

    /** Start pressed: the quiz begins and the quiet task volume can be earned (see TaskVolumeGovernor). */
    fun start() {
        started = true
        missionStartedAt = System.currentTimeMillis()
        RingController.taskStart(missionLimitMs())
        interaction()
    }

    /** Start pressed again after the alarm went back to full. The quiet is earned only by the next real progress. */
    fun restartQuiet() {
        RingController.taskStart(missionLimitMs())
    }

    private fun missionLimitMs(): Long {
        val type = chain?.current?.type
        val heavy = type == MissionType.QR || type == MissionType.STEPS || type == MissionType.SHAKE
        return c.settings.current.alarm.taskLimitMs(heavy)
    }

    // ---------------------------------------------------------------- awake proof (soft wake and every Wake-Up Check)

    /** Bumped when a proof type turns out to be unavailable, so the screen picks the next one. */
    var proofRevision by mutableIntStateOf(0)
        private set
    private val unavailable = mutableSetOf<ProofType>()

    fun proofCaps(): ProofCaps {
        val cap = c.reliability.capabilities()
        return ProofCaps(
            camera = cap.camera && ProofType.SCAN !in unavailable,
            codeRegistered = !registeredCode.isNullOrBlank(),
            steps = (cap.stepDetector || cap.accelerometer) && ProofType.STEPS !in unavailable,
        )
    }

    fun proofFor(index: Int): ProofType =
        RingController.proofOverrideForTest ?: ProofPolicy.choose(c.settings.current.alarm.proofMode, proofCaps(), index)

    fun proofUnavailable(type: ProofType, reason: String) {
        unavailable += type
        proofRevision++
        c.state.log("proof", "$type not available ($reason), using the next proof type")
    }

    fun taskStart(type: ProofType) {
        RingController.taskStart(c.settings.current.alarm.taskLimitMs(heavy = type != ProofType.TYPING))
    }

    fun checksTotal(): Int = c.settings.current.alarm.softWakeChecks

    fun passPre(type: ProofType): Boolean = c.wakeFlow.passPreAlarm(type)

    /** The final check ends the morning: the Morning screen is built from the state just before it is recorded. */
    fun passCheck(type: ProofType): Boolean {
        val s = session.value ?: return false
        val snap = if (s.isFinalCheck && !s.isTest) snapshot(s) else null
        val ok = c.wakeFlow.passWakeCheck(type)
        if (ok && snap != null) {
            finishedDay = s.epochDay
            finishedWasTest = false
            morning = snap
        }
        return ok
    }

    /** "Rise. Step 3 of 10." */
    fun riseLine(s: RingSession): String {
        if (s.isTest) return "Test alarm. Nothing is recorded."
        if (s.wakeCheckMissed) return "You went back to sleep. One more go."
        val plan = c.settings.current.plan
        val progress = c.state.progress.value
        val total = RisePlanner.totalSteps(plan)
        return if (total == 0 || RisePlanner.isGoalReached(plan, progress)) "Rise. Goal time." else "Rise. Step ${RisePlanner.stepsDone(plan, progress)} of $total."
    }

    fun chainLine(): String = MissionText.chain(chain?.missions.orEmpty(), codeLabel)

    /** Ringing volume as 0..1 along the ramp, for the dawn gradient (design.md 4.2). */
    fun dawnT(s: RingSession, now: Long): Float {
        val ramp = c.settings.current.alarm.safeRampSeconds * 1000L
        val v = VolumeRamp.volumeAt(now - s.phaseStartedAtMs, ramp, 0.1f, 1f)
        return ((v - 0.1f) / 0.9f).coerceIn(0f, 1f)
    }

    fun canSnooze(s: RingSession): Boolean = c.wakeFlow.canSnooze(s)

    fun snoozeMinutes(): Int = c.settings.current.alarm.safeSnoozeMinutes

    fun snoozesLeft(s: RingSession): Int = (c.settings.current.alarm.safeMaxSnoozes - s.snoozesUsed).coerceAtLeast(0)

    /** Counts from when the screen showed. Before it is marked, a full window from now. */
    fun wakeCheckDeadline(s: RingSession, now: Long): Long =
        WakeCheckRules.deadlineMs(if (s.checkShownAtMs == null) s.copy(checkShownAtMs = now) else s, c.settings.current.alarm.checkWindowSeconds)

    fun wakeCheckSeconds(): Int = c.settings.current.alarm.checkWindowSeconds

    fun onMissionDone(index: Int) {
        val current = chain ?: return
        if (current.index != index || current.isComplete) return
        val next = current.completeCurrent()
        chain = next
        missionStartedAt = System.currentTimeMillis()
        notice = null
        if (next.isComplete) {
            val s = session.value
            finishedDay = s?.epochDay
            finishedWasTest = s?.isTest == true
            val snap = if (s != null) snapshot(s) else null
            c.wakeFlow.completeMission()
            // With Wake-Up Checks still to come the morning is not a success yet: the Morning screen waits for the final check.
            if (snap != null && (s?.isTest == true || session.value == null)) morning = snap
        } else {
            c.wakeFlow.setMissionIndex(next.index)
            RingController.taskNewTask(missionLimitMs())
        }
    }

    private fun snapshot(s: RingSession): MorningSnapshot {
        val now = System.currentTimeMillis()
        val plan = c.settings.current.plan
        val before = c.state.progress.value
        val outcome = OutcomeClassifier.classify(s.snoozesUsed, s.wakeCheckMissed, killed = s.killed)
        val dismissed = s.dismissedAtMs ?: now
        val easy = OutcomeClassifier.isEasy(outcome, s.firstRingAtMs, dismissed)
        val after = if (s.isTest) before else PacingEngine.apply(before, plan, LocalDate.ofEpochDay(s.epochDay), outcome, easy, s.kind)
        val change = when {
            s.isTest -> StepChange.NONE
            RisePlanner.isGoalReached(plan, after) && !RisePlanner.isGoalReached(plan, before) -> StepChange.GOAL
            after.advancedMinutes > before.advancedMinutes -> StepChange.ADVANCE
            after.advancedMinutes < before.advancedMinutes -> StepChange.ROLLBACK
            else -> StepChange.HOLD
        }
        val records = c.state.ledger.value
        val streak = Stats.summary(records, LocalDate.ofEpochDay(s.epochDay)).cleanStreak.let { if (outcome == WakeOutcome.CLEAN && !s.isTest) it + 1 else if (s.isTest) it else 0 }
        return MorningSnapshot(
            epochDay = s.epochDay,
            isTest = s.isTest,
            wokeAtMs = dismissed,
            secondsToDismiss = ((dismissed - s.firstRingAtMs) / 1000).coerceAtLeast(0),
            outcome = outcome,
            snoozes = s.snoozesUsed,
            wakeCheckMissed = s.wakeCheckMissed,
            change = change,
            tomorrowMinute = RisePlanner.currentWakeMinute(plan, after),
            previousMinute = RisePlanner.currentWakeMinute(plan, before),
            stepsDone = RisePlanner.stepsDone(plan, after),
            totalSteps = RisePlanner.totalSteps(plan),
            streak = streak,
        )
    }

    fun onMissionFailed(index: Int, reason: String) {
        val current = chain ?: return
        if (current.index != index) return
        chain = current.fallbackCurrent()
        notice = reason
        missionStartedAt = System.currentTimeMillis()
    }

    fun startSnooze() {
        snoozing = true
        interaction()
    }

    fun cancelSnooze() {
        snoozing = false
    }

    fun onSnoozeMissionDone() {
        snoozing = false
        started = false
        c.wakeFlow.snooze()
    }

    fun checkShown() = c.wakeFlow.markCheckShown()

    fun interaction() = RingController.interaction()

    fun saveFeel(value: Feel) {
        feel = value
        val day = finishedDay ?: return
        if (!finishedWasTest) c.wakeFlow.saveFeel(day, value)
    }

    fun saveChecklist(done: Int) {
        val day = finishedDay ?: return
        if (!finishedWasTest) c.wakeFlow.saveChecklist(day, done)
    }
}
