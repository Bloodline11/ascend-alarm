package com.shadow.ascend.domain.mission

/** A sequence of missions (e.g. steps then QR). Completing the last one dismisses the alarm. */
data class MissionChainState(
    val missions: List<MissionSpec>,
    val index: Int = 0,
    val fallbackIndices: Set<Int> = emptySet(),
) {
    val current: MissionSpec? get() = missions.getOrNull(index)
    val isComplete: Boolean get() = index >= missions.size
    val position: String get() = "${(index + 1).coerceAtMost(missions.size)} of ${missions.size}"

    fun completeCurrent(): MissionChainState = if (isComplete) this else copy(index = index + 1)

    /** Swap the current mission for the emergency maths set (sensor or camera failure). */
    fun fallbackCurrent(): MissionChainState {
        if (isComplete) return this
        val list = missions.toMutableList()
        list[index] = MissionSpec.EMERGENCY
        return copy(missions = list, fallbackIndices = fallbackIndices + index)
    }

    companion object {
        fun of(missions: List<MissionSpec>, index: Int = 0): MissionChainState {
            val list = missions.ifEmpty { listOf(MissionSpec()) }.take(MissionSpec.MAX_CHAIN)
            return MissionChainState(list, index.coerceIn(0, list.size))
        }

        /** Missions that need a missing capability are replaced up front. */
        fun resolve(missions: List<MissionSpec>, capabilities: Capabilities, registeredCode: String?): List<MissionSpec> =
            missions.map { spec ->
                val ok = when (spec.type) {
                    MissionType.MATH, MissionType.TYPING -> true
                    MissionType.QR -> capabilities.camera && !registeredCode.isNullOrBlank()
                    MissionType.STEPS -> capabilities.stepDetector || capabilities.accelerometer
                    MissionType.SHAKE -> capabilities.accelerometer
                }
                if (ok) spec else MissionSpec.EMERGENCY
            }
    }
}

data class Capabilities(
    val camera: Boolean,
    val stepDetector: Boolean,
    val accelerometer: Boolean,
)

/**
 * Fail-safes so a mission can never trap him:
 * - an error (camera fails to open, sensor dies) switches to emergency maths;
 * - a sensor that should stream continuously but sends nothing for 60 s counts as an error;
 * - after 3 minutes on a hardware mission an escape hatch to emergency maths is offered
 *   (lost QR code, injury).
 */
object MissionFallbackPolicy {
    const val SENSOR_SILENCE_MS = 60_000L
    const val ESCAPE_HATCH_MS = 180_000L

    fun shouldFallback(
        spec: MissionSpec,
        errored: Boolean,
        expectsContinuousEvents: Boolean,
        startedAtMs: Long,
        lastEventAtMs: Long?,
        nowMs: Long,
    ): Boolean {
        if (!spec.type.needsHardware) return false
        if (errored) return true
        if (expectsContinuousEvents) {
            val since = lastEventAtMs ?: startedAtMs
            if (nowMs - since >= SENSOR_SILENCE_MS) return true
        }
        return false
    }

    fun escapeHatchAvailable(spec: MissionSpec, startedAtMs: Long, nowMs: Long): Boolean =
        spec.type.needsHardware && nowMs - startedAtMs >= ESCAPE_HATCH_MS
}
