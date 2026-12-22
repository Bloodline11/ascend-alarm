package com.shadow.ascend.domain

import com.shadow.ascend.data.RingSession

/** The rules that make a Wake-Up Check impossible to pass half asleep. */
object WakeCheckRules {
    /** A check cannot be passed sooner than this after its screen showed. */
    const val MIN_SOLVE_MS = 5_000L

    /** How long the screen gets to appear before the response window starts anyway. */
    const val SHOW_GRACE_MS = 20_000L

    /** Gap before the second and third checks. The first check uses the user's "First at" setting. */
    const val LATER_GAP_MINUTES = 10

    /** How long a Wake-Up Check stays quiet before it goes to full volume if nothing was answered. */
    const val QUIET_MS = 30_000L

    /** While solving a mission, the alarm only stays lowered if the last touch was this recent. */
    const val SOLVE_IDLE_MS = 20_000L

    /**
     * Quiet period at the start of a check. Zero when the setting is off. Never longer than half of the response
     * window, so the alarm is always at full volume well before the check runs out.
     */
    fun quietMs(enabled: Boolean, windowSeconds: Int): Long =
        if (!enabled) 0L else minOf(QUIET_MS, windowSeconds.coerceIn(30, 300) * 500L)

    /** Sums to solve to pass one check. */
    const val SUMS_TO_SOLVE = 2

    fun canPass(shownAtMs: Long?, nowMs: Long, minMs: Long = MIN_SOLVE_MS): Boolean = shownAtMs != null && nowMs - shownAtMs >= minMs

    /** The response window counts from the moment the screen showed, or from the grace limit if it never did. */
    fun deadlineMs(s: RingSession, windowSeconds: Int): Long =
        (s.checkShownAtMs ?: (s.phaseStartedAtMs + SHOW_GRACE_MS)) + windowSeconds.coerceIn(30, 300) * 1000L

    /** When the independent exact alarm for a check fires: just after [deadlineMs], so the in-service watchdog normally wins. */
    fun expiryAlarmAtMs(s: RingSession, windowSeconds: Int): Long = deadlineMs(s, windowSeconds) + EXPIRY_ALARM_SLACK_MS

    const val EXPIRY_ALARM_SLACK_MS = 1_000L

    /** Minutes from finishing the mission (checksPassed = 0) or passing a check until the next check. */
    fun gapMinutes(checksPassed: Int, firstAtMinutes: Int, spacingMinutes: Int = LATER_GAP_MINUTES): Int =
        if (checksPassed == 0) firstAtMinutes else spacingMinutes
}
