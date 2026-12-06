package com.shadow.ascend.domain

/** Waveforms for the vibrator. Amplitudes are 0..255; [level] scales them for escalation. */
object VibrationPatterns {
    data class Waveform(val timings: LongArray, val amplitudes: IntArray)

    fun waveform(pattern: VibrationPattern, level: Float): Waveform? {
        val l = level.coerceIn(0.1f, 1f)
        fun a(v: Int) = (v * l).toInt().coerceIn(1, 255)
        return when (pattern) {
            VibrationPattern.OFF -> null
            VibrationPattern.PULSE -> Waveform(longArrayOf(0, 600, 600), intArrayOf(0, a(255), 0))
            VibrationPattern.HEARTBEAT -> Waveform(
                longArrayOf(0, 150, 120, 250, 900),
                intArrayOf(0, a(255), 0, a(255), 0),
            )
            VibrationPattern.ESCALATING -> Waveform(
                longArrayOf(0, 400, 200, 400, 200, 800, 500),
                intArrayOf(0, a(160), 0, a(210), 0, a(255), 0),
            )
            VibrationPattern.CONTINUOUS -> Waveform(longArrayOf(0, 2000, 100), intArrayOf(0, a(255), 0))
        }
    }

    /** Escalation level for the time since the ring started: 40% rising to 100% over [rampMs]. */
    fun escalationLevel(elapsedMs: Long, rampMs: Long): Float {
        if (rampMs <= 0) return 1f
        val f = elapsedMs.coerceAtLeast(0).toFloat() / rampMs
        return (0.4f + 0.6f * f).coerceIn(0.4f, 1f)
    }
}
