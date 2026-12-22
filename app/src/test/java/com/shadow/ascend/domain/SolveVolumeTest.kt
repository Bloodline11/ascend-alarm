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
        assertEquals(listOf(1f, 0.35f, 0.15f, 0f), f)
        assertTrue(f.zipWithNext().all { (a, b) -> a > b })
    }

    @Test
    fun defaultIsQuietAbout15Percent() {
        assertEquals(SolveVolume.QUIET, AlarmConfig().solveVolume)
        assertEquals(0.15f, AlarmConfig().solveVolume.factor, 0f)
        assertEquals(false, AlarmConfig().quietWakeCheck)
    }

    @Test
    fun storedSettingsMigrateToQuietAndNoQuietCheck() {
        val old = AlarmConfig(solveVolume = SolveVolume.LOWER, quietWakeCheck = true, wakeChecks = 2, wakeCheckResponseSeconds = 60, configVersion = 0)
        val m = old.migrated()
        assertEquals(SolveVolume.QUIET, m.solveVolume)
        assertEquals(false, m.quietWakeCheck)
        assertEquals(3, m.wakeChecks)
        assertEquals(150, m.wakeCheckResponseSeconds)
        assertEquals(AlarmConfig.CONFIG_VERSION, m.configVersion)
        // A choice made after the migration is kept.
        val chosen = m.copy(solveVolume = SolveVolume.FULL, quietWakeCheck = true)
        assertEquals(SolveVolume.FULL, chosen.migrated().solveVolume)
        assertEquals(true, chosen.migrated().quietWakeCheck)
        assertEquals(SolveVolume.QUIET, AlarmConfig(solveVolume = SolveVolume.FULL).migrated().solveVolume)
        assertEquals(1, AlarmConfig(wakeChecks = 1, wakeChecksUserSet = true).migrated().wakeChecks)
    }

    @Test
    fun settingsSavedBeforeTheNewFieldsStillLoad() {
        val old = """{"rampSeconds":20,"maxSnoozes":1}"""
        val c = json.decodeFromString(AlarmConfig.serializer(), old).migrated()
        assertEquals(SolveVolume.QUIET, c.solveVolume)
        assertEquals(false, c.quietWakeCheck)
    }

    @Test
    fun anUnknownSavedLevelFallsBackToTheDefault() {
        val c = json.decodeFromString(AlarmConfig.serializer(), """{"solveVolume":"LOUDER"}""")
        assertEquals(SolveVolume.QUIET, c.solveVolume)
    }

    @Test
    fun savedLevelRoundTrips() {
        val c = AlarmConfig(solveVolume = SolveVolume.SILENT, quietWakeCheck = false, configVersion = AlarmConfig.CONFIG_VERSION)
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
