// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.heartline.shared.design.Palette
import com.heartline.shared.model.Metric
import com.heartline.shared.model.Severity

/** Semantic colours that Material's ColorScheme has no slot for. */
@Immutable
data class HeartlineColors(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val onBackground: Color,
    val onSurfaceVariant: Color,
    val divider: Color,
    val primary: Color,
    val ecg: Color,
    val bp: Color,
    val spo2: Color,
    val temp: Color,
    val body: Color,
    val stress: Color,
    val heartRate: Color,
    val statusNormal: Color,
    val statusWarn: Color,
    val statusAlert: Color,
    val ecgGridMajor: Color,
    val ecgGridMinor: Color,
    val ecgTrace: Color,
    val isDark: Boolean,
) {
    fun metric(metric: Metric): Color = when (metric) {
        Metric.ECG -> ecg
        Metric.BLOOD_PRESSURE -> bp
        Metric.HEART_RATE -> heartRate
        Metric.SPO2 -> spo2
        Metric.SKIN_TEMPERATURE -> temp
        Metric.BODY_COMPOSITION -> body
        Metric.STRESS -> stress
    }

    fun severity(severity: Severity): Color = when (severity) {
        Severity.NORMAL -> statusNormal
        Severity.WARN -> statusWarn
        Severity.ALERT -> statusAlert
        Severity.NEUTRAL -> onSurfaceVariant
    }
}

/** Choose the higher contrast ink, including on custom accent buttons. */
fun Color.ink() = if (luminance() > 0.179f) Color.Black else Color.White

private fun c(argb: Long) = Color(argb)

val LightHeartlineColors = with(Palette.Light) {
    HeartlineColors(
        Color(0xFFFAFAFA), Color(0xFFFFFFFF), Color(0xFFF2F2F2), Color(0xFF101010), Color(0xFF606060), Color(0xFFEAEAEA),
        Color(0xFF171717), c(ECG), c(BP), c(SPO2), c(TEMP), c(BODY), c(STRESS), c(HEART_RATE),
        Color(0xFF13754B), Color(0xFF925500), Color(0xFFBD2535), c(ECG_GRID_MAJOR), c(ECG_GRID_MINOR), c(ECG_TRACE),
        isDark = false,
    )
}

val DarkHeartlineColors = with(Palette.Dark) {
    HeartlineColors(
        Color(0xFF000000), Color(0xFF101010), Color(0xFF191919), Color(0xFFF8F8F8), Color(0xFFB8B8B8), Color(0xFF303030),
        Color(0xFFF5F5F5), c(ECG), c(BP), c(SPO2), c(TEMP), c(BODY), c(STRESS), c(HEART_RATE),
        Color(0xFF52DDA1), Color(0xFFFFC061), Color(0xFFFF6977), c(ECG_GRID_MAJOR), c(ECG_GRID_MINOR), c(ECG_TRACE),
        isDark = true,
    )
}

val LocalHeartlineColors = staticCompositionLocalOf { DarkHeartlineColors }

object HeartlineTheme {
    val colors: HeartlineColors
        @Composable get() = LocalHeartlineColors.current
}

@Composable
fun HeartlineTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkHeartlineColors else LightHeartlineColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.primary,
            onPrimary = colors.primary.ink(),
            background = colors.background,
            onBackground = colors.onBackground,
            surface = colors.surface,
            onSurface = colors.onBackground,
            surfaceVariant = colors.surfaceVariant,
            onSurfaceVariant = colors.onSurfaceVariant,
            surfaceContainer = colors.surface,
            surfaceTint = colors.surface,
            primaryContainer = colors.surfaceVariant,
            onPrimaryContainer = colors.onBackground,
            secondary = colors.onBackground,
            secondaryContainer = colors.surfaceVariant,
            onSecondaryContainer = colors.onBackground,
            surfaceContainerHigh = colors.surfaceVariant,
            surfaceContainerHighest = colors.surfaceVariant,
            surfaceContainerLow = colors.surface,
            surfaceContainerLowest = colors.background,
            outlineVariant = colors.divider,
            error = colors.statusAlert,
        )
    } else {
        lightColorScheme(
            primary = colors.primary,
            onPrimary = colors.primary.ink(),
            background = colors.background,
            onBackground = colors.onBackground,
            surface = colors.surface,
            onSurface = colors.onBackground,
            surfaceVariant = colors.surfaceVariant,
            onSurfaceVariant = colors.onSurfaceVariant,
            surfaceContainer = colors.surface,
            surfaceTint = colors.surface,
            primaryContainer = colors.surfaceVariant,
            onPrimaryContainer = colors.onBackground,
            secondary = colors.onBackground,
            secondaryContainer = colors.surfaceVariant,
            onSecondaryContainer = colors.onBackground,
            surfaceContainerHigh = colors.surfaceVariant,
            surfaceContainerHighest = colors.surfaceVariant,
            surfaceContainerLow = colors.surface,
            surfaceContainerLowest = colors.background,
            outlineVariant = colors.divider,
            error = colors.statusAlert,
        )
    }
    CompositionLocalProvider(LocalHeartlineColors provides colors, androidx.compose.material3.LocalContentColor provides colors.onBackground) {
        MaterialTheme(colorScheme = scheme, typography = HeartlineTypography, content = content)
    }
}
