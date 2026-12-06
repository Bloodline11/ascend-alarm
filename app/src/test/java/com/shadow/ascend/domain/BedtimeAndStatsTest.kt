package com.shadow.ascend.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class BedtimeAndStatsTest {
    private val london = ZoneId.of("Europe/London")

    @Test
    fun bedtimeIsWakeMinusSleepNeedOnThePreviousEvening() {
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 12, 8, 6, 0), london)
        val bed = BedtimePlanner.bedtime(wake, 7 * 60 + 45)
        assertEquals(LocalDateTime.of(2026, 12, 7, 22, 15), bed.toLocalDateTime())
    }

    @Test
    fun remindersAreSixtyAndFifteenMinutesBeforeAndOnlyInFuture() {
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 12, 8, 6, 0), london)
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, 21, 30), london)
        val r = BedtimePlanner.reminders(wake, 465, listOf(15, 60), now)
        assertEquals(listOf(LocalDateTime.of(2026, 12, 7, 22, 0)), r.map { it.toLocalDateTime() })
        val early = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, 12, 0), london)
        assertEquals(2, BedtimePlanner.reminders(wake, 465, listOf(60, 15), early).size)
    }

    @Test
    fun bedtimeKeepsRealSleepNeedAcrossSpringForward() {
        // Wake 07:00 BST on 29 March 2026; the night is an hour short on the clock.
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 3, 29, 7, 0), london)
        val bed = BedtimePlanner.bedtime(wake, 465)
        assertEquals(LocalDateTime.of(2026, 3, 28, 22, 15), bed.toLocalDateTime())
    }

    @Test
    fun bedtimeAcrossFallBack() {
        val wake = ZonedDateTime.of(LocalDateTime.of(2026, 10, 25, 7, 0), london)
        val bed = BedtimePlanner.bedtime(wake, 465)
        assertEquals(LocalDateTime.of(2026, 10, 25, 0, 15), bed.toLocalDateTime())
    }

    private fun rec(day: LocalDate, o: WakeOutcome, snoozes: Int = 0, secs: Long? = 30, kind: DayKind = DayKind.NORMAL) =
        WakeRecord(
            epochDay = day.toEpochDay(), outcome = o, kind = kind, scheduledAtMs = 0,
            firstRingAtMs = 0, dismissedAtMs = secs?.let { it * 1000 }, snoozes = snoozes,
        )

    @Test
    fun statsSummary() {
        val today = LocalDate.of(2026, 12, 20)
        val records = listOf(
            rec(today.minusDays(5), WakeOutcome.CLEAN, secs = 20),
            rec(today.minusDays(4), WakeOutcome.CLEAN, secs = 40),
            rec(today.minusDays(3), WakeOutcome.SOFT_FAIL, snoozes = 2, secs = 600),
            rec(today.minusDays(2), WakeOutcome.CLEAN, secs = 50),
            rec(today.minusDays(1), WakeOutcome.FAIL, kind = DayKind.NEUTRAL, secs = null),
            rec(today, WakeOutcome.CLEAN, secs = 10),
        )
        val s = Stats.summary(records, today)
        assertEquals(2, s.cleanStreak)
        assertEquals(2, s.bestStreak)
        assertEquals(2, s.snoozesLast7Days)
        assertEquals(4, s.cleanLast30)
        assertEquals(0, s.failsLast30)
        assertEquals((20 + 40 + 600 + 50 + 10) / 5L, s.averageSecondsToDismiss)
        assertEquals(30, Stats.last30Days(records, today).size)
        assertEquals(WakeOutcome.CLEAN, Stats.last30Days(records, today).last().second)
    }

    @Test
    fun emptyStats() {
        val s = Stats.summary(emptyList(), LocalDate.of(2026, 12, 20))
        assertEquals(0, s.cleanStreak)
        assertNull(s.averageSecondsToDismiss)
    }

    @Test
    fun csvHasHeaderAndEscapedReason() {
        val csv = Stats.toCsv(listOf(rec(LocalDate.of(2026, 12, 1), WakeOutcome.FAIL).copy(reason = "said \"no\"")))
        val lines = csv.trim().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[1].startsWith("2026-12-01,FAIL,NORMAL"))
        assertTrue(lines[1].endsWith("\"said \"\"no\"\"\""))
    }

    @Test
    fun oemDetection() {
        assertEquals(Oem.SAMSUNG, OemDetector.detect("samsung", "samsung"))
        assertEquals(Oem.XIAOMI, OemDetector.detect("Xiaomi", "Redmi"))
        assertEquals(Oem.XIAOMI, OemDetector.detect("Xiaomi", "POCO"))
        assertEquals(Oem.ONEPLUS, OemDetector.detect("OnePlus", "OnePlus"))
        assertEquals(Oem.OPPO, OemDetector.detect("realme", "realme"))
        assertEquals(Oem.HUAWEI, OemDetector.detect("HUAWEI", "HONOR"))
        assertEquals(Oem.PIXEL, OemDetector.detect("Google", "google"))
        assertEquals(Oem.OTHER, OemDetector.detect("Fairphone", null))
    }

    @Test
    fun volumeRampAndVibrationEscalation() {
        assertEquals(0.1f, VolumeRamp.volumeAt(0, 45_000, 0.1f, 1f), 0.0001f)
        assertEquals(0.55f, VolumeRamp.volumeAt(22_500, 45_000, 0.1f, 1f), 0.0001f)
        assertEquals(1f, VolumeRamp.volumeAt(90_000, 45_000, 0.1f, 1f), 0.0001f)
        assertEquals(0.4f, VibrationPatterns.escalationLevel(0, 60_000), 0.0001f)
        assertEquals(1f, VibrationPatterns.escalationLevel(120_000, 60_000), 0.0001f)
        assertNull(VibrationPatterns.waveform(VibrationPattern.OFF, 1f))
        val w = VibrationPatterns.waveform(VibrationPattern.ESCALATING, 1f)!!
        assertEquals(w.timings.size, w.amplitudes.size)
    }
}
