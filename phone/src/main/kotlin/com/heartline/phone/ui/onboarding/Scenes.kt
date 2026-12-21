// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.phone.ui.theme.LocalReduceMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class Scene {
    BRAND,
    DEVICES,
    LINKED,
    SHIELD,
    PROFILE,
    MONITOR,
    CIRCLE,
    COMPLETE,
}

@Composable
fun Illustration(scene: Scene, height: Int = 164) {
    val c = HeartlineTheme.colors
    val reduced = LocalReduceMotion.current || LocalInspectionMode.current
    val progress = remember(scene, reduced) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(progress) { if (!reduced) progress.animateTo(1f, tween(880)) }
    val brand = painterResource(R.drawable.ic_launcher_foreground)
    Box(Modifier.fillMaxWidth().height(height.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val u = minOf(size.width / 340, size.height / 220)
            val t = progress.value
            fun xy(x: Float, y: Float) = center + Offset(x * u, y * u)
            fun line(
                x: Float,
                y: Float,
                a: Float,
                b: Float,
                width: Float = 2f,
                color: androidx.compose.ui.graphics.Color = c.divider,
            ) {
                drawLine(color, xy(x, y), xy(a, b), width * u, StrokeCap.Round)
            }
            fun panel(
                x: Float,
                y: Float,
                w: Float,
                h: Float,
                r: Float,
                surface: androidx.compose.ui.graphics.Color = c.surface,
            ) {
                val corner = CornerRadius(r * u)
                val dim = Size(w * u, h * u)
                for (i in 1..10) {
                    val f = i.toFloat()
                    drawRoundRect(
                        c.onBackground.copy(alpha = 0.006f),
                        xy(x - f, y - f * 0.4f),
                        Size((w + 2 * f) * u, (h + 2 * f) * u),
                        CornerRadius((r + f) * u),
                    )
                }
                drawRoundRect(surface, xy(x, y), dim, corner)
                drawRoundRect(c.divider, xy(x, y), dim, corner, style = Stroke(1.4f * u))
            }
            fun avatar(x: Float, y: Float, color: androidx.compose.ui.graphics.Color) {
                panel(x - 23, y - 23, 46f, 46f, 23f)
                drawCircle(color, 6f * u, xy(x, y - 6))
                drawArc(color, 180f, 180f, true, xy(x - 12, y + 2), Size(24 * u, 18 * u))
            }
            drawCircle(
                Brush.radialGradient(
                    listOf(c.ecg.copy(alpha = 0.11f), c.ecg.copy(alpha = 0f)),
                    center,
                    130 * u,
                ),
                130 * u,
            )
            when (scene) {
                Scene.DEVICES,
                Scene.LINKED -> {
                    panel(-106f, -95f, 112f, 190f, 24f)
                    line(-62f, -83f, -38f, -83f, 4f, c.divider)
                    for (i in 0..2) {
                        val color = listOf(c.ecg, c.bp, c.spo2)[i]
                        val y = 12f + 26 * i
                        drawCircle(color.copy(alpha = 0.16f), 9 * u, xy(-84f, y))
                        drawCircle(color, 4 * u, xy(-84f, y))
                        line(-67f, y, -27f + i * 4, y, 5f)
                    }
                    panel(51f, -67f, 54f, 134f, 16f, c.surfaceVariant)
                    panel(31f, -35f, 94f, 94f, 47f)
                    drawCircle(c.ecg.copy(alpha = 0.12f), 40 * u, xy(78f, 12f))
                    drawArc(
                        c.ecg,
                        -90f,
                        288f,
                        false,
                        xy(39f, -27f),
                        Size(78 * u, 78 * u),
                        style = Stroke(4 * u, cap = StrokeCap.Round),
                    )
                    val pulse =
                        listOf(
                            -28 to 0,
                            -16 to 0,
                            -10 to -7,
                            -5 to 13,
                            2 to -17,
                            9 to 4,
                            15 to 0,
                            28 to 0,
                        )
                    pulse.zipWithNext { a, b ->
                        line(
                            78f + a.first,
                            12f + a.second,
                            78f + b.first,
                            12f + b.second,
                            3f,
                            c.ecg,
                        )
                    }
                    val tint = if (scene == Scene.LINKED) c.statusNormal else c.spo2
                    for (i in 0..11) drawCircle(
                        tint,
                        (if (i == (t * 11).toInt()) 4 else 2) * u,
                        xy(15f + i * 6, -38f - 36 * sin(i * PI / 11).toFloat()),
                    )
                    if (scene == Scene.LINKED) {
                        drawCircle(tint, 16 * u, xy(46f, -75f))
                        line(39f, -75f, 44f, -70f, 3f, c.background)
                        line(44f, -70f, 54f, -80f, 3f, c.background)
                    }
                }
                Scene.SHIELD -> {
                    val path =
                        Path().apply {
                            moveTo(center.x, center.y - 90 * u)
                            lineTo(center.x + 74 * u, center.y - 60 * u)
                            quadraticTo(
                                center.x + 78 * u,
                                center.y + 48 * u,
                                center.x,
                                center.y + 92 * u,
                            )
                            quadraticTo(
                                center.x - 78 * u,
                                center.y + 48 * u,
                                center.x - 74 * u,
                                center.y - 60 * u,
                            )
                            close()
                        }
                    drawPath(path, c.surface)
                    drawPath(path, c.divider, style = Stroke(3 * u))
                }
                Scene.CIRCLE,
                Scene.PROFILE,
                Scene.MONITOR -> {
                    drawCircle(c.divider, 77 * u, style = Stroke(1.5f * u))
                    for (i in 0..2) {
                        val angle = (2 * i * PI / 3 - PI / 2 + (t - 1) * 0.45).toFloat()
                        val x = cos(angle) * 77
                        val y = sin(angle) * 77
                        val color = listOf(c.ecg, c.spo2, c.bp)[i]
                        line(0f, 0f, x, y)
                        if (scene == Scene.CIRCLE) avatar(x, y, color)
                        else {
                            drawCircle(c.surface, 22 * u, xy(x, y))
                            drawArc(
                                color,
                                -90f,
                                240f + i * 40,
                                false,
                                xy(x - 17, y - 17),
                                Size(34 * u, 34 * u),
                                style = Stroke(5 * u, cap = StrokeCap.Round),
                            )
                        }
                    }
                    panel(-40f, -40f, 80f, 80f, 40f)
                    if (scene == Scene.PROFILE) avatar(0f, 0f, c.bp)
                }
                Scene.COMPLETE ->
                    drawArc(
                        c.statusNormal,
                        -90f,
                        t * 360,
                        false,
                        xy(-78f, -78f),
                        Size(156 * u, 156 * u),
                        style = Stroke(5 * u, cap = StrokeCap.Round),
                    )
                Scene.BRAND -> Unit
            }
        }
        if (scene != Scene.PROFILE) {
            val device = scene == Scene.DEVICES || scene == Scene.LINKED
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val unit = minOf(maxWidth / 340, maxHeight / 220)
                Image(
                    brand,
                    null,
                    Modifier.offset(
                            if (device) unit * -50 else 0.dp,
                            if (device) unit * -40 else 0.dp,
                        )
                        .size(
                            unit *
                                when {
                                    device -> 118
                                    scene == Scene.CIRCLE || scene == Scene.MONITOR -> 130
                                    else -> 208
                                }
                        )
                        .graphicsLayer {
                            val beat = sin(progress.value * PI).toFloat()
                            scaleX = 1f + beat * 0.09f
                            scaleY = scaleX
                        },
                )
            }
        }
    }
}
