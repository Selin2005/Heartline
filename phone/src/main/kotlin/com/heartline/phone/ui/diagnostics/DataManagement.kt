// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.diagnostics

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.data.PrivacyManager
import com.heartline.phone.ui.components.CardRow
import com.heartline.shared.sync.EraseScope
import org.koin.compose.koinInject

@Composable
fun DataManagement(onHistory: () -> Unit) {
    val manager = koinInject<PrivacyManager>()
    val pending by manager.pending.collectAsStateWithLifecycle()
    val state by manager.state.collectAsStateWithLifecycle()
    var choice by rememberSaveable { mutableStateOf<EraseScope?>(null) }
    if (state == PrivacyManager.State.BUSY) {
        CardRow("Removing data…")
        return
    }
    if (state == PrivacyManager.State.FAILED) CardRow("Couldn’t remove all data. Please try again.")
    if (state == PrivacyManager.State.CLEARED) CardRow("Removed from this phone")
    if (pending > 0) CardRow("Waiting for your watch", subtitle = "Tap to retry removal when connected.", onClick = manager::retry)
    CardRow("Delete health history", subtitle = "Keep your profile and settings", onClick = { choice = EraseScope.HISTORY })
    CardRow("Reset Heartline", subtitle = "Remove history, profile, logs and settings", onClick = { choice = EraseScope.RESET })
    choice?.let { scope ->
        val reset = scope == EraseScope.RESET
        AlertDialog(
            onDismissRequest = { choice = null },
            title = { Text(if (reset) "Reset Heartline?" else "Delete health history?") },
            text = {
                Text(
                    "This removes readings, waveforms, raw sessions, calibration and alerts from the phone and requests removal from your watch. " +
                        (if (reset) "Your profile, settings and logs will also be removed. " else "Your profile, settings and diagnostic logs will remain. ") +
                        "Files already shared or exported will remain. This can’t be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = { choice = null; if (reset) manager.clear(scope) else onHistory() }) { Text(if (reset) "Reset" else "Delete history") }
            },
            dismissButton = { TextButton(onClick = { choice = null }) { Text("Cancel") } },
        )
    }
}
