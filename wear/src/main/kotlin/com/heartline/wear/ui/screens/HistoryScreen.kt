// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear.ui.screens

import com.heartline.datalayer.meaning
import androidx.compose.foundation.layout.heightIn
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.RecordMeta
import com.heartline.wear.ui.components.ActionScreen
import com.heartline.wear.ui.components.LocalFahrenheit
import com.heartline.shared.model.Temperature
import com.heartline.wear.ui.LauncherViewModel
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.heartline.shared.model.EcgResult
import com.heartline.shared.model.Metric
import com.heartline.wear.R
import com.heartline.wear.ui.components.icon
import com.heartline.wear.ui.components.label
import com.heartline.wear.ui.theme.WearColors

internal fun RecordSummary.BloodPressure.wideEstimate() =
    rangeOnly || (uncertainty ?: 0) > com.heartline.shared.bp.BpEstimator.RANGE_ONLY_SD

/** One past measurement; [result] is set for ECG, [value] for the other metrics. */
data class HistoryItem(val id: String, val metric: Metric, val result: EcgResult?, val value: String?, val time: String, val synced: Boolean, val meta: RecordMeta? = null)

@Composable
fun HistoryScreen(items: List<HistoryItem>, metric: Metric? = null, onOpen: (String) -> Unit = {}) {
    val state = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = state) { contentPadding ->
        TransformingLazyColumn(state = state, contentPadding = contentPadding) {
            item { ListHeader { Text(stringResource(metric?.label ?: R.string.history)) } }
            if (items.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.history_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = WearColors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            items.forEach { entry ->
                item(key = entry.id) {
                    val tint = entry.result?.let { WearColors.severity(it.severity) } ?: WearColors.metric(entry.metric)
                    Button(
                        onClick = { onOpen(entry.id) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        icon = { Icon(entry.metric.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp)) },
                        label = { Text(historyValue(entry), maxLines = 2) },
                        secondaryLabel = {
                            val time = if (entry.synced) entry.time else stringResource(R.string.history_pending, entry.time)
                            Text(
                                if (metric == null) stringResource(R.string.watch_history_time, stringResource(entry.metric.label), time) else time,
                                maxLines = 4,
                                color = if (entry.synced) WearColors.onSurfaceVariant else WearColors.warn,
                            )
                        },
                    )
                }
            }
            if (items.isNotEmpty()) item { WatchNote(stringResource(R.string.watch_history_footer)) }
        }
    }
}

@Composable
private fun historyValue(entry: HistoryItem): String {
    val result = entry.result
    if (result != null) return stringResource(result.label)
    val fahrenheit = LocalFahrenheit.current
    val value = entry.meta?.let { LauncherViewModel.lastValue(it, fahrenheit) } ?: entry.value
    if (value == null) return stringResource(R.string.watch_unknown)
    return if (entry.metric == Metric.BLOOD_PRESSURE) "$value mmHg" else value
}

@Composable
fun WatchRecordScreen(entry: HistoryItem?, onDone: () -> Unit) {
    ActionScreen(stringResource(R.string.action_done), onDone) {
        if (entry == null) {
            WatchNote(stringResource(R.string.watch_record_missing))
            return@ActionScreen
        }
        Text(stringResource(entry.metric.label), style = MaterialTheme.typography.titleSmall, color = WearColors.metric(entry.metric))
        Text(historyValue(entry), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        when (val summary = entry.meta?.summary) {
            is RecordSummary.Ecg -> {
                if (summary.result != null) summary.averageBpm?.let { WatchNote(stringResource(R.string.ecg_bpm_value, it)) }
                val interpretation = com.heartline.shared.model.interpretEcg(summary.result, summary.metrics, summary.averageBpm ?: summary.metrics?.averageBpm)
                val meaning = interpretation.meaning(androidx.compose.ui.platform.LocalContext.current.resources, "")
                if (meaning.isNotEmpty()) WatchNote(meaning)
            }
            is RecordSummary.BloodPressure -> {
                summary.uncertainty?.let { WatchNote(stringResource(R.string.bp_unit_uncertainty, it)) }
                when (summary.safety) {
                    com.heartline.shared.bp.BpSafety.LOW -> WatchNote(stringResource(R.string.bp_safety_low), true)
                    com.heartline.shared.bp.BpSafety.VERY_HIGH -> WatchNote(stringResource(R.string.bp_safety_high), true)
                    else -> Unit
                }
                if (summary.beyondCalibration) WatchNote(stringResource(R.string.bp_beyond_calibration), true)
                if (summary.wideEstimate()) WatchNote(stringResource(R.string.bp_wide_range), true)
                if (summary.confirmed) WatchNote(stringResource(R.string.bp_confirmed))
                summary.pulse?.let { WatchNote(stringResource(R.string.bp_pulse, it)) }
            }
            is RecordSummary.Spo2 -> {
                if (summary.lowConfidence) WatchNote(stringResource(R.string.spo2_low_confidence), true)
                summary.heartRate?.let { WatchNote(stringResource(R.string.bp_pulse, it)) }
            }
            is RecordSummary.Stress -> {
                WatchNote(stringResource(com.heartline.shared.profile.StressIndex.level(summary.score).label))
                summary.rmssdMs?.let { WatchNote(stringResource(R.string.stress_hrv, it.toInt())) }
            }
            is RecordSummary.HeartRate -> WatchNote(stringResource(R.string.watch_hr_range, summary.minBpm, summary.maxBpm))
            is RecordSummary.BodyComposition -> {
                WatchNote(stringResource(R.string.body_fat))
                summary.skeletalMuscleKg?.let { WatchNote(stringResource(R.string.tile_body_muscle, it)) }
                summary.weightKg?.let { WatchNote(stringResource(R.string.tile_body_weight, it)) }
            }
            is RecordSummary.SkinTemperature -> summary.ambientCelsius?.let {
                WatchNote(stringResource(R.string.watch_temp_ambient, Temperature.format(it.toDouble(), LocalFahrenheit.current)))
            }
            null -> Unit
        }
        WatchNote(entry.meta?.let { recordedAt(it.startedAtMs) } ?: entry.time)
        WatchNote(stringResource(if (entry.synced) R.string.watch_record_synced else R.string.watch_record_pending), !entry.synced)
    }
}
