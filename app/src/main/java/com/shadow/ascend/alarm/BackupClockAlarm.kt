package com.shadow.ascend.alarm

import android.app.Activity
import android.content.Intent
import android.provider.AlarmClock
import com.shadow.ascend.AppContainer
import java.time.Instant
import java.time.ZoneId

/**
 * Optional belt and braces against a force stop: a one-off alarm in the system Clock app,
 * 10 minutes after each Ascend alarm. Needs an activity (Clock is opened with SKIP_UI), so it is
 * synced when Ascend is in the foreground. Only set when the next alarm is within 23.5 hours,
 * because Clock places a one-off alarm at the next occurrence of that time.
 */
object BackupClockAlarm {
    const val LABEL = "Ascend backup"
    const val OFFSET_MINUTES = 10L

    fun sync(activity: Activity, c: AppContainer) {
        if (!c.settings.current.alarm.backupClockAlarm) return
        val armed = c.state.armed.value ?: return
        val now = System.currentTimeMillis()
        if (armed.triggerAtMs < now || armed.triggerAtMs - now > 23L * 3600_000L + 30 * 60_000L) return
        val backup = Instant.ofEpochMilli(armed.triggerAtMs).plusSeconds(OFFSET_MINUTES * 60).atZone(ZoneId.systemDefault())
        val key = "${armed.epochDay}:${backup.hour}:${backup.minute}"
        if (c.state.backupAlarmKey == key) return
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, backup.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, backup.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, LABEL)
            .putExtra(AlarmClock.EXTRA_VIBRATE, true)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        try {
            activity.startActivity(intent)
            c.state.backupAlarmKey = key
            c.state.log("backup", "Backup Clock alarm set for ${backup.toLocalTime()}")
        } catch (e: Exception) {
            c.state.log("backup", "Could not set backup Clock alarm: ${e.javaClass.simpleName}")
        }
    }

    /** Best effort: dismiss today's backup once he is up. Some Clock apps show a picker. */
    fun dismissUpcoming(activity: Activity, c: AppContainer) {
        if (!c.settings.current.alarm.backupClockAlarm) return
        val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM)
            .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
            .putExtra(AlarmClock.EXTRA_MESSAGE, LABEL)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        runCatching { activity.startActivity(intent) }
    }
}
