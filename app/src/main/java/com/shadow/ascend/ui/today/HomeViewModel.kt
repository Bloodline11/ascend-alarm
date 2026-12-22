package com.shadow.ascend.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shadow.ascend.AppContainer
import com.shadow.ascend.data.ArmedAlarm
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.DayOverride
import com.shadow.ascend.domain.PacingEngine
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.data.SleepLogStore
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.SleepOpportunity
import com.shadow.ascend.domain.SleepSnapshot
import java.time.ZoneId
import com.shadow.ascend.domain.WakeRecord
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.LocalDateTime

data class HomeUi(
    val settings: AppSettings,
    val progress: ProgressState,
    val armed: ArmedAlarm?,
    val records: List<WakeRecord>,
    val nowMs: Long,
    val issues: Int = 0,
    val sleep: SleepSnapshot = SleepSnapshot(),
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val issues = MutableStateFlow(0)
    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }

    private val sleepLog = SleepLogStore.get(c.appContext)

    val ui: StateFlow<HomeUi> = combine(
        combine(c.settings.settings, c.state.progress, c.state.armed, c.state.ledger, ticker) { s, p, a, l, t ->
            HomeUi(s, p, a, l, t)
        },
        issues,
        sleepLog.log,
    ) { u, i, sl -> u.copy(issues = i, sleep = SleepSnapshot(sl.bedtimes, sl.light, sleepLog.doneDays(u.nowMs))) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            HomeUi(c.settings.current, c.state.progress.value, c.state.armed.value, c.state.ledger.value, System.currentTimeMillis()),
        )

    fun lightsOut() {
        val now = System.currentTimeMillis()
        val day = SleepOpportunity.wakeDayFor(c.state.armed.value?.epochDay, now, ZoneId.systemDefault())
        sleepLog.logLightsOut(day, now)
    }

    fun lightAction(change: (com.shadow.ascend.domain.LightDay, Long) -> com.shadow.ascend.domain.LightDay) {
        val now = System.currentTimeMillis()
        val day = LocalDate.now().toEpochDay()
        sleepLog.changeLight(day, now) { change(it, now) }
        c.scheduler.cancel(com.shadow.ascend.data.AlarmKind.LIGHT_NUDGE)
    }

    fun refreshIssues() {
        issues.value = c.reliability.check().count { it.required && !it.ok }
    }

    fun setPaused(paused: Boolean) {
        c.settings.update { it.copy(plan = it.plan.copy(paused = paused)) }
        c.scheduler.scheduleNext(if (paused) "paused" else "resumed")
    }

    fun setEnabled(enabled: Boolean) {
        c.settings.update { it.copy(plan = it.plan.copy(enabled = enabled)) }
        c.scheduler.scheduleNext(if (enabled) "enabled" else "disabled")
    }

    fun acceptSpeedUp() {
        val faster = c.settings.current.plan.pace.faster() ?: return dismissSpeedUp()
        c.settings.update { it.copy(plan = it.plan.copy(pace = faster)) }
        dismissSpeedUp()
    }

    fun dismissSpeedUp() {
        c.state.setProgress(PacingEngine.dismissSpeedUp(c.state.progress.value))
        c.scheduler.scheduleNext("speed-up answered")
    }

    /** "Two rough mornings. Slow to Gentle?" Yes. */
    fun acceptSlowDown() {
        val slower = c.settings.current.plan.pace.slower()
        if (slower != null) c.settings.update { it.copy(plan = it.plan.copy(pace = slower)) }
        dismissSlowDown()
    }

    fun dismissSlowDown() {
        c.state.setProgress(PacingEngine.dismissSlowDown(c.state.progress.value))
        c.scheduler.scheduleNext("slow-down answered")
    }

    fun setSleepNeed(minutes: Int) {
        c.settings.update { it.copy(plan = it.plan.copy(sleepNeedMinutes = minutes.coerceIn(5 * 60, 11 * 60))) }
        c.scheduler.scheduleNext("sleep need")
    }

    /** "Reset the plan? Your stats stay." Back to the start time from today; history is kept. */
    fun resetPlan() {
        c.settings.update { it.copy(plan = it.plan.copy(startEpochDay = LocalDate.now().toEpochDay(), paused = false)) }
        c.state.setProgress(ProgressState())
        c.state.log("plan", "Plan reset")
        c.scheduler.scheduleNext("plan reset")
    }

    /** Arms the 2-minute test alarm and returns when it will ring. */
    fun testAlarm(): Long = c.wakeFlow.scheduleTest()
}

class OverrideViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings

    /** Planned time for a date ignoring overrides, for display. */
    fun plannedFor(date: LocalDate): LocalDateTime? =
        RisePlanner.alarmDateTime(date, c.settings.current.plan, emptyList(), c.state.progress.value)

    fun set(date: LocalDate, minuteOfDay: Int?) {
        val today = LocalDate.now().toEpochDay()
        c.settings.update { s ->
            val kept = s.overrides.filter { it.epochDay != date.toEpochDay() && it.epochDay >= today - 1 }
            s.copy(overrides = kept + DayOverride(date.toEpochDay(), minuteOfDay))
        }
        c.scheduler.scheduleNext("override set")
    }

    fun clear(date: LocalDate) {
        c.settings.update { s -> s.copy(overrides = s.overrides.filter { it.epochDay != date.toEpochDay() }) }
        c.scheduler.scheduleNext("override cleared")
    }
}
