package com.shadow.ascend.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Placeholder tokens from design.md; the UI pass replaces this file with the full token set. */
object AscendColors {
    val bg = Color(0xFF0B0E13)
    val surface0 = Color(0xFF11151C)
    val surface1 = Color(0xFF161B23)
    val surface2 = Color(0xFF1C222C)
    val surface3 = Color(0xFF242B36)
    val hairline = Color(0xFF232A34)
    val hairlineStrong = Color(0xFF313946)
    val textPrimary = Color(0xFFE8ECF1)
    val textSecondary = Color(0xFF98A2B0)
    val textTertiary = Color(0xFF626C7A)
    val textOnAccent = Color(0xFF1A1006)
    val accent = Color(0xFFEBA866)
    val accentMuted = Color(0xFF24201C)
    val success = Color(0xFF6CC296)
    val warn = Color(0xFFE2BD62)
    val error = Color(0xFFE5736F)
}

private val scheme = darkColorScheme(
    primary = AscendColors.accent,
    onPrimary = AscendColors.textOnAccent,
    primaryContainer = AscendColors.accentMuted,
    onPrimaryContainer = AscendColors.accent,
    secondary = AscendColors.textSecondary,
    onSecondary = AscendColors.bg,
    background = AscendColors.surface0,
    onBackground = AscendColors.textPrimary,
    surface = AscendColors.surface0,
    onSurface = AscendColors.textPrimary,
    surfaceVariant = AscendColors.surface2,
    onSurfaceVariant = AscendColors.textSecondary,
    surfaceContainerLowest = AscendColors.bg,
    surfaceContainerLow = AscendColors.surface1,
    surfaceContainer = AscendColors.surface1,
    surfaceContainerHigh = AscendColors.surface2,
    surfaceContainerHighest = AscendColors.surface3,
    outline = AscendColors.hairlineStrong,
    outlineVariant = AscendColors.hairline,
    error = AscendColors.error,
    onError = AscendColors.textOnAccent,
)

@Composable
fun AscendTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
