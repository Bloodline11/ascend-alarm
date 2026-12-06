package com.shadow.ascend.ui.plan

import com.shadow.ascend.domain.DayKind
import com.shadow.ascend.domain.Pace
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.Projection
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.ui.components.formatDate
import com.shadow.ascend.ui.components.formatShortDate
import com.shadow.ascend.ui.components.minuteOf
import java.time.LocalDate

enum class StepStatus { DONE, CURRENT, FUTURE }

data class ScheduleRow(val minute: Int, val range: String, val status: StepStatus, val hasHold: Boolean)

data class PlanTabState(
    val plan: PlanConfig,
    val progress: Float,
    val totalSteps: Int,
    val stepsDone: Int,
    val currentMinute: Int,
    val goalReached: Boolean,
    val finishDate: LocalDate?,
    val paceLine: String,
    val schedule: List<ScheduleRow>,
    val slowDownOffer: Pace?,
)

/** One point per projected day, for the setup step chart: minute of the weekday alarm. */
data class ProjectionPoint(val dayIndex: Int, val minute: Int)

object PlanModel {
    fun paceLine(plan: PlanConfig): String {
        val days = if (plan.holdDays == 1) "every clean day" else "every ${plan.holdDays} clean days"
        return "${plan.pace.label}: ${plan.stepMinutes} min $days"
    }

    fun paceSubtitle(pace: Pace): String = when (pace) {
        Pace.GENTLE -> "10 min every 3 days"
        Pace.STANDARD -> "15 min every 2 days"
        Pace.FAST -> "15 min every day"
        Pace.AGGRESSIVE -> "30 min every day"
        Pace.CUSTOM -> "Your own pace"
    }

    fun tab(plan: PlanConfig, progress: ProgressState, projection: Projection): PlanTabState {
        val total = RisePlanner.totalSteps(plan)
        val done = RisePlanner.stepsDone(plan, progress)
        return PlanTabState(
            plan = plan,
            progress = if (total == 0) 0f else done.toFloat() / total,
            totalSteps = total,
            stepsDone = done,
            currentMinute = RisePlanner.currentWakeMinute(plan, progress),
            goalReached = RisePlanner.isGoalReached(plan, progress),
            finishDate = projection.finishDate,
            paceLine = paceLine(plan),
            schedule = schedule(plan, progress, projection),
            slowDownOffer = if (progress.slowDownSuggested) plan.pace.slower() else null,
        )
    }

    /**
     * Steps as rows: finished steps (no dates, they are history), then the projected steps grouped
     * by step index with the dates they cover. Weekend hold days fold into the range.
     */
    fun schedule(plan: PlanConfig, progress: ProgressState, projection: Projection): List<ScheduleRow> {
        val rows = mutableListOf<ScheduleRow>()
        val done = RisePlanner.stepsDone(plan, progress)
        for (i in 0 until done) {
            rows += ScheduleRow(Math.floorMod(plan.startWakeMinute - i * plan.stepMinutes, 1440), "Done", StepStatus.DONE, false)
        }
        val groups = mutableListOf<MutableList<com.shadow.ascend.domain.PlanDay>>()
        projection.days.forEach { d ->
            val last = groups.lastOrNull()
            if (last != null && last.first().stepsDone == d.stepsDone) last += d else groups += mutableListOf(d)
        }
        groups.forEachIndexed { gi, g ->
            val weekday = g.firstOrNull { it.kind == DayKind.NORMAL && it.alarm != null } ?: g.firstOrNull { it.alarm != null }
            val minute = weekday?.alarm?.let { minuteOf(it.toLocalTime()) } ?: return@forEachIndexed
            val first = g.first().date
            val last = g.last().date
            val isFinal = gi == groups.lastIndex && projection.finishDate != null
            val range = when {
                isFinal -> "From ${formatDate(first)}"
                first == last -> formatDate(first)
                first.month == last.month -> "${formatDate(first).substringBeforeLast(' ')} to ${formatDate(last)}"
                else -> "${formatDate(first)} to ${formatDate(last)}"
            }
            rows += ScheduleRow(minute, range, if (gi == 0) StepStatus.CURRENT else StepStatus.FUTURE, g.any { it.kind == DayKind.HOLD })
        }
        return rows
    }

    /** Weekday alarm minute for each projected day (weekend sleep-ins skipped so the line only rises). */
    fun points(projection: Projection): List<ProjectionPoint> = projection.days.mapIndexedNotNull { i, d ->
        if (d.kind == DayKind.HOLD) return@mapIndexedNotNull null
        d.alarm?.let { ProjectionPoint(i, minuteOf(it.toLocalTime())) }
    }

    /** design.md 3.3: the goal must be earlier than now, and at most 4 hours away. */
    fun validate(plan: PlanConfig): String? {
        RisePlanner.validate(plan)?.let { return "Pick a goal earlier than your current time." }
        val d = RisePlanner.distanceMinutes(plan)
        if (d == 0) return "Pick a goal earlier than your current time."
        if (d > 4 * 60) return "That is more than 4 hours. Try a closer goal first."
        return null
    }

    fun shortDate(d: LocalDate) = formatShortDate(d)
}
