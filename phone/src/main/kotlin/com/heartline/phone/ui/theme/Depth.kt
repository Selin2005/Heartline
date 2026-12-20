// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

internal enum class Depth(val blur: Int, val y: Int, val alpha: Float) {
    CARD(8, 2, .04f), ACTION(14, 4, .06f), PAPER(22, 7, .10f), BAR(28, 8, .12f), SHEET(36, -6, .12f)
}

@Composable
internal fun Modifier.depth(shape: Shape, level: Depth, paper: Boolean = false): Modifier {
    val colors = HeartlineTheme.colors
    val dark = colors.isDark && !paper
    val shadows = if (dark && level == Depth.CARD) this else dropShadow(
        shape, Shadow(radius = level.blur.dp, color = Color.Black.copy(alpha = if (dark) .32f else level.alpha), offset = DpOffset(0.dp, level.y.dp)),
    ).dropShadow(shape, Shadow(radius = 4.dp, color = Color.Black.copy(alpha = .04f), offset = DpOffset(0.dp, 1.dp)))
    return shadows.border(0.5.dp, if (dark) Color.White.copy(alpha = .075f) else Color.Black.copy(alpha = .045f), shape)
}

@Composable
internal fun Modifier.pressScale(source: MutableInteractionSource, down: Float = .97f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) down else 1f, tween(if (LocalReduceMotion.current) 0 else if (pressed) 90 else 150), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
internal fun FloatingIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick, interactionSource = interactions,
        modifier = Modifier.size(48.dp).pressScale(interactions).padding(2.dp)
            .depth(CircleShape, Depth.ACTION).background(HeartlineTheme.colors.surface, CircleShape),
        content = content,
    )
}
