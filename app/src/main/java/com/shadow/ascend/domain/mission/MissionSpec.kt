package com.shadow.ascend.domain.mission

import kotlinx.serialization.Serializable

@Serializable
enum class MissionType(val label: String, val needsHardware: Boolean) {
    MATH("Maths", false),
    TYPING("Typing", false),
    QR("QR / barcode", true),
    STEPS("Steps", true),
    SHAKE("Shake", true),
}

@Serializable
enum class MathDifficulty(val label: String) {
    EASY("Easy"),
    MEDIUM("Medium"),
    HARD("Hard"),
    EXTREME("Extreme"),
}

/** One mission in a chain. Only the fields for its [type] matter. */
@Serializable
data class MissionSpec(
    val type: MissionType = MissionType.MATH,
    val difficulty: MathDifficulty = MathDifficulty.MEDIUM,
    val count: Int = 3,
    val phrase: String? = null,
    val targetSteps: Int = 40,
    val targetShakes: Int = 30,
) {
    val safeCount: Int get() = count.coerceIn(1, 20)
    val safeSteps: Int get() = targetSteps.coerceIn(10, 200)
    val safeShakes: Int get() = targetShakes.coerceIn(5, 150)

    companion object {
        /** Replaces a camera or sensor mission that cannot work. Hard on purpose. */
        val EMERGENCY = MissionSpec(MissionType.MATH, MathDifficulty.HARD, count = 5)

        /** Short mission required before a snooze. */
        val SNOOZE = MissionSpec(MissionType.MATH, MathDifficulty.EASY, count = 3)

        const val MAX_CHAIN = 4
    }
}
