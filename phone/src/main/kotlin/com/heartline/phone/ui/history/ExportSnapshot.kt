// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import android.content.Context
import android.graphics.pdf.PdfDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.data.HeartRepository.Companion.toProbe
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.notify.PhoneNotifier
import com.heartline.phone.report.EcgReportBuilder
import com.heartline.phone.report.EcgReportData
import com.heartline.phone.report.EcgReportPainter
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.model.RecordFormatter
import com.heartline.phone.ui.share.ShareFormat
import com.heartline.phone.ui.share.ShareRequest
import com.heartline.shared.model.Metric
import com.heartline.shared.report.EcgStripLayout
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

internal data class ExportSnapshot(
    val period: Period,
    val rows: List<TimelineEntry>,
    val fahrenheit: Boolean,
    val waves: Boolean = true,
) {
    fun excluding(keys: Set<String>) = copy(rows = rows.filterNot { it.key in keys })

    fun label(context: Context, row: TimelineEntry): String = with(row) {
        when {
            record != null -> record.summary.displayValue(context.resources, fahrenheit)
            alert != null -> PhoneNotifier.title(context, alert.toHealthAlert())
            calibration -> context.getString(R.string.bp_calibration_title)
            cuff != null -> context.getString(R.string.timeline_cuff_compare, cuff.cuffSystolic, cuff.cuffDiastolic, cuff.watchSystolic, cuff.watchDiastolic)
            standProbe != null -> context.getString(R.string.timeline_stand_probe)
            attempts.isNotEmpty() -> context.getString(R.string.events_monitoring) + " · " + attempts.size
            else -> context.getString(R.string.timeline_auto) + " · " + automatic.size
        }
    }

    internal fun overview(context: Context) = buildString {
        appendLine(period.label() + " · " + period.zone.id)
        for ((metric, group) in rows.groupBy { it.metric }) {
            appendLine()
            appendLine(context.getString(metric.label))
            val manual = group.mapNotNull { it.record }
            val automatic = group.sumOf { it.automatic.size }
            val events = group.count { it.record == null && it.automatic.isEmpty() && it.attempts.isEmpty() }
            val checks = group.sumOf { it.attempts.size }
            appendLine("Manual · ${manual.size}    Automatic · $automatic    Events · $events    Checks · $checks")
            manual.firstOrNull()?.let { appendLine(context.getString(R.string.timeline_latest, it.summary.displayValue(context.resources, fahrenheit), displayInstant(it.entity.startedAtMs, period.zone))) }
            val values = group.flatMap { it.automatic }.mapNotNull { it.value?.toDouble() }
            if (values.isNotEmpty()) {
                fun format(value: Double) = when (metric) {
                    Metric.SKIN_TEMPERATURE -> com.heartline.shared.model.Temperature.format(value, fahrenheit)
                    Metric.SPO2 -> "%.1f%%".format(value)
                    Metric.STRESS -> "%.1f/100".format(value)
                    else -> "%.1f bpm".format(value)
                }
                appendLine("Automatic range  ${format(values.min())} – ${format(values.max())}    Mean  ${format(values.average())}")
            }
            if (metric == Metric.ECG) manual.groupingBy { it.summary.displayValue(context.resources, fahrenheit).substringBefore(" · ") }.eachCount().forEach { (result, count) -> appendLine("$result · $count") }
        }
        appendLine()
        append(context.getString(R.string.not_a_diagnosis))
    }

    internal fun details(context: Context, group: List<TimelineEntry>) = buildString {
        val res = context.resources
        val sampleTime = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX")
        appendLine(period.label() + " · " + period.zone.id)
        for (row in group) with(row) {
            appendLine()
            if (automatic.isNotEmpty() || attempts.isNotEmpty()) {
                appendLine(period.date(at).displayDate() + " · " + label(context, row))
                for (sample in automatic) appendLine("${java.time.Instant.ofEpochMilli(sample.at).atZone(period.zone).format(sampleTime)}   ${sample.describe(res, metric, fahrenheit)}")
                for (check in attempts) appendLine(listOfNotNull(displayInstant(check.tsMs, period.zone), res.getString(check.outcome.historyLabel()), check.percent?.let { "$it%" }).joinToString(" · "))
            } else {
                appendLine(displayInstant(at, period.zone))
                appendLine(label(context, row))
                record?.summary?.let { summary ->
                    summary.badge(res)?.let { appendLine(it) }
                    summary.details(res, fahrenheit).forEach { appendLine(it) }
                }
                alert?.let { appendLine(PhoneNotifier.alertText(context, it.toHealthAlert(), fahrenheit)) }
                standProbe?.toProbe()?.readings?.forEach { appendLine(displayInstant(it.tsMs, period.zone) + " · ${it.bpm} bpm") }
            }
        }
    }

    fun request(context: Context, records: RecordRepository, formatter: RecordFormatter, builder: EcgReportBuilder): ShareRequest {
        val title = context.getString(R.string.timeline_overview)
        val overview = overview(context)
        val pdf = ShareFormat("pdf", "application/pdf", R.string.share_format_pdf) { filename, name, profile ->
            val age = profile?.age()?.let { context.resources.getQuantityString(R.plurals.profile_age, it, it) }
            val file = File(File(context.cacheDir, "reports").apply { mkdirs() }, filename)
            val document = PdfDocument()
            try {
                drawSummary(document, title, listOfNotNull(name, age, overview).joinToString("\n"))
                for ((metric, group) in rows.groupBy { it.metric }) {
                    currentCoroutineContext().ensureActive()
                    drawSummary(document, context.getString(metric.label), details(context, group))
                    if (waves && metric == Metric.ECG) for (row in group) {
                        val record = row.record ?: continue
                        val data = builder.data(formatter.ecg(record, records.displayWave(record)), profile, name)
                        if (data.samples.isEmpty()) {
                            drawSummary(document, data.title, data.recordedAt + "\n" + data.result + "\nWaveform unavailable")
                        } else {
                            val painter = EcgReportPainter()
                            for (strip in data.pages()) {
                                val page = document.startPage(PdfDocument.PageInfo.Builder(EcgStripLayout.PAGE_WIDTH_PT, EcgStripLayout.PAGE_HEIGHT_PT, document.pages.size + 1).create())
                                try { painter.draw(page.canvas, strip) } finally { document.finishPage(page) }
                            }
                        }
                    }
                }
                try {
                    file.outputStream().use { document.writeTo(it) }
                } catch (failure: Exception) {
                    file.delete()
                    throw failure
                }
            } finally { document.close() }
            file
        }
        return ShareRequest("Overview", listOf(pdf), text = { prompt, person -> listOfNotNull(prompt, person, title, overview).joinToString("\n") })
    }
}

internal fun EcgReportData.pages(): Sequence<EcgReportData> = sequence {
    val seconds = 3 * EcgStripLayout.SECONDS_PER_STRIP
    val size = seconds * sampleRateHz
    if (size <= 0) return@sequence
    for (from in samples.indices step size) {
        val start = from / sampleRateHz
        yield(copy(
            title = if (samples.size > size) "$title (+$start s)" else title,
            samples = samples.copyOfRange(from, minOf(samples.size, from + size)),
            noisySeconds = noisySeconds.filter { it in start until start + seconds }.map { it - start },
        ))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExportOptions(snapshot: ExportSnapshot, close: () -> Unit, next: (ExportSnapshot) -> Unit) {
    val context = LocalContext.current
    val groups = remember(snapshot) { snapshot.rows.groupBy { it.metric } }
    val categories = remember(snapshot) {
        mapOf(
            R.string.timeline_manual to snapshot.rows.filter { it.record != null },
            R.string.timeline_auto to snapshot.rows.filter { it.automatic.isNotEmpty() },
            R.string.alerts_title to snapshot.rows.filter { it.alert != null },
            R.string.events_monitoring to snapshot.rows.filter { it.attempts.isNotEmpty() },
        ).filterValues { it.isNotEmpty() && it.size < snapshot.rows.size }
    }
    var excluded by remember { mutableStateOf(emptySet<String>()) }
    var waves by remember { mutableStateOf(true) }
    var expanded by remember { mutableStateOf<Metric?>(null) }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = com.heartline.phone.ui.theme.HeartlineTheme.colors.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text("Report contents", style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                item {
                    Text(snapshot.period.label())
                    SelectRows("All results", snapshot.rows, excluded) { excluded = it }
                }
                categories.forEach { (label, rows) ->
                    item { SelectRows(context.getString(label), rows, excluded) { excluded = it } }
                }
                item { HorizontalDivider() }
                groups.forEach { (metric, group) ->
                    item {
                        SelectRows(context.getString(metric.label), group, excluded) { excluded = it }
                        TextButton(onClick = { expanded = if (expanded == metric) null else metric }) {
                            Text(if (expanded == metric) "Hide details" else "Choose entries")
                        }
                        if (metric == Metric.ECG && group.any { it.record != null && it.key !in excluded }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(waves, { waves = it })
                                Text("ECG waveforms")
                            }
                        }
                    }
                    if (expanded == metric) items(group) { row ->
                        SelectRows(snapshot.label(context, row) + "\n" + displayInstant(row.at, snapshot.period.zone), listOf(row), excluded) { excluded = it }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = close) { Text(context.getString(android.R.string.cancel)) }
                TextButton(onClick = { next(snapshot.excluding(excluded).copy(waves = waves)) }, enabled = snapshot.rows.any { it.key !in excluded }) { Text("Continue") }
            }
        }
    }
}

@Composable
private fun SelectRows(title: String, rows: List<TimelineEntry>, excluded: Set<String>, change: (Set<String>) -> Unit) {
    val count = rows.count { it.key !in excluded }
    val state = when (count) {
        0 -> ToggleableState.Off
        rows.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).triStateToggleable(state) {
            val keys = rows.map { it.key }.toSet()
            change(if (count == rows.size) excluded + keys else excluded - keys)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state, onClick = null)
        Text(if (rows.size > 1) "$title ($count/${rows.size})" else title, Modifier.padding(10.dp))
    }
}
