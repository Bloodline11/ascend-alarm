package com.shadow.ascend.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.shadow.ascend.container
import java.util.TimeZone

/**
 * Re-arms after boot (including before first unlock), app update, clock or time zone changes and
 * exact-alarm permission changes. Alarms are stored as wall-clock time, so recomputing is enough.
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in HANDLED) return
        if (action == Intent.ACTION_TIMEZONE_CHANGED) TimeZone.setDefault(null)
        val c = context.container
        val name = action.substringAfterLast('.')
        c.state.log("system", name)
        c.wakeFlow.reconcile(name)
        if (action != Intent.ACTION_LOCKED_BOOT_COMPLETED && c.isUnlocked()) SelfHealWorker.enqueue(context)
    }

    private companion object {
        val HANDLED = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON",
        )
    }
}
