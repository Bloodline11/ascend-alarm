package com.shadow.ascend.alarm

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import com.shadow.ascend.AscendApp
import com.shadow.ascend.container
import com.shadow.ascend.data.AlarmKind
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** The alarm engine on the JVM: scheduling, the morning state machine and kill recovery. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlarmEngineTest {
    private lateinit var app: AscendApp
    private val c get() = app.container
    private lateinit var am: AlarmManager

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication() as AscendApp
        am = app.getSystemService(AlarmManager::class.java)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        c.state.clearAllForTest()
        RingController.releaseHandoffWakeLock()
    }

    private fun onboard(alarm: AlarmConfig = AlarmConfig(preAlarmEnabled = false, bedtimeReminder = false)) {
        c.settings.update {
            AppSettings(
                plan = PlanConfig(startWakeMinute = 7 * 60, goalWakeMinute = 6 * 60, weekendMode = WeekendMode.SAME_AS_WEEKDAYS),
                alarm = alarm,
                onboarded = true,
            )
        }
    }

    /** Pretends the check screen has been showing for [agoMs]. */
    private fun checkShownAgo(agoMs: Long) {
        c.wakeFlow.markCheckShown()
        c.state.updateSession { it.copy(checkShownAtMs = System.currentTimeMillis() - agoMs) }
    }

    private fun oneCheck() = AlarmConfig(preAlarmEnabled = false, bedtimeReminder = false, wakeChecks = 1)

    private fun startedServiceAction(): String? {
        val intent: Intent? = shadowOf(app).nextStartedService
        return intent?.takeIf { it.component?.className == RingService::class.java.name }?.action
    }

    private fun session(phase: RingPhase, startedAgoMs: Long, heartbeatAgoMs: Long): RingSession {
        val now = System.currentTimeMillis()
        return RingSession(
            id = now, epochDay = LocalDate.now().toEpochDay(), isTest = false, kind = DayKind.NORMAL,
            scheduledAtMs = now - startedAgoMs, phase = phase, firstRingAtMs = now - startedAgoMs,
            phaseStartedAtMs = now - startedAgoMs, heartbeatAtMs = now - heartbeatAgoMs,
        )
    }

    @Test fun noAlarmBeforeThePlanIsSaved() {
        assertFalse(c.settings.current.onboarded)
        assertNull(c.scheduler.scheduleNext("test"))
        assertNull(am.nextAlarmClock)
        assertNull(c.state.armed.value)
    }

    @Test fun schedulingSetsASystemAlarmClockAtThePlanTime() {
        onboard()
        val zone = ZoneId.of("Europe/London")
        val now = ZonedDateTime.of(2026, 12, 7, 5, 0, 0, 0, zone)
        val slot = c.scheduler.scheduleNext("test", now)
        assertNotNull(slot)
        val expected = ZonedDateTime.of(2026, 12, 7, 7, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expected, slot!!.trigger.toInstant().toEpochMilli())
        assertEquals(expected, am.nextAlarmClock?.triggerTime)
        assertEquals(app.packageName, am.nextAlarmClock?.showIntent?.creatorPackage)
        assertEquals(expected, c.state.armed.value?.triggerAtMs)
        assertTrue(c.scheduler.isArmed(AlarmKind.MAIN))
    }

    @Test fun mainAlarmStartsRingingAndHoldsAWakeLockUntilTheServiceRuns() {
        onboard()
        AlarmReceiver().onReceive(
            app,
            Intent(app, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE)
                .putExtra(AlarmReceiver.EXTRA_KIND, AlarmKind.MAIN.name)
                .putExtra(AlarmReceiver.EXTRA_DAY, LocalDate.now().toEpochDay()),
        )
        assertEquals(RingPhase.RINGING, c.state.session.value?.phase)
        assertEquals(RingService.ACTION_SYNC, startedServiceAction())
        assertTrue("handoff wake lock must bridge receiver -> service", RingController.isHandoffWakeLockHeld)
        // Tomorrow is armed straight away, so a crash mid-ring cannot lose tomorrow's alarm.
        assertTrue(c.state.armed.value!!.epochDay > LocalDate.now().toEpochDay())
    }

    @Test fun snoozeArmsASnoozeAlarmClock() {
        onboard()
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, LocalDate.now().toEpochDay(), 0)
        assertTrue(c.wakeFlow.snooze())
        val s = c.state.session.value!!
        assertEquals(RingPhase.SNOOZED, s.phase)
        assertEquals(s.nextAtMs, am.nextAlarmClock?.triggerTime)
        assertFalse("only one snooze by default", c.wakeFlow.snooze())
        c.wakeFlow.onAlarmFired(AlarmKind.SNOOZE, s.epochDay, 0)
        val again = c.state.session.value!!
        assertEquals(RingPhase.RINGING, again.phase)
        assertEquals(s.ringSeq + 1, again.ringSeq)
        assertFalse(c.wakeFlow.canSnooze(again))
    }

    @Test fun missedWakeUpCheckRingsAgainAndFailsTheMorning() {
        onboard(oneCheck())
        val day = LocalDate.now().toEpochDay()
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, day, 0)
        c.wakeFlow.completeMission()
        val pending = c.state.session.value!!
        assertEquals(RingPhase.WAKE_CHECK_PENDING, pending.phase)
        assertEquals(pending.nextAtMs, am.nextAlarmClock?.triggerTime)
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        assertEquals(RingPhase.WAKE_CHECK_ACTIVE, c.state.session.value!!.phase)
        c.wakeFlow.missWakeCheck()
        val ringing = c.state.session.value!!
        assertEquals(RingPhase.RINGING, ringing.phase)
        assertTrue(ringing.wakeCheckMissed)
        c.wakeFlow.completeMission()
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        checkShownAgo(6_000L)
        assertTrue(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        assertNull(c.state.session.value)
        assertEquals(WakeOutcome.FAIL, c.state.ledger.value.single { it.epochDay == day }.outcome)
    }

    @Test fun killedRingInsideTheWindowRingsAgain() {
        onboard()
        c.state.setSession(session(RingPhase.RINGING, startedAgoMs = 5 * 60_000L, heartbeatAgoMs = 3 * 60_000L))
        c.wakeFlow.reconcile("test")
        val s = c.state.session.value!!
        assertEquals(RingPhase.RINGING, s.phase)
        assertTrue(s.killed)
        assertEquals(RingService.ACTION_SYNC, startedServiceAction())
        // Finishing it later still records a fail, because it was killed.
        c.settings.update { it.copy(alarm = it.alarm.copy(wakeChecks = 0)) }
        c.wakeFlow.completeMission()
        assertEquals(WakeOutcome.FAIL, c.state.ledger.value.single().outcome)
    }

    @Test fun killedWakeUpCheckCountsAsMissedAndRingsAgain() {
        onboard()
        c.state.setSession(session(RingPhase.WAKE_CHECK_ACTIVE, startedAgoMs = 3 * 60_000L, heartbeatAgoMs = 3 * 60_000L))
        c.wakeFlow.reconcile("test")
        val s = c.state.session.value!!
        assertEquals(RingPhase.RINGING, s.phase)
        assertTrue(s.wakeCheckMissed)
        assertTrue(s.killed)
    }

    @Test fun ringDeadForLongerThanFourHoursIsRecordedAsAFail() {
        onboard()
        c.state.setSession(session(RingPhase.RINGING, startedAgoMs = 5 * 3_600_000L, heartbeatAgoMs = 4 * 3_600_000L + 600_000L))
        c.wakeFlow.reconcile("test")
        assertNull(c.state.session.value)
        assertEquals(WakeOutcome.FAIL, c.state.ledger.value.single().outcome)
    }

    @Test fun bootReceiverReArmsAfterAlarmsAreLost() {
        onboard()
        c.scheduler.scheduleNext("test")
        val before = am.nextAlarmClock!!.triggerTime
        c.scheduler.cancel(AlarmKind.MAIN)
        assertNull(am.nextAlarmClock)
        SystemEventReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(before, am.nextAlarmClock?.triggerTime)
    }

    @Test fun timeZoneChangeReArmsAtTheSameWallClockTime() {
        onboard()
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/London"))
            c.scheduler.scheduleNext("test")
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Tokyo"))
            SystemEventReceiver().onReceive(app, Intent(Intent.ACTION_TIMEZONE_CHANGED))
            // The receiver resets the default zone from the system; Robolectric keeps the one we set.
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Tokyo"))
            c.wakeFlow.reconcile("tz")
            val local = java.time.Instant.ofEpochMilli(am.nextAlarmClock!!.triggerTime).atZone(ZoneId.of("Asia/Tokyo")).toLocalTime()
            assertEquals(java.time.LocalTime.of(7, 0), local)
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test fun stateSurvivesAColdStart() {
        onboard()
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, LocalDate.now().toEpochDay(), 0)
        val fresh = com.shadow.ascend.AppContainer(app as Context)
        assertEquals(c.state.session.value, fresh.state.session.value)
        assertEquals(c.state.armed.value, fresh.state.armed.value)
        assertTrue(fresh.settings.current.onboarded)
    }

    @Test fun rescueAlarmIsArmedOnlyWhileRinging() {
        onboard(oneCheck())
        val day = LocalDate.now().toEpochDay()
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, day, 0)
        assertTrue(c.scheduler.isArmed(AlarmKind.RESCUE))
        c.wakeFlow.completeMission()
        assertFalse(c.scheduler.isArmed(AlarmKind.RESCUE))
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        assertTrue(c.scheduler.isArmed(AlarmKind.RESCUE))
        checkShownAgo(6_000L)
        c.wakeFlow.passWakeCheck(ProofType.SCAN)
        assertFalse(c.scheduler.isArmed(AlarmKind.RESCUE))
    }

    @Test fun rescueAlarmBringsAKilledRingBack() {
        onboard()
        c.state.setSession(session(RingPhase.RINGING, startedAgoMs = 4 * 60_000L, heartbeatAgoMs = 2 * 60_000L))
        c.wakeFlow.onAlarmFired(AlarmKind.RESCUE, LocalDate.now().toEpochDay(), 0)
        assertEquals(RingPhase.RINGING, c.state.session.value?.phase)
        assertTrue(c.state.session.value!!.killed)
        assertEquals(RingService.ACTION_SYNC, startedServiceAction())
        assertTrue(c.scheduler.isArmed(AlarmKind.RESCUE))
    }

    @Test fun aCheckCannotBePassedInUnderSixSeconds() {
        onboard(oneCheck())
        val day = LocalDate.now().toEpochDay()
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, day, 0)
        c.wakeFlow.completeMission()
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        assertFalse("never shown", c.wakeFlow.passWakeCheck(ProofType.SCAN))
        c.wakeFlow.markCheckShown()
        assertFalse("just shown", c.wakeFlow.passWakeCheck(ProofType.SCAN))
        checkShownAgo(4_000L)
        assertFalse(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        assertEquals(RingPhase.WAKE_CHECK_ACTIVE, c.state.session.value!!.phase)
        checkShownAgo(5_500L)
        assertFalse("a scan needs a human minimum of 6 s", c.wakeFlow.passWakeCheck(ProofType.SCAN))
        checkShownAgo(6_500L)
        assertTrue(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        assertNull(c.state.session.value)
    }

    @Test fun defaultIsThreeChecksFiveMinutesThenSpaced() {
        onboard()
        assertEquals(3, c.settings.current.alarm.safeWakeChecks)
        val day = LocalDate.now().toEpochDay()
        c.wakeFlow.onAlarmFired(AlarmKind.MAIN, day, 0)
        val t0 = System.currentTimeMillis()
        c.wakeFlow.completeMission()
        val first = c.state.session.value!!
        assertEquals(3, first.checkTimes.size)
        assertEquals(5 * 60_000.0, (first.nextAtMs!! - t0).toDouble(), 2_000.0)
        repeat(2) { i ->
            c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
            checkShownAgo(6_500L)
            assertTrue(c.wakeFlow.passWakeCheck(ProofType.SCAN))
            val s = c.state.session.value!!
            assertEquals(RingPhase.WAKE_CHECK_PENDING, s.phase)
            assertEquals(i + 1, s.wakeChecksPassed)
            assertEquals((5 + 7 * (i + 1)) * 60_000.0, (s.nextAtMs!! - t0).toDouble(), 3_000.0)
            assertNull(s.checkShownAtMs)
        }
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        checkShownAgo(6_500L)
        assertTrue(c.wakeFlow.passWakeCheck(ProofType.SCAN))
        assertNull(c.state.session.value)
    }

    @Test fun windowCountsFromWhenTheScreenShowed() {
        val s = session(RingPhase.WAKE_CHECK_ACTIVE, startedAgoMs = 0L, heartbeatAgoMs = 0L)
        val unshown = com.shadow.ascend.domain.WakeCheckRules.deadlineMs(s, 60)
        assertEquals(s.phaseStartedAtMs + 80_000L, unshown)
        assertEquals(1_000_000L + 60_000L, com.shadow.ascend.domain.WakeCheckRules.deadlineMs(s.copy(checkShownAtMs = 1_000_000L), 60))
    }

    @Test fun oldDefaultOfOneCheckMigratesToThreeUnlessChosen() {
        assertEquals(3, AlarmConfig(wakeChecks = 1).migrated().wakeChecks)
        assertEquals(1, AlarmConfig(wakeChecks = 1, wakeChecksUserSet = true).migrated().wakeChecks)
        assertEquals(3, AlarmConfig(wakeChecks = 3).migrated().wakeChecks)
        assertEquals(0, AlarmConfig(wakeChecks = 0).migrated().wakeChecks)
    }
}
