package com.shadow.ascend.qa

import android.app.AlarmManager
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.alarm.SystemEventReceiver
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.qa.Qa.alarmManager
import com.shadow.ascend.qa.Qa.c
import com.shadow.ascend.qa.Qa.ctx
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

/** Scheduling against the real AlarmManager: alarm clock registration and every re-arm path. */
@RunWith(AndroidJUnit4::class)
class SchedulingTest {
    private var originalZone: String = TimeZone.getDefault().id

    @Before fun setUp() {
        originalZone = TimeZone.getDefault().id
        Qa.reset()
    }

    @After fun tearDown() {
        if (TimeZone.getDefault().id != originalZone) setZone(originalZone)
        Qa.reset()
    }

    private fun ourNextAlarmClock(): AlarmManager.AlarmClockInfo? =
        alarmManager.nextAlarmClock?.takeIf { it.showIntent?.creatorPackage == ctx.packageName }

    @Test fun exactAlarmsAreAllowed() {
        assertTrue("USE_EXACT_ALARM / SCHEDULE_EXACT_ALARM must be usable", c.scheduler.canScheduleExact())
    }

    @Test fun schedulingSetsTheSystemAlarmClock() {
        val slot = c.scheduler.scheduleNext("qa")
        assertNotNull(slot)
        val info = ourNextAlarmClock()
        assertNotNull("AlarmManager.nextAlarmClock should be ours", info)
        assertEquals(slot!!.trigger.toInstant().toEpochMilli(), info!!.triggerTime)
        assertEquals(LocalTime.of(7, 0), slot.trigger.toLocalTime())
        assertTrue(c.scheduler.isArmed(AlarmKind.MAIN))
    }

    @Test fun noAlarmBeforeThePlanIsSaved() {
        c.settings.update { it.copy(onboarded = false) }
        assertNull(c.scheduler.scheduleNext("qa"))
        assertNull(ourNextAlarmClock())
    }

    @Test fun bootCompletedReArmsLostAlarms() {
        c.scheduler.scheduleNext("qa")
        val expected = ourNextAlarmClock()!!.triggerTime
        // A reboot wipes every alarm; simulate that, then deliver BOOT_COMPLETED to the receiver.
        AlarmKind.entries.forEach { c.scheduler.cancel(it) }
        assertNull(ourNextAlarmClock())
        SystemEventReceiver().onReceive(ctx, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(expected, ourNextAlarmClock()?.triggerTime)
    }

    @Test fun lockedBootCompletedReArmsBeforeUnlock() {
        c.scheduler.scheduleNext("qa")
        val expected = ourNextAlarmClock()!!.triggerTime
        AlarmKind.entries.forEach { c.scheduler.cancel(it) }
        SystemEventReceiver().onReceive(ctx.createDeviceProtectedStorageContext(), Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED))
        assertEquals(expected, ourNextAlarmClock()?.triggerTime)
    }

    @Test fun timeSetReArms() {
        c.scheduler.scheduleNext("qa")
        val expected = ourNextAlarmClock()!!.triggerTime
        AlarmKind.entries.forEach { c.scheduler.cancel(it) }
        SystemEventReceiver().onReceive(ctx, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals(expected, ourNextAlarmClock()?.triggerTime)
    }

    @Test fun packageReplacedReArms() {
        c.scheduler.scheduleNext("qa")
        val expected = ourNextAlarmClock()!!.triggerTime
        AlarmKind.entries.forEach { c.scheduler.cancel(it) }
        SystemEventReceiver().onReceive(ctx, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals(expected, ourNextAlarmClock()?.triggerTime)
    }

    /**
     * A real system time zone change: the system broadcasts TIMEZONE_CHANGED to our manifest
     * receiver, which must re-arm the alarm at the same wall-clock time in the new zone.
     */
    @Test fun realTimeZoneChangeReArmsAtTheSameWallClockTime() {
        setZone("Europe/London")
        c.scheduler.scheduleNext("qa")
        assertEquals(LocalTime.of(7, 0), localTriggerIn("Europe/London"))
        setZone("Asia/Tokyo")
        Qa.waitUntil(20_000, "alarm re-armed for 07:00 Tokyo time") { localTriggerIn("Asia/Tokyo") == LocalTime.of(7, 0) }
        setZone("America/New_York")
        Qa.waitUntil(20_000, "alarm re-armed for 07:00 New York time") { localTriggerIn("America/New_York") == LocalTime.of(7, 0) }
    }

    private fun localTriggerIn(zone: String): LocalTime? =
        ourNextAlarmClock()?.let { Instant.ofEpochMilli(it.triggerTime).atZone(ZoneId.of(zone)).toLocalTime() }

    private fun setZone(id: String) {
        // Manual zone changes are ignored while automatic time zone detection is on.
        Qa.shell("settings put global auto_time_zone 0")
        val ui = Qa.inst.uiAutomation
        if (Build.VERSION.SDK_INT >= 29) {
            ui.adoptShellPermissionIdentity()
            try {
                alarmManager.setTimeZone(id)
            } finally {
                ui.dropShellPermissionIdentity()
            }
        } else {
            Qa.shell("service call alarm 3 s16 $id")
        }
        Qa.waitUntil(10_000, "time zone $id applied") { TimeZone.getDefault().id == id }
    }
}
