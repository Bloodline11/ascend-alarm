package com.shadow.ascend.ui.stats

import com.shadow.ascend.domain.Consistency
import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.SleepOpportunity
import com.shadow.ascend.domain.WakeConsistency
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.Stats
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import com.shadow.ascend.ui.components.formatMinSec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class StatsRange(val label: String, val days: Int?) { D30("30 days", 30), D90("90 days", 90), ALL("All", null) }

data class ChartDay(
    val date: LocalDate,
    /** Minutes from midnight; can be negative for an alarm before midnight. */
    val target: Int?,
    val actual: Int?,
    val outcome: WakeOutcome?,
)

data class DayRow(val date: LocalDate, val target: Int?, val actual: Int?, val outcome: WakeOutcome?, val record: WakeRecord?)

data class StatsState(
    val range: StatsRange,
    val hasData: Boolean,
    val streak: Int,
    val best: Int,
    val successPercent: Int?,
    val successLine: String,
    val avgDismiss: String,
    val days: List<ChartDay>,
    val planTarget: Int,
    val chartDescription: String,
    val stepsDone: Int,
    val totalSteps: Int,
    val goalMinute: Int,
    val doneMinutes: Int,
    val totalMinutes: Int,
    val week: List<DayRow>,
    val consistency: Consistency? = null,
    val consistencyInsight: String = "",
    /** Average hours in bed over the last 14 mornings that have a logged bedtime. */
    val sleepAverageMinutes: Int? = null,
    val sleepNeedMinutes: Int = 0,
    val nightsLogged: Int = 0,
)

object StatsModel {
    /** Times after 18:00 belong to the evening before the plan date, so they sort before 00:00. */
    fun signedMinute(ms: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime()
        val m = t.hour * 60 + t.minute
        return if (m >= 18 * 60) m - 1440 else m
    }

    fun build(
        records: List<WakeRecord>,
        plan: PlanConfig,
        progress: ProgressState,
        range: StatsRange,
        today: LocalDate,
        zone: ZoneId,
        bedtimes: Map<Long, Long> = emptyMap(),
    ): StatsState {
        val sorted = records.sortedBy { it.epochDay }
        val first = sorted.firstOrNull()?.let { LocalDate.ofEpochDay(it.epochDay) }
        val start = when (val n = range.days) {
            null -> first ?: today.minusDays(29)
            else -> today.minusDays((n - 1).toLong())
        }
        val byDay = sorted.associateBy { it.epochDay }
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.map { d ->
            val r = byDay[d.toEpochDay()]
            ChartDay(
                date = d,
                target = r?.let { signedMinute(it.scheduledAtMs, zone) },
                actual = r?.dismissedAtMs?.let { signedMinute(it, zone) },
                outcome = r?.outcome,
            )
        }.toList()
        val inRange = sorted.filter { it.epochDay >= start.toEpochDay() && it.kind != DayKind.NEUTRAL }
        val clean = inRange.count { it.outcome == WakeOutcome.CLEAN }
        val summary = Stats.summary(records, today)
        val dismiss = inRange.mapNotNull { it.secondsToDismiss }.filter { it >= 0 }
        val firstTarget = days.firstNotNullOfOrNull { it.target }
        val lastTarget = days.lastOrNull { it.target != null }?.target
        val describe = if (inRange.isEmpty()) {
            "Wake time chart. No wakes yet."
        } else {
            "Wake time over ${range.label}. Target moved from ${clock(firstTarget)} to ${clock(lastTarget)}. ${clean} clean ${if (clean == 1) "wake" else "wakes"} of ${inRange.size}."
        }
        val total = RisePlanner.totalSteps(plan)
        val week = (6 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            val r = byDay[d.toEpochDay()]
            DayRow(d, r?.let { signedMinute(it.scheduledAtMs, zone) }, r?.dismissedAtMs?.let { signedMinute(it, zone) }, r?.outcome, r)
        }.reversed()
        val consistency = WakeConsistency.compute(records, today, zone)
        val nights = SleepOpportunity.nights(records, bedtimes)
        val recentNights = nights.count { it.epochDay > today.toEpochDay() - 14 }
        return StatsState(
            range = range,
            hasData = inRange.isNotEmpty(),
            streak = summary.cleanStreak,
            best = summary.bestStreak,
            successPercent = if (inRange.isEmpty()) null else (clean * 100 + inRange.size / 2) / inRange.size,
            successLine = if (inRange.isEmpty()) "No wakes yet" else "$clean of ${inRange.size}",
            avgDismiss = if (dismiss.isEmpty()) "0:00" else formatMinSec(dismiss.sum() / dismiss.size),
            days = days,
            planTarget = RisePlanner.currentWakeMinute(plan, progress),
            chartDescription = describe,
            stepsDone = RisePlanner.stepsDone(plan, progress),
            totalSteps = total,
            goalMinute = plan.goalWakeMinute,
            doneMinutes = RisePlanner.clampedAdvance(plan, progress),
            totalMinutes = RisePlanner.distanceMinutes(plan),
            week = week,
            consistency = consistency,
            consistencyInsight = consistency?.let { WakeConsistency.insight(it) } ?: "",
            sleepAverageMinutes = SleepOpportunity.averageMinutes(nights, today),
            sleepNeedMinutes = plan.sleepNeedMinutes,
            nightsLogged = recentNights,
        )
    }

    private fun clock(m: Int?): String = m?.let { "%02d:%02d".format(Math.floorMod(it, 1440) / 60, Math.floorMod(it, 1440) % 60) } ?: "Off"
}
