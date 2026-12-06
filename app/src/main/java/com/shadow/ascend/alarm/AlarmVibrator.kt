package com.shadow.ascend.alarm

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.shadow.ascend.domain.VibrationPattern
import com.shadow.ascend.domain.VibrationPatterns
import kotlin.math.abs

/** Repeating alarm vibration with USAGE_ALARM attributes, escalated by [setLevel]. */
class AlarmVibrator(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }
    private var pattern = VibrationPattern.OFF
    private var level = -1f

    fun start(p: VibrationPattern, startLevel: Float) {
        pattern = p
        level = -1f
        setLevel(startLevel)
    }

    fun setLevel(value: Float) {
        val v = vibrator ?: return
        if (pattern == VibrationPattern.OFF || !v.hasVibrator()) return
        if (abs(value - level) < 0.05f) return
        level = value
        val wave = VibrationPatterns.waveform(pattern, value) ?: return
        val effect = if (v.hasAmplitudeControl()) {
            VibrationEffect.createWaveform(wave.timings, wave.amplitudes, 0)
        } else {
            VibrationEffect.createWaveform(wave.timings, 0)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            }
        }
    }

    fun stop() {
        pattern = VibrationPattern.OFF
        level = -1f
        runCatching { vibrator?.cancel() }
    }
}
