package com.shadow.ascend.alarm

import android.app.Activity
import android.content.Intent
import android.provider.AlarmClock
import com.shadow.ascend.AppContainer
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.domain.BackupClockRules
import java.time.Instant
import java.time.ZoneId

/**
 * Belt and braces against a force stop: a one-off alarm in the system Clock app, 10 minutes after each
 * Ascend alarm. A force stop removes every alarm Ascend has registered, but not another app's alarms.
 * Needs an activity (Clock is opened with SKIP_UI), so it is set whenever Ascend is on screen:
 * - when the app is opened (for the next alarm, once it is less than 24 hours away);
 * - when the alarm starts ringing (for this same morning, so a kill mid-ring still gets a second alarm);
 * - when the morning is finished (for tomorrow).
 * Clock places a one-off alarm at the next occurrence of that time, so see [BackupClockRules.canSetNow].
 */
object BackupClockAlarm {
    const val LABEL = "Ascend backup"
    const val OFFSET_MINUTES = BackupClockRules.OFFSET_MINUTES

    /** Sets the backup for the next armed alarm if it is within reach. */
    fun sync(activity: Activity, c: AppContainer) {
        val armed = c.state.armed.value ?: return
        set(activity, c, armed.epochDay, armed.triggerAtMs)
    }

    /**
     * Any stage of an active morning (soft wake, ringing, a check on screen): make sure this morning's backup exists. It is anchored
     * to the MAIN time, so it is the same alarm at every stage and is only ever set once (see the key).
     */
    fun syncForRing(activity: Activity, c: AppContainer) {
        val s = c.state.session.value ?: return
        if (s.isTest || s.phase == RingPhase.SNOOZED || s.phase == RingPhase.WAKE_CHECK_PENDING) return
        set(activity, c, s.epochDay, s.scheduledAtMs)
    }

    private fun set(activity: Activity, c: AppContainer, epochDay: Long, triggerMs: Long) {
        if (!c.settings.current.alarm.backupClockAlarm) return
        val now = System.currentTimeMillis()
        val backupMs = BackupClockRules.backupMs(triggerMs)
        if (!BackupClockRules.canSetNow(now, backupMs)) return
        val backup = Instant.ofEpochMilli(backupMs).atZone(ZoneId.systemDefault())
        val key = BackupClockRules.key(epochDay, backupMs)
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
