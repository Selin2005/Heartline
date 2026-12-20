// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import android.content.res.Resources
import com.heartline.phone.R
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.model.HeartSummaries
import com.heartline.shared.hr.HrContext
import com.heartline.shared.model.EcgResult
import com.heartline.shared.model.Metric
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.Temperature
import com.heartline.shared.profile.DailyGoal
import com.heartline.shared.profile.StressIndex
import com.heartline.shared.profile.StressLevel
import com.heartline.shared.profile.TemperatureBaseline
import com.heartline.shared.vitals.Spo2Outcome
import kotlin.math.roundToInt

internal data class ReportSection(val metric: Metric, val title: String, val lines: List<String>)

internal data class HealthReport(
    val title: String,
    val header: List<String>,
    val counts: List<Int>,
    val daily: List<String>,
    val sections: List<ReportSection>,
    val entries: List<String>,
    val disclaimer: String,
) {
    val hasData get() = sections.isNotEmpty()

    fun summary() = buildList {
        add(header.joinToString("\n"))
        add(daily.joinToString("\n"))
        for (section in sections) add((listOf(section.title) + section.lines).joinToString("\n"))
        addAll(entries)
        add(disclaimer)
    }.joinToString("\n\n")
}

private fun List<Int>.mean(): Int? = takeIf { it.isNotEmpty() }?.average()?.roundToInt()

/** Keep manual measurements separate from automatic samples and compare equal local-day windows. */
internal fun ReportInputs.buildReport(
    res: Resources,
    period: Period,
    selected: Metric?,
    goal: List<Metric>,
    fahrenheit: Boolean,
): HealthReport {
    val current = timeline.inPeriod(period)
    val previous = timeline.inPeriod(period.previous)
    val records = current.records.filter { selected == null || it.entity.kind.metric == selected }
    val before = previous.records.filter { selected == null || it.entity.kind.metric == selected }
    val days = records.groupBy { period.date(it.entity.startedAtMs) }
    val dates = period.dates
    val counts = dates.map { days[it].orEmpty().size }
    val completed = days.values.count { group -> DailyGoal.complete(group.map { it.entity.kind.metric }.toSet(), goal) }
    val validations = cuff.associateBy { it.readingId }
    val sections = mutableListOf<ReportSection>()
    for (metric in Metric.entries) {
        if (selected != null && metric != selected) continue
        val matching = records.filter { it.entity.kind.metric == metric }
        val measurements = matching.map { it.summary }
        val prior = before.filter { it.entity.kind.metric == metric }.map { it.summary }
        val lines = buildList {
            fun line(id: Int, vararg args: Any) = add(res.getString(id, *args))
            if (matching.isNotEmpty()) {
                line(R.string.timeline_manual_count, matching.size, prior.size)
                val latest = matching.first()
                line(
                    R.string.timeline_latest,
                    latest.summary.displayValue(res, fahrenheit),
                    displayInstant(latest.entity.startedAtMs, period.zone),
                )
                latest.summary.badge(res)?.let { add(it) }
            }
            when (metric) {
                Metric.ECG -> {
                    val results = measurements.filterIsInstance<RecordSummary.Ecg>()
                    results.groupingBy { it.result ?: EcgResult.INCONCLUSIVE }.eachCount().forEach { (kind, count) ->
                        line(R.string.timeline_count_label, res.getString(kind.label), count)
                    }
                    results.mapNotNull { it.bpm() }.mean()?.let { line(R.string.timeline_ecg_rate, it) }
                }
                Metric.BLOOD_PRESSURE -> {
                    val readings = measurements.filterIsInstance<RecordSummary.BloodPressure>()
                    val older = prior.filterIsInstance<RecordSummary.BloodPressure>()
                    if (readings.isNotEmpty()) {
                        val reliable = readings.filterNot { it.wide() || it.beyondCalibration }
                        reliable.map { it.systolic }.mean()?.let { sys ->
                            val dia = reliable.map { it.diastolic }.average().roundToInt()
                            line(R.string.timeline_average_bp, sys, dia)
                            older.filterNot { it.wide() || it.beyondCalibration }.map { it.systolic }.mean()?.let { line(R.string.timeline_bp_change, sys - it) }
                        }
                        line(R.string.timeline_bp_quality, readings.count { it.wide() || it.beyondCalibration }, matching.count { it.id in validations })
                        line(if (calibrationValid == true) R.string.timeline_calibrated else R.string.timeline_not_calibrated)
                    }
                }
                Metric.HEART_RATE -> {
                    measurements.filterIsInstance<RecordSummary.HeartRate>().map { it.bpm }.mean()?.let {
                        line(R.string.timeline_manual_rate, it)
                    }
                    val minutes = current.minutes
                    if (minutes.isNotEmpty()) {
                        if (minutes.size == 1) line(R.string.report_minute, minutes.first().minBpm, minutes.first().maxBpm)
                        else line(R.string.timeline_heart, minutes.size, minutes.minOf { it.minBpm }, minutes.maxOf { it.maxBpm })
                        HeartSummaries.resting(minutes)?.let { line(R.string.timeline_resting, it) }
                        HeartSummaries.hrv(minutes)?.let { line(R.string.timeline_hrv, it) }
                        HeartSummaries.sleep(minutes)?.let { line(R.string.timeline_sleep, it.first, it.second) }
                        val active = minutes.filter { it.activity == HrContext.EXERCISE }
                        if (active.isNotEmpty()) line(R.string.timeline_exercise, active.size, active.maxOf { it.maxBpm })
                    }
                }
                Metric.SPO2 -> {
                    val manual = measurements.filterIsInstance<RecordSummary.Spo2>()
                    manual.filterNot { it.lowConfidence }.map { it.percent }.mean()?.let { line(R.string.timeline_oxygen_manual, it) }
                    val automatic = current.oxygen.filterNot { it.lowConfidence }
                    automatic.map { it.percent }.mean()?.let { line(R.string.timeline_oxygen, automatic.size, it) }
                    val night = automatic.filter { it.context == HrContext.SLEEP }.map { it.percent }
                    night.mean()?.let { line(R.string.timeline_oxygen_night, it, night.min()) }
                    val low = manual.count { it.lowConfidence } + current.oxygen.count { it.lowConfidence }
                    if (low > 0) line(R.string.timeline_oxygen_uncertain, low)
                    val recent = attempts.filter { it.tsMs in period.from until period.until }
                    if (recent.isNotEmpty()) line(R.string.timeline_attempts, recent.count { it.outcome != Spo2Outcome.MEASURED })
                }
                Metric.SKIN_TEMPERATURE -> {
                    val manual = measurements.filterIsInstance<RecordSummary.SkinTemperature>()
                    val temps = current.temperatures
                    if (temps.isNotEmpty()) {
                        val mean = temps.map { it.skinC }.average()
                        line(R.string.timeline_temperature, temps.size, Temperature.format(mean, fahrenheit))
                    }
                    manual.firstOrNull()?.let { latest ->
                        val history = (manual.drop(1) + prior.filterIsInstance<RecordSummary.SkinTemperature>()).map { it.skinCelsius }
                        TemperatureBaseline.deviation(latest.skinCelsius, history)?.let {
                            line(R.string.timeline_deviation, Temperature.format(it.toDouble(), fahrenheit, delta = true))
                        }
                    }
                    if (isNotEmpty()) line(R.string.timeline_skin_note)
                }
                Metric.STRESS -> {
                    val scores = current.stress.mapNotNull { it.score }
                    measurements.filterIsInstance<RecordSummary.Stress>().map { it.score }.mean()?.let {
                        line(R.string.timeline_stress_manual, it)
                    }
                    scores.mean()?.let { mean ->
                        line(R.string.timeline_stress_auto, scores.size, mean, scores.count { StressIndex.level(it) == StressLevel.HIGH } * 15)
                    }
                    current.stress.map { it.rmssdMs.toInt() }.mean()?.let { line(R.string.timeline_stress_hrv, it) }
                }
                Metric.BODY_COMPOSITION -> {
                    val bodies = measurements.filterIsInstance<RecordSummary.BodyComposition>().filterNot(com.heartline.shared.body.BodyCompositionCheck::unreliable)
                    bodies.firstOrNull()?.let { addAll(it.details(res, fahrenheit)) }
                    if (bodies.size > 1) {
                        line(R.string.timeline_fat_change, bodies.first().bodyFatPercent - bodies.last().bodyFatPercent)
                        val weights = bodies.mapNotNull { it.weightKg }
                        if (weights.size > 1) line(R.string.timeline_weight_change, weights.first() - weights.last())
                        val muscles = bodies.mapNotNull { it.skeletalMuscleKg }
                        if (muscles.size > 1) line(R.string.timeline_muscle_change, muscles.first() - muscles.last())
                    }
                }
            }
        }
        if (lines.isNotEmpty()) sections.add(ReportSection(metric, res.getString(metric.label), lines))
    }
    val title = when {
        selected != null -> res.getString(selected.label)
        period.days == 7 -> res.getString(R.string.timeline_week)
        else -> res.getString(R.string.timeline_overview)
    }
    val header = buildList {
        add("${period.label()} · ${period.zone.id}")
        add(res.getString(R.string.timeline_compared, period.previous.label()))
        if (period.days == 1 || records.isEmpty()) {
            val automatic = listOf(
                Metric.HEART_RATE to current.minutes.size, Metric.SPO2 to current.oxygen.size,
                Metric.SKIN_TEMPERATURE to current.temperatures.size, Metric.STRESS to current.stress.size,
            ).filter { selected == null || selected == it.first }.sumOf { it.second }
            if (records.isNotEmpty()) add(res.getString(R.string.report_manual_count, records.size))
            if (automatic > 0) add(res.getString(R.string.report_automatic_count, automatic))
        } else add(res.getString(R.string.timeline_count, records.size, days.size, period.days))
        if (selected == null && goal.isNotEmpty()) add(res.getString(R.string.timeline_goals, completed, period.days))
    }
    // Individual reports include every matching manual reading. An overview contains aggregates only.
    val entries = if (selected == null) emptyList() else records.map { record ->
        buildList {
            add(displayInstant(record.entity.startedAtMs, period.zone))
            add(record.summary.displayValue(res, fahrenheit))
            addAll(record.summary.details(res, fahrenheit, validations[record.id]))
        }.joinToString("\n")
    }
    return HealthReport(
        title, header, counts,
        dates.mapIndexed { i, day -> res.getString(R.string.timeline_count_label, day.displayDate(), counts[i]) },
        sections, entries, res.getString(R.string.not_a_diagnosis),
    )
}
