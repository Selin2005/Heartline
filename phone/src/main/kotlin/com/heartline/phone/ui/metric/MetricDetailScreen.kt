// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.metric

import com.heartline.phone.ui.components.ValueTrend
import com.heartline.phone.ui.components.dailyPoints
import com.heartline.shared.model.TrendPoint
import com.heartline.shared.model.MeasurementQuality
import com.heartline.shared.model.TrendSource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.components.CardTitle
import com.heartline.phone.ui.components.MetricValue
import com.heartline.phone.ui.components.ReachabilityScaffold
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.StatColumn
import com.heartline.phone.ui.components.gutter
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.ecg.EmptyCard
import com.heartline.phone.ui.model.BackgroundStressUi
import com.heartline.phone.ui.model.BackgroundVitalsUi
import com.heartline.shared.profile.StressIndex
import com.heartline.shared.profile.StressLevel
import com.heartline.phone.ui.model.MetricDetailUi
import com.heartline.phone.ui.model.Spo2TodayUi
import com.heartline.shared.vitals.Spo2Outcome
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.model.Metric
import com.heartline.shared.model.Temperature

private val Metric.about: Int
    get() = when (this) {
        Metric.SPO2 -> R.string.about_spo2
        Metric.SKIN_TEMPERATURE -> R.string.about_temp
        Metric.BODY_COMPOSITION -> R.string.about_body
        else -> R.string.about_stress
    }

private val Metric.valueLabel: Int
    get() = when (this) {
        Metric.SPO2 -> R.string.value_spo2
        Metric.SKIN_TEMPERATURE -> R.string.value_temp
        Metric.BODY_COMPOSITION -> R.string.value_body
        else -> R.string.value_stress
    }

/** Today's background blood oxygen: how many readings, and what happened to the last try. */
@Composable
private fun Spo2TodayCard(t: Spo2TodayUi) {
    val colors = HeartlineTheme.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    RoundedCard(Modifier.gutter(), onClick = { expanded = !expanded }) {
        CardTitle(stringResource(R.string.trend_details)) { Text(if (expanded) "−" else "+", color = colors.onBackground) }
        if (!expanded) return@RoundedCard
        Spacer(Modifier.height(12.dp))
        Row {
            StatColumn(stringResource(R.string.spo2_today_awake), "${t.awake}", Modifier.weight(1f))
            StatColumn(stringResource(R.string.spo2_today_asleep), "${t.asleep}", Modifier.weight(1f))
        }
        val outcome = t.lastOutcome
        if (t.lastTime != null && outcome != null) {
            Spacer(Modifier.height(12.dp))
            val why = if (outcome == Spo2Outcome.MEASURED && t.lastPercent != null) {
                stringResource(R.string.spo2_try_measured, t.lastPercent)
            } else {
                stringResource(spo2OutcomeText(outcome))
            }
            Text(stringResource(R.string.spo2_today_last, t.lastTime, why), style = MaterialTheme.typography.bodyMedium, color = colors.onBackground)
        }
        t.next?.let {
            Text(stringResource(R.string.spo2_today_next, it), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

internal fun spo2OutcomeText(outcome: Spo2Outcome) = when (outcome) {
    Spo2Outcome.MEASURED -> R.string.spo2_try_measured_plain
    Spo2Outcome.MOVING -> R.string.spo2_try_moving
    Spo2Outcome.LOW_BATTERY -> R.string.spo2_try_battery
    Spo2Outcome.CHARGING -> R.string.spo2_try_charging
    Spo2Outcome.OFF_WRIST -> R.string.spo2_try_off_wrist
    Spo2Outcome.APP_OPEN -> R.string.spo2_try_app_open
    Spo2Outcome.OFF_IN_SLEEP -> R.string.spo2_try_off_in_sleep
    Spo2Outcome.NO_SIGNAL -> R.string.spo2_try_no_signal
    Spo2Outcome.REJECTED -> R.string.spo2_try_rejected
    Spo2Outcome.LOW_UNCONFIRMED -> R.string.spo2_try_low_unconfirmed
}

/** What the watch measured by itself: usual values, last night, 28 nights and today's readings. */
@Composable
private fun BackgroundCard(metric: Metric, bg: BackgroundVitalsUi) {
    val colors = HeartlineTheme.colors
    val color = colors.metric(metric)
    val spo2 = metric == Metric.SPO2
    RoundedCard(Modifier.gutter()) {
        CardTitle(stringResource(R.string.vitals_background_title))
        Text(
            stringResource(if (spo2) R.string.vitals_background_spo2_caption else R.string.vitals_background_temp_caption),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row {
            if (spo2) {
                StatColumn(stringResource(R.string.vitals_usual_awake), bg.usualDay?.let { "${it.toInt()} %" } ?: "–", Modifier.weight(1f))
                StatColumn(stringResource(R.string.vitals_usual_asleep), bg.usualNight?.let { "${it.toInt()} %" } ?: "–", Modifier.weight(1f))
                StatColumn(
                    stringResource(R.string.vitals_last_night),
                    bg.lastNight?.let { n -> bg.lastNightLow?.let { stringResource(R.string.vitals_spo2_night_value, n.toInt(), it.toInt()) } } ?: "–",
                    Modifier.weight(1f),
                )
            } else {
                StatColumn(stringResource(R.string.vitals_usual_night), bg.usualNight?.let { Temperature.format(it.toDouble(), bg.fahrenheit) } ?: "–", Modifier.weight(1f))
                StatColumn(
                    stringResource(R.string.vitals_last_night),
                    if (bg.learning) stringResource(R.string.vitals_learning) else bg.lastNight?.let { Temperature.format(it.toDouble(), bg.fahrenheit, delta = true) } ?: "–",
                    Modifier.weight(1f),
                )
            }
        }
        if (bg.nights.any { it != null }) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.vitals_nights_title), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            fun convert(value: Float) = if (spo2) value else Temperature.value(value.toDouble(), bg.fahrenheit).toFloat()
            ValueTrend(
                dailyPoints(bg.nights.map { it?.let(::convert) }, if (spo2) "%" else Temperature.unit(bg.fahrenheit), bg.endDay),
                color, if (spo2) 0 else 1, baseline = bg.usualNight?.takeUnless { bg.learning }?.let(::convert),
            )
        }
    }
}

/** Stress the watch read by itself: today in 15-minute slots, the week, and sleep HRV. */
@Composable
private fun StressCard(st: BackgroundStressUi) {
    val colors = HeartlineTheme.colors
    val color = colors.metric(Metric.STRESS)
    fun levelText(score: Int?) = when (score?.let { StressIndex.level(it) }) {
        StressLevel.LOW -> R.string.stress_level_low
        StressLevel.MEDIUM -> R.string.stress_level_medium
        StressLevel.HIGH -> R.string.stress_level_high
        null -> null
    }
    RoundedCard(Modifier.gutter()) {
        CardTitle(stringResource(R.string.vitals_background_title))
        Text(stringResource(R.string.stress_background_caption), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row {
            StatColumn(
                stringResource(R.string.stress_today),
                st.todayAverage?.let { a -> "$a · ${levelText(a)?.let { stringResource(it) } ?: ""}" } ?: "–",
                Modifier.weight(1f),
            )
            StatColumn(stringResource(R.string.stress_high_time), stringResource(R.string.stress_minutes, st.highMinutes), Modifier.weight(1f))
            StatColumn(
                stringResource(R.string.stress_night_hrv),
                st.lastNightRmssd?.let { n -> st.usualNightRmssd?.let { u -> stringResource(R.string.stress_night_value, n, u) } ?: "$n ms" } ?: "–",
                Modifier.weight(1f),
            )
        }
        if (st.today.any { it != null }) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.stress_today_chart), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            ValueTrend(st.today.mapIndexed { i, score ->
                TrendPoint(i.toLong(), score?.toFloat(), "/100", TrendSource.AUTOMATIC, label = "%02d:%02d".format(7 + i / 4, i % 4 * 15))
            }, color)
        }
        if (st.week.any { it != null }) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.stress_week), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            ValueTrend(dailyPoints(st.week.map { it?.toFloat() }, "/100", st.endDay), color)
        }
        st.weekAboveUsual?.let {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.stress_insight, it), style = MaterialTheme.typography.bodyMedium, color = colors.onBackground)
        }
        if (st.learning) {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.stress_learning), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/** Shared detail layout for SpO2, skin temperature, body composition and stress. */
@Composable
fun MetricDetailScreen(state: MetricDetailUi, onBack: (() -> Unit)? = null, onHistory: (() -> Unit)? = null, onReports: (() -> Unit)? = null, onMeasureOnWatch: (() -> Unit)? = null, onShare: ((com.heartline.phone.ui.share.ShareRequest) -> Unit)? = null) {
    val colors = HeartlineTheme.colors
    val color = colors.metric(state.metric)
    val context = androidx.compose.ui.platform.LocalContext.current
    val current = state.latest ?: state.newest
    ReachabilityScaffold(
        title = stringResource(state.metric.label),
        subtitle = (state.latest ?: state.newest)?.let { stringResource(R.string.bp_last_measured, "${it.date} ${it.time.substringAfterLast('–')}") },
        actions = {
            if (current != null && onShare != null) com.heartline.phone.ui.components.ShareAction {
                val summary = buildList {
                    add("${current.date} · ${current.time}")
                    add(listOfNotNull(current.value, current.unit).joinToString(" "))
                    add(context.getString(if (current.fromWatch) R.string.timeline_auto else R.string.timeline_manual))
                    if (current.lowConfidence) add(context.getString(R.string.trend_limited))
                    current.details.forEach { (key, value) -> add("${context.getString(key)} · $value") }
                    add(context.getString(R.string.not_a_diagnosis))
                }
                onShare(com.heartline.phone.ui.history.summaryRequest(context, state.metric.name, context.getString(state.metric.label), summary.joinToString("\n")).let { request ->
                    if (current.fromWatch) request.copy(readingText = null)
                    else request.copy(assessment = if (current.lowConfidence) context.getString(R.string.trend_limited) else null)
                })
            }
        },
        onBack = onBack,
    ) {
        onMeasureOnWatch?.let { measure ->
            item { TonalPillButton(stringResource(R.string.action_measure_now), onClick = measure, modifier = Modifier.gutter(), color = color) }
        }
        val latest = state.latest
        if (state.readings.isEmpty() && state.background == null && state.stress == null) {
            item { EmptyCard(stringResource(R.string.ecg_empty_title), stringResource(R.string.metric_empty_body)) }
        }
        if (latest != null) {
            item {
                RoundedCard(Modifier.gutter()) {
                    CardTitle(stringResource(state.metric.valueLabel))
                    Spacer(Modifier.height(8.dp))
                    MetricValue(latest.value, latest.unit, large = true)
                    Text(stringResource(R.string.timeline_manual), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (latest.lowConfidence) Text(stringResource(R.string.trend_limited), color = colors.statusWarn)
                    latest.details.forEach { (label, value) ->
                        Spacer(Modifier.height(8.dp))
                        Text("${stringResource(label)} · $value", style = MaterialTheme.typography.bodyMedium, color = colors.onBackground)
                    }
                }
            }
            if (state.manual.size >= 2) {
                item {
                    RoundedCard(Modifier.gutter()) {
                        CardTitle(stringResource(if (state.metric == Metric.SKIN_TEMPERATURE) R.string.trend_skin else R.string.bp_trend))
                        Spacer(Modifier.height(12.dp))
                        val recent = state.manual.take(7).reversed()
                        ValueTrend(recent.mapIndexed { i, r ->
                            TrendPoint(r.atMs.takeIf { it > 0 } ?: i.toLong(), r.plot, r.unit ?: "/100",
                                quality = if (r.lowConfidence) MeasurementQuality.LIMITED else MeasurementQuality.USABLE,
                                label = "${r.date} · ${r.time}")
                        }, color, if (state.metric == Metric.SKIN_TEMPERATURE) 1 else 0)
                    }
                }
            }
        }
        state.background?.let { bg -> item { BackgroundCard(state.metric, bg) } }
        state.stress?.let { st -> item { StressCard(st) } }
        state.spo2Today?.let { t -> item { Spo2TodayCard(t) } }
        onHistory?.let { open -> item { TonalPillButton(stringResource(R.string.tab_history), open, Modifier.gutter()) } }
        onReports?.let { open -> item { TonalPillButton(stringResource(R.string.tab_reports), open, Modifier.gutter()) } }
        item {
            Text(
                stringResource(state.metric.about),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 28.dp),
            )
        }
    }
}
