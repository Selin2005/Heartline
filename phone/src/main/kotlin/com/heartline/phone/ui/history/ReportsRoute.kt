// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.R
import com.heartline.phone.data.BpDao
import com.heartline.phone.report.EcgReportBuilder
import com.heartline.phone.ui.model.RecordFormatter
import com.heartline.phone.data.BpRepository
import com.heartline.phone.data.HeartDao
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.ui.components.CardTitle
import com.heartline.phone.ui.components.LinkButton
import com.heartline.phone.ui.components.PillButton
import com.heartline.phone.ui.components.ReachabilityScaffold
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.ShareAction
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.components.gutter
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.share.ShareRequest
import com.heartline.shared.model.Metric
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import org.koin.compose.koinInject
import java.time.LocalDate

@Composable
fun ReportsRoute(
    share: (ShareRequest) -> Unit,
    onHistory: (Metric?) -> Unit,
    onOpenPostural: () -> Unit,
    metric: Metric? = null,
    weekEnd: Long? = null,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val records = koinInject<RecordRepository>()
    val heart = koinInject<HeartDao>()
    val bp = koinInject<BpRepository>()
    val dao = koinInject<BpDao>()
    val formatter = koinInject<RecordFormatter>()
    val painter = koinInject<EcgReportBuilder>()
    var exporting by remember { mutableStateOf<ExportSnapshot?>(null) }
    exporting?.let { snapshot ->
        ExportOptions(snapshot, { exporting = null }) { selection ->
            exporting = null
            share(selection.request(context, records, formatter, painter))
        }
    }
    val settings = koinInject<SettingsRepository>()
    val now = today()
    var dates by rememberSaveable(weekEnd) { mutableStateOf(DateFilter(7, weekEnd?.let(LocalDate::ofEpochDay))) }
    var selected by rememberSaveable { mutableStateOf(metric) }
    var retry by remember { mutableIntStateOf(0) }
    val period = dates.period(now)
    val result = key(period, selected, retry) {
        remember {
            val filter = selected
            val all = HistoryFilter(null, Source.ALL, ResultFilter.ALL)
            val events = combine(
                heart.alertsBetween(period.from, period.until),
                heart.attemptsBetween(period.from, period.until),
                heart.observeStandProbes(period.from, period.until),
                dao.validationsBetween(period.from, period.until),
                dao.calibrationsBetween(period.from, period.until),
            ) { alerts, attempts, probes, cuff, calibrations ->
                { readings: Timeline ->
                    readings.inPeriod(period).history(period, all).withEvents(period, all, alerts, attempts, probes, cuff, calibrations).values.flatten()
                }
            }
            combine(
                timeline(records, heart, period.previous.from, period.until),
                events,
                bp.validations,
                bp.calibration,
                settings.monitor,
            ) { readings, entries, checks, calibration, prefs ->
                val rows = entries(readings)
                val data = ReportInputs(readings, rows.flatMap { it.attempts }, checks, calibration?.isValid(System.currentTimeMillis()) == true)
                Result.success(data.buildReport(context.resources, period, filter, prefs.dailyGoal, prefs.temperatureFahrenheit) to ExportSnapshot(period, rows, prefs.temperatureFahrenheit))
            }.catch { emit(Result.failure(it)) }.flowOn(Dispatchers.Default)
        }.collectAsStateWithLifecycle(null).value
    }
    val report = result?.getOrNull()?.first
    val snapshot = result?.getOrNull()?.second
    ReportsScreen(
        dates, now, selected, report,
        failed = result?.isFailure == true,
        changeDates = { dates = it },
        select = { selected = it },
        export = snapshot?.takeIf { it.rows.isNotEmpty() }?.let { { exporting = it } },
        onHistory = onHistory,
        onOpenPostural = onOpenPostural,
        onRetry = { retry++ },
        onBack = onBack,
    )
}

@Composable
internal fun ReportsScreen(
    dates: DateFilter,
    now: Period,
    selected: Metric?,
    report: HealthReport?,
    failed: Boolean,
    changeDates: (DateFilter) -> Unit,
    select: (Metric?) -> Unit,
    export: (() -> Unit)?,
    onHistory: (Metric?) -> Unit,
    onOpenPostural: () -> Unit,
    onRetry: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val selection = FilterSelection(dates)
    val period = dates.period(now)
    ReachabilityScaffold(
        title = stringResource(R.string.tab_reports),
        subtitle = period.label(),
        onBack = onBack,
        actions = {
            FilterActions(selection, now.end) { changeDates(it.dates) }
            if (export != null) ShareAction(export)
        },
    ) {
        item {
            FilterStrip(selected, selection, select) { changeDates(selection.reset().dates) }
        }
        if (report == null) item { LoadStatus(failed, onRetry) }
        else {
            item {
                RoundedCard(Modifier.gutter()) {
                    CardTitle(if (selected == null) report.title else stringResource(R.string.timeline_overview))
                    // The date range is already displayed in the page header.
                    report.header.drop(1).forEach { Caption(it) }
                    if (!report.hasData) Caption(stringResource(R.string.timeline_empty))
                }
            }
            report.sections.forEach { section ->
                item(key = section.metric) {
                    RoundedCard(Modifier.animateItem().gutter(), onClick = { onHistory(section.metric) }) {
                        CardTitle(section.title)
                        section.lines.forEach { Caption(it) }
                        LinkButton(stringResource(R.string.action_view_all), { onHistory(section.metric) })
                    }
                }
            }
            if (export != null) item {
                PillButton("Choose report contents", export, Modifier.gutter())
            }
            if (selected == null || selected == Metric.HEART_RATE) item {
                TonalPillButton(stringResource(R.string.postural_report_title), onOpenPostural, Modifier.gutter())
            }
            item { RoundedCard(Modifier.gutter()) { Caption(report.disclaimer) } }
        }
    }
}

@Composable
fun RecordRoute(
    id: String,
    onBack: () -> Unit,
    share: (ShareRequest) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onRepeat: ((Metric) -> Unit)? = null,
    onViewHistory: ((Metric) -> Unit)? = null,
) {
    val context = LocalContext.current
    val records = koinInject<RecordRepository>()
    val prefs by koinInject<SettingsRepository>().monitor.collectAsStateWithLifecycle(null)
    val checks by koinInject<BpRepository>().validations.collectAsStateWithLifecycle(emptyList())
    val row by remember(id) { records.observe(id) }.collectAsStateWithLifecycle(null)
    var deleting by rememberSaveable { mutableStateOf(false) }
    val reading = row
    if (reading == null) {
        com.heartline.phone.ui.MissingRecord(onBack)
        return
    }
    val metric = reading.entity.kind.metric
    val title = stringResource(metric.label)
    val time = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT).withZone(today().zone).format(java.time.Instant.ofEpochMilli(reading.entity.startedAtMs))
    val f = prefs?.temperatureFahrenheit == true
    val summary = reading.summary
    val lines = listOfNotNull(summary.displayValue(context.resources, f), summary.badge(context.resources)) +
        summary.details(context.resources, f, checks.firstOrNull { it.readingId == id })
    ReachabilityScaffold(title = title, subtitle = time, onBack = onBack, actions = {
        com.heartline.phone.ui.components.ResultActions(
            share = { share(summaryRequest(context, metric.name, title, (listOf(time) + lines + context.getString(R.string.not_a_diagnosis)).joinToString("\n"))) },
            history = onViewHistory?.let { open -> { open(metric) } },
            delete = onDelete?.let { { deleting = true } },
        )
    }) {
        item {
            RoundedCard(Modifier.gutter()) {
                CardTitle(lines.first())
                Spacer(Modifier.height(8.dp))
                lines.drop(1).forEach { Caption(it) }
            }
        }
        item { Guidance(summary, Modifier.gutter()) }
        onRepeat?.let { repeat -> item { TonalPillButton(stringResource(R.string.measure_again), { repeat(metric) }, Modifier.gutter()) } }
    }
    if (deleting && onDelete != null) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.result_confirm_delete)) },
        text = { Text(stringResource(R.string.result_delete_warning)) },
        confirmButton = { TextButton(onClick = { deleting = false; onDelete(id) }) { Text(stringResource(R.string.result_remove)) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}
