package com.shadow.ascend.ui.theme

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View

/** design.md 1.7. Every call degrades to an older constant on older Android versions. */
sealed class Haptics {
    abstract fun tick()
    abstract fun segment()
    abstract fun confirm()
    abstract fun key()
    abstract fun reject()
    abstract fun frequentTick()
    abstract fun solved()
    abstract fun stepAdvanced()

    data object None : Haptics() {
        override fun tick() = Unit
        override fun segment() = Unit
        override fun confirm() = Unit
        override fun key() = Unit
        override fun reject() = Unit
        override fun frequentTick() = Unit
        override fun solved() = Unit
        override fun stepAdvanced() = Unit
    }

    class ViewHaptics(private val view: View) : Haptics() {
        private fun perform(constant: Int) {
            runCatching { view.performHapticFeedback(constant) }
        }

        private val vibrator: Vibrator?
            get() = runCatching { view.context.getSystemService(Vibrator::class.java) }.getOrNull()

        override fun tick() = perform(HapticFeedbackConstants.CLOCK_TICK)

        override fun segment() = perform(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK,
        )

        override fun confirm() = perform(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY,
        )

        override fun key() = perform(HapticFeedbackConstants.KEYBOARD_TAP)

        override fun reject() = perform(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS,
        )

        override fun frequentTick() = perform(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            },
        )

        override fun solved() {
            confirm()
            runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 30, 60, 30), -1)) }
        }

        override fun stepAdvanced() {
            val v = vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && v != null &&
                v.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, VibrationEffect.Composition.PRIMITIVE_CLICK)
            ) {
                runCatching {
                    v.vibrate(
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                            .compose(),
                    )
                }
            } else {
                confirm()
            }
        }
    }
}
