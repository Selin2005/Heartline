// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.heartline.phone.R
import com.heartline.phone.ui.theme.HeartlineTheme

@Composable
internal fun ResultActions(
    share: () -> Unit,
    edit: (() -> Unit)? = null,
    details: (() -> Unit)? = null,
    history: (() -> Unit)? = null,
    delete: (() -> Unit)? = null,
) {
    ShareAction(share)
    if (edit == null && details == null && history == null && delete == null) return
    var expanded by remember { mutableStateOf(false) }
    val colors = HeartlineTheme.colors
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, stringResource(R.string.result_more), tint = colors.onBackground)
        }
        DropdownMenu(expanded, { expanded = false }, containerColor = colors.surface) {
            listOf(
                R.string.result_edit_symptoms to edit,
                R.string.ecg_details_title to details,
                R.string.result_history to history,
                R.string.action_delete to delete,
            ).forEach { (label, action) ->
                if (action != null) DropdownMenuItem(
                    text = { Text(stringResource(label), color = if (label == R.string.action_delete) colors.statusAlert else colors.onBackground) },
                    onClick = { expanded = false; action() },
                )
            }
        }
    }
}
