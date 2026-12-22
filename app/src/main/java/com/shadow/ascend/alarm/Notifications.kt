package com.shadow.ascend.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import com.shadow.ascend.container
import androidx.core.app.NotificationCompat
import com.shadow.ascend.R
import com.shadow.ascend.ui.MainActivity
import com.shadow.ascend.ui.ring.RingActivity
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object Notifications {
    const val CH_RING = "ascend_ring"
    const val CH_CHECK = "ascend_wake_check"
    const val CH_PRE = "ascend_pre_alarm2"
    const val CH_BEDTIME = "ascend_bedtime"
    const val CH_STATUS = "ascend_status"
    const val CH_SLEEP = "ascend_sleep_science"

    /** Backup channel: the system itself plays an alarm-stream sound and vibrates, with no help from our service. */
    const val CH_BACKUP = "ascend_alarm_backup"

    const val ID_SERVICE = 1
    const val ID_BEDTIME = 2
    const val ID_FALLBACK = 3
    const val ID_CAFFEINE = 7
    const val ID_LIGHT = 8

    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        fun silent(id: String, name: String, importance: Int, description: String) =
            NotificationChannel(id, name, importance).apply {
                this.description = description
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            }
        nm.createNotificationChannels(
            listOf(
                silent(CH_RING, "Alarm ringing", NotificationManager.IMPORTANCE_HIGH, "Shows the alarm screen. Sound comes from the app."),
                silent(CH_CHECK, "Wake-Up Check", NotificationManager.IMPORTANCE_HIGH, "Asks you to confirm you are still awake."),
                silent(CH_PRE, "Pre-alarm", NotificationManager.IMPORTANCE_HIGH, "Gentle tone before the main alarm."),
                NotificationChannel(CH_BEDTIME, "Bedtime reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When to go to bed for tomorrow's wake time."
                },
                NotificationChannel(CH_SLEEP, "Sleep science", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Morning light and caffeine cut-off reminders."
                },
                backupChannel(),
                silent(CH_STATUS, "Status", NotificationManager.IMPORTANCE_LOW, "Background status."),
            ),
        )
    }

    private fun backupChannel() = NotificationChannel(CH_BACKUP, "Alarm backup", NotificationManager.IMPORTANCE_HIGH).apply {
        description = "Only used if the ringing service cannot start. The system plays the alarm sound itself."
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        setSound(
            sound,
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        enableVibration(true)
        vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 1200)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        setBypassDnd(true)
    }

    private fun ringScreen(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 1, RingActivity.intent(context),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun serviceAction(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getForegroundService(
        context, code, Intent(context, RingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Swipe-away re-post goes through a broadcast, not getForegroundService: a delete intent that
     * starts a service the system then refuses to promote would crash with "did not call startForeground".
     */
    private fun repost(context: Context, code: Int): PendingIntent = PendingIntent.getBroadcast(
        context, code, Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_REPOST),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** No dismiss or snooze actions: the only way out is the mission. Swiping it away re-posts it. */
    fun ring(context: Context, fellBackAsleep: Boolean): Notification {
        val screen = ringScreen(context)
        return NotificationCompat.Builder(context, CH_RING)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle(if (fellBackAsleep) "You missed the Wake-Up Check" else "Time to rise")
            .setContentText("Finish your mission to stop the alarm")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .setDeleteIntent(repost(context, 2))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** Opens the ring screen. Nothing on this notification can pass the check: only the proof in the app can. */
    fun wakeCheck(context: Context, secondsToRespond: Int): Notification = NotificationCompat.Builder(context, CH_CHECK)
        .setSmallIcon(R.drawable.ic_stat_ascend)
        .setContentTitle("Wake-Up Check")
        .setContentText("Open it and prove you are up within ${secondsToRespond / 60} min ${secondsToRespond % 60} s, or the full alarm rings")
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .setContentIntent(ringScreen(context))
        .setFullScreenIntent(ringScreen(context), true)
        .setDeleteIntent(repost(context, 4))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    /** The soft wake. "I'm up" lives on the ring screen and needs awake proof; the notification cannot pass it. */
    fun preAlarm(context: Context, ringsAt: LocalTime? = null): Notification {
        val at = ringsAt?.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        val screen = ringScreen(context)
        return NotificationCompat.Builder(context, CH_PRE)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle(if (at != null) "Soft wake. Your alarm rings at $at" else "Soft wake. Your alarm rings soon")
            .setContentText("Open it and prove you are up to skip the quiz. This is not your alarm yet.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(0, "Stop soft tone", serviceAction(context, RingService.ACTION_STOP_PRE, 5))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** Silent, between a snooze or checks. Shows when the next one is due. Opening it does not pass anything. */
    fun morningWatch(context: Context, nextAt: LocalTime?, snoozed: Boolean): Notification {
        val at = nextAt?.format(hhmm)
        return NotificationCompat.Builder(context, CH_STATUS)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle(if (snoozed) "Snoozed" else "Stay up")
            .setContentText(
                when {
                    at == null -> "Morning in progress"
                    snoozed -> "Alarm rings again at $at"
                    else -> "Next Wake-Up Check at $at"
                },
            )
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(ringScreen(context))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun working(context: Context): Notification = NotificationCompat.Builder(context, CH_STATUS)
        .setSmallIcon(R.drawable.ic_stat_ascend)
        .setContentTitle("Ascend")
        .setContentText("Updating alarm")
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    /**
     * High-priority alarm-category notification on [CH_BACKUP]: alarm-stream sound, vibration and a
     * full-screen intent. Insistent, so the sound repeats until it is cancelled or the ring screen takes over.
     */
    fun backupAlarm(context: Context): Notification {
        val screen = ringScreen(context)
        return NotificationCompat.Builder(context, CH_BACKUP)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle("Time to rise")
            .setContentText("Tap to open your alarm")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioManager.STREAM_ALARM)
            .setVibrate(longArrayOf(0, 800, 400, 800, 400, 1200))
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .build()
            .also { it.flags = it.flags or Notification.FLAG_INSISTENT }
    }

    /** Used when the ringing service could not start or is not making sound. Returns whether it was posted. */
    fun postRingFallback(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val posted = runCatching { nm.notify(ID_FALLBACK, backupAlarm(context)) }.isSuccess
        runCatching {
            val state = context.applicationContext.container.state
            if (!posted) {
                state.log("error", "Backup alarm notification could not be posted")
            } else if (!nm.areNotificationsEnabled()) {
                state.log("error", "Backup alarm posted but notifications are switched off, so it may be silent")
            } else {
                state.log("fallback", "Backup alarm notification posted (system sound and vibration)")
            }
        }
        return posted
    }

    fun cancelFallback(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID_FALLBACK)
    }

    fun showBedtime(context: Context, leadMinutes: Int, bedtime: LocalTime, wake: LocalTime, sleepNeedMinutes: Int, backupMissing: Boolean = false) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(
            context, 6, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val windDown = leadMinutes > 20
        val backup = if (backupMissing) " Tap to open Ascend once: the backup alarm is not set yet." else ""
        val b = NotificationCompat.Builder(context, CH_BEDTIME)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle(if (windDown) "Wind down" else "Lights out soon")
            .setContentText(
                (if (windDown) "Dim the lights and put screens down. Evening light delays your body clock."
                else "Put the phone on charge across the room, with the volume up.") +
                    " Bed at ${hhmm.format(bedtime)} for ${hhmm.format(wake)}." + backup,
            )
            .setStyle(NotificationCompat.BigTextStyle())
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
        if (!windDown) {
            b.addAction(
                0, "Lights out",
                PendingIntent.getBroadcast(
                    context, 9, Intent(context, SleepActionReceiver::class.java).setAction(SleepActionReceiver.ACTION_LIGHTS_OUT),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        val n = b.build()
        runCatching { nm.notify(ID_BEDTIME, n) }
    }
}
