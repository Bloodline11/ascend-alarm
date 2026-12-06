package com.shadow.ascend.domain

object OutcomeClassifier {
    const val EASY_WAKE_MS = 60_000L

    fun classify(
        snoozes: Int,
        wakeCheckMissed: Boolean,
        autoStopped: Boolean = false,
        killed: Boolean = false,
        missed: Boolean = false,
    ): WakeOutcome = when {
        missed || killed || autoStopped || wakeCheckMissed -> WakeOutcome.FAIL
        snoozes > 0 -> WakeOutcome.SOFT_FAIL
        else -> WakeOutcome.CLEAN
    }

    fun isEasy(outcome: WakeOutcome, firstRingAtMs: Long?, dismissedAtMs: Long?): Boolean {
        if (outcome != WakeOutcome.CLEAN || firstRingAtMs == null || dismissedAtMs == null) return false
        val took = dismissedAtMs - firstRingAtMs
        return took in 0 until EASY_WAKE_MS
    }
}
