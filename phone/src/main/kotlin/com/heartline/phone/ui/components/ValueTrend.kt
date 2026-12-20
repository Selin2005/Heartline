// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.model.TrendPoint
import com.heartline.shared.model.TrendSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun dailyPoints(values: List<Float?>, unit: String, end: LocalDate): List<TrendPoint> =
    values.mapIndexed { i, value ->
        val day = end.minusDays((values.lastIndex - i).toLong())
        TrendPoint(day.toEpochDay(), value, unit, TrendSource.AUTOMATIC, label = day.format(DateTimeFormatter.ofPattern("MMM d")))
    }

@Composable
internal fun ValueTrend(
    points: List<TrendPoint>,
    color: Color,
    decimals: Int = 0,
    baseline: Float? = null,
    modifier: Modifier = Modifier,
) {
    val colors = HeartlineTheme.colors
    val sorted = remember(points) { points.sortedBy { it.at } }
    val valid = remember(sorted) { sorted.filter { it.usable } }
    if (valid.isEmpty()) {
        Text(stringResource(R.string.trend_empty), color = colors.onSurfaceVariant)
        return
    }
    val unit = valid.first().unit
    val secondary = colors.spo2
    val dual = valid.all { it.lower != null }
    val date = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault()) }
    fun stamp(p: TrendPoint) = p.label ?: date.format(Instant.ofEpochMilli(p.at))
    fun num(v: Float) = if (decimals == 0) v.roundToInt().toString() else "%.1f".format(v)
    fun pair(v: Float, l: Float?) = num(v) + (l?.let { "/" + num(it) } ?: "")
    fun display(p: TrendPoint) = pair(requireNotNull(p.value), p.lower)
    var selected by remember(sorted) { mutableIntStateOf(valid.lastIndex) }
    val point = valid[selected]
    val values = valid.map { requireNotNull(it.value) }
    val lower = valid.mapNotNull { it.lower }
    val bounds = values + lower + listOfNotNull(baseline)
    val pad = ((bounds.max() - bounds.min()) * 0.1f).coerceAtLeast(if (decimals > 0) 0.5f else 1f)
    val lo = if (unit == "/100") 0f else (bounds.min() - pad).coerceAtLeast(if (unit == "%") 0f else -Float.MAX_VALUE)
    val hi = if (unit == "/100") 100f else (bounds.max() + pad).coerceAtMost(if (unit == "%") 100f else Float.MAX_VALUE)
    val first = sorted.first().at
    val last = sorted.last().at
    val current = display(point) + " " + unit
    val previous = stringResource(R.string.trend_previous)
    val next = stringResource(R.string.trend_next)
    val source = stringResource(if (point.source == TrendSource.MANUAL) R.string.timeline_manual else R.string.timeline_auto)
    val selectedX by animateFloatAsState(point.position(first, last), tween(if (com.heartline.phone.ui.theme.LocalReduceMotion.current) 0 else 210), label = "marker")
    fun choose(x: Float, width: Int) {
        selected = valid.indices.minBy { abs(valid[it].position(first, last) * width - x) }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(current, style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
        Text("${stamp(point)} · $source", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (valid.size == 1) return@Column
        if (dual) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.bp_sys), color = color, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.bp_dia), color = secondary, style = MaterialTheme.typography.labelMedium)
        }
        if (valid.size >= 3) {
            Row(Modifier.fillMaxWidth().height(134.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    listOf(hi, (hi + lo) / 2f, lo).forEach {
                        Text(num(it), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
                Canvas(
                    Modifier.weight(1f).fillMaxHeight().padding(horizontal = 10.dp, vertical = 10.dp)
                        .semantics {
                            contentDescription = "$current · ${stamp(point)}"
                            customActions = listOf(
                                CustomAccessibilityAction(previous) { if (selected > 0) { selected--; true } else false },
                                CustomAccessibilityAction(next) { if (selected < valid.lastIndex) { selected++; true } else false },
                            )
                        }
                        .pointerInput(sorted) { detectTapGestures { choose(it.x, size.width) } }
                        .pointerInput(sorted) {
                            detectHorizontalDragGestures { change, _ -> change.consume(); choose(change.position.x, size.width) }
                        },
                ) {
                    fun y(v: Float) = size.height * (1f - (v - lo) / (hi - lo).coerceAtLeast(0.01f))
                    for (n in 0..2) drawLine(colors.divider, Offset(0f, size.height * n / 2), Offset(size.width, size.height * n / 2), 1.dp.toPx())
                    baseline?.let {
                        drawLine(colors.onSurfaceVariant, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                    }
                    drawLine(colors.onSurfaceVariant.copy(alpha = 0.5f), Offset(size.width * selectedX, 0f), Offset(size.width * selectedX, size.height), 1.dp.toPx())
                    fun series(ink: Color, get: (TrendPoint) -> Float?) {
                        var prev: Offset? = null
                        for (p in sorted) {
                            val v = get(p)
                            if (v == null || !p.usable) { prev = null; continue }
                            val pos = Offset(p.position(first, last) * size.width, y(v))
                            prev?.let { drawLine(ink, it, pos, 2.dp.toPx(), StrokeCap.Round) }
                            drawCircle(ink, if (p == point) 5.dp.toPx() else 2.5.dp.toPx(), pos)
                            prev = pos
                        }
                    }
                    series(color) { it.value }
                    if (dual) series(secondary) { it.lower }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(sorted.first(), sorted.last()).forEachIndexed { index, p ->
                    Text(stamp(p), Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, textAlign = if (index == 0) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
        val stats = when {
            valid.size == 2 -> "${stamp(valid.first())} · ${display(valid.first())} → ${display(valid.last())} $unit"
            values.min() == values.max() && lower.distinct().size <= 1 -> stringResource(R.string.trend_steady)
            else -> stringResource(R.string.trend_stats, pair(values.average().toFloat(), lower.takeIf { dual }?.average()?.toFloat()), pair(values.min(), lower.minOrNull()), pair(values.max(), lower.maxOrNull()), unit)
        }
        Text(stats, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        baseline?.let { Text(stringResource(R.string.trend_baseline, num(it), unit), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
    }
}
