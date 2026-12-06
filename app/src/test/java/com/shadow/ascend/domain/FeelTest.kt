package com.shadow.ascend.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeelTest {
    private val day = 20_000L

    @Test
    fun oneRoughMorningOnlyResetsTheEasyStreak() {
        val s = PacingEngine.applyFeel(ProgressState(easyStreak = 3), day, Feel.ROUGH)
        assertFalse(s.slowDownSuggested)
        assertEquals(0, s.easyStreak)
        assertEquals(listOf(day), s.roughDays)
    }

    @Test
    fun twoRoughMorningsInThreeDaysSuggestSlowingAndCancelSpeedUp() {
        var s = ProgressState(speedUpSuggested = true)
        s = PacingEngine.applyFeel(s, day, Feel.ROUGH)
        s = PacingEngine.applyFeel(s, day + 2, Feel.ROUGH)
        assertTrue(s.slowDownSuggested)
        assertFalse(s.speedUpSuggested)
    }

    @Test
    fun roughMorningsFurtherApartDoNotSuggestSlowing() {
        var s = PacingEngine.applyFeel(ProgressState(), day, Feel.ROUGH)
        s = PacingEngine.applyFeel(s, day + 3, Feel.ROUGH)
        assertFalse(s.slowDownSuggested)
        assertEquals(listOf(day + 3), s.roughDays)
    }

    @Test
    fun reRatingTheSameDayReplacesTheRating() {
        var s = PacingEngine.applyFeel(ProgressState(), day, Feel.ROUGH)
        s = PacingEngine.applyFeel(s, day, Feel.ROUGH)
        assertFalse(s.slowDownSuggested)
        s = PacingEngine.applyFeel(s, day, Feel.EASY)
        assertTrue(s.roughDays.isEmpty())
    }

    @Test
    fun feelNeverMovesTheAlarm() {
        val start = ProgressState(advancedMinutes = 30, cleanStreak = 1)
        Feel.entries.forEach { f ->
            val s = PacingEngine.applyFeel(start, day, f)
            assertEquals(30, s.advancedMinutes)
            assertEquals(1, s.cleanStreak)
        }
    }

    @Test
    fun dismissSlowDownClearsTheSuggestion() {
        val s = PacingEngine.dismissSlowDown(ProgressState(slowDownSuggested = true, roughDays = listOf(day)))
        assertFalse(s.slowDownSuggested)
        assertTrue(s.roughDays.isEmpty())
    }

    @Test
    fun slowerPaceSteps() {
        assertEquals(Pace.FAST, Pace.AGGRESSIVE.slower())
        assertEquals(Pace.GENTLE, Pace.STANDARD.slower())
        assertNull(Pace.GENTLE.slower())
    }
}
