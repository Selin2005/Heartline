// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import com.heartline.shared.model.interpretEcg
import com.heartline.shared.model.EcgNote
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.R
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.model.GuidanceReason
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.guidance

internal val LocalGuidanceSettings = staticCompositionLocalOf<SettingsRepository?> { null }

@Composable
internal fun guidanceFor(summary: RecordSummary): GuidanceReason? {
    val settings = LocalGuidanceSettings.current ?: return guidance(summary)
    val prefs by settings.monitor.collectAsStateWithLifecycle(null)
    val heart by settings.heartLimits.collectAsStateWithLifecycle(null)
    val vitals by settings.vitalsLimits.collectAsStateWithLifecycle(null)
    return guidance(summary, prefs ?: return null, heart, vitals)
}

@Composable
internal fun Guidance(summary: RecordSummary, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null, onAsk: (() -> Unit)? = null) {
    val reason = guidanceFor(summary) ?: return
    val context = LocalContext.current
    val colors = HeartlineTheme.colors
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
    var open by androidx.compose.runtime.saveable.rememberSaveable(summary) { mutableStateOf(false) }
    Column(modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (reason == GuidanceReason.OXYGEN_LOW) Text(stringResource(R.string.guide_oxygen), color = colors.statusWarn)
        TonalPillButton(stringResource(R.string.guide_title), { open = true }, color = colors.statusWarn)
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.guide_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(summary.displayValue(context.resources, false), style = MaterialTheme.typography.titleLarge)
                Text(instruction)
                if (reason != GuidanceReason.STRESS) Text(stringResource(R.string.guide_safety), color = colors.statusAlert)
                onRetry?.let { retry -> OutlinedButton(onClick = { open = false; retry() }) { Text(stringResource(R.string.measure_again)) } }
                onAsk?.let { ask -> Button(onClick = ask) { Text(stringResource(R.string.guide_ai)) } }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { open = false }) { Text(stringResource(R.string.action_done)) } },
    )
}
