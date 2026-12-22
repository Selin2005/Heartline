// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.R
import com.heartline.phone.data.BpDao
import com.heartline.phone.report.EcgReportBuilder
import com.heartline.phone.ui.model.RecordFormatter
import com.heartline.phone.data.BpRepository
import com.heartline.phone.data.HeartDao
import com.heartline.phone.data.HeartRepository.Companion.toProbe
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
    navigation: androidx.navigation.NavController,
    owner: androidx.navigation.NavBackStackEntry,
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
    val profile = koinInject<com.heartline.phone.data.ProfileRepository>()
    val repository = koinInject<com.heartline.phone.data.HeartRepository>()
    val settings = koinInject<SettingsRepository>()
    val now = today()
    var dates by rememberSaveable(weekEnd) { mutableStateOf(DateFilter(7, weekEnd?.let(LocalDate::ofEpochDay))) }
    var selected by rememberSaveable { mutableStateOf(metric) }
    androidx.compose.runtime.DisposableEffect(navigation, owner) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { controller, _, _ ->
            if (controller.currentBackStackEntry != owner) {
                dates = DateFilter(7, weekEnd?.let(LocalDate::ofEpochDay))
                selected = metric
            }
        }
        navigation.addOnDestinationChangedListener(listener)
        onDispose { navigation.removeOnDestinationChangedListener(listener) }
    }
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
            val rises = combine(
                heart.minutes(period.previous.from - 900000L, period.until + 600000L),
                heart.observeStandProbes(period.previous.from - 900000L, period.until + 600000L),
                repository.riseSymptoms,
                profile.profile,
            ) { minutes, probes, symptoms, user ->
                val minimum = com.heartline.shared.pots.OrthostaticEventDetector.minRiseFor(user?.age())
                val found = com.heartline.phone.ui.model.PosturalSummaries.events(minutes, probes.map { it.toProbe() }, minOf(System.currentTimeMillis(), period.until + 600000L), minimum)
                Rises(found.filter { it.startMs in period.from until period.until }, symptoms, found.count { it.startMs in period.previous.from until period.previous.until })
            }
            combine(
                timeline(records, heart, period.previous.from, period.until),
                combine(events, rises) { entries, detected -> entries to detected },
                bp.validations,
                bp.calibration,
                settings.monitor,
            ) { readings, entries, checks, calibration, prefs ->
                val rows = entries.first(readings)
                val data = ReportInputs(readings, rows.flatMap { it.attempts }, checks, calibration?.isValid(System.currentTimeMillis()) == true)
                val previous = readings.inPeriod(period.previous).history(period.previous, all).values.flatten()
                val snapshot = ExportSnapshot(period, rows, prefs.temperatureFahrenheit, rises = entries.second, previous = previous)
                Result.success(data.buildReport(context.resources, period, filter, prefs.dailyGoal, prefs.temperatureFahrenheit) to snapshot)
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
        export = snapshot?.takeIf {
            it.rows.any { row -> selected == null || row.metric == selected } ||
                ((selected == null || selected == Metric.HEART_RATE) && !it.rises?.events.isNullOrEmpty())
        }?.let { snap ->
            { share(snap.request(context.applicationContext, records, formatter, painter, selected)) }
        },
        rises = snapshot?.rises,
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
    rises: Rises? = null,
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
            FilterStrip(selected, selection, select) { select(null); changeDates(selection.reset().dates) }
        }
        if (report == null) item { LoadStatus(failed, onRetry) }
        else {
            item {
                RoundedCard(Modifier.gutter()) {
                    CardTitle(if (selected == null) report.title else stringResource(R.string.timeline_overview))
                    // The date range is already displayed in the page header.
                    report.header.drop(1).forEach { Caption(it) }
                    if (!report.hasData && (selected != null && selected != Metric.HEART_RATE || rises?.events.isNullOrEmpty())) Caption(stringResource(R.string.timeline_empty))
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
            if ((selected == null || selected == Metric.HEART_RATE) && rises != null && rises.events.isNotEmpty()) item {
                RoundedCard(Modifier.gutter(), onClick = onOpenPostural) {
                    CardTitle(stringResource(R.string.postural_report_title))
                    rises.summary(period).forEach { Caption(it) }
                    LinkButton(stringResource(R.string.action_view_all), onOpenPostural)
                }
            }
            if (export != null) item {
                PillButton(stringResource(R.string.create_report), export, Modifier.gutter())
            }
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
    if (deleting && onDelete != null) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.result_confirm_delete)) },
        text = { Text(stringResource(R.string.result_delete_warning)) },
        confirmButton = { TextButton(onClick = { deleting = false; onDelete(id) }) { Text(stringResource(R.string.result_remove)) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
    if (metric == Metric.BODY_COMPOSITION) {
        val vm: com.heartline.phone.ui.model.BodyCompositionViewModel = org.koin.androidx.compose.koinViewModel()
        val body by vm.state.collectAsStateWithLifecycle()
        val anchored = body.through(id)
        if (anchored != null) androidx.compose.runtime.key(id) {
            com.heartline.phone.ui.body.BodyCompositionScreen(
                anchored, onBack, onHistory = onViewHistory?.let { open -> { open(metric) } },
                onMeasureOnWatch = onRepeat?.let { repeat -> { repeat(metric) } }, onShare = share,
                onDelete = onDelete?.let { { deleting = true } },
            )
        } else androidx.compose.material3.CircularProgressIndicator()
        return
    }
    val title = stringResource(metric.label)
    val time = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT).withZone(today().zone).format(java.time.Instant.ofEpochMilli(reading.entity.startedAtMs))
    val f = prefs?.temperatureFahrenheit == true
    val summary = reading.summary
    val details = summary.details(context.resources, f, checks.firstOrNull { it.readingId == id })
    val lines = listOfNotNull(summary.badge(context.resources)) + details
    val at = reading.entity.startedAtMs
    val history by remember(id, at) { records.observeRange(at - 7L * 86_400_000, at + 1) }.collectAsStateWithLifecycle(emptyList())
    val trend = remember(history, metric, f) {
        history.filter { it.entity.kind == reading.entity.kind }.map { TimelineEntry(metric, it.entity.startedAtMs, it) }
            .points().sortedBy { it.at }.map { point ->
                val unit = when (summary) {
                    is com.heartline.shared.model.RecordSummary.BloodPressure -> "mmHg"
                    is com.heartline.shared.model.RecordSummary.HeartRate -> "bpm"
                    is com.heartline.shared.model.RecordSummary.Stress -> "/100"
                    is com.heartline.shared.model.RecordSummary.SkinTemperature -> if (f) "°F" else "°C"
                    else -> "%"
                }
                val value = point.value?.takeIf { it.isFinite() }?.toFloat()
                com.heartline.shared.model.TrendPoint(point.at, if (unit == "°F") value?.let { it * 1.8f + 32f } else value,
                    unit, lower = point.second?.takeIf { value != null }?.toFloat())
            }
    }
    val result = readingRequest(context, metric, summary, time, f, details)
    ReachabilityScaffold(title = title, subtitle = time, onBack = onBack, actions = {
        com.heartline.phone.ui.components.ResultActions(
            share = { share(result) },
            history = onViewHistory?.let { open -> { open(metric) } },
            delete = onDelete?.let { { deleting = true } },
        )
    }) {
        item {
            RecordOverview(summary, f, lines, Modifier.gutter())
        }
        item { Guidance(summary, Modifier.gutter(), onAsk = { share(result.copy(destination = it)) }) }
        if (metric != Metric.ECG && trend.count { it.value != null } >= 3 && trend.lastOrNull()?.value != null) item {
            RoundedCard(Modifier.gutter()) {
                CardTitle(stringResource(R.string.result_trend))
                com.heartline.phone.ui.components.ValueTrend(trend, com.heartline.phone.ui.theme.HeartlineTheme.colors.onBackground,
                    decimals = if (metric == Metric.SKIN_TEMPERATURE || metric == Metric.BODY_COMPOSITION) 1 else 0)
            }
        }
        onRepeat?.let { repeat -> item { TonalPillButton(stringResource(R.string.measure_again), { repeat(metric) }, Modifier.gutter()) } }
    }

}
