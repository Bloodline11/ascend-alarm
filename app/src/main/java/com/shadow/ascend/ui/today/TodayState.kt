package com.shadow.ascend.ui.today

import com.shadow.ascend.data.ArmedAlarm
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.BedtimePlanner
import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.PacingEngine
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.LightPhase
import com.shadow.ascend.domain.LightUi
import com.shadow.ascend.domain.LightUiModel
import com.shadow.ascend.domain.LightsOutUi
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.SleepOpportunity
import com.shadow.ascend.domain.SleepSnapshot
import com.shadow.ascend.domain.Stats
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.components.formatDay
import com.shadow.ascend.ui.components.minuteOf
import com.shadow.ascend.ui.components.plural
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale

enum class DotState { CLEAN, SOFT, MISSED, EMPTY, FUTURE }

data class WeekDot(val letter: String, val state: DotState, val isToday: Boolean)

enum class FooterAction { NONE, SPEED_UP, SLOW_DOWN }

/** Everything Today shows, worked out from the engine state. Pure so it can be previewed and tested. */
data class TodayState(
    val date: LocalDate,
    val hasPlan: Boolean,
    val issues: Int,
    /** "TOMORROW, MON" */
    val heroLabel: String,
    val alarmMinute: Int?,
    val offTomorrow: Boolean,
    val nextLine: String?,
    val ringsIn: String?,
    val softWakeMinute: Int?,
    val bedByMinute: Int?,
    val paused: Boolean,
    val oneOff: Boolean,
    val resumesLine: String?,
    val goalReached: Boolean,
    val startMinute: Int,
    val goalMinute: Int,
    val currentMinute: Int,
    val stepsDone: Int,
    val totalSteps: Int,
    val earlierMinutes: Int,
    val footer: String,
    val footerAction: FooterAction,
    val streak: Int,
    val week: List<WeekDot>,
    val lightsOut: LightsOutUi = LightsOutUi(false, null),
    /** "Earlier bed tonight": under the sleep need on 3 of the last 5 nights. */
    val earlierBed: String? = null,
    /** The morning light step, only between finishing the morning and finishing the light. */
    val light: LightUi? = null,
) {
    val progress: Float get() = if (totalSteps == 0) (if (goalReached) 1f else 0f) else stepsDone.toFloat() / totalSteps
}

object TodayModel {
    fun build(
        settings: AppSettings,
        progress: ProgressState,
        armed: ArmedAlarm?,
        records: List<WakeRecord>,
        now: ZonedDateTime,
        issues: Int,
        use24h: Boolean = true,
        sleep: SleepSnapshot = SleepSnapshot(),
    ): TodayState {
        val plan = settings.plan
        val today = now.toLocalDate()
        val zone = now.zone
        val handled = records.map { it.epochDay }.toSet()
        val next = armed?.takeIf { it.triggerAtMs > now.toInstant().toEpochMilli() }
            ?.let { Instant.ofEpochMilli(it.triggerAtMs).atZone(zone) to it.epochDay }
            ?: RisePlanner.nextAlarm(now, plan, settings.overrides, progress, handled)?.let { it.trigger to it.epochDay }
        val tomorrow = today.plusDays(1)
        val tomorrowAlarm = RisePlanner.alarmDateTime(tomorrow, plan, settings.overrides, progress)
        val nextDate = next?.second?.let { LocalDate.ofEpochDay(it) }
        // Off tomorrow: there is no alarm tomorrow and the next one is later than tomorrow.
        val offTomorrow = plan.enabled && tomorrowAlarm == null && (nextDate == null || nextDate.isAfter(tomorrow))
        val heroDate = when {
            offTomorrow -> tomorrow
            nextDate != null -> nextDate
            else -> tomorrow
        }
        val heroLabel = when (heroDate) {
            today -> "Today, ${formatDay(heroDate)}"
            tomorrow -> "Tomorrow, ${formatDay(heroDate)}"
            else -> "${formatDay(heroDate)} ${heroDate.dayOfMonth}"
        }.uppercase(Locale.UK)

        val trigger = next?.first
        val alarmMinute = when {
            offTomorrow -> RisePlanner.currentWakeMinute(plan, progress)
            trigger != null -> minuteOf(trigger.toLocalTime())
            else -> null
        }
        val ringsIn = if (!offTomorrow && trigger != null) {
            val mins = java.time.Duration.between(now, trigger).toMinutes().coerceAtLeast(0)
            "Rings in ${if (mins < 60) "$mins min" else "${mins / 60} h ${mins % 60} min"}"
        } else {
            null
        }
        val nextLine = if (offTomorrow && trigger != null) {
            "Next: ${formatDay(trigger.toLocalDate())} ${formatClock(minuteOf(trigger.toLocalTime()), use24h)}"
        } else {
            null
        }
        val override = nextDate?.let { RisePlanner.overrideFor(it, settings.overrides) }
        val oneOff = !offTomorrow && override?.minuteOfDay != null
        val resumesLine = if (oneOff && nextDate != null) {
            (1L..8L).asSequence().map { nextDate.plusDays(it) }
                .firstOrNull { RisePlanner.overrideFor(it, settings.overrides) == null && RisePlanner.alarmDateTime(it, plan, settings.overrides, progress) != null }
                ?.let { d ->
                    val t = RisePlanner.alarmDateTime(d, plan, settings.overrides, progress)!!
                    "Plan resumes ${formatDay(d)} at ${formatClock(minuteOf(t.toLocalTime()), use24h)}"
                }
        } else {
            null
        }

        val softWake = if (trigger != null && !offTomorrow && settings.alarm.preAlarmEnabled) {
            minuteOf(trigger.minusMinutes(settings.alarm.safePreAlarmMinutes.toLong()).toLocalTime())
        } else {
            null
        }
        val bedBy = if (trigger != null && !offTomorrow) minuteOf(BedtimePlanner.bedtime(trigger, plan.sleepNeedMinutes).toLocalTime()) else null

        val goalReached = RisePlanner.isGoalReached(plan, progress)
        val current = RisePlanner.currentWakeMinute(plan, progress)
        val nextKind = nextDate?.let { RisePlanner.dayKind(it, plan, settings.overrides) }
        val (footer, action) = footer(settings, progress, records, nextKind, current, use24h)

        val stats = Stats.summary(records, today)
        val monday = today.with(DayOfWeek.MONDAY)
        val byDay = records.associateBy { it.epochDay }
        val letters = listOf("M", "T", "W", "T", "F")
        val week = (0..4).map { i ->
            val d = monday.plusDays(i.toLong())
            val r = byDay[d.toEpochDay()]
            val state = when {
                r != null -> when (r.outcome) {
                    WakeOutcome.CLEAN -> DotState.CLEAN
                    WakeOutcome.SOFT_FAIL -> DotState.SOFT
                    WakeOutcome.FAIL -> DotState.MISSED
                }
                d.isAfter(today) || d == today -> DotState.FUTURE
                else -> DotState.EMPTY
            }
            WeekDot(letters[i], state, d == today)
        }

        val nowMs = now.toInstant().toEpochMilli()
        val wakeDay = SleepOpportunity.wakeDayFor(armed?.epochDay, nowMs, zone)
        val lightsOut = LightsOutUi(
            visible = settings.onboarded && plan.enabled && SleepOpportunity.lightsOutVisible(now.hour),
            loggedAtMs = sleep.bedtimes[wakeDay],
        )
        val nights = SleepOpportunity.nights(records, sleep.bedtimes)
        val earlierBed = if (settings.onboarded && SleepOpportunity.shortfall(nights, today, plan.sleepNeedMinutes)) {
            "Earlier bed tonight. You had less than ${formatNeed(plan.sleepNeedMinutes)} in bed on ${SleepOpportunity.SHORT_NIGHTS_NEEDED} of your last ${SleepOpportunity.WINDOW_NIGHTS} nights."
        } else {
            null
        }
        val todayRecord = records.firstOrNull { it.epochDay == today.toEpochDay() }
        val lightUi = if (todayRecord?.dismissedAtMs != null) LightUiModel.of(sleep, today.toEpochDay(), nowMs) else null

        return TodayState(
            date = today,
            hasPlan = settings.onboarded,
            issues = issues,
            heroLabel = heroLabel,
            alarmMinute = alarmMinute,
            offTomorrow = offTomorrow,
            nextLine = nextLine,
            ringsIn = ringsIn,
            softWakeMinute = softWake,
            bedByMinute = bedBy,
            paused = plan.paused,
            oneOff = oneOff,
            resumesLine = resumesLine,
            goalReached = goalReached,
            startMinute = plan.startWakeMinute,
            goalMinute = plan.goalWakeMinute,
            currentMinute = current,
            stepsDone = RisePlanner.stepsDone(plan, progress),
            totalSteps = RisePlanner.totalSteps(plan),
            earlierMinutes = RisePlanner.clampedAdvance(plan, progress),
            footer = footer,
            footerAction = action,
            streak = stats.cleanStreak,
            week = week,
            lightsOut = lightsOut,
            earlierBed = earlierBed,
            light = lightUi?.takeIf { it.phase != LightPhase.DONE },
        )
    }

    private fun formatNeed(minutes: Int): String = if (minutes % 60 == 0) "${minutes / 60} h" else "${minutes / 60} h ${minutes % 60} min"

    /** design.md 3.13 copy table. */
    fun footer(
        settings: AppSettings,
        progress: ProgressState,
        records: List<WakeRecord>,
        nextKind: DayKind?,
        currentMinute: Int,
        use24h: Boolean = true,
    ): Pair<String, FooterAction> {
        val plan = settings.plan
        val now = formatClock(currentMinute, use24h)
        if (plan.paused) return "Paused. Resume when ready." to FooterAction.NONE
        if (RisePlanner.isGoalReached(plan, progress)) return "Holding ${formatClock(plan.goalWakeMinute, use24h)} every day." to FooterAction.NONE
        if (progress.slowDownSuggested && plan.pace.slower() != null) return "Two rough mornings. Slow to ${plan.pace.slower()!!.label}?" to FooterAction.SLOW_DOWN
        if (progress.speedUpSuggested && plan.pace.faster() != null) {
            return "${PacingEngine.EASY_STREAK_FOR_SPEED_UP.toWord()} easy mornings. Move faster?" to FooterAction.SPEED_UP
        }
        if (nextKind == DayKind.HOLD) return "Weekend. Holding $now." to FooterAction.NONE
        val last = records.filter { it.kind != DayKind.NEUTRAL }.maxByOrNull { it.epochDay }
        if (last != null && last.epochDay == progress.lastAppliedDay) {
            when (last.outcome) {
                WakeOutcome.SOFT_FAIL -> return "Held today. You snoozed." to FooterAction.NONE
                WakeOutcome.FAIL -> return if (last.epochDay !in progress.failDays) {
                    "Stepped back to $now. Two missed mornings." to FooterAction.NONE
                } else {
                    "Held today. One more miss steps back." to FooterAction.NONE
                }
                WakeOutcome.CLEAN -> Unit
            }
        }
        val need = (plan.holdDays - progress.cleanStreak).coerceAtLeast(1)
        return "Next step after ${plural(need, "more clean wake", "more clean wakes")}" to FooterAction.NONE
    }

    private fun Int.toWord(): String = when (this) {
        3 -> "Three"
        4 -> "Four"
        5 -> "Five"
        else -> toString()
    }
}
