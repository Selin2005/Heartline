// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import com.heartline.phone.report.explain
import com.heartline.shared.model.interpretEcg
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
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
internal fun Guidance(summary: RecordSummary, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val reason = guidanceFor(summary) ?: return
    val context = LocalContext.current
    val colors = HeartlineTheme.colors
    val instruction = if (summary is RecordSummary.Ecg) {
        interpretEcg(summary.result, summary.metrics, summary.averageBpm ?: summary.metrics?.averageBpm).explain(context.resources)
    } else stringResource(when (reason) {
        GuidanceReason.OXYGEN_SIGNAL -> R.string.guide_signal
        GuidanceReason.OXYGEN_LOW -> R.string.guide_oxygen
        GuidanceReason.PULSE_CONTEXT -> R.string.guide_heart
        GuidanceReason.STRESS -> R.string.guide_stress
        GuidanceReason.CUFF -> R.string.bp_wide_range
        GuidanceReason.BP_SAFETY -> if ((summary as RecordSummary.BloodPressure).safety == com.heartline.shared.bp.BpSafety.LOW) R.string.bp_safety_low else R.string.bp_safety_high
        GuidanceReason.ECG_CONTACT -> R.string.guide_ecg_contact
        GuidanceReason.ECG_REVIEW -> R.string.guide_ecg
    })
    val value = summary.displayValue(context.resources, false)
    val prompt = stringResource(R.string.guide_prompt, value, instruction) +
        if (summary is RecordSummary.Ecg && summary.metrics != null) "\n" + stringResource(com.heartline.datalayer.R.string.ecg_quality_score, requireNotNull(summary.metrics).qualityScore) else ""
    var open by remember(summary) { mutableStateOf(false) }
    Column(modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (reason == GuidanceReason.OXYGEN_LOW) Text(instruction, color = colors.statusWarn)
        TonalPillButton(stringResource(R.string.guide_title), { open = true }, color = colors.statusWarn)
    }
    if (!open) return
    var draft by remember(prompt) { mutableStateOf(prompt) }
    var editing by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(if (editing) R.string.guide_ai else R.string.guide_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (editing) {
                    Text(stringResource(R.string.guide_privacy))
                    OutlinedTextField(draft, { draft = it; copied = false }, label = { Text(stringResource(R.string.guide_question)) })
                    TextButton(onClick = {
                        val clip = ClipData.newPlainText("Heartline", draft)
                        if (android.os.Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply {
                            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                        copied = true
                    }, enabled = draft.isNotBlank()) { Text(stringResource(if (copied) R.string.guide_copied else R.string.guide_copy)) }
                    if (unavailable) Text(stringResource(R.string.guide_unavailable))
                } else {
                    Text(value, style = MaterialTheme.typography.titleLarge)
                    Text(instruction)
                    if (reason != GuidanceReason.STRESS) Text(stringResource(R.string.guide_safety))
                    onRetry?.let { retry ->
                        TonalPillButton(stringResource(R.string.measure_again), { open = false; retry() })
                    }
                    TonalPillButton(stringResource(R.string.guide_ai), { editing = true }, color = colors.bp)
                }
            }
        },
        confirmButton = {
            if (editing) TextButton(enabled = draft.isNotBlank(), onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, draft)
                try {
                    context.startActivity(Intent.createChooser(send, context.getString(R.string.guide_choose)))
                } catch (_: android.content.ActivityNotFoundException) {
                    unavailable = true
                }
            }) { Text(stringResource(R.string.guide_choose)) }
        },
        dismissButton = { TextButton(onClick = { if (editing) editing = false else open = false }) { Text(stringResource(R.string.action_done)) } },
    )
}
