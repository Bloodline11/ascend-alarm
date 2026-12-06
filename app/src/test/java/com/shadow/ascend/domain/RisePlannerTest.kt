package com.shadow.ascend.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RisePlannerTest {
    private val london = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 12, 7)

    private fun plan(
        start: String = "07:00",
        goal: String = "06:00",
        pace: Pace = Pace.STANDARD,
        weekend: WeekendMode = WeekendMode.SAME_AS_WEEKDAYS,
        sleepIn: Int = 30,
    ) = PlanConfig(
        startWakeMinute = minute(start),
        goalWakeMinute = minute(goal),
        pace = pace,
        startEpochDay = monday.toEpochDay(),
        weekendMode = weekend,
        sleepInMinutes = sleepIn,
    )

    private fun minute(hhmm: String): Int = hhmm.substring(0, 2).toInt() * 60 + hhmm.substring(3).toInt()
    private fun at(date: LocalDate, hhmm: String) = ZonedDateTime.of(date.atTime(minute(hhmm) / 60, minute(hhmm) % 60), london)

    @Test
    fun distanceAndSteps() {
        val p = plan()
        assertEquals(60, RisePlanner.distanceMinutes(p))
        assertEquals(4, RisePlanner.totalSteps(p))
        assertEquals(6, RisePlanner.totalSteps(plan(pace = Pace.GENTLE)))
        assertEquals(2, RisePlanner.totalSteps(plan(pace = Pace.AGGRESSIVE)))
        // 50 minutes at 15 per step needs 4 steps, the last one partial.
        assertEquals(4, RisePlanner.totalSteps(plan(goal = "06:10")))
    }

    @Test
    fun goalLaterThanStartIsInvalid() {
        val p = plan(start = "06:00", goal = "07:00")
        assertNotNull(RisePlanner.validate(p))
        assertEquals(0, RisePlanner.distanceMinutes(p))
        assertNull(RisePlanner.validate(plan()))
    }

    @Test
    fun currentWakeFollowsProgressAndClampsAtGoal() {
        val p = plan()
        assertEquals(minute("07:00"), RisePlanner.currentWakeMinute(p, ProgressState()))
        assertEquals(minute("06:45"), RisePlanner.currentWakeMinute(p, ProgressState(advancedMinutes = 15)))
        assertEquals(minute("06:00"), RisePlanner.currentWakeMinute(p, ProgressState(advancedMinutes = 500)))
        assertTrue(RisePlanner.isGoalReached(p, ProgressState(advancedMinutes = 60)))
        assertFalse(RisePlanner.isGoalReached(p, ProgressState(advancedMinutes = 45)))
    }

    @Test
    fun nextAlarmIsTodayIfStillAheadOtherwiseTomorrow() {
        val p = plan()
        val early = RisePlanner.nextAlarm(at(monday, "05:00"), p, emptyList(), ProgressState())!!
        assertEquals(at(monday, "07:00"), early.trigger)
        val late = RisePlanner.nextAlarm(at(monday, "07:00"), p, emptyList(), ProgressState())!!
        assertEquals(at(monday.plusDays(1), "07:00"), late.trigger)
    }

    @Test
    fun handledDaysAreSkipped() {
        val slot = RisePlanner.nextAlarm(
            at(monday, "05:00"), plan(), emptyList(), ProgressState(), setOf(monday.toEpochDay()),
        )!!
        assertEquals(monday.plusDays(1).toEpochDay(), slot.epochDay)
    }

    @Test
    fun weekendSleepInIsCappedAtSixtyMinutes() {
        val saturday = LocalDate.of(2026, 12, 12)
        val p = plan(weekend = WeekendMode.SLEEP_IN, sleepIn = 90)
        val t = RisePlanner.alarmDateTime(saturday, p, emptyList(), ProgressState())
        assertEquals(saturday.atTime(8, 0), t)
        assertEquals(DayKind.HOLD, RisePlanner.dayKind(saturday, p, emptyList()))
        val holdPlan = plan(weekend = WeekendMode.HOLD)
        assertEquals(saturday.atTime(7, 0), RisePlanner.alarmDateTime(saturday, holdPlan, emptyList(), ProgressState()))
        assertEquals(DayKind.NORMAL, RisePlanner.dayKind(saturday, plan(), emptyList()))
    }

    @Test
    fun oneOffOverrideChangesTimeOrSkipsTheDay() {
        val tuesday = monday.plusDays(1)
        val early = listOf(DayOverride(tuesday.toEpochDay(), minute("05:15")))
        val slot = RisePlanner.nextAlarm(at(monday, "08:00"), plan(), early, ProgressState())!!
        assertEquals(at(tuesday, "05:15"), slot.trigger)
        assertTrue(slot.isOverride)
        assertEquals(DayKind.NEUTRAL, slot.kind)

        val skip = listOf(DayOverride(tuesday.toEpochDay(), null))
        val after = RisePlanner.nextAlarm(at(monday, "08:00"), plan(), skip, ProgressState())!!
        assertEquals(at(tuesday.plusDays(1), "07:00"), after.trigger)
    }

    @Test
    fun disabledPlanHasNoAlarm() {
        assertNull(RisePlanner.nextAlarm(at(monday, "05:00"), plan().copy(enabled = false), emptyList(), ProgressState()))
    }

    @Test
    fun pausedPlanKeepsCurrentTimeAndIsNeutral() {
        val p = plan().copy(paused = true)
        val progress = ProgressState(advancedMinutes = 30)
        assertEquals(monday.atTime(6, 30), RisePlanner.alarmDateTime(monday, p, emptyList(), progress))
        assertEquals(DayKind.NEUTRAL, RisePlanner.dayKind(monday, p, emptyList()))
        assertNull(RisePlanner.project(p, progress, monday).finishDate)
    }

    @Test
    fun planCrossingMidnightLandsOnPreviousEvening() {
        val p = plan(start = "00:15", goal = "23:30", pace = Pace.STANDARD)
        assertEquals(45, RisePlanner.distanceMinutes(p))
        val progress = ProgressState(advancedMinutes = 30)
        assertEquals(minute("23:45"), RisePlanner.currentWakeMinute(p, progress))
        // The alarm for Tuesday is Monday 23:45, 15 minutes before Tuesday 00:00.
        val tuesday = monday.plusDays(1)
        assertEquals(monday.atTime(23, 45), RisePlanner.alarmDateTime(tuesday, p, emptyList(), progress))
        val slot = RisePlanner.nextAlarm(at(monday, "22:00"), p, emptyList(), progress, setOf(monday.toEpochDay()))!!
        assertEquals(tuesday.toEpochDay(), slot.epochDay)
        assertEquals(at(monday, "23:45"), slot.trigger)
    }

    @Test
    fun springForwardDayRingsAtWallClockTimeAfterTwentyThreeHours() {
        // Clocks go forward 01:00 -> 02:00 on Sunday 29 March 2026.
        val sat = LocalDate.of(2026, 3, 28)
        val p = plan()
        val satRing = at(sat, "07:00")
        val next = RisePlanner.nextAlarm(satRing, p, emptyList(), ProgressState(), setOf(sat.toEpochDay()))!!
        assertEquals(LocalDateTime.of(2026, 3, 29, 7, 0), next.trigger.toLocalDateTime())
        assertEquals(Duration.ofHours(23), Duration.between(satRing, next.trigger))
    }

    @Test
    fun springForwardGapMovesLaterNotEarlier() {
        val p = plan(start = "01:30", goal = "01:00")
        val sat = LocalDate.of(2026, 3, 28)
        val slot = RisePlanner.nextAlarm(at(sat, "12:00"), p, emptyList(), ProgressState())!!
        assertEquals(LocalDateTime.of(2026, 3, 29, 2, 30), slot.trigger.toLocalDateTime())
    }

    @Test
    fun fallBackDayRingsAtWallClockTimeAfterTwentyFiveHours() {
        // Clocks go back 02:00 -> 01:00 on Sunday 25 October 2026.
        val sat = LocalDate.of(2026, 10, 24)
        val satRing = at(sat, "07:00")
        val next = RisePlanner.nextAlarm(satRing, plan(), emptyList(), ProgressState(), setOf(sat.toEpochDay()))!!
        assertEquals(LocalDateTime.of(2026, 10, 25, 7, 0), next.trigger.toLocalDateTime())
        assertEquals(Duration.ofHours(25), Duration.between(satRing, next.trigger))
    }

    @Test
    fun fallBackOverlapRingsOnTheFirstOccurrence() {
        val p = plan(start = "01:30", goal = "01:00")
        val sat = LocalDate.of(2026, 10, 24)
        val slot = RisePlanner.nextAlarm(at(sat, "12:00"), p, emptyList(), ProgressState())!!
        assertEquals(LocalDateTime.of(2026, 10, 25, 1, 30), slot.trigger.toLocalDateTime())
        assertEquals("+01:00", slot.trigger.offset.id)
    }

    @Test
    fun projectionFinishesWhenGoalReachedWithWeekdaysOnly() {
        // 07:00 -> 06:00, 15 min every 2 clean days, weekends count: 8 days of holding then goal.
        val proj = RisePlanner.project(plan(), ProgressState(), monday)
        assertEquals(monday.plusDays(8), proj.finishDate)
        assertEquals(monday.plusDays(8).atTime(6, 0), proj.days.last().alarm)
    }

    @Test
    fun projectionWithWeekendHoldTakesLonger() {
        val proj = RisePlanner.project(plan(weekend = WeekendMode.HOLD), ProgressState(), monday)
        // Mon-Fri: 2 steps done (Tue, Thu) + Fri starts streak; Sat/Sun hold; Mon completes 3rd; Wed 4th.
        assertEquals(LocalDate.of(2026, 12, 17), proj.finishDate)
    }

    @Test
    fun projectionWhenAlreadyAtGoal() {
        val proj = RisePlanner.project(plan(start = "06:00", goal = "06:00"), ProgressState(), monday)
        assertEquals(monday, proj.finishDate)
        assertEquals(0, RisePlanner.totalSteps(plan(start = "06:00", goal = "06:00")))
    }
}
