package com.shadow.ascend.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics
import com.shadow.ascend.ui.theme.LocalUse24h
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlin.math.abs

private val ROW = 56.dp
private const val VISIBLE = 5
private const val LOOPS = 200

/**
 * design.md 4.5: two snapping wheels (hours, minutes in [minuteStep] steps). The centre row is
 * timeL in textPrimary on a surface2 band; rows fade by distance. CLOCK_TICK per detent.
 */
@Composable
fun TimeWheel(minuteOfDay: Int, minuteStep: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val use24h = LocalUse24h.current
    val hour = minuteOfDay / 60
    val minuteIndex = (minuteOfDay % 60) / minuteStep
    val minuteCount = 60 / minuteStep
    var latest by remember { mutableIntStateOf(minuteOfDay) }
    Box(modifier = modifier.fillMaxWidth().height(ROW * VISIBLE), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(ROW).background(AscendColors.surface2, AscendShape.rM))
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Wheel(
                count = 24,
                initial = hour,
                label = { h -> if (use24h) "%02d".format(h) else (if (h % 12 == 0) 12 else h % 12).toString() },
                description = "Hour",
                onSelect = { h ->
                    latest = h * 60 + latest % 60
                    onChange(latest)
                },
            )
            Text(":", style = AscendType.timeL, color = AscendColors.textSecondary, modifier = Modifier.padding(horizontal = 6.dp).alpha(0.55f))
            Wheel(
                count = minuteCount,
                initial = minuteIndex,
                label = { m -> "%02d".format(m * minuteStep) },
                description = "Minute",
                onSelect = { m ->
                    latest = (latest / 60) * 60 + m * minuteStep
                    onChange(latest)
                },
            )
            if (!use24h) {
                Spacer(Modifier.width(AscendSpace.m))
                Text(if (latest < 720) "am" else "pm", style = AscendType.heading, color = AscendColors.textSecondary)
            }
        }
    }
}

@Composable
private fun Wheel(count: Int, initial: Int, label: (Int) -> String, description: String, onSelect: (Int) -> Unit) {
    val haptics = LocalHaptics.current
    val start = count * (LOOPS / 2) + initial - VISIBLE / 2
    val state: LazyListState = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val selected by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - centre) }?.index ?: (start + VISIBLE / 2)
        }
    }
    val onSelectLatest by rememberUpdatedState(onSelect)
    LaunchedEffect(state) {
        snapshotFlow { selected }.distinctUntilChanged().drop(1).collect { idx ->
            haptics.tick()
            onSelectLatest(Math.floorMod(idx, count))
        }
    }
    LazyColumn(
        state = state,
        flingBehavior = fling,
        modifier = Modifier.width(96.dp).height(ROW * VISIBLE).semantics { contentDescription = "$description ${label(Math.floorMod(selected, count))}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count * LOOPS) { i ->
            val distance = abs(i - selected)
            val a = when (distance) {
                0 -> 1f
                1 -> 0.45f
                else -> 0.2f
            }
            Box(Modifier.height(ROW).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    label(Math.floorMod(i, count)),
                    style = AscendType.timeL.copy(fontSize = AscendType.timeL.fontSize * (if (distance == 0) 0.8f else 0.62f)),
                    color = if (distance == 0) AscendColors.textPrimary else AscendColors.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.alpha(a),
                )
            }
        }
    }
}

/** The Time Wheel inside a sheet with an accent Done button. */
@Composable
fun TimeWheelSheet(
    title: String,
    initialMinute: Int,
    minuteStep: Int,
    onDismiss: () -> Unit,
    onDone: (Int) -> Unit,
    note: String? = null,
) {
    val snapped = (initialMinute / minuteStep) * minuteStep
    val holder = remember { intArrayOf(snapped) }
    AscendSheet(onDismiss = onDismiss, title = title) {
        if (note != null) Text(note, style = AscendType.label, color = AscendColors.textSecondary, modifier = Modifier.padding(bottom = AscendSpace.m))
        ClampFontScale { TimeWheel(minuteOfDay = snapped, minuteStep = minuteStep, onChange = { holder[0] = it }) }
        Spacer(Modifier.height(AscendSpace.l))
        PrimaryButton("Done", onClick = { onDone(holder[0]) })
    }
}
