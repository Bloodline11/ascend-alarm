package com.shadow.ascend.domain.mission

import kotlin.math.sqrt

const val EARTH_GRAVITY = 9.80665f

/** Counts shakes from accelerometer samples (m/s²): a peak above [thresholdG] g, debounced. */
class ShakeDetector(
    private val thresholdG: Float = 2.2f,
    private val minIntervalMs: Long = 250,
) {
    var count: Int = 0
        private set
    private var lastShakeAt = Long.MIN_VALUE / 2

    fun onSample(x: Float, y: Float, z: Float, timestampMs: Long): Boolean {
        val g = sqrt(x * x + y * y + z * z) / EARTH_GRAVITY
        if (g >= thresholdG && timestampMs - lastShakeAt >= minIntervalMs) {
            count++
            lastShakeAt = timestampMs
            return true
        }
        return false
    }

    fun reset() {
        count = 0
        lastShakeAt = Long.MIN_VALUE / 2
    }
}

/**
 * Fallback step detector for phones without TYPE_STEP_DETECTOR (or without the activity
 * recognition permission): a hysteresis peak detector on acceleration magnitude.
 */
class AccelStepDetector(
    private val highThreshold: Float = 11.8f,
    private val lowThreshold: Float = 9.2f,
    private val minStepIntervalMs: Long = 300,
) {
    var steps: Int = 0
        private set
    private var armed = true
    private var lastStepAt = Long.MIN_VALUE / 2

    fun onSample(x: Float, y: Float, z: Float, timestampMs: Long): Boolean {
        val m = sqrt(x * x + y * y + z * z)
        if (armed && m > highThreshold && timestampMs - lastStepAt >= minStepIntervalMs) {
            armed = false
            steps++
            lastStepAt = timestampMs
            return true
        }
        if (!armed && m < lowThreshold) armed = true
        return false
    }
}
