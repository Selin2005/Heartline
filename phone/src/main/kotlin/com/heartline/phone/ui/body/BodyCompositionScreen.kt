// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.body

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.heartline.phone.R
import com.heartline.phone.ui.history.details
import com.heartline.phone.ui.history.displayValue
import com.heartline.phone.ui.share.AssistantTargets
import com.heartline.phone.ui.share.LocalAssistants
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import com.heartline.phone.ui.components.CardTitle
import com.heartline.phone.ui.components.ReachabilityScaffold
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.components.gutter
import com.heartline.phone.ui.ecg.EmptyCard
import com.heartline.phone.ui.model.BodyDetailUi
import com.heartline.phone.ui.model.BodySpan
import com.heartline.phone.ui.model.BodyTrend
import com.heartline.phone.ui.model.of
import com.heartline.phone.ui.theme.HeartlineColors
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.body.BodyLevel
import com.heartline.shared.body.BodyRange
import com.heartline.shared.body.BodyReport
import com.heartline.phone.ui.components.ValueTrend
import com.heartline.shared.model.TrendPoint
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.FlowRow
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun BodyCompositionScreen(
    state: BodyDetailUi,
    onBack: (() -> Unit)? = null,
    onHistory: (() -> Unit)? = null, onReports: (() -> Unit)? = null, onMeasureOnWatch: (() -> Unit)? = null,
    animate: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    advancedOpen: Boolean = false,
    onDelete: (() -> Unit)? = null,
    onShare: ((com.heartline.phone.ui.share.ShareRequest) -> Unit)? = null,
) {
    val colors = HeartlineTheme.colors
    val color = colors.body
    val latest = state.latest
    val motion = animate && !com.heartline.phone.ui.theme.LocalReduceMotion.current
    val available = BodyTrend.entries.filter { option -> state.entries.any { it.report.reliable && option.of(it.report) != null } }
    var selected by rememberSaveable { mutableStateOf(BodyTrend.BODY_FAT) }
    val trend = selected.takeIf { latest != null && it.of(latest.report) != null } ?: available.firstOrNull() ?: BodyTrend.BODY_FAT
    var span by rememberSaveable { mutableStateOf(BodySpan.QUARTER) }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun request(latest: com.heartline.phone.ui.model.BodyEntryUi): com.heartline.phone.ui.share.ShareRequest {
        val report = latest.report
        val points = state.points(trend, span)
        val chart = if (!report.reliable || points.size < 2) null else com.heartline.phone.ui.share.ExportTrend(
            context.getString(trend.label) + " · " + context.getString(span.label), trend.unit, points,
        )
        val raw = latest.raw ?: com.heartline.shared.model.RecordSummary.BodyComposition(report.bodyFatPercent, report.skeletalMuscleKg, report.bodyWaterKg, report.bmrKcal, report.weightKg, report.heightCm, report.fatMassKg, report.skeletalMusclePercent, report.fatFreeMassKg, report.fatFreePercent, report.impedanceOhm, report.phaseAngleDeg)
        val lines = listOf(com.heartline.phone.share.reportTime(latest.atMs), raw.displayValue(context.resources, false)) + raw.details(context.resources, false)
        val assessment = when {
            !report.reliable -> context.getString(R.string.body_unreliable)
            !report.hasReference -> context.getString(R.string.body_no_reference)
            else -> context.getString(R.string.body_fat_percent) + " · " + context.getString(report.fatLevel.label) + (report.muscleLevel?.let { " · " + context.getString(R.string.body_trend_muscle) + " · " + context.getString(it.label) } ?: "")
        }
        return com.heartline.phone.ui.history.summaryRequest(context, "BODY_COMPOSITION", context.getString(R.string.metric_body),
            (lines + assessment + context.getString(R.string.not_a_diagnosis)).distinct().joinToString("\n"), chart).copy(readingText = lines.joinToString("\n"), assessment = assessment)
    }
    ReachabilityScaffold(
        title = stringResource(R.string.metric_body),
        subtitle = latest?.let { stringResource(R.string.bp_last_measured, "${it.date} ${it.time}") },
        onBack = onBack,
        listState = listState,
        actions = {
            if (latest != null && onShare != null) com.heartline.phone.ui.components.ResultActions(
                share = { onShare(request(latest)) }, history = onHistory, delete = onDelete,
            )
        },
    ) {
        if (latest == null) {
            item { EmptyCard(stringResource(R.string.ecg_empty_title), stringResource(R.string.metric_empty_body)) }
        } else {
            val r = latest.report
            item(key = "overview") { Appear(motion, 240) { BodyOverview(r, trend) } }
            if (r.reliable && r.shares != null) item(key = "ring") { Appear(motion, 650) { t -> HeroCard(r, color, t) } }
            item(key = "measures") { BodyTiles(state, trend) { selected = it } }
            if (r.reliable) {
                item(key = "trend") { TrendCard(state, color, available, trend, span, { selected = it }, { span = it }) }
                item(key = "comparison") { CompositionBands(r, colors) }
            }
            item(key = "advanced") { Appear(motion) { AdvancedCard(r, colors, advancedOpen) } }
            if (onShare != null) item {
                Box(Modifier.gutter()) {
                    AssistantTargets(LocalAssistants.current, { onShare(request(latest).copy(destination = it)) }, asText = true)
                }
            }
        }
        onMeasureOnWatch?.let { measure ->
            item { TonalPillButton(stringResource(R.string.action_measure_on_watch), onClick = measure, modifier = Modifier.gutter(), color = color) }
        }
        onReports?.let { open -> item { TonalPillButton(stringResource(R.string.tab_reports), open, Modifier.gutter()) } }
        item {
            Text(
                stringResource(R.string.about_body),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 28.dp),
            )
        }
    }
}

/** Fades and slides a block in the first time it scrolls into view, and hands its 0 → 1 progress to [content]. */
@Composable
private fun Appear(animate: Boolean, durationMs: Int = 340, content: @Composable (Float) -> Unit) {
    var seen by rememberSaveable { mutableStateOf(false) }
    val a = remember { Animatable(if (animate && !seen) 0f else 1f) }
    LaunchedEffect(Unit) { seen = true; a.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing)) }
    val t = a.value
    Box(Modifier.graphicsLayer { alpha = t.coerceIn(0f, 1f); translationY = (1 - t) * 40.dp.toPx() }) { content(t) }
}

private fun Float.visiblePrecision() = (this * 10f).roundToInt() / 10f

private fun BodyTrend.formatted(value: Float): String = when (this) {
    BodyTrend.BMR -> "%,d".format(value.roundToInt())
    else -> "%.1f".format(value)
}

@Composable
private fun BodyOverview(r: BodyReport, trend: BodyTrend) {
    val c = HeartlineTheme.colors
    val current = trend.takeIf { it.of(r) != null } ?: BodyTrend.BODY_FAT
    RoundedCard(Modifier.gutter()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(current.label), color = c.onSurfaceVariant)
                current.of(r)?.takeIf { it.isFinite() }?.let {
                    com.heartline.phone.ui.components.MetricValue(current.formatted(it), current.unit, large = true)
                }
                r.weightKg?.takeIf { current != BodyTrend.WEIGHT }?.let { Text("%.1f kg".format(it), style = MaterialTheme.typography.titleMedium) }
                r.bmi?.takeIf { current != BodyTrend.BMI }?.let { Text("BMI %.1f".format(it), color = c.onSurfaceVariant) }
            }
            // Symbolic outline, independent of body shape and reported values.
            Canvas(Modifier.size(102.dp, 136.dp)) {
                val k = size.height / 136
                val centerX = size.width / 2
                fun p(x: Float, y: Float) = Offset(centerX + x*k, y*k)
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(c.body.copy(.20f), Color.Transparent)), size.width*.52f)
                for (i in 1..3) drawCircle(c.body.copy(.13f), size.width*(.21f+i*.093f), style = Stroke(k*.8f))
                drawCircle(c.body, 9*k, p(0f,14f), style = Stroke(2*k))
                listOf(-1f, 1f).forEach { side ->
                    fun stroke(vararg xy: Int) {
                        val path = androidx.compose.ui.graphics.Path()
                        xy.toList().chunked(2).forEachIndexed { index, pair ->
                            val point = p(pair[0]*side,pair[1].toFloat())
                            if (index == 0) path.moveTo(point.x,point.y) else path.lineTo(point.x,point.y)
                        }
                        drawPath(path, c.body, style = Stroke(1.8f*k, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                    stroke(5,22, 6,27, 21,32, 24,47, 33,72, 30,76, 21,60, 16,45, 12,59, 15,76, 11,103, 9,124, 13,130, 4,130, 0,79)
                }
                drawLine(c.body.copy(.55f),p(-36f,59f),p(36f,59f),k)
                drawCircle(c.body, 3*k,p(36f,59f))
            }
        }
        if (!r.reliable) Text(stringResource(R.string.body_unreliable), color = c.statusWarn)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.body_sensor_source), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    }
}

@Composable
private fun HeroCard(r: BodyReport, color: Color, t: Float) {
    val shares = r.shares ?: return
    val c = HeartlineTheme.colors
    val inks = listOf(Color(0xFFF2A65A), color, Color(0xFF928BAF))
    val labels = listOf(R.string.body_fat_mass, R.string.body_trend_muscle, R.string.body_remaining)
    var selected by rememberSaveable { mutableStateOf(0) }
    val large = LocalDensity.current.fontScale > 1.15f
    RoundedCard(Modifier.gutter()) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(174.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().pointerInput(shares) {
                detectTapGestures { point ->
                    val d = point - size.let { Offset(it.width/2f, it.height/2f) }
                    if (d.getDistance() < size.width*.29f) return@detectTapGestures
                    val position = ((kotlin.math.atan2(d.y,d.x) / (2*Math.PI) + 1.25) % 1).toFloat()
                    selected = shares.indices.firstOrNull { shares.take(it+1).sum() > position } ?: 0
                }
            }) {
                val inset = 15.dp.toPx()
                val extent = Size(size.width-2*inset, size.height-2*inset)
                var angle = -90f
                shares.forEachIndexed { i, part ->
                    val arc = part*360f*t
                    if (arc > 2f) drawArc(inks[i],angle+1f,arc-2f,false,Offset(inset,inset),extent,
                        style = Stroke((if (i == selected) 23 else 14).dp.toPx()))
                    angle += arc
                }
            }
            val percent = when (selected) {
                0 -> r.bodyFatPercent
                1 -> r.skeletalMusclePercent ?: shares[1]*100
                else -> shares[2]*100
            }
            Text("%.1f%%".format(percent), modifier = Modifier.widthIn(max = 106.dp), style = MaterialTheme.typography.titleLarge,
                maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 23.sp))
        }
        labels.forEachIndexed { i, id ->
            Row(Modifier.fillMaxWidth().background(if (selected == i) inks[i].copy(.12f) else Color.Transparent, RoundedCornerShape(14.dp))
                .semantics { this.selected = selected == i }.clickable { selected = i }.heightIn(min = 48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(inks[i], RoundedCornerShape(50)))
                val mass = "%.1f kg".format(shares[i]*requireNotNull(r.weightKg))
                if (large) Column(Modifier.padding(10.dp)) {
                    Text(stringResource(id))
                    Text(mass, style = MaterialTheme.typography.titleSmall)
                } else {
                    Text(stringResource(id), Modifier.weight(1f).padding(horizontal = 10.dp))
                    Text(mass, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun BodyTiles(state: BodyDetailUi, selected: BodyTrend, select: (BodyTrend) -> Unit) {
    val c = HeartlineTheme.colors
    val r = state.latest?.report ?: return
    val prior = state.entries.drop(1).firstOrNull { it.report.reliable }?.report
    val columns = if (LocalDensity.current.fontScale > 1.2f) 1 else 2
    Column(Modifier.gutter(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardTitle(stringResource(R.string.body_section_measures))
        if (prior != null && r.reliable) Text(stringResource(R.string.body_change_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        BodyTrend.entries.filter { it.of(r)?.isFinite() == true }.chunked(columns).forEach { group ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                group.forEach { option ->
                    val value = requireNotNull(option.of(r))
                    val ink = when (option) {
                        BodyTrend.WATER, BodyTrend.WATER_PERCENT -> c.spo2
                        BodyTrend.BODY_FAT, BodyTrend.FAT_MASS -> c.statusWarn
                        BodyTrend.BMI, BodyTrend.BMR -> c.bp
                        else -> c.body
                    }
                    val data = remember(state, option) { state.points(option, BodySpan.ALL).takeLast(12).map { it.first to it.second.visiblePrecision() } }
                    RoundedCard(Modifier.weight(1f).semantics { this.selected = selected == option }, onClick = { select(option) }, contentPadding = 15.dp) {
                        val symbol = when (option) {
                            BodyTrend.WATER, BodyTrend.WATER_PERCENT -> Icons.Rounded.WaterDrop
                            BodyTrend.MUSCLE, BodyTrend.MUSCLE_PERCENT -> Icons.Rounded.FitnessCenter
                            BodyTrend.BMI, BodyTrend.WEIGHT -> Icons.Rounded.MonitorWeight
                            BodyTrend.BMR -> Icons.Rounded.LocalFireDepartment
                            BodyTrend.LEAN, BodyTrend.LEAN_PERCENT -> Icons.Rounded.AccessibilityNew
                            else -> Icons.Rounded.DonutLarge
                        }
                        Icon(symbol, null, Modifier.padding(bottom = 7.dp).size(28.dp)
                            .background(ink.copy(.10f), RoundedCornerShape(10.dp)).padding(5.dp), tint = ink)
                        Text(stringResource(option.label), style = MaterialTheme.typography.labelMedium, color = if (selected == option) ink else c.onSurfaceVariant)
                        Text(option.formatted(value) + " " + option.unit, style = MaterialTheme.typography.titleMedium)
                        if (r.reliable && prior != null) option.of(prior)?.let {
                            val delta = value.visiblePrecision() - it.visiblePrecision()
                            val difference = if (delta == 0f) stringResource(R.string.body_stable)
                                else (if (option == BodyTrend.BMR) "%+.0f" else "%+.1f").format(delta) + " " +
                                    if (option.unit == "%") stringResource(R.string.body_percent_points) else option.unit
                            Text(difference,
                                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        if (r.reliable && data.size >= 2 && data.last().first > data.first().first) Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(28.dp)) {
                            val lo = data.minOf { it.second }
                            val hi = data.maxOf { it.second }
                            fun point(sample: Pair<Long,Float>) = Offset(
                                (sample.first - data.first().first).toFloat()/(data.last().first-data.first().first)*size.width,
                                if (lo == hi) size.height/2 else size.height*(1-(sample.second-lo)/(hi-lo)))
                            data.zipWithNext { x,y -> drawLine(ink,point(x),point(y),2.dp.toPx(),StrokeCap.Round) }
                        }
                    }
                }
                if (group.size < columns) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TrendCard(state: BodyDetailUi, color: Color, available: List<BodyTrend>, trend: BodyTrend, span: BodySpan, select: (BodyTrend) -> Unit, range: (BodySpan) -> Unit) {
    val end = state.latest?.atMs ?: return
    val points = state.entries.filter { entry ->
        span.days?.let { entry.atMs >= end - it * 86400000L } ?: true
    }.map { entry -> TrendPoint(entry.atMs, trend.of(entry.report)?.takeIf { entry.report.reliable && it.isFinite() }?.visiblePrecision(), trend.unit) }
    RoundedCard(Modifier.gutter()) {
        CardTitle(stringResource(R.string.body_trend_title))
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            available.forEach { option ->
                TextButton(onClick = { select(option) }) { Text(stringResource(option.label), color = if (option == trend) color else HeartlineTheme.colors.onSurfaceVariant) }
            }
        }
        if (points.count { it.value != null } >= 2) {
            ValueTrend(points, if (trend == BodyTrend.WATER) HeartlineTheme.colors.spo2 else color, decimals = if (trend == BodyTrend.BMR) 0 else 1)
        } else Text(stringResource(R.string.body_history_hint), color = HeartlineTheme.colors.onSurfaceVariant)

        FlowRow {
            BodySpan.entries.forEach { option ->
                TextButton(onClick = { range(option) }) { Text(stringResource(option.label), color = if (span == option) color else HeartlineTheme.colors.onSurfaceVariant) }
            }
        }
        state.change(trend, span)?.takeIf { it.visiblePrecision() != 0f }?.let { change ->
            Text(stringResource(R.string.body_delta, "%+.1f".format(change), if (trend.unit == "%") stringResource(R.string.body_percent_points) else trend.unit), color = HeartlineTheme.colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CompositionBands(r: BodyReport, colors: HeartlineColors) {
    RoundedCard(Modifier.gutter()) {
        CardTitle(stringResource(R.string.analysis_body))
        @Composable
        fun band(title: Int, value: Float, range: BodyRange) {
            Spacer(Modifier.height(12.dp))
            AdvancedRow(stringResource(title), "%.1f%%".format(value), colors)
            if (r.hasReference) {
                RangeBar(range, value, 1f, colors, Modifier.fillMaxWidth().height(16.dp))
                Text(stringResource(R.string.body_band, stringResource(range.level(value).label), range.low, range.high), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (r.hasReference) r.bodyType?.let { type ->
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.body_matrix), Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.titleSmall)
            Canvas(Modifier.fillMaxWidth().height(132.dp)) {
                val w = size.width / 3
                val h = size.height / 3
                for (x in 0..2) for (y in 0..2) {
                    val active = x == type.column && y == 2-type.row
                    drawRoundRect(if (active) colors.body.copy(.20f) else colors.surfaceVariant,
                        Offset(x*w+3.dp.toPx(),y*h+3.dp.toPx()),Size(w-6.dp.toPx(),h-6.dp.toPx()),androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
                    if (active) drawCircle(colors.body,7.dp.toPx(),Offset((x+.5f)*w,(y+.5f)*h))
                }
            }
            Text(stringResource(R.string.body_type_axes), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            AdvancedRow(stringResource(R.string.body_fat_percent), stringResource(type.fat.label), colors)
            AdvancedRow(stringResource(R.string.body_trend_muscle), stringResource(type.muscle.label), colors)
        }
        band(R.string.body_fat_percent, r.bodyFatPercent, r.ranges.bodyFat)
        r.bodyWaterPercent?.let { band(R.string.detail_water, it, r.ranges.water) }
        r.skeletalMusclePercent?.let { band(R.string.body_muscle_percent, it, r.ranges.muscle) }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(if (r.hasReference) R.string.body_reference else R.string.body_no_reference), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun RangeBar(range: BodyRange, value: Float, t: Float, colors: HeartlineColors, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val y = size.height / 2
        val h = 5.dp.toPx()
        fun x(v: Float) = range.position(v) * w
        val bands = mutableListOf(Triple(0f, x(range.low), BodyLevel.LOW), Triple(x(range.low), x(range.high), BodyLevel.STANDARD))
        val vh = range.veryHigh
        if (vh != null) {
            bands += Triple(x(range.high), x(vh), BodyLevel.HIGH)
            bands += Triple(x(vh), w, BodyLevel.VERY_HIGH)
        } else {
            bands += Triple(x(range.high), w, BodyLevel.HIGH)
        }
        bands.forEach { (a, b, l) -> if (b - a > 3f) drawLine(l.color(colors).copy(alpha = 0.8f), Offset(a + 2f, y), Offset(b - 2f, y), strokeWidth = h, cap = StrokeCap.Round) }
        val r = size.height / 2
        val mx = (x(value) * t).coerceIn(r, w - r)
        drawCircle(colors.surface, r, Offset(mx, y))
        drawCircle(range.level(value).color(colors), r - 2.5.dp.toPx(), Offset(mx, y))
    }
}

@Composable
private fun AdvancedCard(r: BodyReport, colors: HeartlineColors, initiallyOpen: Boolean) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { open = !open }.padding(20.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.body_advanced_title), style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
                Text(stringResource(R.string.body_advanced_subtitle), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(
                if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                r.phaseAngleDeg?.let { pa ->
                    Column {
                        AdvancedRow(stringResource(R.string.body_phase_angle), String.format(Locale.US, "%.1f°", pa), colors)
                        Spacer(Modifier.height(6.dp))
                        if (r.hasReference && r.reliable) RangeBar(r.ranges.phaseAngle, pa, 1f, colors, Modifier.fillMaxWidth().height(12.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.body_phase_angle_about), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                r.impedanceOhm?.let { AdvancedRow(stringResource(R.string.body_impedance), String.format(Locale.US, "%.1f Ω", it), colors) }
                r.skeletalMusclePercent?.let { AdvancedRow(stringResource(R.string.body_muscle_percent), String.format(Locale.US, "%.1f %%", it), colors) }
                r.bodyWaterPercent?.let { AdvancedRow(stringResource(R.string.body_water_percent), String.format(Locale.US, "%.1f %%", it), colors) }
                r.fatFreePercent?.let { AdvancedRow(stringResource(R.string.body_fat_free_percent), "%.1f %%".format(it), colors) }
                r.heightCm?.let { AdvancedRow(stringResource(R.string.body_height_used), String.format(Locale.US, "%.0f cm", it), colors) }
            }
        }
    }
}

@Composable
private fun AdvancedRow(label: String, value: String, colors: HeartlineColors) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onBackground)
    }
}

private fun BodyLevel.color(colors: HeartlineColors): Color = when (this) {
    BodyLevel.LOW -> colors.spo2
    BodyLevel.STANDARD -> colors.statusNormal
    BodyLevel.HIGH -> colors.statusWarn
    BodyLevel.VERY_HIGH -> colors.statusAlert
}

private val BodyLevel.label: Int
    get() = when (this) {
        BodyLevel.LOW -> R.string.level_low
        BodyLevel.STANDARD -> R.string.level_standard
        BodyLevel.HIGH -> R.string.level_high
        BodyLevel.VERY_HIGH -> R.string.level_very_high
    }

private val BodyTrend.label: Int
    get() = when (this) {
        BodyTrend.BMI -> R.string.body_bmi
        BodyTrend.BMR -> R.string.detail_bmr
        BodyTrend.LEAN -> R.string.body_fat_free
        BodyTrend.MUSCLE_PERCENT -> R.string.body_muscle_percent
        BodyTrend.WATER_PERCENT -> R.string.body_water_percent
        BodyTrend.LEAN_PERCENT -> R.string.body_fat_free_percent
        BodyTrend.WATER -> R.string.detail_water
        BodyTrend.WEIGHT -> R.string.body_weight
        BodyTrend.BODY_FAT -> R.string.body_fat_percent_short
        BodyTrend.MUSCLE -> R.string.body_trend_muscle
        BodyTrend.FAT_MASS -> R.string.body_fat_mass
    }

private val BodyTrend.unit: String
    get() = when (this) {
        BodyTrend.BODY_FAT, BodyTrend.MUSCLE_PERCENT, BodyTrend.WATER_PERCENT, BodyTrend.LEAN_PERCENT -> "%"
        BodyTrend.BMI -> ""
        BodyTrend.BMR -> "kcal/day"
        else -> "kg"
    }

private val BodySpan.label: Int
    get() = when (this) {
        BodySpan.WEEK -> R.string.body_week
        BodySpan.MONTH -> R.string.span_month
        BodySpan.QUARTER -> R.string.span_quarter
        BodySpan.YEAR -> R.string.span_year
        BodySpan.ALL -> R.string.span_all
    }
