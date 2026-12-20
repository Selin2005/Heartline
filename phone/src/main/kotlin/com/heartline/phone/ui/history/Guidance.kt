// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import com.heartline.shared.model.interpretEcg
import com.heartline.shared.model.EcgNote
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.ui.Alignment
import com.heartline.phone.ui.components.MetricValue
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.share.AssistantTargets
import com.heartline.phone.ui.share.LocalAssistants
import com.heartline.shared.bp.BpSafety
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.R
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.model.GuidanceReason
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.guidance

internal val LocalGuidanceSettings = staticCompositionLocalOf<SettingsRepository?> { null }

@Composable
internal fun guidanceFor(summary: RecordSummary): GuidanceReason? {
    if (summary !is RecordSummary.HeartRate && summary !is RecordSummary.Spo2) return guidance(summary)
    val settings = LocalGuidanceSettings.current ?: return guidance(summary)
    val prefs by settings.monitor.collectAsStateWithLifecycle(null)
    val heart by settings.heartLimits.collectAsStateWithLifecycle(null)
    val vitals by settings.vitalsLimits.collectAsStateWithLifecycle(null)
    return guidance(summary, prefs ?: return null, heart, vitals)
}

@Composable
internal fun RecordOverview(summary: RecordSummary, fahrenheit: Boolean, lines: List<String>, modifier: Modifier = Modifier) {
    val res = LocalContext.current.resources
    val colors = HeartlineTheme.colors
    RoundedCard(modifier) {
        when (summary) {
            is RecordSummary.BloodPressure -> MetricValue(
                summary.systolic.toString() + "/" + summary.diastolic,
                summary.uncertainty?.let { stringResource(R.string.bp_unit_uncertainty, it) } ?: stringResource(R.string.unit_mmhg), large = true,
            )
            is RecordSummary.HeartRate -> MetricValue(summary.bpm.toString(), "bpm", large = true)
            is RecordSummary.Spo2 -> MetricValue(summary.percent.toString(), "%", large = true)
            else -> MetricValue(summary.displayValue(res, fahrenheit), null, large = true)
        }
        val badge = summary.badge(res)
        val safety = summary is RecordSummary.BloodPressure && summary.safety != BpSafety.NONE
        val hidden = if (safety) listOf(res.getString(R.string.bp_safety_high), res.getString(R.string.bp_safety_low), badge) else emptyList()
        lines.distinct().filterNot { it in hidden }.forEach { text ->
            Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium,
                color = if (text == badge && text != res.getString(R.string.bp_confirmed)) colors.statusWarn else colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun Guidance(summary: RecordSummary, modifier: Modifier = Modifier, onAsk: ((com.heartline.phone.share.AiTarget) -> Unit)? = null) {
    val reason = guidanceFor(summary)
    val targets = LocalAssistants.current
    if (reason == null && (onAsk == null || targets.isEmpty())) return
    Column(modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (reason != null) GuidanceSteps(summary, reason)
        if (onAsk != null) AssistantTargets(targets, onAsk, asText = true)
    }
}

@Composable
private fun GuidanceSteps(summary: RecordSummary, reason: GuidanceReason) {
    val colors = HeartlineTheme.colors
    val tint = if (reason == GuidanceReason.BP_SAFETY || reason == GuidanceReason.OXYGEN_LOW) colors.statusAlert else colors.statusWarn
    val title = reason.titleFor(summary)
    val instruction = stringResource(when (reason) {
        GuidanceReason.OXYGEN_SIGNAL -> R.string.steps_signal
        GuidanceReason.OXYGEN_LOW -> R.string.steps_oxygen
        GuidanceReason.PULSE_CONTEXT -> R.string.steps_pulse
        GuidanceReason.STRESS -> R.string.steps_stress
        GuidanceReason.CUFF -> R.string.steps_cuff
        GuidanceReason.BP_SAFETY -> if ((summary as RecordSummary.BloodPressure).safety == com.heartline.shared.bp.BpSafety.LOW) R.string.steps_low else R.string.steps_high
        GuidanceReason.ECG_CONTACT -> R.string.steps_contact
        GuidanceReason.ECG_REVIEW -> {
            val ecg = summary as RecordSummary.Ecg
            when (interpretEcg(ecg.result, ecg.metrics, ecg.averageBpm ?: ecg.metrics?.averageBpm).finding) {
                EcgNote.FAST_REGULAR, EcgNote.RATE_ABOVE_150, EcgNote.SINUS_FAST -> R.string.steps_fast
                EcgNote.PAUSES, EcgNote.SINUS_SLOW -> R.string.steps_slow
                EcgNote.NOISY_RHYTHM -> R.string.steps_contact
                else -> R.string.steps_ecg
            }
        }
    })
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().background(tint.copy(alpha = .09f), MaterialTheme.shapes.large).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Warning, null, Modifier.size(21.dp), tint)
            Text(stringResource(title), color = tint, style = MaterialTheme.typography.titleMedium)
        }
        Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
        instruction.split(Regex("(?<=\\.)\\s+")).forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.sizeIn(minWidth = 26.dp, minHeight = 26.dp).background(colors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                    Text((index + 1).toString(), style = MaterialTheme.typography.labelLarge, color = colors.onBackground)
                }
                Text(step, style = MaterialTheme.typography.bodyLarge, color = colors.onBackground)
            }
        }
        if (reason != GuidanceReason.STRESS) {
            Text(stringResource(R.string.guide_safety), color = colors.statusAlert, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun GuidanceReason.titleFor(summary: RecordSummary) = when (this) {
        GuidanceReason.BP_SAFETY -> if ((summary as RecordSummary.BloodPressure).safety == BpSafety.LOW) R.string.result_low else R.string.result_high
        GuidanceReason.OXYGEN_LOW -> R.string.result_oxygen
        GuidanceReason.OXYGEN_SIGNAL, GuidanceReason.ECG_CONTACT -> R.string.timeline_uncertain
        GuidanceReason.PULSE_CONTEXT -> R.string.result_pulse
        GuidanceReason.STRESS -> R.string.widget_stress_high
        GuidanceReason.CUFF -> R.string.timeline_cuff
        GuidanceReason.ECG_REVIEW -> R.string.result_review
    }
