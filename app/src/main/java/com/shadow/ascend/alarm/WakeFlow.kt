package com.shadow.ascend.alarm

import android.content.Context
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.EngineStateStore
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.data.SettingsStore
import com.shadow.ascend.domain.BackupClockRules
import com.shadow.ascend.domain.CheckSchedule
import com.shadow.ascend.domain.ProofType
import com.shadow.ascend.domain.ProofRules
import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.Feel
import com.shadow.ascend.domain.OutcomeClassifier
import com.shadow.ascend.domain.PacingEngine
import com.shadow.ascend.domain.RecoveryPolicy
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.WakeCheckRules
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The morning state machine: ring -> (snooze -> ring)* -> mission done -> Wake-Up Checks -> outcome.
 * Every transition is persisted in device-protected storage before anything else happens, and
 * the ringing service simply follows the persisted state ([RingController.sync]).
 */
class WakeFlow(
    private val context: Context,
    private val settings: SettingsStore,
    private val state: EngineStateStore,
    private val scheduler: AlarmScheduler,
) {
    private fun now() = System.currentTimeMillis()

    @Synchronized
    fun onAlarmFired(kind: AlarmKind, epochDay: Long, lead: Int) {
        when (kind) {
            AlarmKind.MAIN -> startMain(epochDay)
            AlarmKind.PRE -> startPre(epochDay)
            AlarmKind.SNOOZE -> {
                val s = state.session.value
                if (s != null && s.phase == RingPhase.SNOOZED) enterRinging(s, missedCheck = false)
            }
            AlarmKind.WAKE_CHECK -> {
                val s = state.session.value
                if (s != null && s.phase == RingPhase.WAKE_CHECK_PENDING) activateCheck(s)
            }
            AlarmKind.TEST -> startTest()
            AlarmKind.TEST_BACKUP -> {
                val sched = state.testScheduledAtMs
                if (state.session.value == null && sched > 0 && kotlin.math.abs(now() - sched) < 90_000L && state.testFinishedAtMs < sched - 5_000L) {
                    state.log("heal", "Test alarm did not start on its own, backup alarm starting it")
                    startTest()
                }
            }
            AlarmKind.MAIN_BACKUP -> {
                val armed = state.armed.value
                val sess = state.session.value
                // Also covers a soft wake that never saw the MAIN alarm: startMain turns it into the full alarm or the final check.
                val eligible = sess == null || (!sess.isTest && sess.epochDay == epochDay && !sess.mainFired)
                if (armed != null && armed.epochDay == epochDay && eligible &&
                    state.ledger.value.none { it.epochDay == epochDay } && settings.current.plan.enabled
                ) {
                    state.log("heal", "Main alarm had not started, backup alarm ringing now")
                    startMain(epochDay)
                }
            }
            AlarmKind.RESCUE -> reconcile("rescue")
            AlarmKind.CHECK_EXPIRY -> checkExpiryFired()
            AlarmKind.BEDTIME_1, AlarmKind.BEDTIME_2 -> showBedtime(lead)
            AlarmKind.CAFFEINE -> SleepNotifier.caffeine(context, settings.current, lead)
            AlarmKind.LIGHT_NUDGE -> SleepNotifier.lightNudge(context, settings.current, epochDay)
        }
    }

    private fun startMain(epochDay: Long) {
        var existing = state.session.value
        val same = existing
        if (same != null && !same.isTest && same.epochDay == epochDay) {
            when {
                // The soft tone was never answered with proof: the normal alarm and quiz take over, nothing is recorded for the pre-alarm.
                same.phase == RingPhase.PRE_RINGING -> {
                    state.log("ring", "Main alarm reached while the soft wake was ringing: full alarm")
                    state.setSession(null)
                    existing = null
                }
                // He proved he was up on the soft alarm: this is the time of the final check, not a new quiz.
                !same.mainFired -> {
                    onMainDuringSoft(same)
                    return
                }
                else -> {
                    RingController.sync(context)
                    return
                }
            }
        }
        // Finish the old morning without stopping the service: it switches straight to the new ring.
        existing?.let { finalize(it, reason = "Superseded by the next alarm", syncService = false) }
        if (state.ledger.value.any { it.epochDay == epochDay }) {
            scheduler.scheduleNext("duplicate fire")
            return
        }
        val s = settings.current
        if (!s.plan.enabled) {
            scheduler.scheduleNext("plan disabled")
            return
        }
        val date = LocalDate.ofEpochDay(epochDay)
        val n = now()
        val scheduled = (state.pendingMissed?.takeIf { it.epochDay == epochDay } ?: state.armed.value?.takeIf { it.epochDay == epochDay })?.triggerAtMs ?: n
        // Ringing long after its time (phone off, app stopped) is recorded as a fail but still rings and still needs proof.
        val late = n - scheduled > LATE_FAIL_MS && n - scheduled <= RecoveryPolicy.BOOT_WINDOW_MS
        state.pendingMissed = null
        state.setSession(
            RingSession(
                id = n,
                epochDay = epochDay,
                isTest = false,
                kind = RisePlanner.dayKind(date, s.plan, s.overrides),
                scheduledAtMs = scheduled,
                phase = RingPhase.RINGING,
                firstRingAtMs = n,
                phaseStartedAtMs = n,
                heartbeatAtMs = n,
                killed = late,
            ),
        )
        if (late) state.log("heal", "Alarm is ${(n - scheduled) / 60_000} min late: ringing now, recorded as a fail")
        state.log("ring", "Alarm ringing for $date")
        scheduler.scheduleNext("rang")
        scheduler.armRescue(epochDay)
        RingController.sync(context)
    }

    /** The pre-alarm time: a gentle ring with "I'm up" on screen. It never touches the MAIN alarm, which stays armed. */
    @Synchronized
    private fun startPre(epochDay: Long) {
        val armed = state.armed.value
        if (state.session.value != null || !settings.current.plan.enabled || armed == null || armed.epochDay != epochDay ||
            state.ledger.value.any { it.epochDay == epochDay }
        ) {
            return
        }
        val n = now()
        state.setSession(
            RingSession(
                id = n, epochDay = epochDay, isTest = false,
                kind = RisePlanner.dayKind(LocalDate.ofEpochDay(epochDay), settings.current.plan, settings.current.overrides),
                scheduledAtMs = armed.triggerAtMs, phase = RingPhase.PRE_RINGING,
                firstRingAtMs = n, phaseStartedAtMs = n, heartbeatAtMs = n, mainFired = false,
            ),
        )
        state.log("ring", "Soft wake ringing. Main alarm stays armed for ${Instant.ofEpochMilli(armed.triggerAtMs).atZone(ZoneId.systemDefault()).toLocalTime()}")
        RingController.startPreAlarm(context)
    }

    /** The soft tone ended or was stopped without proof: nothing is recorded, the MAIN alarm and quiz are untouched. */
    @Synchronized
    fun preAlarmEnded(reason: String) {
        val s = state.session.value ?: return
        if (s.phase != RingPhase.PRE_RINGING) return
        state.setSession(null)
        state.log("ring", "Soft wake ended without proof ($reason). Main alarm rings at its time")
    }

    /** "I'm up" on the soft wake, after the awake proof [proof]. Skips the quiz; runs the checks; MAIN stays armed. */
    @Synchronized
    fun passPreAlarm(proof: ProofType): Boolean {
        val s = state.session.value ?: return false
        if (s.phase != RingPhase.PRE_RINGING) return false
        val n = now()
        if (!WakeCheckRules.canPass(s.checkShownAtMs, n, ProofRules.minMs(proof))) {
            state.log("wake_check", "Soft wake proof rejected: too quick")
            return false
        }
        val cfg = settings.current.alarm
        val plan = CheckSchedule.plan(n, s.scheduledAtMs, cfg.softWakeChecks, cfg.safeWakeCheckInterval, cfg.safeCheckSpacing)
        state.setSession(
            s.copy(
                phase = RingPhase.WAKE_CHECK_PENDING, softWake = true, mainFired = false, dismissedAtMs = n, awakeProvedAtMs = n,
                checkTimes = plan, wakeChecksPassed = 0, nextAtMs = plan.first(), phaseStartedAtMs = n, checkShownAtMs = null, missionIndex = 0,
            ),
        )
        scheduler.armAlarmClock(AlarmKind.WAKE_CHECK, plan.first(), s.epochDay)
        // The safety net: the MAIN alarm is re-armed and stays armed until the final check passes.
        scheduler.scheduleNext("soft wake proof")
        state.log("wake_check", "Soft wake proved with $proof. ${plan.size} checks, final at ${Instant.ofEpochMilli(plan.last()).atZone(ZoneId.systemDefault()).toLocalTime().withNano(0)}")
        RingController.sync(context)
        return true
    }

    /** The MAIN time arrived while a soft-wake sequence runs: it becomes the final check (never a fresh quiz). */
    private fun onMainDuringSoft(s: RingSession) {
        val fired = s.copy(mainFired = true)
        state.setSession(fired)
        state.log("ring", "Main alarm time reached during the soft wake checks")
        scheduler.scheduleNext("main time during checks")
        when (fired.phase) {
            RingPhase.WAKE_CHECK_PENDING -> activateCheck(fired)
            else -> RingController.sync(context)
        }
    }

    private fun activateCheck(s: RingSession) {
        state.setSession(
            s.copy(phase = RingPhase.WAKE_CHECK_ACTIVE, phaseStartedAtMs = now(), heartbeatAtMs = now(), nextAtMs = null, checkShownAtMs = null),
        )
        scheduler.armRescue(s.epochDay)
        val active = state.session.value ?: s
        scheduler.armCheckExpiry(WakeCheckRules.expiryAlarmAtMs(active.copy(phaseStartedAtMs = active.phaseStartedAtMs, checkShownAtMs = null), settings.current.alarm.checkWindowSeconds), s.epochDay)
        RingController.sync(context)
    }

    /** The exact expiry alarm: missed if the window has run out (whatever the service or screen are doing), else re-armed. */
    @Synchronized
    private fun checkExpiryFired() {
        val s = state.session.value ?: return
        if (s.phase != RingPhase.WAKE_CHECK_ACTIVE) return
        if (wakeCheckExpired()) {
            state.log("wake_check", "Wake-Up Check window ran out (expiry alarm)")
            missWakeCheck()
        } else {
            scheduler.armCheckExpiry(WakeCheckRules.expiryAlarmAtMs(s, settings.current.alarm.checkWindowSeconds), s.epochDay)
        }
    }

    /** "Test alarm in 2 min" from the reliability screen. Full ring and mission, no outcome. */
    fun scheduleTest(delayMs: Long = 120_000L): Long {
        val at = now() + delayMs
        val day = LocalDate.now().toEpochDay()
        scheduler.armAlarmClock(AlarmKind.TEST, at, day)
        scheduler.armBackup(AlarmKind.TEST_BACKUP, at + AlarmScheduler.TEST_BACKUP_AFTER_MS, day)
        state.testScheduledAtMs = at
        val s = state.session.value
        state.log("test", "Test alarm armed for ${Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime().withNano(0)}" +
            (if (s != null && !s.isTest) " (a real morning is in progress: ${s.phase})" else ""))
        return at
    }

    /**
     * Re-arms after a permission was granted or the app came back to the front: the next real alarm, and a
     * pending test whose system alarm has gone missing. Never touches a live ring.
     */
    @Synchronized
    fun rearmAfterChange(reason: String) {
        runCatching {
            scheduler.scheduleNext(reason)
            val at = state.testScheduledAtMs
            if (at > now() + 3_000L && state.session.value == null && !scheduler.isArmed(AlarmKind.TEST)) {
                scheduler.armAlarmClock(AlarmKind.TEST, at, LocalDate.now().toEpochDay())
                scheduler.armBackup(AlarmKind.TEST_BACKUP, at + AlarmScheduler.TEST_BACKUP_AFTER_MS, LocalDate.now().toEpochDay())
                state.log("heal", "Pending test alarm re-armed ($reason)")
            }
        }.onFailure { state.log("error", "Re-arm failed: ${it.javaClass.simpleName} ${it.message}") }
    }

    /** Cancels a pending test alarm (Reliability "Cancel test"). A test already ringing is not touched. */
    fun cancelTest() {
        scheduler.cancel(AlarmKind.TEST)
        scheduler.cancel(AlarmKind.TEST_BACKUP)
        state.testScheduledAtMs = 0L
        state.log("test", "Test alarm cancelled")
    }

    /** The Morning screen's Rough / Fine / Easy rating. Only shapes pace suggestions, never the alarm time. */
    @Synchronized
    fun saveFeel(epochDay: Long, feel: Feel) {
        state.setProgress(PacingEngine.applyFeel(state.progress.value, epochDay, feel))
        state.log("feel", "${LocalDate.ofEpochDay(epochDay)}: ${feel.label}")
    }

    private fun startTest() {
        var existing = state.session.value
        state.log("test", "Test alarm fired")
        if (existing != null && !existing.isTest) {
            val live = existing.phase == RingPhase.RINGING || existing.phase == RingPhase.WAKE_CHECK_ACTIVE
            val stale = now() - maxOf(existing.phaseStartedAtMs, existing.heartbeatAtMs) > STALE_SESSION_MS
            if (live && !stale) {
                state.log("test", "Test skipped: a real alarm is already ringing")
                return
            }
            if (stale) {
                // A forgotten session from an earlier morning must never silence a test.
                state.log("heal", "Cleared a stale ${existing.phase} session before the test")
                finalize(existing, killed = true, reason = "Stale session cleared", syncService = false)
                existing = null
            } else {
                state.log("test", "Test skipped: a real morning is waiting (${existing.phase})")
                return
            }
        }
        if (existing != null && existing.isTest && existing.phase == RingPhase.RINGING && now() - existing.phaseStartedAtMs < 30_000L) {
            // The backup alarm arrived after the primary one already started this test.
            state.log("test", "Test already ringing")
            return
        }
        val n = now()
        state.setSession(
            RingSession(
                id = n,
                epochDay = LocalDate.now().toEpochDay(),
                isTest = true,
                kind = DayKind.NEUTRAL,
                scheduledAtMs = n,
                phase = RingPhase.RINGING,
                firstRingAtMs = n,
                phaseStartedAtMs = n,
                heartbeatAtMs = n,
            ),
        )
        state.log("test", "Test ring session started")
        scheduler.armRescue(LocalDate.now().toEpochDay())
        RingController.sync(context)
    }

    private fun enterRinging(s: RingSession, missedCheck: Boolean) {
        val n = now()
        scheduler.cancel(AlarmKind.CHECK_EXPIRY)
        state.setSession(
            s.copy(
                phase = RingPhase.RINGING,
                phaseStartedAtMs = n,
                heartbeatAtMs = n,
                ringSeq = s.ringSeq + 1,
                nextAtMs = null,
                missionIndex = 0,
                checkShownAtMs = null,
                wakeCheckMissed = s.wakeCheckMissed || missedCheck,
            ),
        )
        scheduler.armRescue(s.epochDay)
        RingController.sync(context)
    }

    fun canSnooze(s: RingSession): Boolean =
        !s.isTest && s.phase == RingPhase.RINGING && s.dismissedAtMs == null && !s.wakeCheckMissed && !s.killed &&
            s.snoozesUsed < settings.current.alarm.safeMaxSnoozes

    @Synchronized
    fun snooze(): Boolean {
        val s = state.session.value ?: return false
        if (!canSnooze(s)) return false
        val at = now() + settings.current.alarm.safeSnoozeMinutes * 60_000L
        state.setSession(s.copy(phase = RingPhase.SNOOZED, snoozesUsed = s.snoozesUsed + 1, nextAtMs = at, phaseStartedAtMs = now()))
        scheduler.armAlarmClock(AlarmKind.SNOOZE, at, s.epochDay)
        scheduler.cancel(AlarmKind.RESCUE)
        state.log("snooze", "Snoozed until ${Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime()}")
        RingController.sync(context)
        return true
    }

    @Synchronized
    fun completeMission() {
        val s = state.session.value ?: return
        if (s.phase != RingPhase.RINGING) return
        val n = now()
        val done = s.copy(dismissedAtMs = s.dismissedAtMs ?: n, awakeProvedAtMs = s.awakeProvedAtMs ?: n)
        val cfg = settings.current.alarm
        // A morning whose MAIN time has not fired yet always ends with the final check at that time, even with checks switched off.
        val count = if (!s.mainFired) cfg.softWakeChecks else cfg.safeWakeChecks
        if (!s.isTest && count > 0) {
            // The sequence restarts after every quiz.
            val plan = CheckSchedule.plan(n, if (s.mainFired) 0L else s.scheduledAtMs, count, cfg.safeWakeCheckInterval, cfg.safeCheckSpacing)
            state.setSession(
                done.copy(phase = RingPhase.WAKE_CHECK_PENDING, checkTimes = plan, wakeChecksPassed = 0, nextAtMs = plan.first(), phaseStartedAtMs = n, missionIndex = 0, checkShownAtMs = null),
            )
            scheduler.armAlarmClock(AlarmKind.WAKE_CHECK, plan.first(), s.epochDay)
            scheduler.cancel(AlarmKind.RESCUE)
            RingController.sync(context)
        } else {
            finalize(done)
        }
    }

    /** The check screen is on show: the response window and the 5 s minimum count from here. */
    @Synchronized
    fun markCheckShown() {
        val s = state.session.value ?: return
        if ((s.phase != RingPhase.WAKE_CHECK_ACTIVE && s.phase != RingPhase.PRE_RINGING) || s.checkShownAtMs != null) return
        val shown = s.copy(checkShownAtMs = now())
        state.setSession(shown)
        scheduler.armCheckExpiry(WakeCheckRules.expiryAlarmAtMs(shown, settings.current.alarm.checkWindowSeconds), s.epochDay)
    }

    /**
     * Called only by the in-app challenge once its proof ([proof]) is complete. Returns false if it was too fast, too late or
     * not showing. Nothing outside the app can pass a check.
     */
    @Synchronized
    fun passWakeCheck(proof: ProofType): Boolean {
        val s = state.session.value ?: return false
        if (s.phase != RingPhase.WAKE_CHECK_ACTIVE) return false
        val n = now()
        val minMs = ProofRules.minMs(proof)
        if (!WakeCheckRules.canPass(s.checkShownAtMs, n, minMs)) {
            state.log("wake_check", "Wake-Up Check answer rejected: under ${minMs / 1000} s on screen")
            return false
        }
        scheduler.cancel(AlarmKind.CHECK_EXPIRY)
        val passed = s.wakeChecksPassed + 1
        val cfg = settings.current.alarm
        val total = if (s.checkTimes.isNotEmpty()) s.checkTimes.size else cfg.safeWakeChecks
        if (passed < total) {
            val at = if (s.checkTimes.isNotEmpty()) CheckSchedule.nextAt(s.checkTimes, passed, n)
            else n + WakeCheckRules.gapMinutes(passed, cfg.safeWakeCheckInterval, cfg.safeCheckSpacing) * 60_000L
            state.setSession(s.copy(phase = RingPhase.WAKE_CHECK_PENDING, wakeChecksPassed = passed, nextAtMs = at, phaseStartedAtMs = n, checkShownAtMs = null))
            scheduler.armAlarmClock(AlarmKind.WAKE_CHECK, at, s.epochDay)
            scheduler.cancel(AlarmKind.RESCUE)
            state.log("wake_check", "Check $passed of $total passed ($proof)")
            RingController.sync(context)
        } else {
            state.log("wake_check", "Final check passed ($proof)")
            finalize(s.copy(wakeChecksPassed = passed, mainFired = true))
        }
        return true
    }

    /** True once the response window has run out. The service polls this and calls [missWakeCheck]. */
    fun wakeCheckExpired(): Boolean {
        val s = state.session.value ?: return false
        return s.phase == RingPhase.WAKE_CHECK_ACTIVE &&
            now() >= WakeCheckRules.deadlineMs(s, settings.current.alarm.checkWindowSeconds)
    }

    /** No solved check in time: the full alarm and mission come back, and the morning counts as a fail. */
    @Synchronized
    fun missWakeCheck() {
        val s = state.session.value ?: return
        if (s.phase != RingPhase.WAKE_CHECK_ACTIVE) return
        state.log("wake_check", "Wake-Up Check missed, alarm restarted")
        enterRinging(s, missedCheck = true)
    }

    @Synchronized
    fun autoStop() {
        val s = state.session.value ?: return
        if (s.phase != RingPhase.RINGING) return
        finalize(s, autoStopped = true, reason = "Auto-stopped after ${settings.current.alarm.autoStopMinutes} min")
    }

    fun setMissionIndex(index: Int) {
        state.updateSession { if (it.missionIndex == index) it else it.copy(missionIndex = index) }
    }

    fun heartbeat() {
        val s = state.updateSession { it.copy(heartbeatAtMs = now()) } ?: return
        if (s.phase == RingPhase.RINGING || s.phase == RingPhase.WAKE_CHECK_ACTIVE) scheduler.armRescue(s.epochDay)
    }

    /** Morning checklist ticks: stored on the session if it is still going, else on the record. */
    @Synchronized
    fun saveChecklist(epochDay: Long, done: Int) {
        val s = state.session.value
        if (s != null && s.epochDay == epochDay && !s.isTest) {
            state.setSession(s.copy(checklistDone = done))
            return
        }
        state.ledger.value.firstOrNull { it.epochDay == epochDay }?.let { state.putRecord(it.copy(checklistDone = done)) }
    }

    @Synchronized
    private fun finalize(
        s: RingSession,
        autoStopped: Boolean = false,
        killed: Boolean = false,
        missed: Boolean = false,
        reason: String = "",
        syncService: Boolean = true,
    ) {
        scheduler.cancel(AlarmKind.SNOOZE)
        scheduler.cancel(AlarmKind.WAKE_CHECK)
        scheduler.cancel(AlarmKind.CHECK_EXPIRY)
        scheduler.cancel(AlarmKind.RESCUE)
        state.setSession(null)
        state.shutdownMidMorningAtMs = 0L
        state.pendingMissed = null
        if (s.isTest) {
            if (killed) {
                // The ring died and could not be resumed: that is a failed test, never a pass.
                state.log("error", "Test alarm failed: ringing stopped unexpectedly")
            } else {
                state.testFinishedAtMs = now()
                state.log("test", "Test alarm finished")
            }
            if (syncService) RingController.sync(context)
            scheduler.scheduleNext("test finished")
            return
        }
        val outcome = OutcomeClassifier.classify(s.snoozesUsed, s.wakeCheckMissed, autoStopped, killed || s.killed, missed)
        val easy = OutcomeClassifier.isEasy(outcome, s.firstRingAtMs, s.dismissedAtMs)
        val record = WakeRecord(
            epochDay = s.epochDay,
            outcome = outcome,
            kind = s.kind,
            scheduledAtMs = s.scheduledAtMs,
            firstRingAtMs = s.firstRingAtMs,
            dismissedAtMs = s.awakeProvedAtMs ?: s.dismissedAtMs,
            snoozes = s.snoozesUsed,
            wakeChecksPassed = s.wakeChecksPassed,
            wakeCheckMissed = s.wakeCheckMissed,
            reason = reason.ifEmpty { outcome.label },
            checklistDone = s.checklistDone,
        )
        recordOutcome(record, easy)
        if (syncService) RingController.sync(context)
        scheduler.scheduleNext("morning finished")
    }

    private fun recordOutcome(record: WakeRecord, easy: Boolean) {
        state.putRecord(record)
        val plan = settings.current.plan
        state.setProgress(
            PacingEngine.apply(state.progress.value, plan, LocalDate.ofEpochDay(record.epochDay), record.outcome, easy, record.kind),
        )
        state.log("outcome", "${LocalDate.ofEpochDay(record.epochDay)}: ${record.outcome.label} (${record.reason})")
    }

    /**
     * Repairs anything a kill, reboot or clock change broke, then re-arms. Safe before first unlock.
     * - an unfinished morning (ringing, check active, snoozed or a check pending) whose service is gone: after a REBOOT it rings at once
     *   at full volume with the quiz; otherwise it resumes. Either way the morning counts as killed (a fail), and is only given up on
     *   after [RecoveryPolicy.BOOT_WINDOW_MS] (4 h), never because the phone was off for a long time;
     * - a snooze or check whose alarm vanished: re-armed, or escalated if long overdue;
     * - a MAIN alarm that never rang: rings now if it is less than 4 h late (recorded as a fail), otherwise a missed fail;
     * - a stale soft-wake session is cleared.
     */
    @Synchronized
    fun reconcile(source: String) {
        val n = now()
        val boot = source in BOOT_SOURCES
        val flagged = state.shutdownMidMorningAtMs
        if (flagged > 0) state.log("heal", "Phone was shut down mid-morning (at ${Instant.ofEpochMilli(flagged).atZone(ZoneId.systemDefault()).toLocalTime().withNano(0)}), checking the morning ($source)")
        val s = state.session.value
        if (s != null) {
            when (s.phase) {
                RingPhase.PRE_RINGING -> if (boot || n - s.phaseStartedAtMs > PRE_STALE_MS) preAlarmEnded("stale after $source")
                RingPhase.WAKE_CHECK_ACTIVE.takeIf { wakeCheckExpired() } -> {
                    state.log("wake_check", "Wake-Up Check window ran out (found by $source)")
                    missWakeCheck()
                }
                RingPhase.RINGING, RingPhase.WAKE_CHECK_ACTIVE -> {
                    val action = if (boot && !RingController.isServiceRunning && !s.isTest) {
                        RecoveryPolicy.forUnfinished(n, maxOf(s.heartbeatAtMs, s.phaseStartedAtMs))
                    } else {
                        RecoveryPolicy.forActiveRing(
                            nowMs = n, heartbeatAtMs = s.heartbeatAtMs, phaseStartedAtMs = s.phaseStartedAtMs,
                            serviceRunning = RingController.isServiceRunning, autoStopMinutes = settings.current.alarm.autoStopMinutes,
                            isTest = s.isTest,
                        )
                    }
                    when (action) {
                        RecoveryPolicy.Action.NONE -> Unit
                        RecoveryPolicy.Action.RESUME -> {
                            state.log("heal", "Ringing was ${if (boot) "interrupted by a restart" else "killed"}, alarm resumed at full volume ($source)")
                            if (s.phase == RingPhase.RINGING) {
                                state.setSession(s.copy(killed = true, heartbeatAtMs = n, phaseStartedAtMs = n, ringSeq = s.ringSeq + 1, missionIndex = 0))
                                scheduler.armRescue(s.epochDay)
                                RingController.sync(context)
                            } else {
                                // Killed during a Wake-Up Check: nobody answered it, so it counts as missed.
                                enterRinging(s.copy(killed = true), missedCheck = true)
                            }
                        }
                        RecoveryPolicy.Action.FAIL ->
                            finalize(s, killed = true, reason = "Ringing stopped unexpectedly (app was killed)")
                    }
                }
                RingPhase.SNOOZED, RingPhase.WAKE_CHECK_PENDING -> {
                    val kind = if (s.phase == RingPhase.SNOOZED) AlarmKind.SNOOZE else AlarmKind.WAKE_CHECK
                    val at = s.nextAtMs ?: n
                    val last = maxOf(s.heartbeatAtMs, s.phaseStartedAtMs, at)
                    when {
                        n - last > RecoveryPolicy.BOOT_WINDOW_MS ->
                            finalize(s, killed = true, reason = "$kind alarm never fired")
                        // After a restart, or when the due alarm is long overdue: the full alarm and quiz, now.
                        boot || n - at > OVERDUE_MS -> {
                            state.log("heal", "$kind was due ${(n - at) / 60_000} min ago (restart or lost alarm): full alarm now ($source)")
                            enterRinging(s.copy(killed = true), missedCheck = s.phase == RingPhase.WAKE_CHECK_PENDING)
                        }
                        !scheduler.isArmed(kind) -> {
                            scheduler.armAlarmClock(kind, maxOf(at, n + 5_000L), s.epochDay)
                            state.log("heal", "Re-armed $kind")
                        }
                    }
                }
            }
        }

        // The MAIN alarm that passed without a morning: ring (within 4 h) or record the miss.
        val candidate = state.pendingMissed ?: state.armed.value
        if (candidate != null && state.session.value == null && state.ledger.value.none { it.epochDay == candidate.epochDay }) {
            when (RecoveryPolicy.forMissedMain(n, candidate.triggerAtMs)) {
                RecoveryPolicy.Missed.NONE -> Unit
                RecoveryPolicy.Missed.RING -> if (settings.current.plan.enabled) {
                    state.log("heal", "Alarm was missed by ${(n - candidate.triggerAtMs) / 1000}s, ringing now ($source)")
                    state.pendingMissed = candidate
                    if (boot) {
                        startMain(candidate.epochDay)
                    } else {
                        // Through an exact alarm, so the ring may start from the background.
                        scheduler.armAlarmClock(AlarmKind.MAIN, n + 3_000L, candidate.epochDay)
                    }
                    state.shutdownMidMorningAtMs = 0L
                    if (!boot) return
                    scheduler.scheduleNext(source)
                    return
                }
                RecoveryPolicy.Missed.RECORD_FAIL -> {
                    val cfg = settings.current
                    val date = LocalDate.ofEpochDay(candidate.epochDay)
                    state.pendingMissed = null
                    recordOutcome(
                        WakeRecord(
                            epochDay = candidate.epochDay,
                            outcome = WakeOutcome.FAIL,
                            kind = RisePlanner.dayKind(date, cfg.plan, cfg.overrides),
                            scheduledAtMs = candidate.triggerAtMs,
                            reason = "Missed: the alarm never rang (phone off or app stopped)",
                        ),
                        easy = false,
                    )
                }
            }
        }
        if (boot) state.shutdownMidMorningAtMs = 0L
        scheduler.scheduleNext(source)
    }

    private fun showBedtime(lead: Int) {
        val s = settings.current
        if (!s.alarm.bedtimeReminder) return
        val armed = state.armed.value ?: return
        val zone = ZoneId.systemDefault()
        val wake = Instant.ofEpochMilli(armed.triggerAtMs).atZone(zone)
        val bed = wake.minusMinutes(s.plan.sleepNeedMinutes.toLong())
        val backupMissing = s.alarm.backupClockAlarm &&
            state.backupAlarmKey != BackupClockRules.key(armed.epochDay, BackupClockRules.backupMs(armed.triggerAtMs))
        Notifications.showBedtime(context, lead, bed.toLocalTime(), wake.toLocalTime(), s.plan.sleepNeedMinutes, backupMissing)
    }

    private companion object {
        val BOOT_SOURCES = setOf("BOOT_COMPLETED", "LOCKED_BOOT_COMPLETED", "QUICKBOOT_POWERON", "MY_PACKAGE_REPLACED")
        const val OVERDUE_MS = 35 * 60_000L
        const val STALE_SESSION_MS = 3 * 60 * 60_000L
        const val MISSED_GRACE_MS = RecoveryPolicy.MISSED_GRACE_MS
        const val LATE_FAIL_MS = 5 * 60_000L
        const val PRE_STALE_MS = 10 * 60_000L
    }
}
