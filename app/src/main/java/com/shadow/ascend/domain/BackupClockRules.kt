package com.shadow.ascend.domain

import java.time.Instant
import java.time.ZoneId

/**
 * Rules for the one-off backup alarm in the system Clock app, which survives a force stop of Ascend
 * (a force stop removes every alarm Ascend has registered).
 *
 * Clock puts a one-off alarm at the NEXT occurrence of its time of day, so a backup can only be set for a
 * given moment while that moment is less than 24 hours away.
 */
object BackupClockRules {
    const val OFFSET_MINUTES = 10L

    /** One minute of margin each side so a clock tick cannot push the alarm to the wrong day. */
    private const val MARGIN_MS = 60_000L
    private const val DAY_MS = 24L * 3600_000L

    fun backupMs(triggerMs: Long): Long = triggerMs + OFFSET_MINUTES * 60_000L

    /** True when Clock would place a one-off alarm at [backupMs] on the right day if asked now. */
    fun canSetNow(nowMs: Long, backupMs: Long): Boolean {
        val ahead = backupMs - nowMs
        return ahead > MARGIN_MS && ahead < DAY_MS - MARGIN_MS
    }

    /** Identifies a backup alarm so it is not set twice. */
    fun key(epochDay: Long, backupMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(backupMs).atZone(zone)
        return "$epochDay:${t.hour}:${t.minute}"
    }
}
