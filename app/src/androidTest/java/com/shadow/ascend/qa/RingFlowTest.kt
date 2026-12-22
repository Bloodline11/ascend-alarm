package com.shadow.ascend.qa

import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.shadow.ascend.alarm.Notifications
import com.shadow.ascend.alarm.RingController
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.qa.Qa.c
import com.shadow.ascend.qa.Qa.ctx
import com.shadow.ascend.qa.Qa.device
import com.shadow.ascend.qa.Qa.pkg
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The morning end to end on a real device: the alarm PendingIntent fires with the screen off and
 * locked, the service rings in the foreground on the alarm stream, the ring screen shows over the
 * lock screen, Back does nothing, only the mission stops it, the Wake-Up Check re-rings, snooze re-arms.
 */
@RunWith(AndroidJUnit4::class)
class RingFlowTest {
    @Before fun setUp() {
        Qa.reset()
        c.scheduler.scheduleNext("qa")
    }

    @After fun tearDown() = Qa.reset()

    @Test fun ringingNotificationIsAFullScreenAlarm() {
        Qa.sleepScreen()
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = true, label = "fsi")
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val ring = nm.activeNotifications.firstOrNull { it.id == Notifications.ID_SERVICE }
        assertNotNull("ringing notification posted", ring)
        val n = ring!!.notification
        assertNotNull("full-screen intent set", n.fullScreenIntent)
        assertEquals(android.app.Notification.CATEGORY_ALARM, n.category)
        assertTrue("ongoing", n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue("no dismiss/snooze actions", n.actions.isNullOrEmpty())
        if (Build.VERSION.SDK_INT >= 34) assertTrue("canUseFullScreenIntent", nm.canUseFullScreenIntent())
        assertTrue(nm.getNotificationChannel(Notifications.CH_RING).importance >= NotificationManager.IMPORTANCE_HIGH)
    }

    @Test fun ringOverLockScreenBackDoesNotStopMissionDoesThenWakeCheckReRings() {
        Qa.sleepScreen()
        assertTrue("device should be locked before the alarm", Qa.isKeyguardLocked())
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = true, label = "main")
        Qa.screenshot("01_ringing_lockscreen")

        // Back, twice, does nothing: still ringing, still on screen.
        device.pressBack()
        device.pressBack()
        Thread.sleep(1500)
        assertEquals(RingPhase.RINGING, Qa.phase())
        assertTrue(RingController.service?.isPlayingAlarm == true)
        assertTrue(Qa.ringActivityResumed())

        // Rotating mid-mission must not reset or bypass it.
        Qa.find(By.pkg(pkg).text("Start")).click()
        Qa.find(By.pkg(pkg).desc("Done"))
        Qa.screenshot("02_mission")
        device.setOrientationLeft()
        Thread.sleep(1500)
        assertEquals(RingPhase.RINGING, Qa.phase())
        Qa.find(By.pkg(pkg).desc("Done"))
        device.setOrientationNatural()
        Thread.sleep(1000)
        Qa.solveOneMathProblem()

        Qa.waitUntil(10_000, "mission done -> Wake-Up Check pending") { Qa.phase() == RingPhase.WAKE_CHECK_PENDING }
        Qa.waitUntil(10_000, "ringing stopped") { RingController.service == null }
        val pending = c.state.session.value!!
        assertEquals("Wake-Up Check armed as an alarm clock", pending.nextAtMs, Qa.alarmManager.nextAlarmClock?.triggerTime)
        Qa.screenshot("03_morning")

        // Wake-Up Check fires; he does not answer; the full alarm and mission come back.
        Qa.sleepScreen()
        Qa.fire(AlarmKind.WAKE_CHECK)
        Qa.waitUntil(15_000, "Wake-Up Check active") { Qa.phase() == RingPhase.WAKE_CHECK_ACTIVE }
        Qa.waitUntil(15_000, "Wake-Up Check service in the foreground") { Qa.ringServiceIsForeground() }
        Qa.waitUntil(15_000, "Wake-Up Check screen shown") { device.hasObject(By.pkg(pkg).text("Still up?")) }
        Qa.screenshot("04_wake_check")
        Qa.waitUntil(60_000, "missed Wake-Up Check re-rings") { Qa.phase() == RingPhase.RINGING }
        val again = c.state.session.value!!
        assertTrue(again.wakeCheckMissed)
        Qa.assertRinging(expectLocked = true, label = "re-ring")
        Qa.screenshot("05_rering_after_missed_check")

        Qa.startAndSolveMission()
        Qa.waitUntil(10_000, "second Wake-Up Check pending") { Qa.phase() == RingPhase.WAKE_CHECK_PENDING }
        Qa.fire(AlarmKind.WAKE_CHECK)
        Qa.waitUntil(15_000, "Wake-Up Check screen shown") { device.hasObject(By.pkg(pkg).text("Still up?")) }
        // The check starts loud; Start begins the proof. Maths alone no longer passes a check, and a check cannot be
        // passed quicker than a human could do the proof.
        Qa.find(By.pkg(pkg).text("Start")).click()
        c.state.updateSession { it.copy(checkShownAtMs = System.currentTimeMillis() - 1_000L) }
        assertFalse("too quick to be human", c.wakeFlow.passWakeCheck(com.shadow.ascend.domain.ProofType.TYPING))
        Qa.passCheckAfterProof()
        Qa.waitUntil(10_000, "morning finished") { c.state.session.value == null }
        val record = c.state.ledger.value.single()
        assertEquals(WakeOutcome.FAIL, record.outcome)
        assertTrue(record.wakeCheckMissed)
        Qa.waitUntil(10_000, "service stopped") { RingController.service == null && !Qa.ringServiceIsForeground() }
        assertTrue("next alarm re-armed", c.scheduler.isArmed(AlarmKind.MAIN))
        assertFalse(c.scheduler.isArmed(AlarmKind.RESCUE))
    }

    @Test fun snoozeNeedsAMissionAndReArms() {
        Qa.sleepScreen()
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = true, label = "snooze")
        Qa.find(By.pkg(pkg).descStartsWith("Hold to snooze")).click(1600)
        // If the hold did not register on a slow emulator, hold once more.
        Thread.sleep(2_000)
        if (Qa.phase() == RingPhase.RINGING && !Qa.device.hasObject(By.pkg(pkg).textStartsWith("Solve"))) {
            Qa.device.findObject(By.pkg(pkg).descStartsWith("Hold to snooze"))?.click(1600)
        }
        // Snooze mission: three easy sums.
        repeat(3) { Qa.solveOneMathProblem() }
        Qa.waitUntil(10_000, "snoozed") { Qa.phase() == RingPhase.SNOOZED }
        Qa.waitUntil(10_000, "silent while snoozed") { RingController.service == null }
        val s = c.state.session.value!!
        assertEquals(1, s.snoozesUsed)
        assertEquals("snooze armed as the next alarm clock", s.nextAtMs, Qa.alarmManager.nextAlarmClock?.triggerTime)
        assertTrue(c.scheduler.isArmed(AlarmKind.SNOOZE))

        Qa.sleepScreen()
        Qa.fire(AlarmKind.SNOOZE)
        Qa.assertRinging(expectLocked = true, label = "after snooze")
        assertTrue("no snoozes left", device.hasObject(By.pkg(pkg).text("No snoozes left")))
        Qa.screenshot("06_ringing_after_snooze")
        c.settings.update { it.copy(alarm = it.alarm.copy(wakeChecks = 0)) }
        Qa.startAndSolveMission()
        Qa.waitUntil(10_000, "finished") { c.state.session.value == null }
        assertEquals(WakeOutcome.SOFT_FAIL, c.state.ledger.value.single().outcome)
    }

    @Test fun repostBroadcastKeepsTheRingingNotification() {
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = false, label = "swipe")
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancel(Notifications.ID_SERVICE) // what the delete intent path has to recover from
        ctx.sendBroadcast(
            android.content.Intent(ctx, com.shadow.ascend.alarm.AlarmReceiver::class.java)
                .setAction(com.shadow.ascend.alarm.AlarmReceiver.ACTION_REPOST),
        )
        Qa.waitUntil(10_000, "notification re-posted") { nm.activeNotifications.any { it.id == Notifications.ID_SERVICE } }
        assertEquals(RingPhase.RINGING, Qa.phase())
    }

    @Test fun killedRingIsResumedByReconcile() {
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = false, label = "pre-kill")
        // Simulate the service dying (OEM killer / FGS Task Manager stop): stop it hard and age the heartbeat.
        val s = c.state.session.value!!
        Qa.inst.runOnMainSync { RingController.service?.stopSelf() }
        Qa.waitUntil(10_000, "service gone") { RingController.service == null }
        c.state.setSession(s.copy(heartbeatAtMs = System.currentTimeMillis() - 3 * 60_000L))
        Qa.fire(AlarmKind.RESCUE)
        Qa.assertRinging(expectLocked = false, label = "rescued")
        assertTrue(c.state.session.value!!.killed)
    }
}
