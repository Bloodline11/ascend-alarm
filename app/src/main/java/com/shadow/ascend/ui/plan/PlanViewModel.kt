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

class PlanViewModel(private val c: AppContainer) : ViewModel() {
    val firstTime: Boolean = !c.settings.current.onboarded

    var draft by mutableStateOf(c.settings.current.plan)
        private set

    val error: String? get() = RisePlanner.validate(draft)

    /** Changing the start or goal time restarts the plan; pace, weekend and sleep changes keep progress. */
    val restartsPlan: Boolean get() = firstTime || changesEndpoints(c.settings.current.plan, draft)

    fun edit(transform: (PlanConfig) -> PlanConfig) {
        draft = transform(draft)
    }

    fun projection(plan: PlanConfig): Projection {
        val progress = if (restartsPlan) ProgressState() else c.state.progress.value
        return RisePlanner.project(plan, progress, LocalDate.now(), c.settings.current.overrides)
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
