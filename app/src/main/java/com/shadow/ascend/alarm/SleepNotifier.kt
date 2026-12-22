package com.shadow.ascend.alarm

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.shadow.ascend.R
import com.shadow.ascend.container
import com.shadow.ascend.data.SleepLogStore
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.SleepOpportunity
import com.shadow.ascend.ui.MainActivity
import java.time.ZoneId

/** Notification only. Posts the caffeine and morning light reminders; never touches the alarm engine. */
object SleepNotifier {
    private fun open(context: Context) = PendingIntent.getActivity(
        context, 10, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun caffeine(context: Context, s: AppSettings, hours: Int) {
        if (!s.sleep.caffeineReminder) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val h = if (hours in 6..10) hours else s.sleep.safeCaffeineHours
        val n = NotificationCompat.Builder(context, Notifications.CH_SLEEP)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle("Last caffeine")
            .setContentText(
                "Caffeine $h hours before bed is your cut-off. In one study, caffeine 6 hours before bed cut sleep by over an hour, " +
                    "and people did not notice. 8 hours leaves a buffer.",
            )
            .setStyle(NotificationCompat.BigTextStyle())
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open(context))
            .build()
        runCatching { nm.notify(Notifications.ID_CAFFEINE, n) }
    }

    fun lightNudge(context: Context, s: AppSettings, epochDay: Long) {
        if (!s.sleep.lightReminder) return
        val log = SleepLogStore.get(context)
        val now = System.currentTimeMillis()
        if (log.lightFor(epochDay).started || epochDay in log.doneDays(now)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(context, Notifications.CH_SLEEP)
            .setSmallIcon(R.drawable.ic_stat_ascend)
            .setContentTitle("Morning light")
            .setContentText("30 minutes of bright light now moves your body clock earlier. Open Ascend to start the timer.")
            .setStyle(NotificationCompat.BigTextStyle())
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open(context))
            .build()
        runCatching { nm.notify(Notifications.ID_LIGHT, n) }
    }
}

/** The "Lights out" action on the 15 minute bedtime notification. */
class SleepActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_LIGHTS_OUT) return
        val c = context.container
        val now = System.currentTimeMillis()
        val day = SleepOpportunity.wakeDayFor(c.state.armed.value?.epochDay, now, ZoneId.systemDefault())
        SleepLogStore.get(context).logLightsOut(day, now)
        context.getSystemService(NotificationManager::class.java)?.cancel(Notifications.ID_BEDTIME)
    }

    companion object {
        const val ACTION_LIGHTS_OUT = "com.shadow.ascend.action.LIGHTS_OUT"
    }
}
