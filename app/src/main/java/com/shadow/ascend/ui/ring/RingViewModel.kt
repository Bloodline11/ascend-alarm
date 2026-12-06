package com.shadow.ascend.ui.ring

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.shadow.ascend.AppContainer
import com.shadow.ascend.alarm.RingController
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import com.shadow.ascend.domain.mission.MissionChainState
import kotlinx.coroutines.flow.StateFlow

class RingViewModel(private val c: AppContainer) : ViewModel() {
    val session: StateFlow<RingSession?> = c.state.session

    var chain by mutableStateOf<MissionChainState?>(null)
        private set
    var snoozing by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var missionStartedAt by mutableLongStateOf(0L)
        private set

    /** Set once the mission chain is finished; the screen then shows the morning checklist. */
    var finishedDay by mutableStateOf<Long?>(null)
        private set
    var finishedWasTest by mutableStateOf(false)
        private set

    private var chainKey: String? = null

    val registeredCode: String? get() = c.settings.current.registeredCode

    fun onSession(s: RingSession?) {
        if (s == null || s.phase != RingPhase.RINGING) return
        val key = "${s.id}:${s.ringSeq}"
        if (key == chainKey) return
        chainKey = key
        val settings = c.settings.current
        val missions = MissionChainState.resolve(settings.missions, c.reliability.capabilities(), settings.registeredCode)
        chain = MissionChainState.of(missions, s.missionIndex)
        snoozing = false
        notice = if (s.wakeCheckMissed) "You missed the Wake-Up Check. Mission again." else null
        missionStartedAt = System.currentTimeMillis()
        finishedDay = null
    }

    fun canSnooze(s: RingSession): Boolean = c.wakeFlow.canSnooze(s)

    fun snoozeMinutes(): Int = c.settings.current.alarm.safeSnoozeMinutes

    fun snoozesLeft(s: RingSession): Int = (c.settings.current.alarm.safeMaxSnoozes - s.snoozesUsed).coerceAtLeast(0)

    fun onMissionDone(index: Int) {
        val current = chain ?: return
        if (current.index != index || current.isComplete) return
        val next = current.completeCurrent()
        chain = next
        missionStartedAt = System.currentTimeMillis()
        notice = null
        if (next.isComplete) {
            val s = session.value
            finishedDay = s?.epochDay
            finishedWasTest = s?.isTest == true
            c.wakeFlow.completeMission()
        } else {
            c.wakeFlow.setMissionIndex(next.index)
        }
    }

    fun onMissionFailed(index: Int, reason: String) {
        val current = chain ?: return
        if (current.index != index) return
        chain = current.fallbackCurrent()
        notice = reason
        missionStartedAt = System.currentTimeMillis()
    }

    fun startSnooze() {
        snoozing = true
    }

    fun cancelSnooze() {
        snoozing = false
    }

    fun onSnoozeMissionDone() {
        snoozing = false
        c.wakeFlow.snooze()
    }

    fun passWakeCheck() = c.wakeFlow.passWakeCheck()

    fun interaction() = RingController.interaction()

    fun saveChecklist(done: Int) {
        val day = finishedDay ?: return
        if (!finishedWasTest) c.wakeFlow.saveChecklist(day, done)
    }
}
