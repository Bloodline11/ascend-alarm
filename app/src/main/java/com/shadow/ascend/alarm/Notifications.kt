package com.shadow.ascend.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.shadow.ascend.R
import com.shadow.ascend.ui.MainActivity
import com.shadow.ascend.ui.ring.RingActivity
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object Notifications {
    const val CH_RING = "ascend_ring"
    const val CH_CHECK = "ascend_wake_check"
    const val CH_PRE = "ascend_pre_alarm"
    const val CH_BEDTIME = "ascend_bedtime"
    const val CH_STATUS = "ascend_status"

    const val ID_SERVICE = 1
    const val ID_BEDTIME = 2
    const val ID_FALLBACK = 3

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
                silent(CH_PRE, "Pre-alarm", NotificationManager.IMPORTANCE_DEFAULT, "Gentle tone before the main alarm."),
                NotificationChannel(CH_BEDTIME, "Bedtime reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When to go to bed for tomorrow's wake time."
                },
                silent(CH_STATUS, "Status", NotificationManager.IMPORTANCE_LOW, "Background status."),
            ),
        )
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

    fun wakeCheck(context: Context, secondsToRespond: Int): Notification {
        val awake = PendingIntent.getBroadcast(
            context, 3, Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_AWAKE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CH_CHECK)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle("Wake-Up Check")
            .setContentText("Tap within $secondsToRespond seconds or the alarm starts again")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(awake)
            .setFullScreenIntent(ringScreen(context), true)
            .addAction(0, "I'm awake", awake)
            .setDeleteIntent(repost(context, 4))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun preAlarm(context: Context): Notification = NotificationCompat.Builder(context, CH_PRE)
        .setSmallIcon(R.drawable.ic_stat_ascend)
        .setContentTitle("Pre-alarm")
        .setContentText("Gentle start. Your main alarm follows soon.")
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .addAction(0, "Stop pre-alarm", serviceAction(context, RingService.ACTION_STOP_PRE, 5))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    fun working(context: Context): Notification = NotificationCompat.Builder(context, CH_STATUS)
        .setSmallIcon(R.drawable.ic_stat_ascend)
        .setContentTitle("Ascend")
        .setContentText("Updating alarm")
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    /** Used only if the ringing service could not start: the full-screen intent still opens the ring screen. */
    fun postRingFallback(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.notify(ID_FALLBACK, ring(context, fellBackAsleep = false)) }
    }

    fun cancelFallback(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID_FALLBACK)
    }

    fun showBedtime(context: Context, leadMinutes: Int, bedtime: LocalTime, wake: LocalTime, sleepNeedMinutes: Int) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(
            context, 6, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val need = "${sleepNeedMinutes / 60}h ${sleepNeedMinutes % 60}m"
        val n = NotificationCompat.Builder(context, CH_BEDTIME)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle(if (leadMinutes <= 20) "Bed in $leadMinutes minutes" else "Wind down: bed at ${hhmm.format(bedtime)}")
            .setContentText("Bed at ${hhmm.format(bedtime)} gives you $need before ${hhmm.format(wake)}. Dim the lights.")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(ID_BEDTIME, n) }
    }
}
