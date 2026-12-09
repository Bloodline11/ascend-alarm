package com.shadow.ascend.alarm

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.shadow.ascend.AppContainer
import com.shadow.ascend.container
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.domain.VibrationPattern
import com.shadow.ascend.domain.VibrationPatterns
import com.shadow.ascend.domain.WakeCheckRules
import com.shadow.ascend.ui.ring.RingActivity

/**
 * Foreground service that owns the sound, vibration and wake lock. It follows the persisted
 * session: RINGING -> full alarm, WAKE_CHECK_ACTIVE -> gentle check with a deadline, otherwise
 * it stops. Audio lives here, not in the activity, so locking the phone mid-mission keeps ringing.
 *
 * Type: systemExempted on Android 14+ (allowed because we hold USE_EXACT_ALARM; no time limit,
 * not blocked from boot), mediaPlayback below that or if systemExempted is refused.
 */
class RingService : Service() {
    private enum class Mode { NONE, PRE, RING, CHECK }

    private lateinit var c: AppContainer
    private lateinit var player: AlarmPlayer
    private lateinit var vibrator: AlarmVibrator
    private val handler = Handler(Looper.getMainLooper())
    private var mode = Mode.NONE
    private var modeKey: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var ringStartedAt = 0L
    private var lastLaunchAt = 0L
    private var lastHeartbeatAt = 0L
    /** Wake-Up Check starts quiet and goes to full volume at [checkLoudAt] if it was not answered. */
    private var checkIsQuiet = false
    private var checkLoudAt = 0L
    private var solveDucked = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        c = applicationContext.container
        player = AlarmPlayer(this) { type, msg -> c.state.log(type, msg) }
        vibrator = AlarmVibrator(this)
        RingController.service = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A start that arrives after shutdown() but before onDestroy() reuses this instance.
        RingController.service = this
        refresh(intent?.action)
        return START_STICKY
    }

    fun requestRefresh(repost: Boolean = false) {
        val action = if (repost) ACTION_REPOST else null
        if (Looper.myLooper() == Looper.getMainLooper()) refresh(action) else handler.post { refresh(action) }
    }

    /** The foreground type actually in use (API 29+), for diagnostics and tests. */
    val activeForegroundType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) foregroundServiceType else 0

    val isPlayingAlarm: Boolean get() = mode == Mode.RING && player.isPlaying

    /** Decide what to do from the persisted session, always entering the foreground first. */
    fun refresh(action: String?) {
        try {
            refreshInner(action)
        } catch (t: Throwable) {
            c.state.log("error", "Ring service refresh threw ${t.javaClass.simpleName}: ${t.message}")
            val phase = c.state.session.value?.phase
            if (phase == RingPhase.RINGING || phase == RingPhase.WAKE_CHECK_ACTIVE) Notifications.postRingFallback(this)
        }
    }

    private fun refreshInner(action: String?) {
        val session = c.state.session.value
        val target = when {
            session?.phase == RingPhase.RINGING -> Mode.RING
            session?.phase == RingPhase.WAKE_CHECK_ACTIVE -> Mode.CHECK
            action == ACTION_STOP_PRE -> Mode.NONE
            action == ACTION_PRE && session == null -> Mode.PRE
            mode == Mode.PRE && session == null -> Mode.PRE
            else -> Mode.NONE
        }
        c.state.log("service", "Service refresh: $target (action=${action ?: "none"})")
        goForeground(notificationFor(target, session))
        when (target) {
            Mode.RING -> enterRing(session!!)
            Mode.CHECK -> enterCheck(session!!)
            Mode.PRE -> enterPre()
            Mode.NONE -> shutdown()
        }
    }

    private fun notificationFor(target: Mode, session: RingSession?): Notification = when (target) {
        Mode.RING -> Notifications.ring(this, session?.wakeCheckMissed == true)
        Mode.CHECK -> Notifications.wakeCheck(this, c.settings.current.alarm.wakeCheckResponseSeconds)
        Mode.PRE -> Notifications.preAlarm(
            this,
            c.state.armed.value?.let { java.time.Instant.ofEpochMilli(it.triggerAtMs).atZone(java.time.ZoneId.systemDefault()).toLocalTime() },
        )
        Mode.NONE -> Notifications.working(this)
    }

    private fun foregroundType(): Int = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && c.scheduler.canScheduleExact() ->
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        else -> 0
    }

    private fun goForeground(notification: Notification) {
        val type = foregroundType()
        try {
            ServiceCompat.startForeground(this, Notifications.ID_SERVICE, notification, type)
            c.state.log("service", "startForeground ok (type $type)")
        } catch (e: Exception) {
            c.state.log("error", "startForeground($type) failed: ${e.javaClass.simpleName} ${e.message}")
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this, Notifications.ID_SERVICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    startForeground(Notifications.ID_SERVICE, notification)
                }
            } catch (e2: Exception) {
                c.state.log("error", "Foreground fallback failed: ${e2.javaClass.simpleName} ${e2.message}")
                Notifications.postRingFallback(this)
            }
        }
    }

    private fun enterRing(session: RingSession) {
        Notifications.cancelFallback(this)
        val key = "ring:${session.id}:${session.ringSeq}"
        if (mode == Mode.RING && modeKey == key) return
        stopOutputs()
        mode = Mode.RING
        modeKey = key
        acquireWakeLock()
        val cfg = c.settings.current.alarm
        ringStartedAt = System.currentTimeMillis()
        lastLaunchAt = 0L
        player.start(
            sources = Sounds.main(this, cfg, session.epochDay),
            startVolume = 0.5f,
            endVolume = 1f,
            rampMillis = cfg.safeRampSeconds * 1000L,
            boostStream = true,
            loudnessBoost = Tones.boostEnabled(cfg),
            loopFromMs = Tones.chosen(cfg)?.loopFromMs ?: 0L,
        )
        c.state.log("player", "Ring started (tone=${Tones.chosen(cfg)?.id ?: "custom"}, playing=${player.isPlaying})")
        if (!player.isPlaying) Notifications.postRingFallback(this)
        vibrator.start(cfg.vibration, VibrationPatterns.escalationLevel(0, cfg.safeRampSeconds * 1000L))
        launchRingScreen()
        handler.post(ringWatchdog)
        solveDucked = false
        handler.post(duckWatch)
        val autoStopAt = session.phaseStartedAtMs + cfg.autoStopMinutes.coerceIn(5, 60) * 60_000L
        handler.postDelayed({ c.wakeFlow.autoStop() }, (autoStopAt - System.currentTimeMillis()).coerceAtLeast(1_000L))
    }

    private fun enterCheck(session: RingSession) {
        val key = "check:${session.id}:${session.wakeChecksPassed}"
        if (mode == Mode.CHECK && modeKey == key) return
        stopOutputs()
        mode = Mode.CHECK
        modeKey = key
        acquireWakeLock()
        val cfg = c.settings.current.alarm
        // Quiet first, so a re-ring does not blast him while he is already up. If the check is not answered
        // within the quiet period it goes to full volume. The clock is the persisted start of the check, so a
        // restarted service never gets a second quiet period. With the setting off it is full as before:
        // the chosen alarm tone, clear from the start, full by 15 s.
        val quietMs = WakeCheckRules.quietMs(cfg.quietWakeCheck, cfg.wakeCheckResponseSeconds)
        checkLoudAt = session.phaseStartedAtMs + quietMs
        checkIsQuiet = quietMs > 0 && System.currentTimeMillis() < checkLoudAt
        player.start(
            sources = Sounds.main(this, cfg, session.epochDay),
            startVolume = if (checkIsQuiet) CHECK_QUIET_VOLUME else 0.6f,
            endVolume = if (checkIsQuiet) CHECK_QUIET_VOLUME else 1f,
            rampMillis = if (checkIsQuiet) 1_000L else 15_000L,
            boostStream = true,
            loudnessBoost = Tones.boostEnabled(cfg),
            loopFromMs = Tones.chosen(cfg)?.loopFromMs ?: 0L,
        )
        vibrator.start(
            if (cfg.vibration == VibrationPattern.OFF) VibrationPattern.PULSE else cfg.vibration,
            if (checkIsQuiet) CHECK_QUIET_VIBRATION else 0.9f,
        )
        if (checkIsQuiet) c.state.log("player", "Wake-Up Check started quiet, full volume in ${(checkLoudAt - System.currentTimeMillis()) / 1000} s")
        lastLaunchAt = 0L
        handler.post(checkWatchdog)
        handler.post(heartbeat)
        launchRingScreen()
    }

    private fun enterPre() {
        if (mode == Mode.PRE) return
        stopOutputs()
        mode = Mode.PRE
        modeKey = "pre"
        acquireWakeLock()
        player.start(Sounds.gentle(this), 0.05f, 0.35f, 60_000L, boostStream = false)
        handler.postDelayed({ if (mode == Mode.PRE) shutdown() }, PRE_ALARM_MS)
    }

    /** Every second: ends the check when its window runs out, and brings the screen back if he left it. */
    private val checkWatchdog = object : Runnable {
        override fun run() {
            if (mode != Mode.CHECK) return
            if (c.wakeFlow.wakeCheckExpired()) {
                c.wakeFlow.missWakeCheck()
                return
            }
            if (checkIsQuiet && System.currentTimeMillis() >= checkLoudAt) {
                checkIsQuiet = false
                player.rampTo(1f, 3_000L)
                vibrator.setLevel(0.9f)
                c.state.log("player", "Wake-Up Check not answered in time: alarm to full volume")
            }
            if (!RingController.activityVisible && System.currentTimeMillis() - lastLaunchAt > 8_000L) {
                launchRingScreen()
                repostNotification()
            }
            handler.postDelayed(this, 1_000L)
        }
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            c.wakeFlow.heartbeat()
            handler.postDelayed(this, 30_000L)
        }
    }

    /** Every few seconds: heartbeat, vibration escalation, ducking during the mission, relaunch the screen if he left it. */
    private val ringWatchdog = object : Runnable {
        override fun run() {
            if (mode != Mode.RING) return
            val now = System.currentTimeMillis()
            if (now - lastHeartbeatAt >= 30_000L) {
                lastHeartbeatAt = now
                c.wakeFlow.heartbeat()
            }
            val cfg = c.settings.current.alarm
            vibrator.setLevel(VibrationPatterns.escalationLevel(now - ringStartedAt, cfg.safeRampSeconds * 2000L))
            if (!RingController.activityVisible && now - lastLaunchAt > RELAUNCH_MS) {
                launchRingScreen()
                repostNotification()
            }
            handler.postDelayed(this, WATCHDOG_MS)
        }
    }

    /** Twice a second: lowers the alarm while he is solving, back to full when he stops touching the screen. */
    private val duckWatch = object : Runnable {
        override fun run() {
            if (mode != Mode.RING) return
            updateDuck()
            handler.postDelayed(this, DUCK_WATCH_MS)
        }
    }

    private fun updateDuck() {
        if (mode != Mode.RING) return
        val cfg = c.settings.current.alarm
        val interacting = RingController.activityVisible &&
            System.currentTimeMillis() - RingController.lastInteractionAtMs < WakeCheckRules.SOLVE_IDLE_MS
        val factor = if (interacting) cfg.solveVolume.factor else 1f
        player.setDuckFactor(factor)
        val nowDucked = factor < 1f
        if (nowDucked != solveDucked) {
            solveDucked = nowDucked
            c.state.log("player", if (nowDucked) "Solving: alarm lowered to ${cfg.solveVolume.label}" else "Stopped solving: alarm back to full")
        }
    }

    /** Called on every touch during the mission so the volume drops straight away, not at the next poll. */
    fun onInteraction() {
        if (Looper.myLooper() == Looper.getMainLooper()) updateDuck() else handler.post { updateDuck() }
    }

    private fun launchRingScreen() {
        val first = lastLaunchAt == 0L
        lastLaunchAt = System.currentTimeMillis()
        try {
            startActivity(RingActivity.intent(this))
            if (first) c.state.log("screen", "Ring screen launch requested")
        } catch (e: Exception) {
            // Background activity starts can be blocked; the full-screen intent covers that case.
            if (first) c.state.log("error", "Ring screen launch blocked: ${e.javaClass.simpleName}")
        }
    }

    private fun repostNotification() {
        val session = c.state.session.value
        val target = when (session?.phase) {
            RingPhase.RINGING -> Mode.RING
            RingPhase.WAKE_CHECK_ACTIVE -> Mode.CHECK
            else -> mode
        }
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(Notifications.ID_SERVICE, notificationFor(target, session))
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        c.state.log("service", "Wake lock acquired")
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Ascend:ring").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_MS)
        }
        RingController.releaseHandoffWakeLock()
    }

    private fun stopOutputs() {
        handler.removeCallbacksAndMessages(null)
        player.stop()
        vibrator.stop()
    }

    private fun shutdown() {
        stopOutputs()
        mode = Mode.NONE
        modeKey = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        RingController.releaseHandoffWakeLock()
        // Unregister before stopSelf(): a ring that starts before onDestroy runs must start a
        // fresh service instead of refreshing this one, which is about to be destroyed.
        if (RingController.service === this) RingController.service = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // After shutdown() the outputs are already stopped. Stopping again would cancel the
        // vibration of a newer instance (Vibrator.cancel is per app, not per service).
        if (mode != Mode.NONE) stopOutputs()
        handler.removeCallbacksAndMessages(null)
        wakeLock?.let { if (it.isHeld) it.release() }
        if (RingController.service === this) RingController.service = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_SYNC = "com.shadow.ascend.ring.SYNC"
        const val ACTION_PRE = "com.shadow.ascend.ring.PRE"
        const val ACTION_STOP_PRE = "com.shadow.ascend.ring.STOP_PRE"
        const val ACTION_REPOST = "com.shadow.ascend.ring.REPOST"

        private const val WATCHDOG_MS = 2_000L
        private const val DUCK_WATCH_MS = 500L
        private const val CHECK_QUIET_VOLUME = 0.2f
        private const val CHECK_QUIET_VIBRATION = 0.4f
        private const val RELAUNCH_MS = 6_000L
        private const val PRE_ALARM_MS = 120_000L
        private const val WAKE_LOCK_MS = 65 * 60_000L
    }
}
