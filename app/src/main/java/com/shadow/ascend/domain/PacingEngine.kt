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
    const val ROUGH_FOR_SLOW_DOWN = 2
    const val ROUGH_WINDOW_DAYS = 3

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

    /**
     * The Morning rating. It never moves the alarm by itself, it only shapes suggestions:
     * - Rough twice within three days suggests a gentler pace and cancels any speed-up offer;
     * - Rough also resets the easy streak, so a quick but miserable wake never counts as easy;
     * - Fine and Easy leave the engine's dismissal-based easy streak alone.
     * Rating the same day again replaces the earlier rating.
     */
    fun applyFeel(state: ProgressState, day: Long, feel: Feel): ProgressState {
        val kept = state.roughDays.filter { it != day && it > day - ROUGH_WINDOW_DAYS }
        return when (feel) {
            Feel.ROUGH -> {
                val rough = kept + day
                val slow = rough.size >= ROUGH_FOR_SLOW_DOWN
                state.copy(
                    roughDays = rough,
                    easyStreak = 0,
                    slowDownSuggested = state.slowDownSuggested || slow,
                    speedUpSuggested = if (slow) false else state.speedUpSuggested,
                    lastFeelDay = day,
                )
            }
            Feel.FINE, Feel.EASY -> state.copy(roughDays = kept, lastFeelDay = day)
        }
    }

    fun dismissSlowDown(state: ProgressState): ProgressState = state.copy(slowDownSuggested = false, roughDays = emptyList())
}
