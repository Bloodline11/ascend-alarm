package com.shadow.ascend.domain

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupClockRulesTest {
    private val zone = ZoneId.of("Europe/London")
    private fun ms(day: Int, h: Int, m: Int, s: Int = 0) =
        ZonedDateTime.of(2026, 12, day, h, m, s, 0, zone).toInstant().toEpochMilli()

    @Test
    fun backupIsTenMinutesAfterTheAlarm() {
        assertEquals(ms(10, 8, 55), BackupClockRules.backupMs(ms(10, 8, 45)))
    }

    @Test
    fun whileRingingThisMorningsBackupCanBeSet() {
        // Alarm rang at 08:45, backup 08:55 is ten minutes ahead.
        assertTrue(BackupClockRules.canSetNow(ms(9, 8, 45, 5), ms(9, 8, 55)))
    }

    @Test
    fun afterTheMorningTomorrowsBackupCanBeSetWhenItIsUnderADayAway() {
        // Finished at 08:58 with the next alarm 08:40 tomorrow (backup 08:50): 23h52m ahead.
        assertTrue(BackupClockRules.canSetNow(ms(9, 8, 58), BackupClockRules.backupMs(ms(10, 8, 40))))
        // The old 23.5 hour rule would have refused this one, which is why tomorrow's backup was never set.
        val ahead = BackupClockRules.backupMs(ms(10, 8, 40)) - ms(9, 8, 58)
        assertTrue(ahead > 23L * 3600_000L + 30 * 60_000L)
    }

    @Test
    fun overADayAwayIsRefusedBecauseClockWouldPutItTodayInstead() {
        // 08:46 now, backup 08:50 tomorrow is 24h04m ahead: Clock would ring at 08:50 today.
        assertFalse(BackupClockRules.canSetNow(ms(9, 8, 46), ms(10, 8, 50)))
        assertFalse(BackupClockRules.canSetNow(ms(9, 8, 50), ms(10, 8, 50)))
    }

    @Test
    fun aPastOrImminentBackupIsRefused() {
        assertFalse(BackupClockRules.canSetNow(ms(9, 9, 0), ms(9, 8, 55)))
        assertFalse(BackupClockRules.canSetNow(ms(9, 8, 54, 30), ms(9, 8, 55)))
    }

    @Test
    fun keyIsStablePerDayAndTime() {
        val k1 = BackupClockRules.key(100, ms(9, 8, 55), zone)
        assertEquals(k1, BackupClockRules.key(100, ms(9, 8, 55), zone))
        assertNotEquals(k1, BackupClockRules.key(101, ms(9, 8, 55), zone))
        assertNotEquals(k1, BackupClockRules.key(100, ms(9, 8, 50), zone))
    }
}
