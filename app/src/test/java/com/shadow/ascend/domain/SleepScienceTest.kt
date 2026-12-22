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

class SleepScienceTest {
    private val london = ZoneId.of("Europe/London")
    private val today = LocalDate.of(2026, 12, 14) // a Monday

    private fun at(d: LocalDate, h: Int, m: Int) = ZonedDateTime.of(LocalDateTime.of(d, java.time.LocalTime.of(h, m)), london).toInstant().toEpochMilli()

    private fun rec(day: LocalDate, wakeH: Int, wakeM: Int, proved: Boolean = true) = WakeRecord(
        epochDay = day.toEpochDay(), outcome = WakeOutcome.CLEAN, kind = DayKind.NORMAL, scheduledAtMs = 0,
        dismissedAtMs = if (proved) at(day, wakeH, wakeM) else null,
    )

    private fun fortnight(minuteFor: (LocalDate) -> Int): List<WakeRecord> = (0..13).map { back ->
        val d = today.minusDays(back.toLong())
        val m = minuteFor(d)
        rec(d, m / 60, m % 60)
    }

    // ---------------------------------------------------------------- consistency

    @Test fun steadyMorningsAreWithinTheTarget() {
        val c = WakeConsistency.compute(fortnight { 7 * 60 + (it.dayOfMonth % 3) * 5 }, today, london)!!
        assertEquals(14, c.count)
        assertTrue(c.onTarget)
        assertTrue(c.withinMinutes <= 10)
    }

    @Test fun weekendsCountLikeAnyOtherDay() {
        val steady = fortnight { 7 * 60 }
        val lazyWeekends = fortnight { d -> if (d.dayOfWeek.value >= 6) 9 * 60 else 7 * 60 }
        assertEquals(0, WakeConsistency.compute(steady, today, london)!!.withinMinutes)
        val c = WakeConsistency.compute(lazyWeekends, today, london)!!
        assertEquals(120, c.withinMinutes)
        assertFalse(c.onTarget)
    }

    @Test fun exactlyThirtyMinutesIsOnTarget() {
        val c = WakeConsistency.compute(fortnight { d -> if (d == today) 7 * 60 + 30 else 7 * 60 }, today, london)!!
        assertEquals(30, c.withinMinutes)
        assertTrue(c.onTarget)
        val over = WakeConsistency.compute(fortnight { d -> if (d == today) 7 * 60 + 31 else 7 * 60 }, today, london)!!
        assertFalse(over.onTarget)
    }

    @Test fun usualTimeIsTheMedian() {
        val c = WakeConsistency.compute(fortnight { d -> if (d.toEpochDay() % 2 == 0L) 6 * 60 + 50 else 7 * 60 + 10 }, today, london)!!
        assertEquals(7 * 60, c.usualMinute)
        assertEquals(10, c.withinMinutes)
    }

    @Test fun onlyTheLastFourteenMorningsAndOnlyProvenWakesCount() {
        val old = rec(today.minusDays(14), 11, 0) // outside the window
        val future = rec(today.plusDays(1), 12, 0)
        val missed = rec(today.minusDays(1), 0, 0, proved = false)
        val base = (0..3).map { rec(today.minusDays(it.toLong() + 2), 7, 0) }
        val c = WakeConsistency.compute(base + old + future + missed, today, london)!!
        assertEquals(4, c.count)
        assertEquals(0, c.withinMinutes)
    }

    @Test fun tooFewMorningsGivesNoScore() {
        assertNull(WakeConsistency.compute((0..2).map { rec(today.minusDays(it.toLong()), 7, 0) }, today, london))
        assertNull(WakeConsistency.compute(emptyList(), today, london))
    }

    @Test fun aWakeJustBeforeAndJustAfterMidnightAreClose() {
        val recs = listOf(rec(today, 23, 50), rec(today.minusDays(1), 0, 10), rec(today.minusDays(2), 23, 55), rec(today.minusDays(3), 0, 5))
        val c = WakeConsistency.compute(recs, today, london)!!
        assertTrue(c.withinMinutes <= 15)
    }

    @Test fun insightNeverClaimsCause() {
        val good = WakeConsistency.insight(Consistency(14, 420, 10, true))
        val bad = WakeConsistency.insight(Consistency(14, 420, 120, false))
        assertTrue(good.contains("associated"))
        assertTrue(bad.contains("not proven"))
        assertFalse(good.contains("—") || bad.contains("—"))
    }

    // ---------------------------------------------------------------- sleep opportunity

    private fun night(day: LocalDate, inBedMinutes: Int): Pair<WakeRecord, Pair<Long, Long>> {
        val r = rec(day, 7, 0)
        return r to (day.toEpochDay() to r.dismissedAtMs!! - inBedMinutes * 60_000L)
    }

    @Test fun opportunityIsWakeMinusBedtime() {
        val (r, bed) = night(today, 7 * 60 + 15)
        val n = SleepOpportunity.nights(listOf(r), mapOf(bed))
        assertEquals(1, n.size)
        assertEquals(7 * 60 + 15, n[0].opportunityMinutes)
    }

    @Test fun unloggedNightsAreSkippedNeverGuessed() {
        val (r1, b1) = night(today, 8 * 60)
        val r2 = rec(today.minusDays(1), 7, 0)
        val n = SleepOpportunity.nights(listOf(r1, r2), mapOf(b1))
        assertEquals(listOf(today.toEpochDay()), n.map { it.epochDay })
    }

    @Test fun missedMorningsAndNonsenseBedtimesAreSkipped() {
        val missed = rec(today, 7, 0, proved = false)
        val (r, _) = night(today.minusDays(1), 8 * 60)
        val tooShort = r.epochDay to r.dismissedAtMs!! - 30 * 60_000L
        val missedBed = missed.epochDay to at(today, 1, 0)
        assertTrue(SleepOpportunity.nights(listOf(missed, r), mapOf(tooShort, missedBed)).isEmpty())
    }

    private fun nightsFor(vararg minutes: Int?): List<SleepNight> {
        val recs = mutableListOf<WakeRecord>()
        val bed = mutableMapOf<Long, Long>()
        minutes.forEachIndexed { i, m ->
            val d = today.minusDays(i.toLong())
            val (r, b) = night(d, m ?: 480)
            recs += r
            if (m != null) bed[b.first] = b.second
        }
        return SleepOpportunity.nights(recs, bed)
    }

    private val need = 7 * 60 + 45

    @Test fun threeShortNightsOfTheLastFiveTriggerTheSuggestion() {
        assertTrue(SleepOpportunity.shortfall(nightsFor(400, 500, 410, 520, 420), today, need))
    }

    @Test fun twoShortNightsDoNot() {
        assertFalse(SleepOpportunity.shortfall(nightsFor(400, 500, 410, 520, 530), today, need))
    }

    @Test fun exactlyTheNeedIsNotShort() {
        assertFalse(SleepOpportunity.shortfall(nightsFor(need, need, need, need, need), today, need))
    }

    @Test fun unloggedNightsDoNotCountAsShort() {
        // Three short logged nights out of five mornings: yes. Two short and three unlogged: no.
        assertTrue(SleepOpportunity.shortfall(nightsFor(400, null, 410, null, 420), today, need))
        assertFalse(SleepOpportunity.shortfall(nightsFor(400, null, 410, null, null), today, need))
    }

    @Test fun onlyTheLastFiveMorningsAreLookedAt() {
        // Three short nights, but two are older than five mornings.
        assertFalse(SleepOpportunity.shortfall(nightsFor(400, 500, 500, 500, 500, 400, 400), today, need))
    }

    @Test fun averageOverTheLastFortnight() {
        val n = nightsFor(420, 480)
        assertEquals(450, SleepOpportunity.averageMinutes(n, today))
        assertNull(SleepOpportunity.averageMinutes(emptyList(), today))
    }

    @Test fun lightsOutBelongsToTheArmedAlarmsDay() {
        val evening = at(today, 22, 40)
        assertEquals(today.toEpochDay() + 1, SleepOpportunity.wakeDayFor(today.toEpochDay() + 1, evening, london))
        // No alarm armed: evening means tomorrow, small hours mean today.
        assertEquals(today.toEpochDay() + 1, SleepOpportunity.wakeDayFor(null, evening, london))
        assertEquals(today.toEpochDay(), SleepOpportunity.wakeDayFor(null, at(today, 1, 10), london))
    }

    @Test fun lightsOutShowsInTheEveningAndSmallHours() {
        assertTrue(SleepOpportunity.lightsOutVisible(19))
        assertTrue(SleepOpportunity.lightsOutVisible(23))
        assertTrue(SleepOpportunity.lightsOutVisible(1))
        assertFalse(SleepOpportunity.lightsOutVisible(3))
        assertFalse(SleepOpportunity.lightsOutVisible(12))
    }

    // ---------------------------------------------------------------- notification times and DST

    @Test fun windDownAndLightsOutTimesInWinter() {
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 12, 15, 7, 0), london)
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 12, 14, 12, 0), london)
        val r = BedtimePlanner.reminders(wake, 465, listOf(60, 15), now).map { it.toLocalDateTime() }
        assertEquals(listOf(LocalDateTime.of(2026, 12, 14, 22, 15), LocalDateTime.of(2026, 12, 14, 23, 0)), r)
    }

    @Test fun caffeineCutOffIsEightHoursBeforeBed() {
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 12, 15, 7, 0), london)
        val bed = BedtimePlanner.bedtime(wake, 465)
        assertEquals(LocalDateTime.of(2026, 12, 14, 15, 15), CaffeineRules.cutOff(bed, 8).toLocalDateTime())
        assertEquals(LocalDateTime.of(2026, 12, 14, 17, 15), CaffeineRules.cutOff(bed, 6).toLocalDateTime())
    }

    @Test fun caffeineStaysEightRealHoursAcrossSpringForward() {
        // Wake 10:00 BST on 29 March 2026. Bed is 02:15 BST (after the change), the cut-off is 17:15 on the 28th.
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 3, 29, 10, 0), london)
        val bed = BedtimePlanner.bedtime(wake, 465)
        assertEquals(LocalDateTime.of(2026, 3, 29, 2, 15), bed.toLocalDateTime())
        val cut = CaffeineRules.cutOff(bed, 8)
        assertEquals(LocalDateTime.of(2026, 3, 28, 17, 15), cut.toLocalDateTime())
        assertEquals(Duration.ofHours(8), Duration.between(cut, bed))
    }

    @Test fun caffeineStaysEightRealHoursAcrossFallBack() {
        // Wake 10:00 GMT on 25 October 2026. Bed is 02:15 GMT, the cut-off is 19:15 BST on the 24th.
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 10, 25, 10, 0), london)
        val bed = BedtimePlanner.bedtime(wake, 465)
        val cut = CaffeineRules.cutOff(bed, 8)
        assertEquals(LocalDateTime.of(2026, 10, 24, 19, 15), cut.toLocalDateTime())
        assertEquals(Duration.ofHours(8), Duration.between(cut, bed))
    }

    @Test fun windDownRemindersAreRealHoursAcrossTheClockChange() {
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 3, 29, 10, 0), london)
        val bed = BedtimePlanner.bedtime(wake, 465)
        val early = ZonedDateTime.of(LocalDateTime.of(2026, 3, 28, 12, 0), london)
        val r = BedtimePlanner.reminders(wake, 465, listOf(60, 15), early)
        assertEquals(2, r.size)
        assertEquals(Duration.ofMinutes(60), Duration.between(r[0], bed))
        assertEquals(Duration.ofMinutes(15), Duration.between(r[1], bed))
    }

    @Test fun caffeineHoursStayBetweenSixAndTen() {
        assertEquals(6, CaffeineRules.clamp(2))
        assertEquals(6, CaffeineRules.clamp(6))
        assertEquals(8, CaffeineRules.clamp(8))
        assertEquals(10, CaffeineRules.clamp(10))
        assertEquals(10, CaffeineRules.clamp(24))
        assertEquals(8, SleepScienceConfig().safeCaffeineHours)
        assertEquals(10, SleepScienceConfig(caffeineHoursBeforeBed = 99).safeCaffeineHours)
        assertTrue(SleepScienceConfig().caffeineReminder)
        assertTrue(SleepScienceConfig().lightReminder)
    }

    @Test fun lightNudgeIsTwentyMinutesAfterTheMorningFinished() {
        assertEquals(1_000_000L + 20 * 60_000L, LightRules.nudgeAt(1_000_000L))
    }

    // ---------------------------------------------------------------- light timer and streak

    @Test fun lightTimerRunsPausesAndFinishes() {
        val t0 = 1_000_000L
        var d = LightDay(epochDay = 1).start(t0)
        assertTrue(d.running)
        assertEquals(20 * 60_000L, d.remainingMs(t0 + 10 * 60_000L))
        d = d.pause(t0 + 10 * 60_000L)
        assertFalse(d.running)
        assertEquals(10 * 60_000L, d.elapsedMs(t0 + 99 * 60_000L)) // paused time does not count
        d = d.start(t0 + 60 * 60_000L)
        assertFalse(d.complete(t0 + 60 * 60_000L + 19 * 60_000L))
        assertTrue(d.complete(t0 + 60 * 60_000L + 20 * 60_000L))
        assertEquals(0, d.remainingMs(t0 + 5 * 3_600_000L))
    }

    @Test fun markDoneCompletesAtAnyTimeAndStopsTheNudge() {
        val fresh = LightDay(epochDay = 1)
        assertFalse(fresh.started)
        assertTrue(fresh.start(5).started)
        val done = fresh.done(100)
        assertTrue(done.complete(100))
        assertTrue(done.started)
        assertFalse(done.running)
        // Starting a finished day does nothing.
        assertEquals(done, done.start(200))
    }

    @Test fun pausedDayCountsAsStartedSoNoNudge() {
        val d = LightDay(epochDay = 1).start(0).pause(60_000)
        assertTrue(d.started)
    }

    @Test fun streakCountsConsecutiveDaysEndingTodayOrYesterday() {
        assertEquals(0, LightStreak.streak(emptySet(), 100))
        assertEquals(3, LightStreak.streak(setOf(98L, 99L, 100L), 100))
        assertEquals(2, LightStreak.streak(setOf(98L, 99L), 100)) // today not done yet: the streak is alive
        assertEquals(0, LightStreak.streak(setOf(97L, 98L), 100)) // a whole day missed
        assertEquals(1, LightStreak.streak(setOf(90L, 91L, 100L), 100))
    }

    @Test fun lightUiShowsPhasesAndStreak() {
        val now = 10_000_000L
        val idle = LightUiModel.of(SleepSnapshot(lightDoneDays = setOf(4L, 5L)), 6, now)
        assertEquals(LightPhase.IDLE, idle.phase)
        assertEquals(2, idle.streak)
        assertEquals(30, idle.minutesLeft)
        val running = LightUiModel.of(SleepSnapshot(light = LightDay(6, runningSinceMs = now - 5 * 60_000L)), 6, now)
        assertEquals(LightPhase.RUNNING, running.phase)
        assertEquals(25, running.minutesLeft)
        assertEquals("25:00", running.clock)
        val paused = LightUiModel.of(SleepSnapshot(light = LightDay(6, accumulatedMs = 12 * 60_000L)), 6, now)
        assertEquals(LightPhase.PAUSED, paused.phase)
        val finished = LightUiModel.of(SleepSnapshot(light = LightDay(6, runningSinceMs = now - 31 * 60_000L), lightDoneDays = setOf(5L)), 6, now)
        assertEquals(LightPhase.DONE, finished.phase)
        assertEquals(2, finished.streak) // the timer ran out while the app was closed, so today counts
        // A timer left over from another day is ignored.
        val stale = LightUiModel.of(SleepSnapshot(light = LightDay(5, runningSinceMs = 0)), 6, now)
        assertEquals(LightPhase.IDLE, stale.phase)
        assertNotNull(stale)
    }
}
