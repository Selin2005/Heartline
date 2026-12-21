// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.onboarding

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.ui.components.CardRow
import com.heartline.phone.ui.components.PillButton
import com.heartline.phone.ui.onboarding.MonitoringSetup.Hours

@Composable
internal fun scheduleLabel(hours: Hours) = MonitoringSetup.hoursLabel(hours, DateFormat.is24HourFormat(LocalContext.current))
    ?: stringResource(R.string.setup_quiet_none)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SchedulePicker(title: String, choices: List<Hours>, current: Hours, dismiss: () -> Unit, apply: (Hours) -> Unit) {
    val context = LocalContext.current
    var start by rememberSaveable { mutableIntStateOf(current.start) }
    var end by rememberSaveable { mutableIntStateOf(current.end) }
    val selected = Hours(start, end)
    val minutes = (end - start + 1440) % 1440
    fun pick(first: Boolean) {
        val time = if (first) start else end
        android.app.TimePickerDialog(context, { _, h, m ->
            if (first) start = h * 60 + m else end = h * 60 + m
        }, time / 60, time % 60, DateFormat.is24HourFormat(context)).show()
    }
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            choices.forEach { option ->
                CardRow(scheduleLabel(option), leading = { RadioButton(selected == option, onClick = null) },
                    onClick = { start = option.start; end = option.end })
            }
            Text("Custom schedule", style = MaterialTheme.typography.titleMedium)
            val label = MonitoringSetup.hoursLabel(selected, DateFormat.is24HourFormat(context))
            CardRow("From", subtitle = label?.substringBefore("–") ?: "Select time", onClick = { pick(true) })
            CardRow("Until", subtitle = label?.substringAfter("–") ?: "Select time", onClick = { pick(false) })
            val valid = minutes > 0 || selected in choices
            if (minutes > 0) Text("${minutes / 60} h ${minutes % 60} min")
            if (!valid) Text("Choose two different times")
            PillButton("Apply", { apply(selected); dismiss() }, Modifier.padding(top = 12.dp), enabled = valid)
        }
    }
}
