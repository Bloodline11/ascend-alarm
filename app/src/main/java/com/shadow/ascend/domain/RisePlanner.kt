package com.shadow.ascend.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

/** A concrete alarm: the plan date it belongs to and the instant it rings. */
data class AlarmSlot(
    val epochDay: Long,
    val trigger: ZonedDateTime,
    val kind: DayKind,
    val isOverride: Boolean,
)

data class PlanDay(val date: LocalDate, val alarm: LocalDateTime?, val stepsDone: Int, val kind: DayKind)

data class Projection(val days: List<PlanDay>, val finishDate: LocalDate?)

/**
 * Pure Rise Plan maths. The wake time for a date is
 * `date at 00:00 + startWakeMinute - advancedMinutes` so a plan that crosses midnight lands on
 * the previous evening instead of jumping a whole day.
 */
object RisePlanner {
    const val MINUTES_PER_DAY = 1440

    fun validate(plan: PlanConfig): String? {
        if (plan.startWakeMinute !in 0 until MINUTES_PER_DAY || plan.goalWakeMinute !in 0 until MINUTES_PER_DAY) {
            return "Times must be within the day."
        }
        val raw = Math.floorMod(plan.startWakeMinute - plan.goalWakeMinute, MINUTES_PER_DAY)
        if (raw > PlanConfig.MAX_SHIFT_MINUTES) return "Your goal must be earlier than your current wake time."
        return null
    }

    /** How many minutes earlier the goal is than the start. 0 when invalid or already there. */
    fun distanceMinutes(plan: PlanConfig): Int {
        val raw = Math.floorMod(plan.startWakeMinute - plan.goalWakeMinute, MINUTES_PER_DAY)
        return if (raw > PlanConfig.MAX_SHIFT_MINUTES) 0 else raw
    }

    fun totalSteps(plan: PlanConfig): Int {
        val d = distanceMinutes(plan)
        return if (d == 0) 0 else (d + plan.stepMinutes - 1) / plan.stepMinutes
    }

    fun clampedAdvance(plan: PlanConfig, progress: ProgressState): Int =
        progress.advancedMinutes.coerceIn(0, distanceMinutes(plan))

    fun stepsDone(plan: PlanConfig, progress: ProgressState): Int {
        val adv = clampedAdvance(plan, progress)
        return minOf(totalSteps(plan), (adv + plan.stepMinutes - 1) / plan.stepMinutes)
    }

    fun isGoalReached(plan: PlanConfig, progress: ProgressState): Boolean =
        progress.advancedMinutes >= distanceMinutes(plan)

    /** Signed minutes from the plan date's midnight. Negative means the previous evening. */
    fun wakeOffsetMinutes(plan: PlanConfig, progress: ProgressState): Int =
        plan.startWakeMinute - clampedAdvance(plan, progress)

    /** Current plan wake time as a clock minute (0..1439), for display. */
    fun currentWakeMinute(plan: PlanConfig, progress: ProgressState): Int =
        Math.floorMod(wakeOffsetMinutes(plan, progress), MINUTES_PER_DAY)

    fun isWeekend(date: LocalDate): Boolean =
        date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

    fun overrideFor(date: LocalDate, overrides: List<DayOverride>): DayOverride? =
        overrides.firstOrNull { it.epochDay == date.toEpochDay() }

    fun dayKind(date: LocalDate, plan: PlanConfig, overrides: List<DayOverride>): DayKind = when {
        overrideFor(date, overrides) != null || plan.paused -> DayKind.NEUTRAL
        isWeekend(date) && plan.weekendMode != WeekendMode.SAME_AS_WEEKDAYS -> DayKind.HOLD
        else -> DayKind.NORMAL
    }

    /** Wall-clock alarm for a plan date, or null when there is no alarm that day. */
    fun alarmDateTime(
        date: LocalDate,
        plan: PlanConfig,
        overrides: List<DayOverride>,
        progress: ProgressState,
    ): LocalDateTime? {
        if (!plan.enabled) return null
        val midnight = date.atStartOfDay()
        overrideFor(date, overrides)?.let { o ->
            return o.minuteOfDay?.let { midnight.plusMinutes(it.toLong()) }
        }
        var offset = wakeOffsetMinutes(plan, progress)
        if (isWeekend(date) && plan.weekendMode == WeekendMode.SLEEP_IN) offset += plan.cappedSleepInMinutes
        return midnight.plusMinutes(offset.toLong())
    }

    /**
     * The next alarm strictly after [now], skipping plan dates already [handledDays] (rung,
     * resolved or currently ringing). Gaps on DST days resolve forwards (01:30 on the last
     * Sunday of March rings at 02:30 BST); overlaps take the earlier instant.
     */
    fun nextAlarm(
        now: ZonedDateTime,
        plan: PlanConfig,
        overrides: List<DayOverride>,
        progress: ProgressState,
        handledDays: Set<Long> = emptySet(),
    ): AlarmSlot? {
        val today = now.toLocalDate()
        for (i in -1L..8L) {
            val date = today.plusDays(i)
            if (date.toEpochDay() in handledDays) continue
            val local = alarmDateTime(date, plan, overrides, progress) ?: continue
            val trigger = ZonedDateTime.of(local, now.zone)
            if (trigger.isAfter(now)) {
                return AlarmSlot(
                    epochDay = date.toEpochDay(),
                    trigger = trigger,
                    kind = dayKind(date, plan, overrides),
                    isOverride = overrideFor(date, overrides) != null,
                )
            }
        }
        return null
    }

    /** Simulates clean wakes from [from] to show the calendar and the projected finish date. */
    fun project(
        plan: PlanConfig,
        progress: ProgressState,
        from: LocalDate,
        overrides: List<DayOverride> = emptyList(),
        maxDays: Int = 400,
    ): Projection {
        val days = mutableListOf<PlanDay>()
        var p = progress
        var date = from
        repeat(maxDays) {
            val kind = dayKind(date, plan, overrides)
            days += PlanDay(date, alarmDateTime(date, plan, overrides, p), stepsDone(plan, p), kind)
            if (isGoalReached(plan, p)) return Projection(days, date)
            if (plan.paused || !plan.enabled) return Projection(days, null)
            p = PacingEngine.apply(p, plan, date, WakeOutcome.CLEAN, easy = false, kind = kind)
            date = date.plusDays(1)
        }
        return Projection(days, null)
    }
}
