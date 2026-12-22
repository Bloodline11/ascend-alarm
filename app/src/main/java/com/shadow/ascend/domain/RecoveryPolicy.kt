package com.shadow.ascend.domain

/**
 * What to do with a morning whose ringing service is gone (process killed, OEM task killer,
 * reboot mid-ring, FGS Task Manager "Stop"). A deep sleeper whose alarm was killed is most likely
 * still asleep, so inside the ring window the alarm comes back; the morning still counts as a fail.
 */
object RecoveryPolicy {
    enum class Action { NONE, RESUME, FAIL }

    /** No heartbeat for this long and no live service means the ring was killed. */
    const val KILLED_AFTER_MS = 90_000L

    fun forActiveRing(
        nowMs: Long,
        heartbeatAtMs: Long,
        phaseStartedAtMs: Long,
        serviceRunning: Boolean,
        autoStopMinutes: Int,
        isTest: Boolean = false,
    ): Action {
        if (serviceRunning || nowMs - heartbeatAtMs <= KILLED_AFTER_MS) return Action.NONE
        // The 4 h window, not the 30 min auto-stop: a long gap (phone off, app stopped) must not discard the morning.
        if (isTest) {
            // A test alarm is not a morning: it is only resumed inside the auto-stop window.
            return if (nowMs - phaseStartedAtMs < autoStopMinutes.coerceIn(5, 60) * 60_000L) Action.RESUME else Action.FAIL
        }
        return forUnfinished(nowMs, maxOf(heartbeatAtMs, phaseStartedAtMs))
    }

    /** A morning left unfinished (phone off, app killed) is still rung for up to this long. It is recorded as a fail, never discarded. */
    const val BOOT_WINDOW_MS = 4 * 3_600_000L

    /** Give the system this long to fire a due alarm before reconcile() steps in. */
    const val MISSED_GRACE_MS = 2 * 60_000L

    enum class Missed { NONE, RING, RECORD_FAIL }

    /** The MAIN alarm time [triggerMs] passed with nothing ringing and no morning recorded. */
    fun forMissedMain(nowMs: Long, triggerMs: Long): Missed = when {
        nowMs <= triggerMs + MISSED_GRACE_MS -> Missed.NONE
        nowMs - triggerMs <= BOOT_WINDOW_MS -> Missed.RING
        else -> Missed.RECORD_FAIL
    }

    /**
     * An unfinished morning after a reboot (or any time the service is gone and the system did not bring it back).
     * [lastActivityAtMs] is the newest of the heartbeat, the phase start and the due time of a pending check or snooze.
     */
    fun forUnfinished(nowMs: Long, lastActivityAtMs: Long): Action =
        if (nowMs - lastActivityAtMs <= BOOT_WINDOW_MS) Action.RESUME else Action.FAIL
}
