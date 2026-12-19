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
import com.heartline.phone.R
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
import com.heartline.phone.ui.components.LinkButton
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
    onShare: ((com.heartline.phone.ui.share.ShareRequest) -> Unit)? = null,
) {
    val colors = HeartlineTheme.colors
    val color = colors.body
    val latest = state.latest
    var showAll by rememberSaveable { mutableStateOf(advancedOpen) }
    val available = BodyTrend.entries.filter { option -> state.entries.any { it.report.reliable && option.of(it.report) != null } }
    var selected by rememberSaveable { mutableStateOf(BodyTrend.BODY_FAT) }
    val trend = selected.takeIf { it in available } ?: available.firstOrNull() ?: BodyTrend.BODY_FAT
    var span by rememberSaveable { mutableStateOf(BodySpan.QUARTER) }
    val context = androidx.compose.ui.platform.LocalContext.current
    ReachabilityScaffold(
        title = stringResource(R.string.metric_body),
        subtitle = latest?.let { stringResource(R.string.bp_last_measured, "${it.date} ${it.time}") },
        onBack = onBack,
        listState = listState,
        actions = {
            if (latest != null && onShare != null) com.heartline.phone.ui.components.ShareAction {
                val report = latest.report
                val points = state.points(trend, span)
                val chart = if (points.size < 2) null else com.heartline.phone.ui.share.ExportTrend(
                    "${context.getString(trend.label)} · ${context.getString(span.label)}", trend.unit, points,
                )
                val lines = buildList {
                    add(com.heartline.phone.share.reportTime(latest.atMs))
                    fun value(key: Int, number: Number?, unit: String) {
                        if (number != null && number.toDouble().isFinite()) add("${context.getString(key)} · ${"%.1f".format(number.toDouble())} $unit")
                    }
                    if (!report.reliable) add(context.getString(R.string.body_unreliable))
                    value(R.string.body_fat_percent, report.bodyFatPercent, "%")
                    value(R.string.body_weight, report.weightKg, "kg")
                    value(R.string.body_bmi, report.bmi, "")
                    value(R.string.body_fat_mass, report.fatMassKg, "kg")
                    value(R.string.body_trend_muscle, report.skeletalMuscleKg, "kg")
                    value(R.string.detail_water, report.bodyWaterKg, "kg")
                    value(R.string.detail_bmr, report.bmrKcal, "kcal")
                    value(R.string.body_fat_free, report.fatFreeMassKg, "kg")
                    value(R.string.body_phase_angle, report.phaseAngleDeg, "°")
                    value(R.string.body_impedance, report.impedanceOhm, "Ω")
                    chart?.let { add(it.description) }
                    add(context.getString(R.string.not_a_diagnosis))
                }
                onShare(com.heartline.phone.ui.history.summaryRequest(context, "BODY_COMPOSITION", context.getString(R.string.metric_body), lines.joinToString("\n"), chart))
            }
        },
    ) {
        onMeasureOnWatch?.let { measure ->
            item { TonalPillButton(stringResource(R.string.action_measure_on_watch), onClick = measure, modifier = Modifier.gutter(), color = color) }
        }
        if (latest == null) {
            item { EmptyCard(stringResource(R.string.ecg_empty_title), stringResource(R.string.metric_empty_body)) }
        } else {
            val r = latest.report
            val previous = state.entries.drop(1).firstOrNull { it.report.reliable }?.report
            item(key = "hero") { Appear(animate) { t -> HeroCard(r, color, t) } }
            if (state.entries.count { it.report.reliable } > 1) item(key = "trend") { TrendCard(state, color, available, trend, span, { selected = it }, { span = it }) }
            if (r.reliable) item(key = "comparison") { CompositionBands(r, colors) }
            item(key = "measures") {
                RoundedCard(Modifier.gutter()) {
                    CardTitle(stringResource(R.string.body_section_measures))
                    LinkButton(stringResource(if (showAll) R.string.body_less else R.string.body_more), { showAll = !showAll })
                    AnimatedVisibility(showAll) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            fun format(value: Float, decimals: Int) = if (decimals == 0) value.roundToInt().toString() else "%.1f".format(value)
                            @Composable
                            fun measure(label: Int, value: Float?, unit: String, prior: Float?, decimals: Int = 1) {
                                if (value == null) return
                                AdvancedRow(stringResource(label), "${format(value, decimals)} $unit", colors)
                                if (r.reliable && prior != null) {
                                    val diff = value - prior
                                    val sign = if (diff > 0) "+" else ""
                                    val deltaUnit = if (unit == "%") stringResource(R.string.body_percent_points) else unit
                                    Text(stringResource(R.string.body_delta, sign + format(diff, decimals), deltaUnit), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            measure(R.string.body_weight, r.weightKg, "kg", previous?.weightKg)
                            measure(R.string.body_bmi, r.bmi, "", previous?.bmi)
                            measure(R.string.body_fat_percent, r.bodyFatPercent, "%", previous?.bodyFatPercent)
                            measure(R.string.body_fat_mass, r.fatMassKg, "kg", previous?.fatMassKg)
                            measure(R.string.body_trend_muscle, r.skeletalMuscleKg, "kg", previous?.skeletalMuscleKg)
                            measure(R.string.detail_water, r.bodyWaterKg, "kg", previous?.bodyWaterKg)
                            measure(R.string.detail_bmr, r.bmrKcal?.toFloat(), "kcal", previous?.bmrKcal?.toFloat(), 0)
                            measure(R.string.body_fat_free, r.fatFreeMassKg, "kg", previous?.fatFreeMassKg)
                        }
                    }
                }
            }
            item(key = "advanced") { Appear(animate) { AdvancedCard(r, colors, advancedOpen) } }
        }
        onHistory?.let { open -> item { TonalPillButton(stringResource(R.string.tab_history), open, Modifier.gutter()) } }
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
    val a = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing)) }
    val t = a.value
    Box(Modifier.graphicsLayer { alpha = t.coerceIn(0f, 1f); translationY = (1 - t) * 40.dp.toPx() }) { content(t) }
}

@Composable
private fun HeroCard(r: BodyReport, color: Color, t: Float) {
    val colors = HeartlineTheme.colors
    val fatColor = colors.statusWarn
    val otherColor = colors.onSurfaceVariant.copy(alpha = 0.35f)
    RoundedCard(Modifier.gutter()) {
        if (!r.reliable) {
            Text(stringResource(R.string.body_unreliable), color = colors.statusWarn)
            return@RoundedCard
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
            Box(Modifier.size(158.dp * scale), contentAlignment = Alignment.Center) {
                val shares = r.shares
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 16.dp.toPx()
                    val inset = stroke / 2 + 4.dp.toPx()
                    val arc = Size(size.width - inset * 2, size.height - inset * 2)
                    drawArc(colors.surfaceVariant, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                    val segs = shares?.let { listOf(it[0] to fatColor, it[1] to color, it[2] to otherColor) } ?: listOf(r.bodyFatPercent / 100f to fatColor)
                    var start = -90f
                    segs.forEach { (share, c) ->
                        val sweep = 360f * share * t
                        if (sweep > 3f) {
                            // Soft glow behind each segment, then the segment, with a small gap between segments.
                            drawArc(c.copy(alpha = 0.16f), start + 1.5f, sweep - 3f, false, Offset(inset, inset), arc, style = Stroke(stroke * 1.8f))
                            drawArc(c, start + 1.5f, sweep - 3f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                        }
                        start += 360f * share * t
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        String.format(Locale.US, "%.1f%%", r.bodyFatPercent),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                    )
                    Text(stringResource(R.string.body_fat_percent_short), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            r.weightKg?.let { AdvancedRow(stringResource(R.string.body_weight), "%.1f kg".format(it), colors) }
            r.skeletalMuscleKg?.let { AdvancedRow(stringResource(R.string.body_trend_muscle), "%.1f kg".format(it), colors) }
            r.fatMassKg?.let { AdvancedRow(stringResource(R.string.body_fat_mass), "%.1f kg".format(it), colors) }
            if (r.shares != null) {
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    listOf(R.string.body_fat_percent_short to fatColor, R.string.body_trend_muscle to color, R.string.body_remaining to colors.onSurfaceVariant).forEach { (label, ink) ->
                        Text("● " + stringResource(label), color = ink, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendCard(state: BodyDetailUi, color: Color, available: List<BodyTrend>, trend: BodyTrend, span: BodySpan, select: (BodyTrend) -> Unit, range: (BodySpan) -> Unit) {
    val end = state.latest?.atMs ?: return
    val points = state.entries.filter { entry ->
        span.days?.let { entry.atMs >= end - it * 86400000L } ?: true
    }.map { entry -> TrendPoint(entry.atMs, trend.of(entry.report)?.takeIf { entry.report.reliable }, trend.unit) }
    RoundedCard(Modifier.gutter()) {
        CardTitle(stringResource(R.string.body_trend_title))
        FlowRow {
            available.forEach { option ->
                LinkButton(stringResource(option.label), { select(option) }, color = if (option == trend) color else HeartlineTheme.colors.onSurfaceVariant)
            }
        }
        ValueTrend(points, if (trend == BodyTrend.WATER) HeartlineTheme.colors.spo2 else color, decimals = 1)
        FlowRow {
            BodySpan.entries.forEach { option ->
                LinkButton(stringResource(option.label), { range(option) }, color = if (span == option) color else HeartlineTheme.colors.onSurfaceVariant)
            }
        }
        state.change(trend, span)?.let { change ->
            Text(stringResource(R.string.body_delta, "%+.1f".format(change), if (trend == BodyTrend.BODY_FAT) stringResource(R.string.body_percent_points) else trend.unit), color = HeartlineTheme.colors.onSurfaceVariant)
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
        band(R.string.body_fat_percent, r.bodyFatPercent, r.ranges.bodyFat)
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
                r.impedanceOhm?.let { AdvancedRow(stringResource(R.string.body_impedance), String.format(Locale.US, "%.0f Ω", it), colors) }
                r.skeletalMusclePercent?.let { AdvancedRow(stringResource(R.string.body_muscle_percent), String.format(Locale.US, "%.1f %%", it), colors) }
                r.bodyWaterPercent?.let { AdvancedRow(stringResource(R.string.body_water_percent), String.format(Locale.US, "%.1f %%", it), colors) }
                r.fatFreeMassKg?.let { ffm ->
                    r.weightKg?.takeIf { it > 0 }?.let { w -> AdvancedRow(stringResource(R.string.body_fat_free_percent), String.format(Locale.US, "%.1f %%", 100f * ffm / w), colors) }
                }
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
        BodyTrend.WATER -> R.string.detail_water
        BodyTrend.WEIGHT -> R.string.body_weight
        BodyTrend.BODY_FAT -> R.string.body_fat_percent_short
        BodyTrend.MUSCLE -> R.string.body_trend_muscle
        BodyTrend.FAT_MASS -> R.string.body_fat_mass
    }

private val BodyTrend.unit: String
    get() = when (this) {
        BodyTrend.BODY_FAT -> "%"
        else -> "kg"
    }

private val BodySpan.label: Int
    get() = when (this) {
        BodySpan.MONTH -> R.string.span_month
        BodySpan.QUARTER -> R.string.span_quarter
        BodySpan.YEAR -> R.string.span_year
        BodySpan.ALL -> R.string.span_all
    }
