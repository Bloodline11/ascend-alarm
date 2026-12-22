package com.shadow.ascend

import android.app.Application
import android.content.Context
import android.os.UserManager
import com.shadow.ascend.alarm.AlarmScheduler
import com.shadow.ascend.alarm.Notifications
import com.shadow.ascend.alarm.SelfHealWorker
import com.shadow.ascend.alarm.WakeFlow
import com.shadow.ascend.data.EngineStateStore
import com.shadow.ascend.data.HistoryRepository
import com.shadow.ascend.data.SettingsStore
import com.shadow.ascend.data.db.AscendDatabase
import com.shadow.ascend.reliability.ReliabilityChecker

/**
 * Manual DI. Everything the engine touches is device-protected and safe before first unlock;
 * Room and WorkManager are lazy and only used once the user is unlocked.
 */
class AppContainer(private val context: Context) {
    val appContext: Context get() = context

    val settings = SettingsStore(context)
    val state = EngineStateStore(context)
    val scheduler = AlarmScheduler(context, settings, state)
    val wakeFlow = WakeFlow(context, settings, state, scheduler)

    val database: AscendDatabase by lazy { AscendDatabase.create(context) }
    val history: HistoryRepository by lazy { HistoryRepository({ database }, state) }
    val reliability: ReliabilityChecker by lazy { ReliabilityChecker(context, settings, state, scheduler) }

    fun isUnlocked(): Boolean = context.getSystemService(UserManager::class.java)?.isUserUnlocked ?: true
}

class AscendApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
        if (container.isUnlocked()) SelfHealWorker.enqueue(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as AscendApp).container
