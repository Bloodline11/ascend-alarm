package com.shadow.ascend.alarm

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shadow.ascend.container
import com.shadow.ascend.data.AlarmKind
import java.util.concurrent.TimeUnit

/** Daily check that the alarm really is armed with the system; re-arms and logs if not. */
class SelfHealWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val expected = c.state.armed.value
        val missing = expected != null &&
            (!c.scheduler.isArmed(AlarmKind.MAIN) || c.scheduler.systemNextAlarmClockMs() == null)
        c.wakeFlow.reconcile("self-heal")
        if (missing) c.state.log("heal", "Alarm was missing from the system and has been re-armed")
        runCatching { c.history.flushPending() }
        return Result.success()
    }

    companion object {
        private const val NAME = "ascend_self_heal"

        fun enqueue(context: Context) {
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<SelfHealWorker>(1, TimeUnit.DAYS).build(),
                )
            }
        }
    }
}
