// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear.ui.screens

import com.heartline.shared.model.Temperature
import com.heartline.wear.ui.components.LocalFahrenheit
import com.heartline.wear.ui.components.CenteredValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.heartline.shared.model.Metric
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.profile.StressIndex
import com.heartline.shared.profile.StressLevel
import com.heartline.wear.R
import com.heartline.wear.ui.components.GoodResult
import com.heartline.wear.ui.components.PersonalNote
import kotlin.math.roundToInt
import com.heartline.wear.sensor.QuickHint
import com.heartline.wear.ui.components.ActionScreen
import com.heartline.wear.ui.components.icon
import com.heartline.wear.ui.components.isSmallRound
import com.heartline.wear.ui.components.label
import com.heartline.wear.ui.components.MeasureFace
import com.heartline.wear.ui.theme.WearColors
import com.heartline.bubbles.BubblePhase
import com.heartline.bubbles.rememberShownProgress
import com.heartline.wear.ui.components.percent
import com.heartline.wear.ui.components.MeasureGlobe
import com.heartline.wear.ui.components.onBubble
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons

private val Metric.instruction: Int
    get() = when (this) {
        Metric.SPO2 -> R.string.spo2_instruction
        Metric.SKIN_TEMPERATURE -> R.string.temp_instruction
        Metric.BODY_COMPOSITION -> R.string.body_instruction
        else -> R.string.stress_instruction
    }

val QuickHint.text: Int
    get() = when (this) {
        QuickHint.HOLD_STILL -> R.string.hint_hold_still
        QuickHint.LOW_SIGNAL -> R.string.hint_low_signal
        QuickHint.TOUCH_KEYS -> R.string.hint_touch_keys
        QuickHint.TOP_KEY -> R.string.hint_top_key
        QuickHint.BOTTOM_KEY -> R.string.hint_bottom_key
        QuickHint.WRIST_CONTACT -> R.string.hint_wrist_contact
        QuickHint.DRY_SKIN -> R.string.hint_dry_skin
        QuickHint.HANDS_APART -> R.string.hint_hands_apart
        QuickHint.KEYS_ONLY -> R.string.hint_keys_only
        QuickHint.CHECK_PROFILE -> R.string.hint_check_profile
        QuickHint.TIMED_OUT -> R.string.hint_timed_out
        QuickHint.MEASURING_AGAIN -> R.string.quick_measuring_again
    }

@Composable
private fun MetricBadge(metric: Metric) {
    val small = isSmallRound()
    val tint = WearColors.metric(metric)
    Box(Modifier.size(if (small) 32.dp else 40.dp).clip(CircleShape).background(tint.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
        Icon(metric.icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (small) 20.dp else 24.dp))
    }
}

@Composable
fun QuickInstructionScreen(metric: Metric, onStart: () -> Unit = {}) {
    ActionScreen(stringResource(R.string.action_start), onStart) {
        MetricBadge(metric)
        Text(stringResource(metric.label), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        Text(
            stringResource(metric.instruction),
            style = if (isSmallRound()) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = WearColors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * Measuring: the particle globe lights up with the progress and moves in the metric's own way (the
 * stress globe breathes, the heart's beats at the measured rate), the percentage inside it, the
 * ring at the rim and the guide curved along the bottom of the screen. [fromPhone]: started from the phone, which shows
 * the same steps.
 */
@Composable
fun QuickMeasuringScreen(
    metric: Metric,
    progress: Float,
    secondsLeft: Int,
    hint: QuickHint?,
    bpm: Int? = null,
    hrvMs: Double? = null,
    animate: Boolean = true,
    fromPhone: Boolean = false,
) {
    // Shown as a percentage that glides, holds on a hint and never jumps back (see ProgressDisplay).
    val shown = if (animate) rememberShownProgress(progress, paused = hint != null, done = false) else progress
    val live = listOfNotNull(
        bpm?.let { stringResource(R.string.live_bpm, it) },
        hrvMs?.takeIf { metric == Metric.STRESS }?.let { stringResource(R.string.live_hrv, it.roundToInt()) },
    ).joinToString(" · ")
    MeasureFace(
        metric,
        if (hint != null) BubblePhase.HINT else BubblePhase.MEASURING,
        shown,
        bpm = bpm,
        animate = animate,
        top = if (fromPhone) stringResource(R.string.from_phone) else null,
        bottom = when {
            hint != null -> stringResource(hint.text)
            shown >= 0.97f -> stringResource(R.string.hint_finishing)
            live.isNotEmpty() -> live
            metric == Metric.STRESS -> stringResource(R.string.hint_breathe)
            else -> stringResource(R.string.hint_measuring)
        },
        warn = hint != null,
    ) {
        CenteredValue(percent(shown), "%", onBubble(MaterialTheme.typography.displayMedium), onBubble(MaterialTheme.typography.bodySmall))
    }
}

/** A small "Started from your phone" chip at the top of a measurement the phone started. */
@Composable
fun FromPhoneLabel(modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = WearColors.onSurfaceVariant, modifier = Modifier.size(12.dp))
        Text(
            stringResource(R.string.from_phone),
            style = MaterialTheme.typography.labelSmall,
            color = WearColors.onSurfaceVariant,
            modifier = Modifier.padding(start = 3.dp),
        )
    }
}

@Composable
fun QuickResultScreen(
    metric: Metric,
    summary: RecordSummary,
    onDone: () -> Unit = {},
    onRetry: (() -> Unit)? = null,
    onBreathe: (() -> Unit)? = null,
) {
    val small = isSmallRound()
    val good = (summary is RecordSummary.Spo2 && summary.percent >= 95 && !summary.lowConfidence) ||
        (summary is RecordSummary.Stress && StressIndex.level(summary.score) == StressLevel.LOW)
    Box(Modifier.fillMaxSize()) {
    ActionScreen(stringResource(R.string.action_done), onDone) {
        Text(stringResource(metric.label), style = MaterialTheme.typography.titleSmall, color = WearColors.metric(metric))
        when (summary) {
            is RecordSummary.Spo2 -> {
                BigValue("${summary.percent}", "%")
                if (summary.lowConfidence) WatchNote(stringResource(R.string.spo2_low_confidence), true)
                if (com.heartline.shared.model.guidance(summary) == com.heartline.shared.model.GuidanceReason.OXYGEN_LOW) WatchNote(stringResource(R.string.watch_oxygen_recheck), true)
                summary.heartRate?.let { Detail(stringResource(R.string.bp_pulse, it)) }
                if (!summary.lowConfidence) com.heartline.wear.ui.components.BaselineNote(Metric.SPO2, summary.percent.toFloat())
                if (summary.lowConfidence || summary.percent < 95) {
                    onRetry?.let { WatchAction(stringResource(R.string.bp_measure_again), it) }
                }
                if (summary.percent >= 95 && !summary.lowConfidence) PersonalNote(GoodResult.SPO2)
            }
            is RecordSummary.SkinTemperature -> {
                val fahrenheit = LocalFahrenheit.current
                Text(
                    Temperature.format(summary.skinCelsius.toDouble(), fahrenheit),
                    style = if (small) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayMedium,
                )
                summary.ambientCelsius?.let {
                    Detail(stringResource(R.string.watch_temp_ambient, Temperature.format(it.toDouble(), fahrenheit)))
                }
            }
            is RecordSummary.BodyComposition -> {
                BigValue("%.1f".format(summary.bodyFatPercent), "%")
                Detail(stringResource(R.string.body_fat))
                summary.skeletalMuscleKg?.let { Detail(stringResource(R.string.body_muscle, "%.1f".format(it))) }
            }
            is RecordSummary.Stress -> {
                val level = StressIndex.level(summary.score)
                Text(
                    stringResource(R.string.watch_stress_score, summary.score, stringResource(level.label)),
                    style = if (small) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                StressBar(summary.score, Modifier.fillMaxWidth(0.8f).padding(top = 6.dp).height(10.dp))
                summary.rmssdMs?.let { Detail(stringResource(R.string.stress_hrv, it.toInt())) }
                com.heartline.wear.ui.components.BaselineNote(Metric.STRESS, summary.score.toFloat())
                if (level == StressLevel.LOW) PersonalNote(GoodResult.CALM)
                onBreathe?.let { WatchAction(stringResource(R.string.alert_breathe), it) }
            }
            else -> Unit
        }
    }
    if (good) com.heartline.wear.ui.components.EdgeGlowSweep(summary, WearColors.metric(metric))
    }
}

/**
 * A measurement the sensor ended without a result: says why (weak signal, out of time, check the
 * profile…). It used to show "Wear your watch" for all of them, whatever the sensor said.
 */
@Composable
fun QuickFailedScreen(metric: Metric, hint: QuickHint, onRetry: () -> Unit = {}) {
    ActionScreen(stringResource(R.string.action_retry), onRetry) {
        MetricBadge(metric)
        Text(
            stringResource(R.string.quick_failed_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
        Detail(stringResource(hint.text))
    }
}

val StressLevel.label: Int
    get() = when (this) {
        StressLevel.LOW -> R.string.stress_low
        StressLevel.MEDIUM -> R.string.stress_medium
        StressLevel.HIGH -> R.string.stress_high
    }

@Composable
private fun BigValue(value: String, unit: String) {
    CenteredValue(value, unit, if (isSmallRound()) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displayLarge, MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Detail(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = WearColors.onSurfaceVariant, textAlign = TextAlign.Center)

/** Green → yellow → red scale with a marker at the score (Samsung Health stress style). */
@Composable
fun StressBar(score: Int, modifier: Modifier = Modifier) {
    val low = WearColors.severity(com.heartline.shared.model.Severity.NORMAL)
    val mid = WearColors.metric(Metric.STRESS)
    val high = WearColors.severity(com.heartline.shared.model.Severity.ALERT)
    Canvas(modifier) {
        val y = size.height / 2
        drawLine(Brush.horizontalGradient(listOf(low, mid, high)), Offset(0f, y), Offset(size.width, y), strokeWidth = size.height * 0.5f, cap = StrokeCap.Round)
        drawCircle(androidx.compose.ui.graphics.Color.White, radius = size.height / 2, center = Offset(size.width * score / 100f, y))
    }
}

