package com.shadow.ascend.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.ArmedAlarm
import com.shadow.ascend.data.EngineStateStore
import com.shadow.ascend.data.SettingsStore
import com.shadow.ascend.data.SleepLogStore
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.CaffeineRules
import com.shadow.ascend.domain.LightRules
import com.shadow.ascend.domain.AlarmSlot
import com.shadow.ascend.domain.BedtimePlanner
import com.shadow.ascend.domain.RecoveryPolicy
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.ui.MainActivity
import java.time.ZonedDateTime

/**
 * The only class that talks to AlarmManager. [scheduleNext] is idempotent: it recomputes the next
 * alarm from the plan (wall-clock time + current zone) and re-arms it. It is called from every
 * receiver, on app open, after every ring and by the daily self-heal job.
 */
class AlarmScheduler(
    private val context: Context,
    private val settings: SettingsStore,
    private val state: EngineStateStore,
) {
    private val alarmManager: AlarmManager = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    @Synchronized
    fun scheduleNext(reason: String, now: ZonedDateTime = ZonedDateTime.now()): AlarmSlot? {
        val s = settings.current
        // No Rise Plan saved yet (first run, or after "Reset everything"): never ring a default plan.
        val slot = if (!s.onboarded) {
            null
        } else {
            RisePlanner.nextAlarm(now, s.plan, s.overrides, state.progress.value, state.handledDays())
        }
        if (slot == null) {
            listOf(AlarmKind.MAIN, AlarmKind.MAIN_BACKUP, AlarmKind.PRE, AlarmKind.BEDTIME_1, AlarmKind.BEDTIME_2, AlarmKind.CAFFEINE, AlarmKind.LIGHT_NUDGE).forEach(::cancel)
            if (state.armed.value != null) state.log("armed", "No alarm scheduled ($reason)")
            state.setArmed(null)
            return null
        }
        val nowMs = now.toInstant().toEpochMilli()
        val triggerMs = slot.trigger.toInstant().toEpochMilli()
        val previous = state.armed.value
        // The alarm we are about to replace passed without a morning (phone off, app stopped): remember it so reconcile() can still ring.
        if (previous != null && state.session.value == null && previous.epochDay != slot.epochDay && s.plan.enabled &&
            nowMs > previous.triggerAtMs + RecoveryPolicy.MISSED_GRACE_MS &&
            nowMs - previous.triggerAtMs <= RecoveryPolicy.BOOT_WINDOW_MS &&
            state.ledger.value.none { it.epochDay == previous.epochDay }
        ) {
            state.pendingMissed = previous
            state.log("heal", "Alarm for ${java.time.LocalDate.ofEpochDay(previous.epochDay)} passed without ringing, kept for recovery")
        }

        armAlarmClock(AlarmKind.MAIN, triggerMs, slot.epochDay)
        armExact(AlarmKind.MAIN_BACKUP, triggerMs + MAIN_BACKUP_AFTER_MS, slot.epochDay)

        val preMs = triggerMs - s.alarm.safePreAlarmMinutes * 60_000L
        if (s.alarm.preAlarmEnabled && preMs > nowMs) armExact(AlarmKind.PRE, preMs, slot.epochDay) else cancel(AlarmKind.PRE)

        val bedKinds = listOf(AlarmKind.BEDTIME_1, AlarmKind.BEDTIME_2)
        val leads = s.alarm.bedtimeLeadMinutes.distinct().sortedDescending().take(2)
        val bedtime = BedtimePlanner.bedtime(slot.trigger, s.plan.sleepNeedMinutes)
        bedKinds.forEachIndexed { i, kind ->
            val lead = leads.getOrNull(i)
            val at = lead?.let { bedtime.minusMinutes(it.toLong()).toInstant().toEpochMilli() }
            if (s.alarm.bedtimeReminder && !slot.isOverride && at != null && at > nowMs) {
                armExact(kind, at, slot.epochDay, lead)
            } else {
                cancel(kind)
            }
        }

        armSleepScience(s, slot.isOverride, slot.epochDay, bedtime, now, nowMs)

        state.setArmed(ArmedAlarm(slot.epochDay, triggerMs))
        if (previous?.triggerAtMs != triggerMs) state.log("armed", "Next alarm ${slot.trigger.toLocalDateTime()} ($reason)")
        return slot
    }

    /**
     * Sleep science notifications (caffeine cut-off, morning light nudge). Re-armed by every scheduleNext, so boot, time change
     * and app update are covered by the same paths as the bedtime reminders. Wrapped so it can never affect the alarm itself.
     */
    private fun armSleepScience(s: AppSettings, isOverride: Boolean, epochDay: Long, bedtime: ZonedDateTime, now: ZonedDateTime, nowMs: Long) {
        runCatching {
            val cfg = s.sleep
            val caffeineAt = CaffeineRules.cutOff(bedtime, cfg.safeCaffeineHours).toInstant().toEpochMilli()
            if (cfg.caffeineReminder && !isOverride && caffeineAt > nowMs) {
                armExact(AlarmKind.CAFFEINE, caffeineAt, epochDay, cfg.safeCaffeineHours)
            } else {
                cancel(AlarmKind.CAFFEINE)
            }

            val log = SleepLogStore.get(context)
            val today = now.toLocalDate().toEpochDay()
            val proved = state.ledger.value.firstOrNull { it.epochDay == today }?.dismissedAtMs
            var nudgeAt: Long? = null
            if (cfg.lightReminder && proved != null && !log.lightFor(today).started && today !in log.doneDays(nowMs)) {
                var finished = log.current.finishedAt[today]
                // The first re-arm after the record appears is "morning finished".
                if (finished == null && nowMs - proved <= 3 * 3_600_000L) {
                    finished = nowMs
                    log.markFinished(today, nowMs)
                }
                nudgeAt = finished?.let { LightRules.nudgeAt(it) }
            }
            if (nudgeAt != null && nudgeAt > nowMs) armExact(AlarmKind.LIGHT_NUDGE, nudgeAt, today) else cancel(AlarmKind.LIGHT_NUDGE)
        }
    }

    /** A real alarm clock: Doze-proof, never deferred, shows the alarm icon. */
    fun armAlarmClock(kind: AlarmKind, atMs: Long, epochDay: Long) {
        val operation = operation(kind, epochDay, 0)
        state.log("arm", "Arming $kind for ${java.time.Instant.ofEpochMilli(atMs).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0)} (exact allowed=${canScheduleExact()})")
        val show = PendingIntent.getActivity(
            context,
            kind.requestCode,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        try {
            if (canScheduleExact()) {
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, show), operation)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation)
                state.log("degraded", "Exact alarms not allowed, using an inexact alarm for $kind")
            }
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation)
            state.log("degraded", "Exact alarm refused for $kind: ${e.message}")
        }
        if (!isArmed(kind)) state.log("error", "$kind was not registered with the system")
    }

    /** The hidden exact alarm that ends a Wake-Up Check's response window, independent of the service and the screen. */
    fun armCheckExpiry(atMs: Long, epochDay: Long) = armExact(AlarmKind.CHECK_EXPIRY, atMs, epochDay)

    /** Public so a test alarm can add its independent second alarm. */
    fun armBackup(kind: AlarmKind, atMs: Long, epochDay: Long) = armExact(kind, atMs, epochDay)

    /**
     * While ringing, a hidden exact alarm sits [RESCUE_AFTER_MS] ahead and every heartbeat pushes it
     * back. If the process is killed and the system does not restart the sticky service, it fires,
     * reconcile() sees the stale heartbeat and the alarm rings again. The phone is awake while
     * ringing, so the while-idle rate limit does not apply.
     */
    fun armRescue(epochDay: Long, nowMs: Long = System.currentTimeMillis()) {
        armExact(AlarmKind.RESCUE, nowMs + RESCUE_AFTER_MS, epochDay)
    }

    private fun armExact(kind: AlarmKind, atMs: Long, epochDay: Long, lead: Int = 0) {
        val operation = operation(kind, epochDay, lead)
        try {
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation)
            }
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation)
        }
    }

    fun cancel(kind: AlarmKind) {
        val pi = PendingIntent.getBroadcast(
            context, kind.requestCode, baseIntent(),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    /** False after a force stop (Android 15 cancels our pending intents) or if the alarm was lost. */
    fun isArmed(kind: AlarmKind): Boolean = PendingIntent.getBroadcast(
        context, kind.requestCode, baseIntent(),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) != null

    fun systemNextAlarmClockMs(): Long? = alarmManager.nextAlarmClock?.triggerTime

    private fun baseIntent() = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE)

    companion object {
        const val RESCUE_AFTER_MS = 120_000L
        const val MAIN_BACKUP_AFTER_MS = 45_000L
        const val TEST_BACKUP_AFTER_MS = 5_000L
    }

    private fun operation(kind: AlarmKind, epochDay: Long, lead: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        kind.requestCode,
        baseIntent()
            .putExtra(AlarmReceiver.EXTRA_KIND, kind.name)
            .putExtra(AlarmReceiver.EXTRA_DAY, epochDay)
            .putExtra(AlarmReceiver.EXTRA_LEAD, lead),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
