package com.shadow.ascend.ui.alarm

import androidx.compose.ui.graphics.vector.ImageVector
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.ui.components.AscendIcons

object MissionText {
    fun icon(type: MissionType): ImageVector = when (type) {
        MissionType.MATH -> AscendIcons.Maths
        MissionType.TYPING -> AscendIcons.Typing
        MissionType.QR -> AscendIcons.Scan
        MissionType.STEPS -> AscendIcons.Steps
        MissionType.SHAKE -> AscendIcons.Shake
    }

    fun name(type: MissionType): String = when (type) {
        MissionType.MATH -> "Maths"
        MissionType.TYPING -> "Typing"
        MissionType.QR -> "Scan a code"
        MissionType.STEPS -> "Steps"
        MissionType.SHAKE -> "Shake"
    }

    fun description(type: MissionType): String = when (type) {
        MissionType.MATH -> "Solve sums on a big keypad."
        MissionType.TYPING -> "Type a short phrase exactly."
        MissionType.QR -> "Walk to a barcode you set up, like the kettle."
        MissionType.STEPS -> "Get up and walk."
        MissionType.SHAKE -> "Shake the phone hard."
    }

    /** "Maths, Hard, 3 problems" */
    fun summary(spec: MissionSpec, codeLabel: String?): String = when (spec.type) {
        MissionType.MATH -> "Maths, ${spec.difficulty.label}, ${spec.safeCount} ${if (spec.safeCount == 1) "problem" else "problems"}"
        MissionType.TYPING -> if (spec.phrase.isNullOrBlank()) "Typing, a built-in phrase" else "Typing, your phrase"
        MissionType.QR -> "Scan ${codeLabel ?: "your code"}"
        MissionType.STEPS -> "Steps, ${spec.safeSteps}"
        MissionType.SHAKE -> "Shake, ${spec.safeShakes} times"
    }

    /** Ringing preview line: "Maths, then scan Kettle". */
    fun chain(missions: List<MissionSpec>, codeLabel: String?): String = missions.mapIndexed { i, m ->
        val s = when (m.type) {
            MissionType.MATH -> "Maths"
            MissionType.TYPING -> "Typing"
            MissionType.QR -> "Scan ${codeLabel ?: "your code"}"
            MissionType.STEPS -> "${m.safeSteps} steps"
            MissionType.SHAKE -> "Shake"
        }
        if (i == 0) s else s.replaceFirstChar { it.lowercase() }
    }.joinToString(", then ")
}
