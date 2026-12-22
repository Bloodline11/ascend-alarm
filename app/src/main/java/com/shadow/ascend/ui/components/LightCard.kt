package com.shadow.ascend.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.shadow.ascend.domain.LightPhase
import com.shadow.ascend.domain.LightUi
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType

data class LightActions(
    val start: () -> Unit = {},
    val pause: () -> Unit = {},
    val done: () -> Unit = {},
)

/** The Morning light step: a 30 minute timer he can start, pause and mark done. */
@Composable
fun LightCard(light: LightUi, actions: LightActions, modifier: Modifier = Modifier, compact: Boolean = false) {
    AscendCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Morning light", style = AscendType.heading, color = AscendColors.textPrimary, modifier = Modifier.weight(1f))
            if (light.streak > 0) {
                Text(
                    if (light.streak == 1) "1 day streak" else "${light.streak} day streak",
                    style = AscendType.label,
                    color = AscendColors.textSecondary,
                )
            }
        }
        Spacer(Modifier.height(AscendSpace.s))
        Text(
            when (light.phase) {
                LightPhase.DONE -> "Done for today."
                LightPhase.RUNNING -> "${light.minutesLeft} min left. Keep your eyes towards the light, outside or at the light box."
                LightPhase.PAUSED -> "Paused with ${light.minutesLeft} min left."
                LightPhase.IDLE -> "30 minutes outside, or in front of a 10,000 lux light box."
            },
            style = AscendType.body,
            color = AscendColors.textSecondary,
        )
        if (!compact && light.phase == LightPhase.IDLE) {
            Spacer(Modifier.height(AscendSpace.s))
            Text(
                "Timed bright light in the morning moves your body clock earlier. In a UK winter the sun rises after your alarm, so a light box is the practical way.",
                style = AscendType.label,
                color = AscendColors.textTertiary,
            )
        }
        if (light.phase != LightPhase.DONE) {
            Spacer(Modifier.height(AscendSpace.m))
            Text(
                light.clock,
                style = AscendType.timeM,
                color = AscendColors.textPrimary,
                modifier = Modifier.semantics { contentDescription = "${light.minutesLeft} minutes left" },
            )
            Spacer(Modifier.height(AscendSpace.m))
            Row(horizontalArrangement = Arrangement.spacedBy(AscendSpace.s), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                when (light.phase) {
                    LightPhase.RUNNING -> OutlineButton("Pause", actions.pause)
                    LightPhase.PAUSED -> OutlineButton("Resume", actions.start)
                    else -> OutlineButton("Start", actions.start)
                }
                Spacer(Modifier.weight(1f))
                TextAction("Mark done", actions.done, color = AscendColors.textPrimary)
            }
        }
    }
}
