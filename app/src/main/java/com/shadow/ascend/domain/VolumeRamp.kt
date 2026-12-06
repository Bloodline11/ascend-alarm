package com.shadow.ascend.domain

/** Linear volume ramp from [start] to [end] over [durationMs]. */
object VolumeRamp {
    fun volumeAt(elapsedMs: Long, durationMs: Long, start: Float, end: Float): Float {
        if (durationMs <= 0 || elapsedMs >= durationMs) return end
        if (elapsedMs <= 0) return start
        return start + (end - start) * (elapsedMs.toFloat() / durationMs)
    }
}
