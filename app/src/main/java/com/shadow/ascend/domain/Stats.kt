package com.shadow.ascend.domain

import java.time.LocalDate

data class StatsSummary(
    val cleanStreak: Int,
    val bestStreak: Int,
    val averageSecondsToDismiss: Long?,
    val snoozesLast7Days: Int,
    val cleanLast30: Int,
    val failsLast30: Int,
)

object Stats {
    /** Records newest first are not required: everything is sorted here. Neutral days are skipped. */
    fun summary(records: List<WakeRecord>, today: LocalDate): StatsSummary {
        val counted = records.filter { it.kind != DayKind.NEUTRAL }.sortedBy { it.epochDay }
        var best = 0
        var run = 0
        for (r in counted) {
            run = if (r.outcome == WakeOutcome.CLEAN) run + 1 else 0
            best = maxOf(best, run)
        }
        val t = today.toEpochDay()
        val last30 = counted.filter { it.epochDay > t - 30 }
        val dismiss = last30.mapNotNull { it.secondsToDismiss }.filter { it >= 0 }
        return StatsSummary(
            cleanStreak = run,
            bestStreak = best,
            averageSecondsToDismiss = if (dismiss.isEmpty()) null else dismiss.sum() / dismiss.size,
            snoozesLast7Days = records.filter { it.epochDay > t - 7 }.sumOf { it.snoozes },
            cleanLast30 = last30.count { it.outcome == WakeOutcome.CLEAN },
            failsLast30 = last30.count { it.outcome == WakeOutcome.FAIL },
        )
    }

    fun last30Days(records: List<WakeRecord>, today: LocalDate): List<Pair<LocalDate, WakeOutcome?>> {
        val byDay = records.associateBy { it.epochDay }
        return (29 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            d to byDay[d.toEpochDay()]?.outcome
        }
    }

    fun toCsv(records: List<WakeRecord>): String = buildString {
        append("date,outcome,day_kind,scheduled_ms,first_ring_ms,dismissed_ms,seconds_to_dismiss,snoozes,wake_checks_passed,wake_check_missed,checklist_done,reason\n")
        for (r in records.sortedBy { it.epochDay }) {
            append(LocalDate.ofEpochDay(r.epochDay)).append(',')
            append(r.outcome.name).append(',')
            append(r.kind.name).append(',')
            append(r.scheduledAtMs).append(',')
            append(r.firstRingAtMs ?: "").append(',')
            append(r.dismissedAtMs ?: "").append(',')
            append(r.secondsToDismiss ?: "").append(',')
            append(r.snoozes).append(',')
            append(r.wakeChecksPassed).append(',')
            append(r.wakeCheckMissed).append(',')
            append(r.checklistDone).append(',')
            append('"').append(r.reason.replace("\"", "\"\"")).append('"').append('\n')
        }
    }
}
