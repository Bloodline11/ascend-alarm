package com.shadow.ascend.domain

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/** Settings for the sleep science pack. Lives inside [AppSettings]. */
@Serializable
data class SleepScienceConfig(
    /** Gentle nudge 20 minutes after the morning finishes if the light timer was not started. */
    val lightReminder: Boolean = true,
    val caffeineReminder: Boolean = true,
    /** Hours before bedtime. Always read through [safeCaffeineHours]. */
    val caffeineHoursBeforeBed: Int = CaffeineRules.DEFAULT_HOURS,
) {
    val safeCaffeineHours: Int get() = CaffeineRules.clamp(caffeineHoursBeforeBed)
}

object CaffeineRules {
    const val MIN_HOURS = 6
    const val MAX_HOURS = 10
    const val DEFAULT_HOURS = 8

    fun clamp(hours: Int): Int = hours.coerceIn(MIN_HOURS, MAX_HOURS)

    /** Real elapsed time before bedtime, so the DST night cannot shift it. */
    fun cutOff(bedtime: ZonedDateTime, hours: Int): ZonedDateTime = bedtime.minusMinutes(clamp(hours) * 60L)
}

object LightRules {
    const val TARGET_MS = 30 * 60_000L
    const val NUDGE_AFTER_MS = 20 * 60_000L

    fun nudgeAt(morningFinishedAtMs: Long): Long = morningFinishedAtMs + NUDGE_AFTER_MS
}

/** The timer for one morning's light step. Pure: [now] is passed in. */
@Serializable
data class LightDay(
    val epochDay: Long = Long.MIN_VALUE,
    val accumulatedMs: Long = 0,
    /** Set while the timer is running. */
    val runningSinceMs: Long? = null,
    val markedDone: Boolean = false,
) {
    val running: Boolean get() = runningSinceMs != null
    fun elapsedMs(now: Long): Long =
        (accumulatedMs + (runningSinceMs?.let { (now - it).coerceAtLeast(0) } ?: 0L)).coerceAtLeast(0)
    fun remainingMs(now: Long): Long = (LightRules.TARGET_MS - elapsedMs(now)).coerceAtLeast(0)
    fun complete(now: Long): Boolean = markedDone || elapsedMs(now) >= LightRules.TARGET_MS
    /** Started at all (running, paused or finished). Stops the nudge. */
    val started: Boolean get() = running || accumulatedMs > 0 || markedDone

    fun start(now: Long): LightDay = if (running || markedDone) this else copy(runningSinceMs = now)
    fun pause(now: Long): LightDay = if (!running) this else copy(accumulatedMs = elapsedMs(now), runningSinceMs = null)
    fun done(now: Long): LightDay = copy(accumulatedMs = elapsedMs(now), runningSinceMs = null, markedDone = true)
}

object LightStreak {
    /** Consecutive days ending today, or ending yesterday if today is not done yet (the day is not lost until it is over). */
    fun streak(doneDays: Set<Long>, today: Long): Int {
        var day = if (today in doneDays) today else today - 1
        var n = 0
        while (day in doneDays) {
            n++
            day--
        }
        return n
    }
}

/** Wake time consistency over the last 14 mornings, from the times he actually proved he was awake. */
data class Consistency(
    val count: Int,
    /** Median proved wake time, minutes from midnight. */
    val usualMinute: Int,
    /** Furthest any of the mornings was from the usual time. */
    val withinMinutes: Int,
    val onTarget: Boolean,
)

object WakeConsistency {
    const val WINDOW_DAYS = 14
    const val TARGET_MINUTES = 30
    const val MIN_MORNINGS = 4

    fun compute(records: List<WakeRecord>, today: LocalDate, zone: ZoneId): Consistency? {
        val from = today.toEpochDay() - (WINDOW_DAYS - 1)
        val minutes = records
            .filter { it.epochDay in from..today.toEpochDay() }
            .mapNotNull { r -> r.dismissedAtMs?.let { wakeMinute(it, zone) } }
        if (minutes.size < MIN_MORNINGS) return null
        val sorted = minutes.sorted()
        val usual = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        val within = sorted.maxOf { abs(it - usual) }
        return Consistency(sorted.size, Math.floorMod(usual, 1440), within, within <= TARGET_MINUTES)
    }

    /** Minutes from midnight, but a time after 18:00 counts as before midnight so a 23:50 and a 00:10 wake sit close together. */
    fun wakeMinute(ms: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime()
        val m = t.hour * 60 + t.minute
        return if (m >= 18 * 60) m - 1440 else m
    }

    fun insight(c: Consistency): String = when {
        c.onTarget -> "Steady. Regular wake times, weekends included, are associated with better health outcomes in large studies. That is not proof they cause them."
        c.withinMinutes <= 60 -> "Close. Pulling the furthest mornings in towards your usual time is the aim, weekends included."
        else -> "Your mornings are spread out. Regular wake times are associated with better health outcomes in large studies, not proven to cause them."
    }
}

data class SleepNight(val epochDay: Long, val bedMs: Long, val wakeMs: Long) {
    val opportunityMinutes: Int get() = ((wakeMs - bedMs) / 60_000L).toInt()
}

object SleepOpportunity {
    const val SHORT_NIGHTS_NEEDED = 3
    const val WINDOW_NIGHTS = 5
    private const val MIN_PLAUSIBLE = 2 * 60
    private const val MAX_PLAUSIBLE = 16 * 60

    /** Nights with both a logged bedtime and a proved wake time. Anything else is skipped, never guessed. */
    fun nights(records: List<WakeRecord>, bedLog: Map<Long, Long>): List<SleepNight> =
        records.sortedBy { it.epochDay }.mapNotNull { r ->
            val wake = r.dismissedAtMs ?: return@mapNotNull null
            val bed = bedLog[r.epochDay] ?: return@mapNotNull null
            val n = SleepNight(r.epochDay, bed, wake)
            if (n.opportunityMinutes in MIN_PLAUSIBLE..MAX_PLAUSIBLE) n else null
        }

    fun averageMinutes(nights: List<SleepNight>, today: LocalDate, days: Int = 14): Int? {
        val from = today.toEpochDay() - (days - 1)
        val recent = nights.filter { it.epochDay in from..today.toEpochDay() }
        return if (recent.isEmpty()) null else recent.sumOf { it.opportunityMinutes } / recent.size
    }

    /** Under the sleep need on at least 3 of the last 5 mornings. Unlogged mornings are skipped. */
    fun shortfall(nights: List<SleepNight>, today: LocalDate, needMinutes: Int): Boolean {
        val from = today.toEpochDay() - (WINDOW_NIGHTS - 1)
        val recent = nights.filter { it.epochDay in from..today.toEpochDay() }
        return recent.count { it.opportunityMinutes < needMinutes } >= SHORT_NIGHTS_NEEDED
    }

    /** Which wake day a "Lights out" tap belongs to: the armed alarm's day, else the next morning by the clock. */
    fun wakeDayFor(armedEpochDay: Long?, nowMs: Long, zone: ZoneId): Long {
        if (armedEpochDay != null) return armedEpochDay
        val t = Instant.ofEpochMilli(nowMs).atZone(zone)
        return t.toLocalDate().toEpochDay() + if (t.hour >= 12) 1 else 0
    }

    /** The Lights out button shows in the evening and the small hours. */
    fun lightsOutVisible(hour: Int): Boolean = hour >= 19 || hour < 3
}

/** What the screens need from the sleep log, as plain values. */
data class SleepSnapshot(
    val bedtimes: Map<Long, Long> = emptyMap(),
    val light: LightDay = LightDay(),
    val lightDoneDays: Set<Long> = emptySet(),
)

enum class LightPhase { IDLE, RUNNING, PAUSED, DONE }

data class LightUi(val phase: LightPhase, val remainingMs: Long, val streak: Int) {
    val minutesLeft: Int get() = ((remainingMs + 59_999L) / 60_000L).toInt()
    val clock: String get() = "%d:%02d".format(remainingMs / 60_000L, (remainingMs / 1000L) % 60)
}

object LightUiModel {
    fun of(snapshot: SleepSnapshot, epochDay: Long, now: Long): LightUi {
        val day = snapshot.light.takeIf { it.epochDay == epochDay } ?: LightDay(epochDay = epochDay)
        val done = snapshot.lightDoneDays + (if (day.complete(now)) setOf(epochDay) else emptySet())
        val phase = when {
            day.complete(now) -> LightPhase.DONE
            day.running -> LightPhase.RUNNING
            day.accumulatedMs > 0 -> LightPhase.PAUSED
            else -> LightPhase.IDLE
        }
        return LightUi(phase, day.remainingMs(now), LightStreak.streak(done, epochDay))
    }
}

/** Today screen extras. */
data class LightsOutUi(val visible: Boolean, val loggedAtMs: Long?)
