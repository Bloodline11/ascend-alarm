package com.shadow.ascend.alarm

import android.app.AlarmManager
import com.shadow.ascend.AscendApp
import com.shadow.ascend.container
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.ArmedAlarm
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.ProofType
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WeekendMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDate

/** The soft wake, the check sequence and recovery after a restart, on the JVM. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SoftWakeEngineTest {
    private lateinit var app: AscendApp
    private val c get() = app.container

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication() as AscendApp
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        c.state.clearAllForTest()
        RingController.releaseHandoffWakeLock()
    }

    private fun onboard(checks: Int = 2, pre: Boolean = true) {
        // The alarm is always about six hours ahead, so the plan of checks does not depend on when the test runs.
        val now = java.time.LocalTime.now()
        val wake = (now.hour * 60 + now.minute + 360) % 1440
        c.settings.update {
            AppSettings(
                plan = PlanConfig(startWakeMinute = wake, goalWakeMinute = maxOf(0, wake - 60), weekendMode = WeekendMode.SAME_AS_WEEKDAYS),
                alarm = AlarmConfig(preAlarmEnabled = pre, bedtimeReminder = false, wakeChecks = checks, maxSnoozes = 1),
                onboarded = true,
            )
        }
        c.scheduler.scheduleNext("test")
    }

    private val day get() = c.state.armed.value!!.epochDay
    private fun shownAgo(ms: Long) {
        c.wakeFlow.markCheckShown()
        c.state.updateSession { it.copy(checkShownAtMs = System.currentTimeMillis() - ms) }
    }

    private fun softWakeProved() {
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        shownAgo(30_000L)
        assertTrue(c.wakeFlow.passPreAlarm(ProofType.TYPING))
    }

    private fun ring(phase: RingPhase, startedAgoMs: Long, heartbeatAgoMs: Long, epochDay: Long = LocalDate.now().toEpochDay()): RingSession {
        val now = System.currentTimeMillis()
        return RingSession(
            id = now, epochDay = epochDay, isTest = false, kind = DayKind.NORMAL, scheduledAtMs = now - startedAgoMs, phase = phase,
            firstRingAtMs = now - startedAgoMs, phaseStartedAtMs = now - startedAgoMs, heartbeatAtMs = now - heartbeatAgoMs,
        )
    }

    // ------------------------------------------------------------- soft wake

    @Test fun preAlarmStartsASoftSessionAndLeavesMainArmed() {
        onboard()
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        val s = c.state.session.value!!
        assertEquals(RingPhase.PRE_RINGING, s.phase)
        assertFalse(s.mainFired)
        assertTrue(c.scheduler.isArmed(AlarmKind.MAIN))
        assertFalse("the day is not handled until MAIN has fired", day in c.state.handledDays())
    }

    @Test fun proofOnThePreAlarmSkipsTheQuizAndRunsChecksWithMainStillArmed() {
        onboard(checks = 3)
        val main = c.state.armed.value!!.triggerAtMs
        softWakeProved()
        val s = c.state.session.value!!
        assertEquals(RingPhase.WAKE_CHECK_PENDING, s.phase)
        assertTrue(s.softWake)
        assertNotNull("wake time is when he first proved he was up", s.dismissedAtMs)
        assertEquals(3, s.checkTimes.size)
        assertEquals("final check at exactly the main alarm time", main, s.checkTimes.last())
        assertEquals(s.checkTimes.first(), s.nextAtMs)
        assertTrue("MAIN stays armed until the final check passes", c.scheduler.isArmed(AlarmKind.MAIN))
        assertEquals(main, c.state.armed.value!!.triggerAtMs)
        assertTrue(c.scheduler.isArmed(AlarmKind.WAKE_CHECK))
        assertFalse(day in c.state.handledDays())
        assertTrue("nothing recorded yet", c.state.ledger.value.isEmpty())
    }

    @Test fun theSoftProofIsRefusedWhenTooQuick() {
        onboard()
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        shownAgo(3_000L)
        assertFalse(c.wakeFlow.passPreAlarm(ProofType.TYPING))
        assertEquals(RingPhase.PRE_RINGING, c.state.session.value!!.phase)
        shownAgo(19_000L)
        assertFalse("typed codes need 20 s", c.wakeFlow.passPreAlarm(ProofType.TYPING))
        shownAgo(21_000L)
        assertTrue(c.wakeFlow.passPreAlarm(ProofType.TYPING))
    }

    @Test fun anUnansweredSoftWakeEndsWithoutARecordAndMainRingsNormally() {
        onboard()
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        c.wakeFlow.preAlarmEnded("test")
        assertNull(c.state.session.value)
        assertTrue(c.state.ledger.value.isEmpty())
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, day, 0)
        val s = c.state.session.value!!
        assertEquals(RingPhase.RINGING, s.phase)
        assertFalse(s.softWake)
        assertTrue(s.mainFired)
    }

    @Test fun mainFiringWhileTheSoftToneIsStillRingingTakesOverWithTheQuiz() {
        onboard()
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, day, 0)
        assertEquals(RingPhase.RINGING, c.state.session.value!!.phase)
        assertTrue(c.state.ledger.value.isEmpty())
    }

    @Test fun aMissedCheckEscalatesToTheFullAlarmAndTheSequenceRestartsAfterTheQuiz() {
        onboard(checks = 2)
        softWakeProved()
        val d = day
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, d, 0)
        assertEquals(RingPhase.WAKE_CHECK_ACTIVE, c.state.session.value!!.phase)
        c.wakeFlow.missWakeCheck()
        val ringing = c.state.session.value!!
        assertEquals(RingPhase.RINGING, ringing.phase)
        assertTrue(ringing.wakeCheckMissed)
        assertFalse("no snooze after a missed check", c.wakeFlow.canSnooze(ringing))
        assertTrue("MAIN is still armed", c.scheduler.isArmed(AlarmKind.MAIN))
        c.wakeFlow.completeMission()
        val again = c.state.session.value!!
        assertEquals(RingPhase.WAKE_CHECK_PENDING, again.phase)
        assertEquals("sequence restarted", 0, again.wakeChecksPassed)
        assertEquals(2, again.checkTimes.size)
    }

    @Test fun theFinalCheckIsTheMainAlarmTimeAndNeverAFreshQuiz() {
        onboard(checks = 1)
        softWakeProved()
        val s0 = c.state.session.value!!
        assertEquals(1, s0.checkTimes.size)
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, day, 0)
        val s = c.state.session.value!!
        assertEquals(RingPhase.WAKE_CHECK_ACTIVE, s.phase)
        assertTrue(s.mainFired)
        assertTrue(s.isFinalCheck)
        assertTrue("tomorrow is armed once MAIN has fired", c.state.armed.value!!.epochDay > s.epochDay)
        shownAgo(30_000L)
        assertTrue(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        assertNull(c.state.session.value)
        val record = c.state.ledger.value.single()
        assertEquals(WakeOutcome.CLEAN, record.outcome)
        assertEquals("recorded wake time is the first proof", s0.dismissedAtMs, record.dismissedAtMs)
    }

    @Test fun theMorningIsASuccessOnlyAfterTheWholeSequence() {
        onboard(checks = 2)
        softWakeProved()
        val d = day
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, d, 0)
        shownAgo(30_000L)
        assertTrue(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        assertTrue("one check passed is not a success", c.state.ledger.value.isEmpty())
        assertEquals(RingPhase.WAKE_CHECK_PENDING, c.state.session.value!!.phase)
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, d, 0)
        shownAgo(30_000L)
        assertTrue(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        assertEquals(WakeOutcome.CLEAN, c.state.ledger.value.single().outcome)
    }

    @Test fun aCheckNeedsTheHumanMinimumForItsProofType() {
        onboard(checks = 1)
        softWakeProved()
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        shownAgo(5_000L)
        assertFalse(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        shownAgo(19_000L)
        assertFalse(c.wakeFlow.passWakeCheck(ProofType.TYPING))
        assertEquals(RingPhase.WAKE_CHECK_ACTIVE, c.state.session.value!!.phase)
    }

    @Test fun anExpiredCheckWindowIsDetected() {
        onboard(checks = 1)
        softWakeProved()
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        assertFalse(c.wakeFlow.wakeCheckExpired())
        c.state.updateSession { it.copy(checkShownAtMs = System.currentTimeMillis() - 400_000L) }
        assertTrue(c.wakeFlow.wakeCheckExpired())
    }

    // ------------------------------------------------------------- restart and recovery

    @Test fun aRingInterruptedByARestartRingsAgainAtOnceEvenAfterThreeAndAHalfHours() {
        onboard(pre = false)
        c.state.setSession(ring(RingPhase.RINGING, startedAgoMs = 215 * 60_000L, heartbeatAgoMs = 210 * 60_000L))
        c.state.shutdownMidMorningAtMs = System.currentTimeMillis() - 210 * 60_000L
        c.wakeFlow.reconcile("LOCKED_BOOT_COMPLETED")
        val s = c.state.session.value!!
        assertEquals(RingPhase.RINGING, s.phase)
        assertTrue("counts as a fail for stats", s.killed)
        assertEquals("the flag is consumed", 0L, c.state.shutdownMidMorningAtMs)
        assertEquals(RingService.ACTION_SYNC, (org.robolectric.Shadows.shadowOf(app).nextStartedService)?.action)
    }

    @Test fun aRingOlderThanFourHoursIsRecordedAsAFailNotRung() {
        onboard(pre = false)
        c.state.setSession(ring(RingPhase.RINGING, startedAgoMs = 6 * 3_600_000L, heartbeatAgoMs = 5 * 3_600_000L))
        c.wakeFlow.reconcile("BOOT_COMPLETED")
        assertNull(c.state.session.value)
        assertEquals(WakeOutcome.FAIL, c.state.ledger.value.single().outcome)
    }

    @Test fun aPendingCheckAfterARestartBecomesTheFullAlarmAndQuiz() {
        onboard(checks = 2)
        softWakeProved()
        c.wakeFlow.reconcile("LOCKED_BOOT_COMPLETED")
        val s = c.state.session.value!!
        assertEquals(RingPhase.RINGING, s.phase)
        assertTrue(s.killed)
        assertTrue(s.wakeCheckMissed)
        assertTrue("MAIN is still armed", c.scheduler.isArmed(AlarmKind.MAIN))
    }

    @Test fun aSoftToneInterruptedByARestartIsDroppedAndMainStillRings() {
        onboard()
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        c.wakeFlow.reconcile("BOOT_COMPLETED")
        assertNull(c.state.session.value)
        assertTrue(c.scheduler.isArmed(AlarmKind.MAIN))
    }

    @Test fun mainTimePassedWhilePoweredOffRingsOnBootWithinFourHours() {
        onboard(pre = false)
        val past = System.currentTimeMillis() - 210 * 60_000L
        c.state.setArmed(ArmedAlarm(LocalDate.now().toEpochDay(), past))
        c.wakeFlow.reconcile("LOCKED_BOOT_COMPLETED")
        val s = c.state.session.value!!
        assertEquals(RingPhase.RINGING, s.phase)
        assertTrue("late ring is recorded as a fail but still rings", s.killed)
        assertTrue(c.state.ledger.value.isEmpty())
        assertTrue("tomorrow is armed", c.state.armed.value!!.triggerAtMs > System.currentTimeMillis())
    }

    @Test fun mainTimePassedMoreThanFourHoursAgoIsRecordedAsMissed() {
        onboard(pre = false)
        c.state.setArmed(ArmedAlarm(LocalDate.now().toEpochDay(), System.currentTimeMillis() - 5 * 3_600_000L))
        c.wakeFlow.reconcile("BOOT_COMPLETED")
        assertNull(c.state.session.value)
        assertEquals(WakeOutcome.FAIL, c.state.ledger.value.single().outcome)
    }

    @Test fun anAlarmReplacedWhileMissedIsStillRungForByReconcile() {
        onboard(pre = false)
        c.state.setArmed(ArmedAlarm(LocalDate.now().toEpochDay() - 1, System.currentTimeMillis() - 30 * 60_000L))
        // Something re-arms first (app open): the passed alarm must be remembered, not lost.
        c.scheduler.scheduleNext("app open")
        assertNotNull(c.state.pendingMissed)
        c.wakeFlow.reconcile("BOOT_COMPLETED")
        assertEquals(RingPhase.RINGING, c.state.session.value!!.phase)
        assertNull(c.state.pendingMissed)
    }

    @Test fun aStaleSoftSessionNeverBlocksTheNextDaysAlarm() {
        onboard()
        c.state.setSession(ring(RingPhase.RINGING, startedAgoMs = 26 * 3_600_000L, heartbeatAgoMs = 26 * 3_600_000L, epochDay = LocalDate.now().toEpochDay() - 1))
        val d = day
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, d, 0)
        val s = c.state.session.value!!
        assertEquals(d, s.epochDay)
        assertEquals(RingPhase.RINGING, s.phase)
    }

    @Test fun shutdownFlagSurvivesAColdStart() {
        onboard()
        c.state.shutdownMidMorningAtMs = 123_456L
        val fresh = com.shadow.ascend.AppContainer(app)
        assertEquals(123_456L, fresh.state.shutdownMidMorningAtMs)
    }

    // ------------------------------------------------------------- check expiry safety net

    private fun activeCheck() {
        softWakeProved()
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        assertEquals(RingPhase.WAKE_CHECK_ACTIVE, c.state.session.value!!.phase)
    }

    @Test fun anActiveCheckIsBackedByAnExactExpiryAlarmThatNeedsNoService() {
        onboard()
        activeCheck()
        assertTrue("the expiry alarm is armed independent of the ring service", c.scheduler.isArmed(AlarmKind.CHECK_EXPIRY))
        // Fired early (window still open): nothing happens and it stays armed.
        c.wakeFlow.onAlarmFired(AlarmKind.CHECK_EXPIRY, day, 0)
        assertEquals(RingPhase.WAKE_CHECK_ACTIVE, c.state.session.value!!.phase)
        assertTrue(c.scheduler.isArmed(AlarmKind.CHECK_EXPIRY))
    }

    @Test fun theExpiryAlarmBringsTheFullAlarmBackWhenTheServiceWatchdogNeverRan() {
        onboard()
        activeCheck()
        // The window ran out long ago and nothing in the service noticed (the starved or dead watchdog case).
        c.state.updateSession { it.copy(phaseStartedAtMs = System.currentTimeMillis() - 10 * 60_000L, checkShownAtMs = null) }
        c.wakeFlow.onAlarmFired(AlarmKind.CHECK_EXPIRY, day, 0)
        val s = c.state.session.value!!
        assertEquals(RingPhase.RINGING, s.phase)
        assertTrue(s.wakeCheckMissed)
        assertFalse(c.scheduler.isArmed(AlarmKind.CHECK_EXPIRY))
    }

    @Test fun aRescueOrBootReconcileAlsoEscalatesAnExpiredCheck() {
        onboard()
        activeCheck()
        c.state.updateSession { it.copy(phaseStartedAtMs = System.currentTimeMillis() - 10 * 60_000L, checkShownAtMs = null, heartbeatAtMs = System.currentTimeMillis()) }
        c.wakeFlow.onAlarmFired(AlarmKind.RESCUE, day, 0)
        assertEquals(RingPhase.RINGING, c.state.session.value!!.phase)
    }

    @Test fun passingTheCheckCancelsTheExpiryAlarm() {
        onboard()
        activeCheck()
        shownAgo(30_000L)
        assertTrue(c.wakeFlow.passWakeCheck(ProofType.TYPING))
        assertFalse(c.scheduler.isArmed(AlarmKind.CHECK_EXPIRY))
    }
}
