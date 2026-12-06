package com.shadow.ascend.domain

import java.time.LocalDate

/**
 * Adaptive pacing, the core improvement over RISER:
 * - a step advances only after `holdDays` consecutive clean wakes on NORMAL days;
 * - a soft fail (snooze) resets the streak and holds the step;
 * - a fail holds the step, and two fails within three days roll back one step;
 * - five easy clean wakes in a row (dismissed in under a minute) suggest a faster pace;
 * - HOLD days (weekends) never advance but fails still count; NEUTRAL days change nothing;
 * - once the goal is reached the plan is in maintenance: a fixed alarm, no rollback.
 */
object PacingEngine {
    const val ROLLBACK_FAILS = 2
    const val ROLLBACK_WINDOW_DAYS = 3
    const val EASY_STREAK_FOR_SPEED_UP = 5

    fun apply(
        state: ProgressState,
        plan: PlanConfig,
        date: LocalDate,
        outcome: WakeOutcome,
        easy: Boolean,
        kind: DayKind,
    ): ProgressState {
        val day = date.toEpochDay()
        if (day <= state.lastAppliedDay) return state
        val distance = RisePlanner.distanceMinutes(plan)
        val s = state.copy(lastAppliedDay = day)
        if (kind == DayKind.NEUTRAL || plan.paused) return s
        if (s.advancedMinutes >= distance) {
            return s.copy(advancedMinutes = distance, cleanStreak = 0, failDays = emptyList())
        }
        return when (outcome) {
            WakeOutcome.CLEAN -> {
                if (kind == DayKind.HOLD) return s
                val easyStreak = if (easy) s.easyStreak + 1 else 0
                val streak = s.cleanStreak + 1
                val withEasy = s.copy(
                    easyStreak = easyStreak,
                    speedUpSuggested = s.speedUpSuggested || easyStreak >= EASY_STREAK_FOR_SPEED_UP,
                )
                if (streak >= plan.holdDays) {
                    withEasy.copy(
                        advancedMinutes = minOf(distance, s.advancedMinutes + plan.stepMinutes),
                        cleanStreak = 0,
                    )
                } else {
                    withEasy.copy(cleanStreak = streak)
                }
            }

            WakeOutcome.SOFT_FAIL ->
                if (kind == DayKind.HOLD) s else s.copy(cleanStreak = 0, easyStreak = 0)

            WakeOutcome.FAIL -> {
                val fails = (s.failDays + day).filter { it > day - ROLLBACK_WINDOW_DAYS }
                if (fails.size >= ROLLBACK_FAILS) {
                    s.copy(
                        advancedMinutes = previousStepBoundary(s.advancedMinutes, plan.stepMinutes),
                        cleanStreak = 0,
                        easyStreak = 0,
                        failDays = emptyList(),
                    )
                } else {
                    s.copy(cleanStreak = 0, easyStreak = 0, failDays = fails)
                }
            }
        }
    }

    /** One step back, landing on a step boundary. Never below the start. */
    fun previousStepBoundary(advanced: Int, step: Int): Int =
        if (advanced <= 0) 0 else ((advanced - 1) / step) * step

    fun dismissSpeedUp(state: ProgressState): ProgressState = state.copy(speedUpSuggested = false, easyStreak = 0)
}
