package com.shadow.ascend.alarm

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.shadow.ascend.container
import com.shadow.ascend.data.RingPhase

/** Process-wide link between the morning state machine, the ringing service and the ring screen. */
object RingController {
    @Volatile
    var service: RingService? = null
        internal set

    val isServiceRunning: Boolean get() = service != null

    @Volatile
    var activityVisible: Boolean = false

    @Volatile
    var lastInteractionAtMs: Long = 0L
        private set

    fun interaction() {
        lastInteractionAtMs = System.currentTimeMillis()
    }

    /** Makes the service match the persisted session (start, switch mode or stop). */
    fun sync(context: Context) {
        val svc = service
        if (svc != null) {
            svc.requestRefresh()
            return
        }
        val phase = context.container.state.session.value?.phase
        if (phase == RingPhase.RINGING || phase == RingPhase.WAKE_CHECK_ACTIVE) start(context, RingService.ACTION_SYNC)
    }

    fun startPreAlarm(context: Context) = start(context, RingService.ACTION_PRE)

    private var handoffLock: PowerManager.WakeLock? = null

    /**
     * AlarmManager only keeps the CPU awake until the receiver's onReceive returns, but the
     * service's onCreate/onStartCommand run later. Without this lock the phone can fall back
     * asleep in between and the alarm never starts. Released once the service holds its own lock.
     */
    @Synchronized
    fun holdHandoffWakeLock(context: Context) {
        val lock = handoffLock ?: context.applicationContext.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Ascend:handoff")
            ?.apply { setReferenceCounted(false) }
            ?: return
        handoffLock = lock
        lock.acquire(HANDOFF_WAKE_LOCK_MS)
    }

    @Synchronized
    fun releaseHandoffWakeLock() {
        handoffLock?.let { if (it.isHeld) it.release() }
    }

    val isHandoffWakeLockHeld: Boolean @Synchronized get() = handoffLock?.isHeld == true

    private const val HANDOFF_WAKE_LOCK_MS = 60_000L

    private fun start(context: Context, action: String) {
        holdHandoffWakeLock(context)
        try {
            ContextCompat.startForegroundService(context, Intent(context, RingService::class.java).setAction(action))
        } catch (e: Exception) {
            // Should not happen from an exact alarm, but if the service cannot start, the
            // full-screen notification still brings up the ring screen, which starts the service.
            context.container.state.log("error", "Ring service failed to start: ${e.javaClass.simpleName}")
            if (action != RingService.ACTION_PRE) Notifications.postRingFallback(context)
        }
    }
}
