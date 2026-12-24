package com.shadow.ascend.ui.missions

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shadow.ascend.domain.ProofRules
import com.shadow.ascend.domain.ProofType
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics

/**
 * The awake proof. [onComplete] fires once, only when the whole challenge was passed. [onUnavailable] fires when the camera or
 * sensor genuinely cannot work, and the caller moves to the next proof type (he is never locked out, and there is no timer bypass).
 */
@Composable
fun ProofView(
    type: ProofType,
    registeredCode: String?,
    codeLabel: String?,
    onUnavailable: (String) -> Unit,
    onInteraction: () -> Unit,
    onComplete: () -> Unit,
) {
    when (type) {
        ProofType.SCAN -> QrMissionView(registeredCode, codeLabel, onComplete, onUnavailable, onInteraction)
        ProofType.TYPING -> CodeEntryView(rounds = ProofRules.TYPING_ONLY_CODES, onInteraction = onInteraction, onComplete = onComplete)
    }
}

/** [rounds] random 8 character codes, each shown fresh. A wrong code is replaced by a new one. Nothing is accepted too fast. */
@Composable
fun CodeEntryView(rounds: Int, onInteraction: () -> Unit, onComplete: () -> Unit, heading: String? = null) {
    val signals = LocalTaskSignals.current
    val haptics = LocalHaptics.current
    var round by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf(ProofRules.newCode()) }
    var shownAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var input by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }

    fun next() {
        code = ProofRules.newCode(previous = code)
        shownAt = System.currentTimeMillis()
        input = ""
    }

    Column(Modifier.fillMaxSize()) {
        if (rounds > 1) Text("Code ${round + 1} of $rounds", style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(top = 16.dp))
        heading?.let { Text(it, style = AscendType.bodyStrong, color = AscendColors.textPrimary, modifier = Modifier.padding(top = 16.dp)) }
        TypingLayout(phrase = code, input = input, onInput = { v ->
            if (done) return@TypingLayout
            val cleaned = v.filter { it.isLetterOrDigit() }.uppercase().take(ProofRules.CODE_LENGTH)
            input = cleaned
            onInteraction()
            if (cleaned.length == ProofRules.CODE_LENGTH) {
                val tooQuick = System.currentTimeMillis() - shownAt < ProofRules.MIN_CODE_MS
                if (ProofRules.codeMatches(code, cleaned) && !tooQuick) {
                    haptics.confirm()
                    signals.progress()
                    notice = null
                    if (round + 1 >= rounds) {
                        done = true
                        haptics.solved()
                        onComplete()
                    } else {
                        round++
                        next()
                    }
                } else {
                    haptics.reject()
                    signals.wrong()
                    notice = if (tooQuick) "Too quick. A new code." else "Not right. A new code."
                    next()
                }
            }
        })
        notice?.let { Text(it, style = AscendType.label, color = AscendColors.warn, modifier = Modifier.padding(top = 12.dp)) }
    }
}
