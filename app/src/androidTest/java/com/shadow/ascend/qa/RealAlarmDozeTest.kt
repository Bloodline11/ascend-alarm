package com.shadow.ascend.qa

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.domain.DayOverride
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.WeekendMode
import com.shadow.ascend.qa.Qa.c
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * A real alarm through AlarmManager, 60-120 s out, with the screen off, the device locked and
 * forced into deep Doze. Nothing is triggered by hand: the system has to deliver it.
 */
@RunWith(AndroidJUnit4::class)
class RealAlarmDozeTest {
    @Before fun setUp() = Qa.reset()

    @After fun tearDown() {
        Qa.shell("dumpsys deviceidle unforce")
        Qa.shell("dumpsys battery reset")
        Qa.reset()
    }

    @Test fun realAlarmRingsThroughDeepDozeOverTheLockScreen() {
        // Android refuses to enter deep idle while an alarm clock is under ~30 min away
        // (DeviceIdleController MIN_TIME_TO_ALARM), which is exactly the overnight situation:
        // the phone dozes for hours, then the alarm clock wakes it. So: deep Doze first, then arm.
        Qa.shell("dumpsys battery unplug")
        Qa.sleepScreen()
        Qa.shell("dumpsys deviceidle enable deep")
        Qa.log("force-idle: " + Qa.shell("dumpsys deviceidle force-idle deep"))
        assertEquals("device should be in deep Doze", "IDLE", Qa.shell("dumpsys deviceidle get deep").trim())
        val target = armRealAlarm(minutesAhead = 2)
        // Newer Android may leave deep Doze when the alarm clock changes; push it back in (the real
        // overnight state) before asserting, so the alarm must still fire out of Doze.
        repeat(6) {
            if (Qa.shell("dumpsys deviceidle get deep").trim() != "IDLE") {
                Qa.sleepScreen()
                Qa.shell("dumpsys deviceidle force-idle deep")
                repeat(4) { if (Qa.shell("dumpsys deviceidle get deep").trim() != "IDLE") Qa.shell("dumpsys deviceidle step deep") }
                Thread.sleep(1_500)
            }
        }
        assertEquals("still in deep Doze after arming", "IDLE", Qa.shell("dumpsys deviceidle get deep").trim())
        assertTrue("alarm must still be in the future", System.currentTimeMillis() < target)
        Qa.waitUntil(target - System.currentTimeMillis() + 60_000, "the real alarm rang") { Qa.phase() != null }
        val lateMs = (c.state.session.value!!.firstRingAtMs - target)
        Qa.log("rang ${lateMs}ms after the scheduled time")
        assertTrue("rang on time (late by ${lateMs}ms)", lateMs in -1_000..30_000)
        Qa.assertRinging(expectLocked = true, label = "real alarm in Doze")
        Qa.screenshot("10_real_alarm_from_doze")
        Qa.startAndSolveMission()
        Qa.waitUntil(10_000, "mission stops it") { Qa.phase() != com.shadow.ascend.data.RingPhase.RINGING }
    }

    companion object {
        /** Arms a one-off override [minutesAhead] minutes from now (to the minute) and checks the system alarm clock. */
        fun armRealAlarm(minutesAhead: Long, arm: Boolean = true): Long {
            val at = ZonedDateTime.now().plusMinutes(minutesAhead).truncatedTo(ChronoUnit.MINUTES)
            val minute = at.hour * 60 + at.minute
            // Put the ordinary plan alarm ~12 h away so the override is the next alarm.
            val start = (minute + 720) % 1440
            val plan = PlanConfig(startWakeMinute = start, goalWakeMinute = Math.floorMod(start - 60, 1440), weekendMode = WeekendMode.SAME_AS_WEEKDAYS)
            c.settings.update {
                Qa.testSettings(plan).copy(overrides = listOf(DayOverride(at.toLocalDate().toEpochDay(), minute)))
            }
            val ms = at.toInstant().toEpochMilli()
            if (!arm) return ms
            val slot = c.scheduler.scheduleNext("qa real alarm")!!
            assertEquals(ms, slot.trigger.toInstant().toEpochMilli())
            assertEquals(ms, Qa.alarmManager.nextAlarmClock?.triggerTime)
            return ms
        }
    }
}
