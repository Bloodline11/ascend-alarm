package com.shadow.ascend.domain

import java.time.ZonedDateTime

/**
 * Bedtime = wake minus sleep need, in real elapsed time (so the night the clocks change still
 * gives the full sleep need). Reminders fire [leads] minutes before bedtime.
 */
object BedtimePlanner {
    fun bedtime(wake: ZonedDateTime, sleepNeedMinutes: Int): ZonedDateTime =
        wake.minusMinutes(sleepNeedMinutes.toLong())

    fun reminders(
        wake: ZonedDateTime,
        sleepNeedMinutes: Int,
        leads: List<Int>,
        now: ZonedDateTime,
    ): List<ZonedDateTime> {
        val bed = bedtime(wake, sleepNeedMinutes)
        return leads.distinct().sortedDescending()
            .map { bed.minusMinutes(it.toLong()) }
            .filter { it.isAfter(now) }
    }
}
