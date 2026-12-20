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
import com.heartline.phone.report.appendTo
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
    val detail: Detail = Detail.AUTO,
    val rises: Rises? = null,
    val previous: List<TimelineEntry> = emptyList(),
    val symptoms: Boolean = true,
    val charts: Boolean = true,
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
            manual.maxByOrNull { it.entity.startedAtMs }?.let {
                appendLine(context.getString(R.string.timeline_latest, it.summary.displayValue(context.resources, fahrenheit), displayInstant(it.entity.startedAtMs, period.zone)))
                it.summary.badge(context.resources)?.let { badge -> appendLine(badge) }
            }
            val values = group.flatMap { it.automatic }.mapNotNull { it.value?.toDouble()?.takeUnless { v -> it.lowConfidence || !v.isFinite() } }
            if (values.isNotEmpty()) {
                fun format(value: Double) = when (metric) {
                    Metric.SKIN_TEMPERATURE -> com.heartline.shared.model.Temperature.format(value, fahrenheit)
                    Metric.SPO2 -> "%.1f%%".format(value)
                    Metric.STRESS -> "%.1f/100".format(value)
                    else -> "%.1f bpm".format(value)
                }
                appendLine("Automatic range  ${format(values.min())} – ${format(values.max())}    Mean  ${format(values.average())}")
            }
            if (metric == Metric.HEART_RATE && rises != null && rises.events.isNotEmpty()) {
                appendLine(context.getString(R.string.postural_report_title)+" · "+rises.summary(period).first())
            }
            val prior = previous.filter { it.metric == metric }.points()
            if (prior.any { it.value != null }) appendLine("Previous period · "+stats(prior, metric, fahrenheit))
            if (period.days >= 28 && metric != Metric.ECG) {
                for ((week, samples) in group.points().groupBy { (period.date(it.at).toEpochDay()-period.start.toEpochDay())/7 }.toSortedMap()) {
                    appendLine("Week of "+period.start.plusDays(week*7).displayDate()+" · "+stats(samples, metric, fahrenheit))
                }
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
                    val printable = if (!symptoms && summary is com.heartline.shared.model.RecordSummary.Ecg) summary.copy(symptoms = emptyList()) else summary
                    printable.details(res, fahrenheit).forEach { appendLine(it) }
                }
                alert?.let { appendLine(PhoneNotifier.alertText(context, it.toHealthAlert(), fahrenheit)) }
                standProbe?.toProbe()?.readings?.forEach { appendLine(displayInstant(it.tsMs, period.zone) + " · ${it.bpm} bpm") }
            }
        }
    }

    fun request(context: Context, records: RecordRepository, formatter: RecordFormatter, builder: EcgReportBuilder, selected: Metric? = null): ShareRequest {
        val title = context.getString(R.string.timeline_overview)
        val editor = ReportEditor(this, selected)
        val pdf = ShareFormat("pdf", "application/pdf", R.string.share_format_pdf) { filename, name, profile ->
            val selection = editor.snapshot()
            val age = profile?.age()?.let { context.resources.getQuantityString(R.plurals.profile_age, it, it) }
            val file = File(File(context.cacheDir, "reports").apply { mkdirs() }, filename)
            val document = PdfDocument()
            try {
                selection.writePages(document, title, name, age, context, records, formatter, builder)
                try {
                    file.outputStream().use { document.writeTo(it) }
                } catch (failure: Exception) {
                    file.delete()
                    throw failure
                }
            } finally { document.close() }
            file
        }
        return ShareRequest("Overview", listOf(pdf), title = title, subtitle = period.label(), text = { prompt, person -> listOfNotNull(prompt, person, title, period.label()).joinToString("\n") }, editor = editor)
    }

    private suspend fun writePages(
        document: PdfDocument,
        title: String,
        name: String?,
        age: String?,
        context: Context,
        records: RecordRepository,
        formatter: RecordFormatter,
        builder: EcgReportBuilder,
    ) {
        drawSummary(document, title, listOfNotNull(name, age, overview(context)).joinToString("\n"))
        val groups = rows.groupBy { it.metric }
        val sections = buildString {
            for ((metric, group) in groups) {
                currentCoroutineContext().ensureActive()
                appendLine()
                appendLine(context.getString(metric.label))
                val body = if (detail == Detail.EACH || metric == Metric.ECG) details(context, group) else compact(context, group)
                appendLine(body)
                if (metric == Metric.HEART_RATE && rises != null && rises.events.isNotEmpty()) {
                    appendLine()
                    appendLine(context.getString(R.string.postural_report_title))
                    appendLine(rises.lines(context, period, symptoms).joinToString("\n"))
                }
            }
        }
        drawSummary(document, context.getString(R.string.report_details), sections)
        if (charts) for ((metric, group) in groups) {
            if (metric != Metric.ECG) trend(context, group)?.appendTo(document)
        }
        if (waves) for (row in groups[Metric.ECG].orEmpty()) {
            val record = row.record ?: continue
            currentCoroutineContext().ensureActive()
            val ecg = formatter.ecg(record, records.displayWave(record))
            val page = builder.data(ecg, name = listOfNotNull(name, age).joinToString(" · ").ifBlank { null })
            val data = page.copy(
                disclaimer = "",
                details = if (symptoms) page.details else page.details.filterNot { it.first == context.getString(R.string.ecg_symptoms) },
            )
            EcgReportPainter().appendTo(document, data, context)
        }
    }
}

internal fun EcgReportData.pages(): Sequence<EcgReportData> = sequence {
    val seconds = EcgStripLayout.STRIPS_PER_PAGE * EcgStripLayout.SECONDS_PER_STRIP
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

class ReportEditor internal constructor(internal val source: ExportSnapshot, selected: Metric?) {
    internal var excluded by mutableStateOf(source.rows.filter { selected != null && it.metric != selected }.map { it.key }.toSet())
    internal var detail by mutableStateOf(Detail.AUTO)
    internal var waves by mutableStateOf(true)
    internal var symptoms by mutableStateOf(true)
    internal var charts by mutableStateOf(false)
    internal var comparison by mutableStateOf(false)
    internal var postural by mutableStateOf(true)
    // Retain a separate draft across rotation while the editor is open.
    internal var draft: ReportEditor? by mutableStateOf(null)
    internal fun applyFrom(other: ReportEditor) {
        excluded = other.excluded
        detail = other.detail
        waves = other.waves
        symptoms = other.symptoms
        charts = other.charts
        comparison = other.comparison
        postural = other.postural
    }
    internal fun beginEditing() {
        draft = ReportEditor(source, null).also { it.applyFrom(this) }
    }
    internal val count get() = source.rows.size - excluded.size
    // Estimate before reading any ECG wave files. Line wrapping and continuation pages can change the total.
    internal fun estimatedPages(): Int {
        val chosen = source.rows.filterNot { it.key in excluded }
        val hourly = detail == Detail.HOUR || detail == Detail.AUTO && source.period.days == 1
        val groups = chosen.groupBy { it.metric }
        var lines = groups.size * 3
        var pages = 1
        for ((metric, rows) in groups) {
            if (metric == Metric.ECG) {
                val recordings = rows.filter { it.record != null }
                lines += rows.size * 5
                if (waves) pages += recordings.sumOf { ((it.record!!.entity.durationMs + 29999) / 30000).coerceAtLeast(1).toInt() }
            } else {
                val samples = rows.sumOf { it.automatic.size + it.attempts.size }
                lines += if (detail == Detail.EACH) samples + rows.size * 4
                else minOf(samples + rows.size, source.period.days * (if (hourly) 24 else 1)) + rows.count { it.alert != null }
                if (charts && samples + rows.size > 1) pages++
            }
        }
        return pages + (lines + 35) / 36
    }

    internal fun snapshot(): ExportSnapshot {
        val chosen = source.excluding(excluded)
        val omittedMetrics = source.rows.filter { it.key in excluded }.map { it.metric }.toSet()
        return chosen.copy(
            waves = waves, detail = detail, symptoms = symptoms, charts = charts,
            rises = source.rises?.takeIf { postural && Metric.HEART_RATE !in omittedMetrics }?.let {
                it.copy(previous = if (comparison) it.previous else 0, tags = if (symptoms) it.tags else emptyMap())
            },
            previous = if (comparison) source.previous.filterNot { it.metric in omittedMetrics } else emptyList(),
        )
    }
}

@Composable
internal fun ReportEditor.ExportOptions(close: () -> Unit) {
    val context = LocalContext.current
    val snapshot = source
    val groups = remember(snapshot) { snapshot.rows.groupBy { it.metric } }
    val categories = remember(snapshot) {
        mapOf(
            R.string.timeline_manual to snapshot.rows.filter { it.record != null },
            R.string.timeline_auto to snapshot.rows.filter { it.automatic.isNotEmpty() },
            R.string.alerts_title to snapshot.rows.filter { it.alert != null },
            R.string.events_monitoring to snapshot.rows.filter { it.attempts.isNotEmpty() },
        ).filterValues { it.isNotEmpty() && it.size < snapshot.rows.size }
    }
    var expanded by remember { mutableStateOf<Metric?>(null) }
    Column(Modifier.fillMaxWidth().padding(20.dp)) {
        LazyColumn(Modifier.weight(1f)) {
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
                }
                if (expanded == metric) items(group, key = { it.key }) { row ->
                    SelectRows(snapshot.label(context, row) + "\n" + displayInstant(row.at, snapshot.period.zone), listOf(row), excluded) { excluded = it }
                }
            }
        }
        Button(onClick = close, enabled = count > 0) { Text("Done · "+count) }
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
