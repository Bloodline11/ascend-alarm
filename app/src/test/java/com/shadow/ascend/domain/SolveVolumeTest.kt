package com.shadow.ascend.domain

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SolveVolumeTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @Test
    fun factorsGoFromFullDownToSilent() {
        val f = SolveVolume.entries.map { it.factor }
        assertEquals(listOf(1f, 0.35f, 0.12f, 0f), f)
        assertTrue(f.zipWithNext().all { (a, b) -> a > b })
    }

    @Test
    fun defaultKeepsTheOldFixedBehaviour() {
        assertEquals(SolveVolume.LOWER, AlarmConfig().solveVolume)
        assertEquals(0.35f, AlarmConfig().solveVolume.factor, 0f)
    }

    @Test
    fun settingsSavedBeforeTheNewFieldsStillLoad() {
        val old = """{"rampSeconds":20,"maxSnoozes":1}"""
        val c = json.decodeFromString(AlarmConfig.serializer(), old)
        assertEquals(SolveVolume.LOWER, c.solveVolume)
        assertTrue(c.quietWakeCheck)
    }

    @Test
    fun anUnknownSavedLevelFallsBackToTheDefault() {
        val c = json.decodeFromString(AlarmConfig.serializer(), """{"solveVolume":"LOUDER"}""")
        assertEquals(SolveVolume.LOWER, c.solveVolume)
    }

    @Test
    fun savedLevelRoundTrips() {
        val c = AlarmConfig(solveVolume = SolveVolume.SILENT, quietWakeCheck = false)
        val back = json.decodeFromString(AlarmConfig.serializer(), json.encodeToString(AlarmConfig.serializer(), c))
        assertEquals(SolveVolume.SILENT, back.solveVolume)
        assertEquals(false, back.quietWakeCheck)
    }

    @Test
    fun quietCheckPeriodIsThirtySecondsWhenOn() {
        assertEquals(30_000L, WakeCheckRules.quietMs(true, 60))
        assertEquals(30_000L, WakeCheckRules.quietMs(true, 180))
    }

    @Test
    fun quietCheckIsOffWhenTheSettingIsOff() {
        assertEquals(0L, WakeCheckRules.quietMs(false, 60))
    }

    @Test
    fun quietPeriodNeverPassesHalfTheResponseWindow() {
        // The window is clamped to 30 to 180 s, so a short window gets a shorter quiet period.
        assertEquals(15_000L, WakeCheckRules.quietMs(true, 30))
        assertEquals(15_000L, WakeCheckRules.quietMs(true, 10))
        (30..180 step 5).forEach { w ->
            assertTrue(WakeCheckRules.quietMs(true, w) * 2 <= w * 1000L)
        }
    }
}
