// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.heart

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.notify.PhoneNotifier
import com.heartline.phone.ui.components.CardTitle
import com.heartline.phone.ui.components.IconBadge
import com.heartline.phone.ui.components.PillButton
import com.heartline.phone.ui.components.ReachabilityScaffold
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.components.gutter
import com.heartline.phone.ui.components.icon
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.model.AlertUi
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.HealthAlert
import com.heartline.shared.hr.HeartTrend
import com.heartline.shared.hr.VitalAlert
import com.heartline.shared.model.Metric
import com.heartline.shared.model.Temperature

internal val AlertUi.metric: Metric
    get() = when {
        event?.bpRecordId != null -> Metric.BLOOD_PRESSURE
        vital == VitalAlert.SPO2_LOW || vital == VitalAlert.SPO2_NIGHTS -> Metric.SPO2
        vital == VitalAlert.STRESS -> Metric.STRESS
        vital == VitalAlert.TEMPERATURE || vital == VitalAlert.COMBINED -> Metric.SKIN_TEMPERATURE
        kind == AlertKind.IRREGULAR_RHYTHM -> Metric.ECG
        else -> Metric.HEART_RATE
    }

private val AlertUi.payload: HealthAlert
    get() = event ?: HealthAlert(id, kind, 0, bpm, threshold = threshold, context = context, normal = normal, trend = trend, vital = vital, value = value)

@Composable
private fun AlertUi.summary(fahrenheit: Boolean): String = listOfNotNull(
    date,
    time,
    when {
        event?.bpRecordId != null -> null
        vital == VitalAlert.STRESS -> value?.let { stringResource(R.string.alert_stress_score, it.toInt()) }
        metric == Metric.SPO2 -> (value?.toInt() ?: bpm)?.let { "$it %" }
        metric == Metric.SKIN_TEMPERATURE -> value?.let { Temperature.format(it.toDouble(), fahrenheit, delta = true) }
        trend == HeartTrend.POSTURAL_RISE -> value?.let { stringResource(R.string.postural_rise_value, it.toInt()) }
        kind == AlertKind.IRREGULAR_RHYTHM -> stringResource(R.string.alert_irn_detail, windows)
        else -> bpm?.let { stringResource(R.string.ecg_bpm_value, it) }
    },
).joinToString(" · ")

@Composable
fun AlertDetails(
    alert: AlertUi,
    fahrenheit: Boolean,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onWatch: (String) -> Unit,
    onHeart: () -> Unit,
) {
    val context = LocalContext.current
    val colors = HeartlineTheme.colors
    val event = alert.payload
    ReachabilityScaffold(title = PhoneNotifier.title(context, event), subtitle = alert.summary(fahrenheit), onBack = onBack) {
        item {
            RoundedCard(Modifier.gutter()) {
                IconBadge(alert.metric.icon, colors.metric(alert.metric))
                Spacer(Modifier.height(16.dp))
                CardTitle(PhoneNotifier.alertText(context, event, fahrenheit))
                alert.ecgRegular?.let {
                    Text(stringResource(if (it) R.string.alert_ecg_regular else R.string.alert_ecg_other), color = colors.onBackground)
                }
                Spacer(Modifier.height(16.dp))
                val origin = if (event.bpRecordId != null || alert.trend == HeartTrend.POSTURAL_RISE) R.string.inbox_phone_origin else R.string.inbox_watch_origin
                val posted = when {
                    event.watchPosted == true -> R.string.inbox_watch_posted
                    alert.phonePosted == true -> R.string.inbox_phone_posted
                    else -> R.string.inbox_stored
                }
                Text(stringResource(origin) + " · " + stringResource(posted), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                alert.otherWatchVersion?.let { Text(stringResource(R.string.alert_other_watch_version, it), color = colors.onSurfaceVariant) }
            }
        }
        item {
            val label = when {
                event.bpRecordId != null -> stringResource(R.string.dash_view_record)
                alert.trend == HeartTrend.POSTURAL_RISE -> stringResource(R.string.postural_report_title)
                else -> stringResource(R.string.inbox_review, stringResource(alert.metric.label))
            }
            PillButton(label, onReview, Modifier.gutter())
        }
        if (alert.metric == Metric.ECG || alert.metric == Metric.STRESS) item {
            val ecg = alert.metric == Metric.ECG
            TonalPillButton(stringResource(if (ecg) R.string.inbox_ecg else R.string.inbox_breathe), { onWatch(if (ecg) "ecg" else "breathe") }, Modifier.gutter())
        }
        if (alert.vital == VitalAlert.COMBINED) item {
            TonalPillButton(stringResource(R.string.inbox_see_heart), onHeart, Modifier.gutter())
        }
        item { Text(stringResource(R.string.alerts_footer), Modifier.padding(horizontal = 28.dp), colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
    }
}
