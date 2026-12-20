// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.heartline.phone.ui.theme.*

/** A schematic cover. Only real trend values are used to draw a sparkline. */
@Composable
internal fun ReportCover(progress: Float, creating: Boolean, trend: ExportTrend?, version: Any?) {
    val still = LocalReduceMotion.current || LocalInspectionMode.current
    val fan = remember { Animatable(1f) }
    LaunchedEffect(creating, version, still) {
        if (still) fan.snapTo(1f)
        else {
            if (!creating && fan.value == 1f) fan.snapTo(.76f)
            fan.animateTo(if (creating) 0f else 1f, tween(if (creating) 180 else 380))
        }
    }
    val shape = RoundedCornerShape(5.dp)
    val points = remember(trend) {
        val series = trend?.points.orEmpty()
        if (series.size < 2) emptyList() else {
            val low = series.minOf { it.second }
            val range = (series.maxOf { it.second } - low).coerceAtLeast(.001f)
            series.filterIndexed { i, _ -> i % (series.size / 60).coerceAtLeast(1) == 0 || i == series.lastIndex }
                .map { (it.second - low) / range }
        }
    }
    Box(Modifier.fillMaxWidth().height((164+progress*36).dp), contentAlignment = Alignment.Center) {
        repeat(3) { index ->
            Box(Modifier.size(96.dp, 136.dp).graphicsLayer {
                val spread = ((fan.value - index * .11f) / (1f - index * .11f)).coerceIn(0f, 1f)
                rotationZ = floatArrayOf(-9f, 6f, 0f)[index] * spread
                translationX = floatArrayOf(-14f, 13f, 0f)[index].dp.toPx() * spread
                translationY = (1f - spread) * 10.dp.toPx()
                scaleX = .92f + .08f * spread + progress * .15f
                scaleY = scaleX
                alpha = if (index == 2) 1f else spread
            }.depth(shape, Depth.PAPER, paper = true).background(Color.White, shape)) {
                if (index == 2) Canvas(Modifier.fillMaxSize().padding(11.dp)) {
                    val w = size.width
                    val h = size.height
                    fun line(y: Float, fraction: Float, strength: Float, thickness: Float = 1.5f) {
                        drawLine(Color.Black.copy(alpha = strength), Offset(0f, h*y), Offset(w*fraction, h*y), thickness.dp.toPx(), StrokeCap.Round)
                    }
                    line(.04f, .52f, .87f, 3f)
                    line(.13f, .8f, .26f)
                    line(.19f, .45f, .18f)
                    if (points.size > 1) {
                        val path = Path()
                        points.forEachIndexed { i, value ->
                            val x = w*i/points.lastIndex
                            val y = h*(.55f-.23f*value)
                            if (i == 0) path.moveTo(x,y) else path.lineTo(x,y)
                        }
                        drawPath(path, Color.DarkGray, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                    } else {
                        line(.35f,.38f,.54f)
                        line(.43f,1f,.16f)
                        line(.50f,.85f,.16f)
                        line(.57f,.65f,.16f)
                    }
                    line(.72f,.42f,.54f)
                    line(.80f,1f,.16f)
                    line(.87f,.9f,.16f)
                    line(.94f,.57f,.16f)
                }
            }
        }
    }
}
