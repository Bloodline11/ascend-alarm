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
    ): Action {
        if (serviceRunning || nowMs - heartbeatAtMs <= KILLED_AFTER_MS) return Action.NONE
        val window = autoStopMinutes.coerceIn(5, 60) * 60_000L
        return if (nowMs - phaseStartedAtMs < window) Action.RESUME else Action.FAIL
    }
}
