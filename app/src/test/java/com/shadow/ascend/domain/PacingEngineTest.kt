package com.shadow.ascend.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PacingEngineTest {
    private val plan = PlanConfig(startWakeMinute = 7 * 60, goalWakeMinute = 6 * 60, pace = Pace.STANDARD)
    private val d0 = LocalDate.of(2026, 12, 7)

    private fun run(
        outcomes: List<WakeOutcome>,
        start: ProgressState = ProgressState(),
        p: PlanConfig = plan,
        kind: DayKind = DayKind.NORMAL,
        easy: Boolean = false,
    ): ProgressState {
        var s = start
        outcomes.forEachIndexed { i, o -> s = PacingEngine.apply(s, p, d0.plusDays(i.toLong()), o, easy, kind) }
        return s
    }

    @Test
    fun advancesOnlyAfterHoldDaysOfCleanWakes() {
        val one = run(listOf(WakeOutcome.CLEAN))
        assertEquals(0, one.advancedMinutes)
        assertEquals(1, one.cleanStreak)
        val two = run(listOf(WakeOutcome.CLEAN, WakeOutcome.CLEAN))
        assertEquals(15, two.advancedMinutes)
        assertEquals(0, two.cleanStreak)
    }

    @Test
    fun softFailHoldsTheStepAndResetsStreak() {
        val s = run(listOf(WakeOutcome.CLEAN, WakeOutcome.SOFT_FAIL, WakeOutcome.CLEAN))
        assertEquals(0, s.advancedMinutes)
        assertEquals(1, s.cleanStreak)
    }

    @Test
    fun singleFailHoldsWithoutRollback() {
        val s = run(listOf(WakeOutcome.CLEAN, WakeOutcome.CLEAN, WakeOutcome.FAIL))
        assertEquals(15, s.advancedMinutes)
        assertEquals(0, s.cleanStreak)
        assertEquals(1, s.failDays.size)
    }

    @Test
    fun twoFailsInThreeDaysRollBackOneStep() {
        val start = ProgressState(advancedMinutes = 30)
        val s = run(listOf(WakeOutcome.FAIL, WakeOutcome.CLEAN, WakeOutcome.FAIL), start)
        assertEquals(15, s.advancedMinutes)
        assertTrue(s.failDays.isEmpty())
    }

    @Test
    fun failsFourDaysApartDoNotRollBack() {
        val start = ProgressState(advancedMinutes = 30)
        val s = run(listOf(WakeOutcome.FAIL, WakeOutcome.SOFT_FAIL, WakeOutcome.SOFT_FAIL, WakeOutcome.FAIL), start)
        assertEquals(30, s.advancedMinutes)
    }

    @Test
    fun rollbackNeverGoesBeforeTheStart() {
        val s = run(listOf(WakeOutcome.FAIL, WakeOutcome.FAIL))
        assertEquals(0, s.advancedMinutes)
    }

    @Test
    fun rollbackLandsOnStepBoundary() {
        assertEquals(30, PacingEngine.previousStepBoundary(40, 15))
        assertEquals(15, PacingEngine.previousStepBoundary(30, 15))
        assertEquals(0, PacingEngine.previousStepBoundary(10, 15))
    }

    @Test
    fun weekendHoldNeverAdvancesButFailsCount() {
        val held = run(List(4) { WakeOutcome.CLEAN }, kind = DayKind.HOLD)
        assertEquals(0, held.advancedMinutes)
        assertEquals(0, held.cleanStreak)
        val failed = run(listOf(WakeOutcome.FAIL, WakeOutcome.FAIL), ProgressState(advancedMinutes = 30), kind = DayKind.HOLD)
        assertEquals(15, failed.advancedMinutes)
    }

    @Test
    fun neutralDaysChangeNothing() {
        val start = ProgressState(advancedMinutes = 15, cleanStreak = 1)
        val s = run(listOf(WakeOutcome.FAIL, WakeOutcome.FAIL, WakeOutcome.CLEAN), start, kind = DayKind.NEUTRAL)
        assertEquals(15, s.advancedMinutes)
        assertEquals(1, s.cleanStreak)
    }

    @Test
    fun pausedPlanChangesNothing() {
        val s = run(List(5) { WakeOutcome.CLEAN }, p = plan.copy(paused = true))
        assertEquals(0, s.advancedMinutes)
    }

    @Test
    fun sameDayIsAppliedOnlyOnce() {
        val once = PacingEngine.apply(ProgressState(cleanStreak = 1), plan, d0, WakeOutcome.CLEAN, false, DayKind.NORMAL)
        val twice = PacingEngine.apply(once, plan, d0, WakeOutcome.CLEAN, false, DayKind.NORMAL)
        assertEquals(once, twice)
        assertEquals(15, twice.advancedMinutes)
    }

    @Test
    fun goalReachedIsMaintenanceWithNoRollback() {
        val s = run(List(20) { WakeOutcome.CLEAN })
        assertEquals(60, s.advancedMinutes)
        val after = run(List(4) { WakeOutcome.FAIL }, s.copy(lastAppliedDay = Long.MIN_VALUE))
        assertEquals(60, after.advancedMinutes)
    }

    @Test
    fun lastStepIsClampedToGoal() {
        val p = plan.copy(goalWakeMinute = 6 * 60 + 10) // 50 minutes
        val s = run(List(8) { WakeOutcome.CLEAN }, p = p)
        assertEquals(50, s.advancedMinutes)
        assertTrue(RisePlanner.isGoalReached(p, s))
    }

    @Test
    fun fastPaceAdvancesEveryCleanDay() {
        val s = run(List(3) { WakeOutcome.CLEAN }, p = plan.copy(pace = Pace.FAST))
        assertEquals(45, s.advancedMinutes)
    }

    @Test
    fun customPaceUsesCustomValues() {
        val p = plan.copy(pace = Pace.CUSTOM, customStepMinutes = 20, customHoldDays = 3)
        val s = run(List(3) { WakeOutcome.CLEAN }, p = p)
        assertEquals(20, s.advancedMinutes)
    }

    @Test
    fun fiveEasyWakesSuggestSpeedingUp() {
        val four = run(List(4) { WakeOutcome.CLEAN }, easy = true)
        assertFalse(four.speedUpSuggested)
        val five = run(List(5) { WakeOutcome.CLEAN }, easy = true)
        assertTrue(five.speedUpSuggested)
        val dismissed = PacingEngine.dismissSpeedUp(five)
        assertFalse(dismissed.speedUpSuggested)
        assertEquals(0, dismissed.easyStreak)
    }

    @Test
    fun snoozeBreaksEasyStreak() {
        val s = run(listOf(WakeOutcome.CLEAN, WakeOutcome.CLEAN, WakeOutcome.SOFT_FAIL), easy = true)
        assertEquals(0, s.easyStreak)
    }

    @Test
    fun outcomeClassification() {
        assertEquals(WakeOutcome.CLEAN, OutcomeClassifier.classify(0, false))
        assertEquals(WakeOutcome.SOFT_FAIL, OutcomeClassifier.classify(1, false))
        assertEquals(WakeOutcome.FAIL, OutcomeClassifier.classify(1, true))
        assertEquals(WakeOutcome.FAIL, OutcomeClassifier.classify(0, false, autoStopped = true))
        assertEquals(WakeOutcome.FAIL, OutcomeClassifier.classify(0, false, killed = true))
        assertEquals(WakeOutcome.FAIL, OutcomeClassifier.classify(0, false, missed = true))
        assertTrue(OutcomeClassifier.isEasy(WakeOutcome.CLEAN, 1_000, 40_000))
        assertFalse(OutcomeClassifier.isEasy(WakeOutcome.CLEAN, 1_000, 90_000))
        assertFalse(OutcomeClassifier.isEasy(WakeOutcome.SOFT_FAIL, 1_000, 2_000))
    }
}
