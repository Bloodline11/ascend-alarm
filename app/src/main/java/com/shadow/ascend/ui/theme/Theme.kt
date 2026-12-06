package com.shadow.ascend.ui.theme

import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.shadow.ascend.domain.TimeFormat

/** design.md 1.1 Material 3 mapping, so stock components inherit the slate palette. */
private val scheme = darkColorScheme(
    primary = AscendColors.accent,
    onPrimary = AscendColors.textOnAccent,
    primaryContainer = AscendColors.accentMuted,
    onPrimaryContainer = AscendColors.accent,
    secondary = AscendColors.textSecondary,
    onSecondary = AscendColors.bg,
    tertiary = AscendColors.textSecondary,
    background = AscendColors.surface0,
    onBackground = AscendColors.textPrimary,
    surface = AscendColors.surface0,
    onSurface = AscendColors.textPrimary,
    surfaceVariant = AscendColors.surface2,
    onSurfaceVariant = AscendColors.textSecondary,
    surfaceTint = AscendColors.surface0,
    surfaceContainerLowest = AscendColors.bg,
    surfaceContainerLow = AscendColors.surface1,
    surfaceContainer = AscendColors.surface1,
    surfaceContainerHigh = AscendColors.surface2,
    surfaceContainerHighest = AscendColors.surface3,
    outline = AscendColors.hairlineStrong,
    outlineVariant = AscendColors.hairline,
    error = AscendColors.error,
    onError = AscendColors.textOnAccent,
    inverseSurface = AscendColors.surface4,
    inverseOnSurface = AscendColors.textPrimary,
    scrim = AscendColors.scrim,
)

private val typography = Typography(
    displayLarge = AscendType.timeXL,
    displayMedium = AscendType.timeL,
    displaySmall = AscendType.timeM,
    headlineLarge = AscendType.timeM,
    headlineMedium = AscendType.title,
    headlineSmall = AscendType.title,
    titleLarge = AscendType.title,
    titleMedium = AscendType.heading,
    titleSmall = AscendType.bodyStrong,
    bodyLarge = AscendType.body,
    bodyMedium = AscendType.body,
    bodySmall = AscendType.label,
    labelLarge = AscendType.bodyStrong,
    labelMedium = AscendType.label,
    labelSmall = AscendType.overline,
)

private val shapes = Shapes(
    extraSmall = AscendShape.rXS,
    small = AscendShape.rS,
    medium = AscendShape.rM,
    large = AscendShape.rL,
    extraLarge = AscendShape.rXL,
)

/** True when the system animator scale is 0: rolls, arcs and breathing become instant states. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** 24-hour clock (design.md 0): follows the setting, or the phone when the setting is System. */
val LocalUse24h = staticCompositionLocalOf { true }

val LocalHaptics = staticCompositionLocalOf<Haptics> { Haptics.None }

@Composable
fun AscendTheme(
    timeFormat: TimeFormat = TimeFormat.SYSTEM,
    hapticsEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val reduceMotion = remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            .getOrDefault(false)
    }
    val use24h = when (timeFormat) {
        TimeFormat.H24 -> true
        TimeFormat.H12 -> false
        TimeFormat.SYSTEM -> remember(context) { runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(true) }
    }
    val haptics = remember(view, hapticsEnabled) { if (hapticsEnabled) Haptics.ViewHaptics(view) else Haptics.None }
    CompositionLocalProvider(
        LocalReduceMotion provides reduceMotion,
        LocalUse24h provides use24h,
        LocalHaptics provides haptics,
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes, content = content)
    }
}
