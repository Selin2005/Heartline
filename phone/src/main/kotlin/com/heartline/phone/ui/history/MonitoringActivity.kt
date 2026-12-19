// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.ui.components.*
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.model.Metric
import com.heartline.shared.model.Temperature
import com.heartline.shared.vitals.Spo2Outcome
import kotlin.math.roundToInt

internal fun TimelineEntry.sampleSummary(fahrenheit: Boolean): String {
    val numbers = automatic.filterNot { it.lowConfidence }.mapNotNull { it.value?.toDouble() }.sorted()
    if (numbers.isEmpty()) return "—"
    val mean = numbers.average().roundToInt()
    return when (metric) {
        Metric.HEART_RATE -> {
            val low = automatic.minOf { it.range?.first ?: mean }
            val high = automatic.maxOf { it.range?.last ?: mean }
            "$low–$high bpm · Ø $mean"
        }
        Metric.SPO2 -> "${((numbers[numbers.lastIndex / 2] + numbers[numbers.size / 2]) / 2).roundToInt()}% · Min ${numbers.first().toInt()}%"
        Metric.SKIN_TEMPERATURE -> Temperature.format(numbers.average(), fahrenheit)
        Metric.STRESS -> "$mean / 100"
        else -> "—"
    }
}

internal fun Spo2Outcome.historyLabel() = when (this) {
    Spo2Outcome.MOVING -> R.string.check_movement
    Spo2Outcome.LOW_BATTERY -> R.string.check_battery
    Spo2Outcome.CHARGING -> R.string.check_charging
    Spo2Outcome.OFF_WRIST -> R.string.check_off
    Spo2Outcome.APP_OPEN -> R.string.check_open
    Spo2Outcome.OFF_IN_SLEEP -> R.string.check_sleep
    Spo2Outcome.NO_SIGNAL -> R.string.check_signal
    Spo2Outcome.REJECTED -> R.string.check_rejected
    Spo2Outcome.LOW_UNCONFIRMED -> R.string.check_unconfirmed
    Spo2Outcome.MEASURED -> R.string.check_success
}

@Composable
internal fun MonitoringActivity(row: TimelineEntry, period: Period) {
    var open by rememberSaveable(row.at) { mutableStateOf(false) }
    var details by rememberSaveable(row.at) { mutableStateOf(false) }
    val counts = remember(row) { row.attempts.groupingBy { it.outcome }.eachCount() }
    val success = counts[Spo2Outcome.MEASURED] ?: 0
    RoundedCard(Modifier.gutter().animateContentSize(), contentPadding = 0.dp) {
        CardRow(
            title = stringResource(R.string.events_monitoring),
            subtitle = stringResource(R.string.check_counts, success, row.attempts.size - success),
            trailing = { Text(if (open) "−" else "+", color = HeartlineTheme.colors.onSurfaceVariant) },
            onClick = { open = !open },
        )
        if (open) Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Metric.SPO2.label), style = MaterialTheme.typography.titleMedium)
            counts.forEach { (reason, count) -> Caption("$count · " + stringResource(reason.historyLabel())) }
            LinkButton(stringResource(R.string.check_all), { details = true })
        }
    }
    if (details) AlertDialog(
        onDismissRequest = { details = false },
        title = { Text(period.date(row.at).displayDate()) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(row.attempts, key = { it.tsMs }) { attempt ->
                    Text(listOfNotNull(displayTime(attempt.tsMs, period.zone), stringResource(attempt.outcome.historyLabel()), attempt.percent?.let { "$it%" }).joinToString(" · "))
                }
            }
        },
        confirmButton = { TextButton(onClick = { details = false }) { Text(stringResource(R.string.action_done)) } },
    )
}
