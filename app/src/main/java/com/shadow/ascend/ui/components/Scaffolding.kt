@file:OptIn(ExperimentalMaterial3Api::class)

package com.shadow.ascend.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType

/** Tab screens: 56dp row, title left (design.md 2). */
@Composable
fun TabTitleRow(title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = AscendType.title, color = AscendColors.textPrimary, modifier = Modifier.weight(1f).semantics { heading() })
        trailing()
    }
}

/** Pushed screens: back chevron (48dp target) + heading title. */
@Composable
fun PushTopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconAction(AscendIcons.Back, "Back", onBack, tint = AscendColors.textPrimary)
        } else {
            Spacer(Modifier.width(16.dp))
        }
        Text(
            title,
            style = AscendType.heading.copy(fontSize = AscendType.title.fontSize * 0.82f),
            color = AscendColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
        )
        trailing()
    }
}

/** A pushed screen: status-bar inset, top bar, scrolling content, optional sticky bottom bar. */
@Composable
fun PushScreen(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    noise: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (noise) Modifier.slateNoise() else Modifier.background(AscendColors.surface0))
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PushTopBar(title, onBack, trailing = trailing)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = AscendSpace.screen, end = AscendSpace.screen, top = AscendSpace.s, bottom = if (bottomBar == null) 40.dp else 16.dp),
            content = content,
        )
        if (bottomBar != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AscendColors.surface0)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = AscendSpace.screen, vertical = AscendSpace.m),
                content = bottomBar,
            )
        } else {
            Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        }
    }
}

/** Bottom sheet: surface3, 24dp top radius, 4 x 36dp handle in hairlineStrong, no border. */
@Composable
fun AscendSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = AscendShape.sheet,
        containerColor = AscendColors.surface3,
        contentColor = AscendColors.textPrimary,
        scrimColor = AscendColors.scrim,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(AscendColors.hairlineStrong))
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AscendSpace.screen).padding(bottom = AscendSpace.xl),
        ) {
            if (title != null) {
                Text(title, style = AscendType.heading, color = AscendColors.textPrimary, modifier = Modifier.padding(vertical = AscendSpace.m).semantics { heading() })
            }
            content()
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismiss: String = "Cancel",
    text: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    body: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AscendColors.surface3,
        tonalElevation = 0.dp,
        shape = AscendShape.rL,
        title = { Text(title, style = AscendType.heading, color = AscendColors.textPrimary) },
        text = if (text != null || body != null) {
            {
                Column(verticalArrangement = Arrangement.spacedBy(AscendSpace.m)) {
                    if (text != null) Text(text, style = AscendType.body, color = AscendColors.textSecondary)
                    body?.invoke()
                }
            }
        } else {
            null
        },
        confirmButton = {
            TextAction(
                confirm,
                onClick = { if (confirmEnabled) onConfirm() },
                color = when {
                    !confirmEnabled -> AscendColors.textTertiary
                    destructive -> AscendColors.error
                    else -> AscendColors.textPrimary
                },
            )
        },
        dismissButton = { TextAction(dismiss, onClick = onDismiss) },
    )
}
