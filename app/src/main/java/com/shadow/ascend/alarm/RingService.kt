package com.shadow.ascend.alarm

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.ContextCompat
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
    private enum class Mode { NONE, PRE, RING, CHECK, WATCH }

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
    private var silentTicks = 0
    private var shutdownReceiver: BroadcastReceiver? = null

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

    val isPlayingAlarm: Boolean get() = mode == Mode.RING && player.isAudible
    /** True when the ring service is gone or only watching (WATCH mode keeps the morning guarded but silent). */
    val isSounding: Boolean get() = player.isAudible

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
        if (action == ACTION_STOP_PRE) c.wakeFlow.preAlarmEnded("stopped from the notification")
        val session = c.state.session.value
        val target = when {
            session?.phase == RingPhase.RINGING -> Mode.RING
            session?.phase == RingPhase.WAKE_CHECK_ACTIVE -> Mode.CHECK
            session?.phase == RingPhase.PRE_RINGING -> Mode.PRE
            session != null && !session.isTest && (session.phase == RingPhase.SNOOZED || session.phase == RingPhase.WAKE_CHECK_PENDING) -> Mode.WATCH
            else -> Mode.NONE
        }
        c.state.log("service", "Service refresh: $target (action=${action ?: "none"})")
        goForeground(notificationFor(target, session))
        when (target) {
            Mode.RING -> enterRing(session!!)
            Mode.CHECK -> enterCheck(session!!)
            Mode.PRE -> enterPre(session!!)
            Mode.WATCH -> enterWatch(session!!)
            Mode.NONE -> shutdown()
        }
        if (target != Mode.NONE) watchForShutdown() else unwatchShutdown()
    }

    /**
     * While a morning is active the phone being switched off or restarted is recorded at once (synchronously), so the next boot rings
     * immediately. An app cannot block the power menu; this is the most software can do.
     */
    private fun watchForShutdown() {
        if (shutdownReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val at = System.currentTimeMillis()
                c.state.shutdownMidMorningAtMs = at
                c.state.log("shutdown", "Phone shut down mid-morning at ${java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0)} (${intent.action})")
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SHUTDOWN)
            addAction("android.intent.action.REBOOT")
        }
        runCatching { ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED) }
            .onSuccess { shutdownReceiver = receiver }
            .onFailure { c.state.log("error", "Could not watch for shutdown: ${it.javaClass.simpleName}") }
    }

    private fun unwatchShutdown() {
        shutdownReceiver?.let { runCatching { unregisterReceiver(it) } }
        shutdownReceiver = null
    }

    private fun notificationFor(target: Mode, session: RingSession?): Notification = when (target) {
        Mode.RING -> Notifications.ring(this, session?.wakeCheckMissed == true)
        Mode.CHECK -> Notifications.wakeCheck(this, c.settings.current.alarm.checkWindowSeconds)
        Mode.PRE -> Notifications.preAlarm(
            this,
            (session?.scheduledAtMs ?: c.state.armed.value?.triggerAtMs)?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime() },
        )
        Mode.WATCH -> Notifications.morningWatch(
            this,
            session?.nextAtMs?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime() },
            session?.phase == RingPhase.SNOOZED,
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
        // Loud until he presses Start; quiet only while he makes real progress (see TaskVolumeGovernor).
        RingController.beginTask(quietOnFirstStart = !session.wakeCheckMissed && !session.killed, limitMs = cfg.taskLimitMs(heavy = false))
        silentTicks = 0
        playRing(session, startVolume = 0.5f, rampMs = cfg.safeRampSeconds * 1000L)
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

    private fun playRing(session: RingSession, startVolume: Float, rampMs: Long) {
        val cfg = c.settings.current.alarm
        player.start(
            sources = Sounds.main(this, cfg, session.epochDay),
            startVolume = startVolume,
            endVolume = 1f,
            rampMillis = rampMs,
            boostStream = true,
            loudnessBoost = Tones.boostEnabled(cfg),
            loopFromMs = Tones.chosen(cfg)?.loopFromMs ?: 0L,
        )
    }

    private fun enterCheck(session: RingSession) {
        val key = "check:${session.id}:${session.wakeChecksPassed}"
        if (mode == Mode.CHECK && modeKey == key) return
        stopOutputs()
        mode = Mode.CHECK
        modeKey = key
        // The watchdog and the heartbeat start first and whatever happens below, so a failure starting the sound can never leave a check without its expiry.
        handler.post(checkWatchdog)
        handler.post(heartbeat)
        try {
            acquireWakeLock()
            val cfg = c.settings.current.alarm
            // Quiet first, so a re-ring does not blast him while he is already up. If the check is not answered
            // within the quiet period it goes to full volume. The clock is the persisted start of the check, so a
            // restarted service never gets a second quiet period. With the setting off it is full as before:
            // the chosen alarm tone, clear from the start, full by 15 s.
            RingController.beginTask(quietOnFirstStart = false, limitMs = cfg.taskLimitMs(heavy = true))
            silentTicks = 0
            val quietMs = WakeCheckRules.quietMs(cfg.quietWakeCheck, cfg.checkWindowSeconds)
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
        } catch (t: Throwable) {
            c.state.log("error", "Wake-Up Check start threw ${t.javaClass.simpleName}: ${t.message}; the check still runs and expires")
        }
        lastLaunchAt = 0L
        solveDucked = false
        handler.post(duckWatch)
        launchRingScreen()
    }

    private fun enterPre(session: RingSession) {
        if (mode == Mode.PRE && modeKey == "pre:${session.id}") return
        stopOutputs()
        mode = Mode.PRE
        modeKey = "pre:${session.id}"
        acquireWakeLock()
        val cfg = c.settings.current.alarm
        RingController.beginTask(quietOnFirstStart = false, limitMs = cfg.taskLimitMs(heavy = true))
        player.start(Sounds.gentle(this), 0.05f, 0.35f, 60_000L, boostStream = false)
        lastLaunchAt = 0L
        launchRingScreen()
        solveDucked = false
        handler.post(duckWatch)
        handler.post(heartbeat)
        // Not answered with proof: the soft tone ends and the main alarm rings at its normal time.
        handler.postDelayed({
            if (mode == Mode.PRE) {
                c.wakeFlow.preAlarmEnded("not answered")
                refresh(null)
            }
        }, PRE_ALARM_MS)
    }

    /** A snooze or a pending check: silent, but the service stays up so a shutdown is noticed and the morning is not forgotten. */
    private fun enterWatch(session: RingSession) {
        val key = "watch:${session.id}:${session.phase}:${session.wakeChecksPassed}"
        if (mode == Mode.WATCH && modeKey == key) return
        stopOutputs()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        mode = Mode.WATCH
        modeKey = key
        handler.post(heartbeat)
    }

    /** Every second: ends the check when its window runs out, and brings the screen back if he left it. */
    private val checkWatchdog = object : Runnable {
        override fun run() {
            if (mode != Mode.CHECK) return
            try {
                if (c.wakeFlow.wakeCheckExpired()) {
                    c.wakeFlow.missWakeCheck()
                    return
                }
                tick()
            } catch (t: Throwable) {
                c.state.log("error", "Check watchdog tick threw ${t.javaClass.simpleName}: ${t.message}")
            }
            // Always the next tick, whatever this one did: the expiry must never depend on a tick that worked.
            if (mode == Mode.CHECK) handler.postDelayed(this, 1_000L)
        }

        private fun tick() {
            guardAudio {
                c.state.session.value?.let {
                    c.state.log("player", "Check sound had stopped, restarting it")
                    val cfg = c.settings.current.alarm
                    player.start(Sounds.main(this@RingService, cfg, it.epochDay), 1f, 1f, 1_000L, boostStream = true, loudnessBoost = Tones.boostEnabled(cfg), loopFromMs = Tones.chosen(cfg)?.loopFromMs ?: 0L)
                }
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
            guardAudio { c.state.session.value?.let { playRing(it, startVolume = 1f, rampMs = 1_000L) } }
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
            if (mode != Mode.RING && mode != Mode.CHECK && mode != Mode.PRE) return
            updateDuck()
            handler.postDelayed(this, DUCK_WATCH_MS)
        }
    }

    /** If the player object exists but nothing is audible for two checks in a row (a silent decoder error), start the sound again. */
    private fun guardAudio(restart: () -> Unit) {
        if (player.isAudible) {
            silentTicks = 0
            return
        }
        silentTicks++
        if (silentTicks >= 2) {
            silentTicks = 0
            c.state.log("error", "Alarm sound was not audible, restarting it")
            runCatching { restart() }
        }
    }

    private fun updateDuck() {
        if (mode != Mode.RING && mode != Mode.CHECK && mode != Mode.PRE) return
        val cfg = c.settings.current.alarm
        // Leaving the task (screen off, another window, background) puts the alarm back to full straight away.
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive != false
        if (RingController.taskStarted && (!RingController.activityVisible || !RingController.windowFocused || !interactive)) {
            RingController.taskLeave()
        }
        val quiet = RingController.taskQuiet()
        val factor = if (quiet) cfg.solveVolume.factor else 1f
        player.setDuckFactor(factor)
        val nowDucked = factor < 1f
        if (nowDucked != solveDucked) {
            solveDucked = nowDucked
            c.state.log("player", if (nowDucked) "Task under way: alarm lowered to ${cfg.solveVolume.label}" else "Task stalled, left or not started: alarm back to full (${RingController.taskState})")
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
            RingPhase.PRE_RINGING -> Mode.PRE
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
        unwatchShutdown()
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
        unwatchShutdown()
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
        private const val PRE_ALARM_MS = 180_000L
        private const val WAKE_LOCK_MS = 65 * 60_000L
    }
}
