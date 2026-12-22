// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.R
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.ui.components.*
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.model.Metric
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.interpretEcg
import com.heartline.datalayer.headline
import com.heartline.shared.model.Temperature
import org.koin.compose.koinInject

@Composable
fun TodayCard(onMeasure: (Metric) -> Unit, onRecord: (Metric, String) -> Unit, onSetup: () -> Unit) {
    val day = today()
    val records = koinInject<RecordRepository>()
    val prefs by koinInject<SettingsRepository>().monitor.collectAsStateWithLifecycle(null)
    val rows = key(day) {
        remember(day) { records.observeRange(day.from, day.until) }.collectAsStateWithLifecycle(null).value
    } ?: return
    val settings = prefs ?: return
    val latest = remember(rows, day) { rows.filter { it.entity.startedAtMs in day.from until day.until }.groupBy { it.entity.kind.metric }.mapValues { it.value.maxBy { row -> row.entity.startedAtMs } } }
    TodayProgress(settings.dailyGoal.distinct(), latest.mapValues { it.value.summary }, settings.temperatureFahrenheit, onSetup) { metric ->
        val record = latest[metric]
        if (record != null) onRecord(metric, record.id) else onMeasure(metric)
    }
}

@Composable
fun TodayProgress(
    goal: List<Metric>,
    done: Map<Metric, RecordSummary>,
    fahrenheit: Boolean = false,
    onSetup: () -> Unit = {},
    onOpen: (Metric) -> Unit = {},
) {
    val colors = HeartlineTheme.colors
    val remaining = goal.filterNot(done::containsKey)
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.gutter().animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.daily_heading), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (goal.isNotEmpty()) Text(
                if (remaining.isEmpty()) stringResource(R.string.daily_complete) else "${goal.size - remaining.size} / ${goal.size}",
                style = MaterialTheme.typography.titleMedium,
                color = if (remaining.isEmpty()) colors.statusNormal else colors.onSurfaceVariant,
            )
        }
        if (goal.isEmpty()) {
            LinkButton(stringResource(R.string.daily_setup), onSetup)
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val capacity = (maxWidth.value / (88f * LocalDensity.current.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 4)
            val columns = if (goal.size == 4 && capacity == 3) 2 else capacity
            val visible = if (expanded || goal.size <= 4) goal else goal.take(columns)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                visible.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth()) {
                        group.forEach { metric ->
                            key(metric) {
                                GoalRing(metric, done[metric], fahrenheit, Modifier.weight(1f)) { onOpen(metric) }
                            }
                        }
                    }
                }
            }
        }
        if (goal.size > 4) LinkButton(stringResource(if (expanded) R.string.daily_less else R.string.daily_more), { expanded = !expanded })
        remaining.firstOrNull()?.let { next ->
            TonalPillButton(stringResource(R.string.daily_next, stringResource(next.label)), { onOpen(next) }, color = colors.metric(next))
        }
    }
}

@Composable
private fun GoalRing(metric: Metric, result: RecordSummary?, fahrenheit: Boolean, modifier: Modifier, open: () -> Unit) {
    val colors = HeartlineTheme.colors
    val ink = colors.metric(metric)
    val progress by animateFloatAsState(if (result == null) 0f else 1f, tween(if (com.heartline.phone.ui.theme.LocalReduceMotion.current) 0 else 460), label = "check-in")
    val value = when (result) {
        is RecordSummary.Ecg -> interpretEcg(result.result, result.metrics).headline()?.let { stringResource(it) } ?: result.bpm()?.let { "$it bpm" }
        is RecordSummary.BloodPressure -> "${result.systolic}/${result.diastolic}"
        is RecordSummary.Spo2 -> "${result.percent}%"
        is RecordSummary.Stress -> "${result.score}/100"
        is RecordSummary.SkinTemperature -> Temperature.format(result.skinCelsius.toDouble(), fahrenheit)
        is RecordSummary.HeartRate -> "${result.bpm} bpm"
        is RecordSummary.BodyComposition -> if (com.heartline.shared.body.BodyCompositionCheck.unreliable(result)) stringResource(R.string.timeline_uncertain) else "%.1f%%".format(result.bodyFatPercent)
        null -> null
    }
    val status = stringResource(if (result == null) R.string.daily_pending else R.string.action_done)
    val attention = result?.let { guidanceFor(it) != null } == true
    Column(
        modifier.semantics(mergeDescendants = true) { stateDescription = status }.clickable(onClick = open).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(70.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .14f), ink.copy(alpha = .02f))))
                drawCircle(colors.surfaceVariant, style = stroke)
                drawArc(Brush.sweepGradient(listOf(ink, ink.copy(alpha = .55f), ink)), -90f, 360f * progress, false, style = stroke)
            }
            Icon(metric.icon, null, tint = ink, modifier = Modifier.size(26.dp))
            if (result != null) Surface(Modifier.align(Alignment.BottomEnd).clip(CircleShape), color = ink) {
                Icon(Icons.Rounded.Check, null, tint = colors.background, modifier = Modifier.size(19.dp).padding(2.dp))
            }
        }
        Text(stringResource(metric.label), style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(value ?: status, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        if (attention) Surface(color = colors.statusWarn.copy(alpha = 0.13f), shape = androidx.compose.foundation.shape.RoundedCornerShape(50)) {
            Text(stringResource(R.string.daily_review), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = colors.statusWarn, style = MaterialTheme.typography.labelMedium)
        }
    }
}
