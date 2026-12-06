package com.shadow.ascend.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.shadow.ascend.AppContainer
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.Projection
import com.shadow.ascend.domain.RisePlanner
import java.time.LocalDate
import java.time.ZonedDateTime

class PlanViewModel(private val c: AppContainer) : ViewModel() {
    val firstTime: Boolean = !c.settings.current.onboarded

    var draft by mutableStateOf(c.settings.current.plan)
        private set

    /** Stricter than the engine: earlier than now and within 4 hours (design.md 3.3). */
    val error: String? get() = PlanModel.validate(draft)

    /** Changing the start or goal time restarts the plan; pace, weekend and sleep changes keep progress. */
    val restartsPlan: Boolean get() = firstTime || changesEndpoints(c.settings.current.plan, draft)

    fun edit(transform: (PlanConfig) -> PlanConfig) {
        draft = transform(draft)
    }

    fun projection(plan: PlanConfig): Projection {
        val progress = if (restartsPlan) ProgressState() else c.state.progress.value
        return RisePlanner.project(plan, progress, LocalDate.now(), c.settings.current.overrides)
    }

    /** Minute of the next alarm after saving the draft, for "Tomorrow stays 07:45." */
    fun nextAlarmMinuteAfterSave(): Int? {
        val progress = if (restartsPlan) ProgressState() else c.state.progress.value
        val plan = if (restartsPlan) draft.copy(startEpochDay = LocalDate.now().toEpochDay()) else draft
        val next = RisePlanner.nextAlarm(ZonedDateTime.now(), plan, c.settings.current.overrides, progress, c.state.handledDays())
        return next?.trigger?.toLocalTime()?.let { it.hour * 60 + it.minute }
    }

    fun save(): Boolean {
        if (error != null) return false
        val restart = restartsPlan
        val plan = if (restart) draft.copy(startEpochDay = LocalDate.now().toEpochDay()) else draft
        c.settings.update { it.copy(plan = plan, onboarded = true) }
        if (restart) {
            c.state.setProgress(ProgressState())
            c.state.log("plan", "Plan started: ${plan.startWakeMinute} -> ${plan.goalWakeMinute}, ${plan.pace}")
        }
        c.scheduler.scheduleNext("plan saved")
        return true
    }

    private fun changesEndpoints(a: PlanConfig, b: PlanConfig) =
        a.startWakeMinute != b.startWakeMinute || a.goalWakeMinute != b.goalWakeMinute
}
