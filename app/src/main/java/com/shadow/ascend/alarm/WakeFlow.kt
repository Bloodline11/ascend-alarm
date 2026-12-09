package com.shadow.ascend.alarm

import android.content.Context
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.EngineStateStore
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.data.SettingsStore
import com.shadow.ascend.domain.BackupClockRules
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
            AlarmKind.PRE -> if (state.session.value == null && settings.current.plan.enabled) {
                RingController.startPreAlarm(context)
            }
            AlarmKind.SNOOZE -> {
                val s = state.session.value
                if (s != null && s.phase == RingPhase.SNOOZED) enterRinging(s, missedCheck = false)
            }
            AlarmKind.WAKE_CHECK -> {
                val s = state.session.value
                if (s != null && s.phase == RingPhase.WAKE_CHECK_PENDING) {
                    state.setSession(
                        s.copy(phase = RingPhase.WAKE_CHECK_ACTIVE, phaseStartedAtMs = now(), heartbeatAtMs = now(), nextAtMs = null, checkShownAtMs = null),
                    )
                    scheduler.armRescue(s.epochDay)
                    RingController.sync(context)
                }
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
                if (armed != null && armed.epochDay == epochDay && state.session.value == null &&
                    state.ledger.value.none { it.epochDay == epochDay } && settings.current.plan.enabled
                ) {
                    state.log("heal", "Main alarm had not started, backup alarm ringing now")
                    startMain(epochDay)
                }
            }
            AlarmKind.RESCUE -> reconcile("rescue")
            AlarmKind.BEDTIME_1, AlarmKind.BEDTIME_2 -> showBedtime(lead)
        }
    }

    private fun startMain(epochDay: Long) {
        val existing = state.session.value
        if (existing != null && !existing.isTest && existing.epochDay == epochDay) {
            RingController.sync(context)
            return
        }
        // Finish the old morning without stopping the service: it switches straight to the new ring.
        if (existing != null) finalize(existing, reason = "Superseded by the next alarm", syncService = false)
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
        val scheduled = state.armed.value?.takeIf { it.epochDay == epochDay }?.triggerAtMs ?: n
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
            ),
        )
        state.log("ring", "Alarm ringing for $date")
        scheduler.scheduleNext("rang")
        scheduler.armRescue(epochDay)
        RingController.sync(context)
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
        !s.isTest && s.phase == RingPhase.RINGING && s.dismissedAtMs == null &&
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
        val done = s.copy(dismissedAtMs = s.dismissedAtMs ?: n)
        val cfg = settings.current.alarm
        if (!s.isTest && s.wakeChecksPassed < cfg.safeWakeChecks) {
            val at = n + WakeCheckRules.gapMinutes(s.wakeChecksPassed, cfg.safeWakeCheckInterval) * 60_000L
            state.setSession(done.copy(phase = RingPhase.WAKE_CHECK_PENDING, nextAtMs = at, phaseStartedAtMs = n, missionIndex = 0, checkShownAtMs = null))
            scheduler.armAlarmClock(AlarmKind.WAKE_CHECK, at, s.epochDay)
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
        if (s.phase != RingPhase.WAKE_CHECK_ACTIVE || s.checkShownAtMs != null) return
        state.setSession(s.copy(checkShownAtMs = now()))
    }

    /** Called only by the in-app challenge once its sums are solved. Returns false if it was too fast or too late. */
    @Synchronized
    fun passWakeCheck(): Boolean {
        val s = state.session.value ?: return false
        if (s.phase != RingPhase.WAKE_CHECK_ACTIVE) return false
        val n = now()
        if (!WakeCheckRules.canPass(s.checkShownAtMs, n)) {
            state.log("wake_check", "Wake-Up Check answer rejected: under ${WakeCheckRules.MIN_SOLVE_MS / 1000} s on screen")
            return false
        }
        val passed = s.wakeChecksPassed + 1
        val cfg = settings.current.alarm
        if (passed < cfg.safeWakeChecks) {
            val at = n + WakeCheckRules.gapMinutes(passed, cfg.safeWakeCheckInterval) * 60_000L
            state.setSession(s.copy(phase = RingPhase.WAKE_CHECK_PENDING, wakeChecksPassed = passed, nextAtMs = at, phaseStartedAtMs = n, checkShownAtMs = null))
            scheduler.armAlarmClock(AlarmKind.WAKE_CHECK, at, s.epochDay)
            scheduler.cancel(AlarmKind.RESCUE)
            RingController.sync(context)
        } else {
            finalize(s.copy(wakeChecksPassed = passed))
        }
        return true
    }

    /** True once the response window has run out. The service polls this and calls [missWakeCheck]. */
    fun wakeCheckExpired(): Boolean {
        val s = state.session.value ?: return false
        return s.phase == RingPhase.WAKE_CHECK_ACTIVE &&
            now() >= WakeCheckRules.deadlineMs(s, settings.current.alarm.wakeCheckResponseSeconds)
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
        scheduler.cancel(AlarmKind.RESCUE)
        state.setSession(null)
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
            dismissedAtMs = s.dismissedAtMs,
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
     * - a ringing session whose service died -> rings again if still inside the ring window, else a fail
     *   (either way the morning counts as killed);
     * - a snooze or Wake-Up Check whose alarm vanished -> re-armed, or failed if long overdue;
     * - a main alarm that never rang -> rings now if under 15 min late, otherwise a missed fail.
     */
    @Synchronized
    fun reconcile(source: String) {
        val n = now()
        val s = state.session.value
        if (s != null) {
            when (s.phase) {
                RingPhase.RINGING, RingPhase.WAKE_CHECK_ACTIVE -> when (
                    RecoveryPolicy.forActiveRing(
                        nowMs = n,
                        heartbeatAtMs = s.heartbeatAtMs,
                        phaseStartedAtMs = s.phaseStartedAtMs,
                        serviceRunning = RingController.isServiceRunning,
                        autoStopMinutes = settings.current.alarm.autoStopMinutes,
                    )
                ) {
                    RecoveryPolicy.Action.NONE -> Unit
                    RecoveryPolicy.Action.RESUME -> {
                        state.log("heal", "Ringing was killed, alarm resumed ($source)")
                        if (s.phase == RingPhase.RINGING) {
                            state.setSession(s.copy(killed = true, heartbeatAtMs = n))
                            scheduler.armRescue(s.epochDay)
                            RingController.sync(context)
                        } else {
                            // Killed during a Wake-Up Check: nobody tapped it, so it counts as missed.
                            enterRinging(s.copy(killed = true), missedCheck = true)
                        }
                    }
                    RecoveryPolicy.Action.FAIL ->
                        finalize(s, killed = true, reason = "Ringing stopped unexpectedly (app was killed)")
                }
                RingPhase.SNOOZED, RingPhase.WAKE_CHECK_PENDING -> {
                    val kind = if (s.phase == RingPhase.SNOOZED) AlarmKind.SNOOZE else AlarmKind.WAKE_CHECK
                    val at = s.nextAtMs ?: n
                    if (n - at > OVERDUE_MS) {
                        finalize(s, killed = true, reason = "$kind alarm never fired")
                    } else if (!scheduler.isArmed(kind)) {
                        scheduler.armAlarmClock(kind, maxOf(at, n + 5_000L), s.epochDay)
                        state.log("heal", "Re-armed $kind")
                    }
                }
            }
        }

        val armed = state.armed.value
        if (armed != null && state.session.value == null &&
            state.ledger.value.none { it.epochDay == armed.epochDay } &&
            n > armed.triggerAtMs + MISSED_GRACE_MS
        ) {
            val late = n - armed.triggerAtMs
            if (late <= LATE_RING_WINDOW_MS && settings.current.plan.enabled) {
                state.log("heal", "Alarm was missed by ${late / 1000}s, ringing now")
                scheduler.armAlarmClock(AlarmKind.MAIN, n + 3_000L, armed.epochDay)
                return
            }
            val cfg = settings.current
            val date = LocalDate.ofEpochDay(armed.epochDay)
            recordOutcome(
                WakeRecord(
                    epochDay = armed.epochDay,
                    outcome = WakeOutcome.FAIL,
                    kind = RisePlanner.dayKind(date, cfg.plan, cfg.overrides),
                    scheduledAtMs = armed.triggerAtMs,
                    reason = "Missed: the alarm never rang (phone off or app stopped)",
                ),
                easy = false,
            )
        }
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
        const val OVERDUE_MS = 35 * 60_000L
        const val STALE_SESSION_MS = 3 * 60 * 60_000L
        const val MISSED_GRACE_MS = 2 * 60_000L
        const val LATE_RING_WINDOW_MS = 15 * 60_000L
    }
}
