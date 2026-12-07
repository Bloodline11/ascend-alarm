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

    /** Sums to solve to pass one check. */
    const val SUMS_TO_SOLVE = 2

    fun canPass(shownAtMs: Long?, nowMs: Long): Boolean = shownAtMs != null && nowMs - shownAtMs >= MIN_SOLVE_MS

    /** The response window counts from the moment the screen showed, or from the grace limit if it never did. */
    fun deadlineMs(s: RingSession, windowSeconds: Int): Long =
        (s.checkShownAtMs ?: (s.phaseStartedAtMs + SHOW_GRACE_MS)) + windowSeconds.coerceIn(30, 180) * 1000L

    /** Minutes from finishing the mission (checksPassed = 0) or passing a check until the next check. */
    fun gapMinutes(checksPassed: Int, firstAtMinutes: Int): Int = if (checksPassed == 0) firstAtMinutes else LATER_GAP_MINUTES
}
