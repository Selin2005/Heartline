// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.ui.components.*
import com.heartline.phone.ui.settings.SwitchRow

internal enum class Appearance(val title: Int) { SYSTEM(R.string.theme_system), LIGHT(R.string.theme_light), AMOLED(R.string.theme_black) }
internal val LocalReduceMotion = staticCompositionLocalOf { false }
private val LocalMode = staticCompositionLocalOf<Appearance?> { null }
private val LocalUpdate = staticCompositionLocalOf<(Appearance, Boolean) -> Unit> { { _, _ -> } }

@Composable
internal fun ComponentActivity.AppTheme(content: @Composable () -> Unit) {
    val prefs = remember { getSharedPreferences("appearance", 0) }
    var mode by remember {
        val info = packageManager.getPackageInfo(packageName, 0)
        val initial = if (info.firstInstallTime < info.lastUpdateTime) Appearance.AMOLED else Appearance.SYSTEM
        if (!prefs.contains("mode")) prefs.edit().putString("mode", initial.name).apply()
        mutableStateOf(Appearance.entries.find { it.name == prefs.getString("mode", null) } ?: initial)
    }
    var reduce by remember { mutableStateOf(prefs.getBoolean("reduce", false)) }
    val dark = mode == Appearance.AMOLED || mode == Appearance.SYSTEM && isSystemInDarkTheme()
    DisposableEffect(dark) {
        val style = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, android.graphics.Color.BLACK)
        enableEdgeToEdge(style, style)
        onDispose {}
    }
    CompositionLocalProvider(
        LocalMode provides mode,
        LocalReduceMotion provides reduce,
        LocalUpdate provides { next, motion ->
            mode = next
            reduce = motion
            prefs.edit().putString("mode", next.name).putBoolean("reduce", motion).apply()
        },
    ) { HeartlineTheme(dark, content) }
}

@Composable
internal fun AppearanceCard() {
    val mode = LocalMode.current ?: if (HeartlineTheme.colors.isDark) Appearance.AMOLED else Appearance.LIGHT
    val reduced = LocalReduceMotion.current
    val update = LocalUpdate.current
    RoundedCard(Modifier.gutter()) {
        CardTitle(stringResource(R.string.appearance_title))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Appearance.entries.forEach { option ->
                FilterChip(mode == option, { update(option, reduced) }, { Text(stringResource(option.title)) })
            }
        }
        SwitchRow(stringResource(R.string.motion_reduce), checked = reduced, onChange = { update(mode, it) })
    }
}
