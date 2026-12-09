package com.shadow.ascend.alarm

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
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
        service?.onInteraction()
    }

    /** Makes the service match the persisted session (start, switch mode or stop). */
    fun sync(context: Context) {
        val svc = service
        if (svc != null) {
            svc.requestRefresh()
            if (context.container.state.session.value?.phase == RingPhase.RINGING) scheduleRingCheck(context)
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
        val log = context.container.state
        holdHandoffWakeLock(context)
        try {
            ContextCompat.startForegroundService(context, Intent(context, RingService::class.java).setAction(action))
            log.log("service", "Ring service start requested ($action)")
        } catch (e: Throwable) {
            // ForegroundServiceStartNotAllowedException and friends: the system itself must still make noise.
            log.log("error", "Ring service failed to start: ${e.javaClass.simpleName} ${e.message}")
            if (action != RingService.ACTION_PRE) Notifications.postRingFallback(context)
        }
        if (action != RingService.ACTION_PRE) scheduleRingCheck(context)
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** A few seconds after a ring starts, make sure it is really making sound; if not, the backup alarm posts. */
    fun scheduleRingCheck(context: Context, delayMs: Long = RING_CHECK_MS) {
        val app = context.applicationContext
        mainHandler.postDelayed({ checkRinging(app) }, delayMs)
    }

    /** Returns true if no session needs sound or the service is playing; otherwise posts the backup alarm. */
    fun checkRinging(context: Context): Boolean {
        val c = context.container
        val phase = c.state.session.value?.phase
        if (phase != RingPhase.RINGING && phase != RingPhase.WAKE_CHECK_ACTIVE) return true
        val svc = service
        val ok = svc != null && (phase != RingPhase.RINGING || svc.isPlayingAlarm)
        if (ok) return true
        c.state.log("error", "Alarm is not making sound after start (service=${svc != null}), posting the backup alarm")
        Notifications.postRingFallback(context)
        return false
    }

    private const val RING_CHECK_MS = 8_000L
}
