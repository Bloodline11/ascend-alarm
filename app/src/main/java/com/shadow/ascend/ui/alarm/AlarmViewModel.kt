package com.shadow.ascend.ui.alarm

import androidx.lifecycle.ViewModel
import com.shadow.ascend.AppContainer
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.mission.MathDifficulty
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import kotlinx.coroutines.flow.StateFlow

/** Alarm detail, sound, missions and code registration. Settings only; the engine re-arms. */
class AlarmViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings
    val progress: StateFlow<ProgressState> = c.state.progress

    fun update(transform: (AlarmConfig) -> AlarmConfig) {
        c.settings.update { it.copy(alarm = transform(it.alarm)) }
        c.scheduler.scheduleNext("alarm settings")
    }

    fun replace(index: Int, spec: MissionSpec) = editMissions { list -> if (index in list.indices) list[index] = spec }

    /** Adds a mission (max chain [MAX_MISSIONS]) and returns its index, or -1. */
    fun add(type: MissionType): Int {
        var added = -1
        editMissions { list ->
            if (list.size < MAX_MISSIONS) {
                list += defaultFor(type)
                added = list.lastIndex
            }
        }
        return added
    }

    fun remove(index: Int) = editMissions { list -> if (list.size > 1 && index in list.indices) list.removeAt(index) }

    fun move(from: Int, to: Int) = editMissions { list ->
        if (from in list.indices && to in list.indices && from != to) list.add(to, list.removeAt(from))
    }

    fun registerCode(code: String, label: String?) {
        c.settings.update { it.copy(registeredCode = code.trim(), registeredCodeLabel = label?.trim()?.ifEmpty { null }) }
        c.state.log("mission", "Registered a new QR / barcode")
    }

    fun renameCode(label: String) {
        c.settings.update { it.copy(registeredCodeLabel = label.trim().ifEmpty { null }) }
    }

    fun capabilities() = c.reliability.capabilities()

    private fun editMissions(block: (MutableList<MissionSpec>) -> Unit) {
        c.settings.update { s -> s.copy(missions = s.missions.toMutableList().also(block).toList()) }
    }

    companion object {
        /** design.md 3.4: max chain 3 (the engine allows up to 4). */
        const val MAX_MISSIONS = 3

        fun defaultFor(type: MissionType): MissionSpec = when (type) {
            MissionType.MATH -> MissionSpec(MissionType.MATH, MathDifficulty.MEDIUM, count = 3)
            MissionType.TYPING -> MissionSpec(MissionType.TYPING)
            MissionType.QR -> MissionSpec(MissionType.QR)
            MissionType.STEPS -> MissionSpec(MissionType.STEPS, targetSteps = 40)
            MissionType.SHAKE -> MissionSpec(MissionType.SHAKE, targetShakes = 50)
        }
    }
}
