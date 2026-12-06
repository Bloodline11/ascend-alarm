package com.shadow.ascend.alarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.media.AudioAttributes
import com.shadow.ascend.AscendApp
import com.shadow.ascend.container
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.DayKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** The belt-and-braces fallbacks, test-alarm robustness, the diagnostics log and the tone model. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FallbackAndTonesTest {
    private lateinit var app: AscendApp
    private val c get() = app.container

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication() as AscendApp
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        c.state.clearAllForTest()
        RingController.releaseHandoffWakeLock()
        app.getSystemService(NotificationManager::class.java).cancelAll()
    }

    private fun session(isTest: Boolean, phase: RingPhase, agoMs: Long, heartbeatAgoMs: Long = agoMs): RingSession {
        val now = System.currentTimeMillis()
        return RingSession(
            id = now, epochDay = LocalDate.now().toEpochDay(), isTest = isTest, kind = DayKind.NORMAL,
            scheduledAtMs = now - agoMs, phase = phase, firstRingAtMs = now - agoMs,
            phaseStartedAtMs = now - agoMs, heartbeatAtMs = now - heartbeatAgoMs,
        )
    }

    @Test fun backupAlarmIsLoudAlarmCategoryWithFullScreenIntent() {
        val nm = app.getSystemService(NotificationManager::class.java)
        assertTrue(Notifications.postRingFallback(app))
        val n = shadowOf(nm).getNotification(Notifications.ID_FALLBACK)
        assertNotNull(n)
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertNotNull("full-screen intent", n.fullScreenIntent)
        assertTrue("insistent", n.flags and Notification.FLAG_INSISTENT != 0)
        val ch = nm.getNotificationChannel(Notifications.CH_BACKUP)
        assertTrue(ch.importance >= NotificationManager.IMPORTANCE_HIGH)
        assertEquals(AudioAttributes.USAGE_ALARM, ch.audioAttributes.usage)
        assertNotNull("channel has a sound", ch.sound)
        assertTrue("channel vibrates", ch.shouldVibrate())
        assertTrue(c.state.recentLog(20).any { it.type == "fallback" || it.message.contains("Backup alarm") })
    }

    @Test fun ringCheckPostsBackupWhenTheServiceIsNotMakingSound() {
        c.state.setSession(session(isTest = false, phase = RingPhase.RINGING, agoMs = 1_000))
        assertFalse(RingController.checkRinging(app))
        val nm = app.getSystemService(NotificationManager::class.java)
        assertNotNull(shadowOf(nm).getNotification(Notifications.ID_FALLBACK))
        assertTrue(c.state.recentLog(20).any { it.message.contains("not making sound") })
    }

    @Test fun ringCheckIsQuietWhenNothingShouldRing() {
        assertTrue(RingController.checkRinging(app))
        val nm = app.getSystemService(NotificationManager::class.java)
        assertTrue(shadowOf(nm).getNotification(Notifications.ID_FALLBACK) == null)
    }

    @Test fun staleRealSessionCannotBlockATest() {
        c.state.setSession(session(isTest = false, phase = RingPhase.SNOOZED, agoMs = 5 * 60 * 60_000L))
        c.wakeFlow.onAlarmFired(AlarmKind.TEST, LocalDate.now().toEpochDay(), 0)
        val s = c.state.session.value
        assertNotNull(s)
        assertTrue("a test is now ringing", s!!.isTest && s.phase == RingPhase.RINGING)
    }

    @Test fun liveRealRingIsNotReplacedByATest() {
        val live = session(isTest = false, phase = RingPhase.RINGING, agoMs = 20_000L)
        c.state.setSession(live)
        c.wakeFlow.onAlarmFired(AlarmKind.TEST, LocalDate.now().toEpochDay(), 0)
        assertEquals(live.id, c.state.session.value?.id)
        assertTrue(c.state.recentLog(30).any { it.message.contains("Test skipped") })
    }

    @Test fun backupAlarmStartsATestThatNeverStarted() {
        c.state.testScheduledAtMs = System.currentTimeMillis() - 5_000L
        c.wakeFlow.onAlarmFired(AlarmKind.TEST_BACKUP, LocalDate.now().toEpochDay(), 0)
        assertTrue(c.state.session.value?.isTest == true)
    }

    @Test fun backupAlarmDoesNothingWhenTheTestAlreadyRings() {
        c.state.testScheduledAtMs = System.currentTimeMillis() - 5_000L
        c.wakeFlow.onAlarmFired(AlarmKind.TEST, LocalDate.now().toEpochDay(), 0)
        val first = c.state.session.value!!
        c.wakeFlow.onAlarmFired(AlarmKind.TEST_BACKUP, LocalDate.now().toEpochDay(), 0)
        assertEquals(first.id, c.state.session.value?.id)
    }

    @Test fun aKilledTestIsNeverReportedAsPassed() {
        c.state.testScheduledAtMs = System.currentTimeMillis() - 3 * 60 * 60_000L
        c.state.setSession(session(isTest = true, phase = RingPhase.RINGING, agoMs = 3 * 60 * 60_000L))
        c.wakeFlow.reconcile("test")
        assertEquals("no pass recorded", 0L, c.state.testFinishedAtMs)
        assertTrue(c.state.recentLog(30).any { it.message.contains("Test alarm failed") })
    }

    @Test fun pendingTestIsRearmedWhenItsSystemAlarmWentMissing() {
        c.state.testScheduledAtMs = System.currentTimeMillis() + 90_000L
        assertFalse(c.scheduler.isArmed(AlarmKind.TEST))
        c.wakeFlow.rearmAfterChange("permission granted")
        assertTrue(c.scheduler.isArmed(AlarmKind.TEST))
    }

    @Test fun diagnosticsLogKeepsTheNewestLinesInOrder() {
        repeat(120) { c.state.log("t", "line $it") }
        val lines = c.state.recentLog(20)
        assertEquals(20, lines.size)
        assertEquals("line 119", lines.last().message)
        assertEquals("line 100", lines.first().message)
    }

    @Test fun tonesAreGroupedAndLoudestFirst() {
        val loud = Tones.grouped.getValue(ToneCategory.EXTRA_LOUD)
        assertEquals(4, loud.size)
        assertEquals(loud.sortedByDescending { it.loudnessDb }, loud)
        val others = Tones.grouped.getValue(ToneCategory.WAKE_SCIENCE)
        assertTrue("every crazy loud tone beats every science tone", loud.minOf { it.loudnessDb } > others.maxOf { it.loudnessDb })
        assertEquals(Tones.DEFAULT_ID, Tones.chosen(AlarmConfig())?.id)
        assertEquals(ToneCategory.WAKE_SCIENCE, Tones.preAlarm.category)
        assertTrue("boost is on by default", Tones.boostEnabled(AlarmConfig()))
        assertFalse(Tones.boostEnabled(AlarmConfig(loudnessBoost = false)))
    }

    @Test fun mainAlarmUsesTheChosenToneAndPreAlarmStaysGentle() {
        val cfg = AlarmConfig(toneId = "no_mercy")
        assertEquals(Sounds.raw(app, Tones.byId("no_mercy")!!.res), Sounds.main(app, cfg, 0).first())
        assertEquals(Sounds.raw(app, Tones.preAlarm.res), Sounds.gentle(app).first())
    }

    @Test fun mainBackupAlarmIsArmedWithTheMainAlarm() {
        c.settings.update { it.copy(onboarded = true) }
        c.scheduler.scheduleNext("test")
        assertTrue(c.scheduler.isArmed(AlarmKind.MAIN_BACKUP))
    }

    @Suppress("unused") private val am: AlarmManager get() = app.getSystemService(AlarmManager::class.java)
}
