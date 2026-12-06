package com.shadow.ascend.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.shadow.ascend.container
import com.shadow.ascend.data.AlarmKind
import java.time.LocalDate

/** Receives every Ascend alarm and the Wake-Up Check "I'm awake" tap. Direct-boot aware. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = context.container
        when (intent.action) {
            ACTION_FIRE -> {
                val kind = intent.getStringExtra(EXTRA_KIND)
                    ?.let { runCatching { AlarmKind.valueOf(it) }.getOrNull() } ?: return
                val day = intent.getLongExtra(EXTRA_DAY, LocalDate.now().toEpochDay())
                c.state.log("fire", "Alarm received: $kind")
                try {
                    c.wakeFlow.onAlarmFired(kind, day, intent.getIntExtra(EXTRA_LEAD, 0))
                } catch (t: Throwable) {
                    c.state.log("error", "Handling $kind threw ${t.javaClass.simpleName}: ${t.message}")
                    // Whatever broke, a real alarm must still make noise.
                    if (kind == AlarmKind.MAIN || kind == AlarmKind.TEST || kind == AlarmKind.SNOOZE) Notifications.postRingFallback(context)
                }
            }
            ACTION_AWAKE -> c.wakeFlow.passWakeCheck()
            // The user swiped the ringing notification away: put it straight back.
            ACTION_REPOST -> RingController.service?.requestRefresh(repost = true)
        }
    }

    companion object {
        const val ACTION_FIRE = "com.shadow.ascend.action.ALARM"
        const val ACTION_AWAKE = "com.shadow.ascend.action.AWAKE"
        const val ACTION_REPOST = "com.shadow.ascend.action.REPOST"
        const val EXTRA_KIND = "kind"
        const val EXTRA_DAY = "day"
        const val EXTRA_LEAD = "lead"
    }
}
