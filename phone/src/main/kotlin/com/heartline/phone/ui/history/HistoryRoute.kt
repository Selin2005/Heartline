// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.R
import com.heartline.phone.data.BpDao
import com.heartline.phone.data.HeartDao
import com.heartline.phone.data.HeartRepository.Companion.toProbe
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.notify.PhoneNotifier
import com.heartline.phone.ui.components.CardRow
import com.heartline.phone.ui.components.Chip
import com.heartline.phone.ui.components.IconBadge
import com.heartline.phone.ui.components.LinkButton
import com.heartline.phone.ui.components.ReachabilityScaffold
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.SectionHeader
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.components.gutter
import com.heartline.phone.ui.components.icon
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.model.Metric
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import org.koin.compose.koinInject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Date and zone are refreshed while the tab remains open. */
@Composable
internal fun today(): Period {
    val now by produceState(Period(LocalDate.now(), 1, ZoneId.systemDefault())) {
        while (true) {
            val zone = ZoneId.systemDefault()
            value = Period(LocalDate.now(zone), 1, zone)
            delay(60_000)
        }
    }
    return now
}

internal data class HistoryPage(
    val rows: Map<LocalDate, List<TimelineEntry>>,
    val previous: LocalDate?,
    val fahrenheit: Boolean,
)

@Composable
fun HistoryRoute(
    onOpenRecord: (Metric, String) -> Unit,
    onReports: (Metric?) -> Unit,
    onOpenAlert: (String) -> Unit,
    onMarkAllAlerts: (List<String>) -> Unit = {},
    alertsOnly: Boolean = false,
    metric: Metric? = null,
    onBack: (() -> Unit)? = null,
) {
    val records = koinInject<RecordRepository>()
    val heart = koinInject<HeartDao>()
    val bp = koinInject<BpDao>()
    val settings = koinInject<SettingsRepository>()
    val today = today()
    var end by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var days by rememberSaveable { mutableIntStateOf(30) }
    val period = Period(end ?: today.end, days, today.zone)
    var metricFilter by rememberSaveable(metric) { mutableStateOf(metric) }
    var source by rememberSaveable { mutableStateOf(Source.ALL) }
    var result by rememberSaveable { mutableStateOf(ResultFilter.ALL) }
    var notifications by rememberSaveable(alertsOnly) { mutableStateOf(alertsOnly) }
    var category by rememberSaveable { mutableStateOf(EventCategory.ALL) }
    val filter = HistoryFilter(metricFilter, source, result, notifications, category)
    var retry by remember { mutableIntStateOf(0) }
    // A changed filter must never show the prior date or metric under a new heading.
    val state = key(period, filter, retry) {
        val pages = remember {
            val measurements = timeline(records, heart, period.from, period.until)
            val events = combine(
                heart.alertsBetween(period.from, period.until),
                heart.attemptsBetween(period.from, period.until),
                heart.observeStandProbes(period.from, period.until),
                bp.validationsBetween(period.from, period.until),
                bp.calibrationsBetween(period.from, period.until),
            ) { alerts, attempts, probes, cuff, calibrations ->
                { readings: Timeline ->
                    readings.history(period, filter).withEvents(period, filter, alerts, attempts, probes, cuff, calibrations)
                }
            }
            combine(measurements, events, records.previousReading(period.from), settings.monitor) { readings, historyEvents, prior, prefs ->
                val rows = historyEvents(readings)
                Result.success(HistoryPage(rows, prior?.let(period::date), prefs.temperatureFahrenheit))
            }.catch { emit(Result.failure(it)) }.flowOn(Dispatchers.Default)
        }
        pages.collectAsStateWithLifecycle(null).value
    }
    key(period, filter) {
        HistoryScreen(
            period, today.end, state?.getOrNull(), filter, state?.isFailure == true,
            onFilter = {
                metricFilter = it.metric
                source = it.source
                result = it.result
                notifications = it.alertsOnly
                category = it.category
            },
            onPeriod = { date, span ->
                end = date
                days = span
            },
            onOpenRecord = onOpenRecord,
            onOpenAlert = onOpenAlert,
            onMarkAllAlerts = onMarkAllAlerts,
            onReports = { onReports(metricFilter) },
            onRetry = { retry++ },
            onBack = onBack,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistoryScreen(
    period: Period,
    today: LocalDate,
    page: HistoryPage?,
    filter: HistoryFilter,
    failed: Boolean = false,
    onFilter: (HistoryFilter) -> Unit = {},
    onPeriod: (LocalDate?, Int) -> Unit = { _, _ -> },
    onOpenRecord: (Metric, String) -> Unit = { _, _ -> },
    onOpenAlert: (String) -> Unit = {},
    onMarkAllAlerts: (List<String>) -> Unit = {},
    onReports: () -> Unit = {},
    onRetry: () -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val colors = HeartlineTheme.colors
    val context = LocalContext.current
    val resources = context.resources
    var choose by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = expanded?.let { k -> page?.rows?.values?.asSequence()?.flatten()?.find { it.key == k } }
    if (selected != null) ReadingsDialog(selected, period, page?.fahrenheit == true) { expanded = null }
    when (choose) {
        "calendar" -> DateDialog(period.end, today, { choose = null }) { date -> onPeriod(date, 1) }
        "events" -> ChoiceDialog(
            R.string.events_all, EventCategory.entries, filter.category, { it.label }, { choose = null },
        ) { onFilter(HistoryFilter(filter.metric, Source.ALL, ResultFilter.ALL, it == EventCategory.UNREAD, it)) }
        "source" -> ChoiceDialog(
            R.string.timeline_source, Source.entries, filter.source, { it.label }, { choose = null },
        ) { onFilter(filter.copy(source = it)) }
        "result" -> ChoiceDialog(
            R.string.timeline_result, ResultFilter.entries, filter.result, { it.label }, { choose = null },
        ) { onFilter(filter.copy(result = it)) }
    }
    ReachabilityScaffold(
        title = stringResource(R.string.tab_history),
        subtitle = period.label(),
        onBack = onBack,
        actions = {
            IconButton(onClick = { choose = "calendar" }) { Icon(Icons.Rounded.CalendarMonth, stringResource(R.string.timeline_day)) }
            IconButton(onClick = onReports) { Icon(Icons.Rounded.Insights, stringResource(R.string.timeline_reports)) }
        },
        listState = rememberLazyListState(),
    ) {
        item {
            FlowRow(Modifier.gutter(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf(null) + Metric.entries).forEach { metric ->
                        Chip(stringResource(metric?.label ?: R.string.timeline_metrics), filter.metric == metric) {
                            onFilter(HistoryFilter(metric, Source.ALL, ResultFilter.ALL, filter.alertsOnly))
                        }
                    }
                }
                Chip(stringResource(filter.category.label), filter.category != EventCategory.ALL) { choose = "events" }
                Chip(stringResource(R.string.alerts_title), filter.alertsOnly) {
                    onFilter(filter.copy(source = Source.ALL, result = ResultFilter.ALL, alertsOnly = !filter.alertsOnly, category = EventCategory.ALL))
                }
                if (!filter.alertsOnly) {
                    Chip(stringResource(filter.source.label), filter.source != Source.ALL) { choose = "source" }
                    Chip(stringResource(filter.result.label), filter.result != ResultFilter.ALL) { choose = "result" }
                }
                if (period.end != today || period.days != 30) {
                    LinkButton(stringResource(R.string.timeline_recent), { onPeriod(null, 30) })
                }
                if (filter != HistoryFilter(null, Source.ALL, ResultFilter.ALL)) {
                    LinkButton(stringResource(R.string.timeline_reset), { onFilter(HistoryFilter(null, Source.ALL, ResultFilter.ALL)) })
                }
            }
        }
        if (page == null) {
            item { LoadStatus(failed, onRetry) }
        } else {
            if (filter.alertsOnly && page.rows.values.any { day -> day.any { it.alert?.read == false } }) {
                item {
                    LinkButton(stringResource(R.string.inbox_mark_read), {
                        onMarkAllAlerts(page.rows.values.flatten().mapNotNull { it.alert?.takeUnless { alert -> alert.read }?.id })
                    }, Modifier.gutter())
                }
            }
            if (page.rows.isEmpty()) {
                item {
                    RoundedCard(Modifier.gutter()) {
                        Text(stringResource(R.string.timeline_empty), style = MaterialTheme.typography.titleMedium)
                        Caption(stringResource(R.string.timeline_empty_hint))
                    }
                }
            }
            page.rows.forEach { (day, rows) ->
                item(key = day.toEpochDay()) { SectionHeader(day.displayDate()) }
                items(rows, key = { it.key }) { row ->
                    val alert = row.alert
                    if (alert != null) {
                        RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                            CardRow(
                                title = PhoneNotifier.title(context, alert.toHealthAlert()),
                                subtitle = listOfNotNull(
                                    displayTime(row.at, period.zone),
                                    stringResource(R.string.alerts_title),
                                    stringResource(R.string.inbox_unread).takeUnless { alert.read },
                                ).joinToString(" · "),
                                leading = {
                                    IconBadge(Icons.Rounded.Notifications, if (alert.read) colors.onSurfaceVariant else colors.metric(row.metric))
                                },
                                trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant) },
                                onClick = { onOpenAlert(alert.id) },
                            )
                        }
                        return@items
                    }
                    if (row.attempts.isNotEmpty()) {
                        MonitoringActivity(row, period)
                        return@items
                    }
                    val cuff = row.cuff
                    if (cuff != null || row.calibration || row.standProbe != null) {
                        val title = when {
                            cuff != null -> R.string.bp_accuracy_title
                            row.calibration -> R.string.bp_calibration_done
                            else -> R.string.timeline_stand_probe
                        }
                        val time = displayTime(row.at, period.zone)
                        val subtitle = cuff?.let {
                            "$time · " + stringResource(R.string.timeline_cuff_compare, it.cuffSystolic, it.cuffDiastolic, it.watchSystolic, it.watchDiastolic)
                        } ?: time
                        RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                            CardRow(
                                title = stringResource(title),
                                subtitle = subtitle,
                                leading = { IconBadge(row.metric.icon, colors.metric(row.metric)) },
                                onClick = when {
                                    cuff != null -> { { onOpenRecord(row.metric, cuff.readingId) } }
                                    row.standProbe != null -> { { expanded = row.key } }
                                    else -> null
                                },
                            )
                        }
                        return@items
                    }
                    val record = row.record
                    val value = record?.summary?.displayValue(resources, page.fahrenheit)
                        ?: remember(row, page.fahrenheit) { row.sampleSummary(page.fahrenheit) }
                    val time = displayTime(row.at, period.zone)
                    val summary = if (record != null) {
                        listOfNotNull(time, stringResource(R.string.timeline_manual), record.summary.badge(resources)).joinToString(" · ")
                    } else {
                        val firstTime = displayTime(row.automatic.last().at, period.zone)
                        val span = if (firstTime == time) time else "$firstTime – $time"
                        val count = pluralStringResource(R.plurals.timeline_auto_count, row.automatic.size, row.automatic.size)
                        "$count · $span"
                    }
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(row.metric.label),
                            subtitle = "$value\n$summary",
                            leading = { IconBadge(row.metric.icon, colors.metric(row.metric)) },
                            trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant) },
                            onClick = {
                                if (record != null) onOpenRecord(row.metric, record.id) else expanded = row.key
                            },
                        )
                    }
                }
            }
            page.previous?.let { older ->
                item {
                    TonalPillButton(stringResource(R.string.timeline_older, older.displayDate()), { onPeriod(older, 30) }, Modifier.gutter())
                }
            }
        }
    }
}

@Composable
private fun ReadingsDialog(entry: TimelineEntry, period: Period, fahrenheit: Boolean, dismiss: () -> Unit) {
    val resources = LocalContext.current.resources
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(if (entry.standProbe != null) R.string.timeline_stand_probe else entry.metric.label)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text(period.date(entry.at).displayDate()) }
                entry.standProbe?.let { probe ->
                    items(probe.toProbe().readings) { reading ->
                        Text(displayTime(reading.tsMs, period.zone) + " · " + stringResource(R.string.ecg_bpm_value, reading.bpm))
                    }
                }
                items(entry.automatic, key = { it.at }) {
                    Column {
                        Text(displayTime(it.at, period.zone), style = MaterialTheme.typography.titleSmall)
                        Caption(it.describe(resources, entry.metric, fahrenheit))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.action_done)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateDialog(end: LocalDate, today: LocalDate, dismiss: () -> Unit, pick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = end.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() <= today
        },
    )
    DatePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = {
                    state.selectedDateMillis?.let { pick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    dismiss()
                },
            ) { Text(stringResource(R.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) { DatePicker(state = state) }
}

@Composable
internal fun <T> ChoiceDialog(title: Int, options: List<T>, selected: T, label: (T) -> Int, dismiss: () -> Unit, pick: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(options) { item ->
                    TextButton(
                        onClick = {
                            pick(item)
                            dismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(label(item)),
                                color = if (item == selected) HeartlineTheme.colors.primary else HeartlineTheme.colors.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            if (item == selected) Text("✓")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
internal fun LoadStatus(failed: Boolean, onRetry: () -> Unit) {
    RoundedCard(Modifier.gutter()) {
        if (failed) {
            Caption(stringResource(R.string.timeline_error))
            LinkButton(stringResource(R.string.timeline_retry), onRetry)
        } else {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
internal fun Caption(text: String) {
    Text(
        text,
        modifier = Modifier.padding(vertical = 3.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = HeartlineTheme.colors.onSurfaceVariant,
    )
}
