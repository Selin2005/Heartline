// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.HealthAlert
import com.heartline.shared.hr.HeartTrend
import com.heartline.shared.hr.VitalAlert
import com.heartline.shared.model.Metric
import com.heartline.wear.R
import com.heartline.wear.monitor.AlertText
import com.heartline.wear.ui.components.ActionScreen
import com.heartline.wear.ui.components.LocalFahrenheit
import com.heartline.wear.ui.theme.WearColors
import java.text.DateFormat
import java.util.Date

/** Each notification opens the event that caused it, including after process recreation. */
@Composable
fun AlertScreen(alert: HealthAlert?, onDone: () -> Unit, onMeasure: (Metric) -> Unit, onBreathe: () -> Unit) {
    val context = LocalContext.current
    ActionScreen(stringResource(R.string.action_done), onDone) {
        if (alert == null) {
            WatchNote(stringResource(R.string.watch_alert_unavailable))
            return@ActionScreen
        }
        val (title, body) = AlertText.of(alert, context::getString, LocalFahrenheit.current)
        Text(title, style = MaterialTheme.typography.titleMedium, color = WearColors.warn, textAlign = TextAlign.Center)
        WatchNote(recordedAt(alert.atMs))
        Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        when {
            alert.trend == HeartTrend.POSTURAL_RISE -> WatchNote(stringResource(R.string.watch_see_phone))
            alert.vital == VitalAlert.STRESS -> WatchAction(stringResource(R.string.alert_breathe), onBreathe)
            alert.bpRecordId != null -> WatchNote(stringResource(R.string.watch_see_phone))
            alert.vital == VitalAlert.SPO2_LOW || alert.vital == VitalAlert.SPO2_NIGHTS ->
                WatchAction(stringResource(R.string.watch_alert_action_spo2)) { onMeasure(Metric.SPO2) }
            alert.vital != null -> WatchAction(stringResource(R.string.watch_alert_action_temp)) { onMeasure(Metric.SKIN_TEMPERATURE) }
            alert.kind == AlertKind.IRREGULAR_RHYTHM -> WatchAction(stringResource(R.string.alert_take_ecg)) { onMeasure(Metric.ECG) }
            else -> WatchAction(stringResource(R.string.watch_alert_action_hr)) { onMeasure(Metric.HEART_RATE) }
        }
    }
}

internal fun recordedAt(atMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(atMs))

@Composable
internal fun WatchNote(text: String, important: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        color = if (important) WearColors.warn else WearColors.onSurfaceVariant,
    )
}

@Composable
internal fun WatchAction(text: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}
