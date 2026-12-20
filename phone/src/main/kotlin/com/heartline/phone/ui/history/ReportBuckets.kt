// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import android.content.Context
import com.heartline.phone.R
import com.heartline.shared.profile.StressIndex
import com.heartline.shared.profile.StressLevel
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.share.ExportTrend
import com.heartline.shared.model.Metric
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.Symptom
import com.heartline.shared.model.Temperature
import com.heartline.shared.pots.OrthostaticEvent
import java.time.Instant
import java.time.format.DateTimeFormatter

internal enum class Detail(val title: String) {
    AUTO("Automatic"), HOUR("Hourly"), DAY("Daily"), EACH("Every measurement")
}

internal data class Rises(val events: List<OrthostaticEvent>, val tags: Map<Long, List<Symptom>>, val previous: Int) {
    fun summary(period: Period) = buildList {
        if (events.isEmpty()) return@buildList
        fun median(values: List<Int>): Int = values.sorted().let { (it[it.size / 2] + it[(it.size - 1) / 2]) / 2 }
        val days = events.map { period.date(it.startMs) }.distinct().size
        add(events.size.toString() + (if (events.size == 1) " rise" else " rises") + " across " + days + (if (days == 1) " day" else " days"))
        add("Median rest "+median(events.map { it.restBpm })+" · peak "+median(events.map { it.peakBpm })+" · rise +"+median(events.map { it.riseBpm })+" bpm")
        add("Latest · "+displayInstant(events.maxOf { it.startMs }, period.zone))
        val tagged = events.count { !tags[it.startMs].isNullOrEmpty() }
        if (tagged > 0) add("With symptoms · "+tagged)
        if (previous > 0) add("Previous period · "+previous+" rises")
    }

    fun lines(context: Context, period: Period, symptoms: Boolean) = buildList {
        addAll(summary(period))
        for (event in events.sortedBy { it.startMs }) {
            val labels = if (symptoms) tags[event.startMs].orEmpty().joinToString { context.getString(it.label) } else ""
            add(listOf(displayInstant(event.startMs, period.zone), event.restBpm.toString()+" → "+event.peakBpm+" bpm", event.source.name.lowercase(), labels).filter { it.isNotBlank() }.joinToString(" · "))
        }
    }
}

internal data class Point(val at: Long, val value: Double?, val second: Int? = null, val hrv: Double? = null, val low: Int? = null, val high: Int? = null, val safety: com.heartline.shared.bp.BpSafety? = null)

internal fun List<TimelineEntry>.points() = flatMap { row ->
    val s = row.record?.summary
    if (s == null) row.automatic.map {
        Point(it.at, it.value?.toDouble()?.takeUnless { v -> it.lowConfidence || !v.isFinite() }, hrv = it.hrv, low = it.range?.first, high = it.range?.last)
    } else listOf(when (s) {
        is RecordSummary.BloodPressure -> Point(row.at, s.systolic.toDouble().takeUnless { s.wide() || s.beyondCalibration }, s.diastolic, safety = s.safety)
        is RecordSummary.Spo2 -> Point(row.at, s.percent.toDouble().takeUnless { s.lowConfidence })
        is RecordSummary.HeartRate -> Point(row.at, s.bpm.toDouble(), low = s.minBpm, high = s.maxBpm)
        is RecordSummary.Stress -> Point(row.at, s.score.toDouble(), hrv = s.rmssdMs)
        is RecordSummary.SkinTemperature -> Point(row.at, s.skinCelsius.toDouble())
        is RecordSummary.BodyComposition -> Point(row.at, s.bodyFatPercent.toDouble().takeUnless { com.heartline.shared.body.BodyCompositionCheck.unreliable(s) })
        is RecordSummary.Ecg -> Point(row.at, s.averageBpm?.toDouble())
    })
}

internal fun ExportSnapshot.buckets(points: List<Point>, hourly: Boolean) = points.sortedBy { it.at }.groupBy {
    val local = Instant.ofEpochMilli(it.at).atZone(period.zone)
    if (hourly) local.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:00 XXX")) else local.toLocalDate().toString()
}

internal fun stats(points: List<Point>, metric: Metric, fahrenheit: Boolean): String {
    val valid = points.filter { it.value?.isFinite() == true }
    val values = valid.mapNotNull { it.value }
    if (valid.isEmpty()) return "No reliable values · "+points.size+" excluded"
    fun number(n: Double) = "%.1f".format(n)
    fun format(n: Double) = when (metric) {
        Metric.SKIN_TEMPERATURE -> Temperature.format(n, fahrenheit)
        Metric.BLOOD_PRESSURE -> number(n)+" mmHg"
        Metric.STRESS -> number(n)+"/100"
        Metric.SPO2, Metric.BODY_COMPOSITION -> number(n)+"%"
        else -> number(n)+" bpm"
    }
    val low = valid.minOf { it.low?.toDouble() ?: requireNotNull(it.value) }
    val high = valid.maxOf { it.high?.toDouble() ?: requireNotNull(it.value) }
    val diastolic = valid.mapNotNull { it.second }
    val hrv = valid.mapNotNull { it.hrv?.takeIf(Double::isFinite) }
    return buildList {
        if (diastolic.isEmpty()) {
            add("Mean "+format(values.average()))
            if (low != high) add(format(low)+"–"+format(high))
        } else {
            add("Estimated mean "+number(values.average())+"/"+number(diastolic.average())+" mmHg")
            add("SYS "+low.toInt()+"–"+high.toInt()+" · DIA "+diastolic.min()+"–"+diastolic.max())
        }
        if (hrv.isNotEmpty()) add("HRV "+number(hrv.average())+" ms")
        add("n="+valid.size)
        if (valid.size < points.size) add((points.size-valid.size).toString()+" excluded")
    }.joinToString(" · ")
}

internal fun ExportSnapshot.compact(context: Context, group: List<TimelineEntry>) = buildString {
    val hourly = detail == Detail.HOUR || detail == Detail.AUTO && period.days == 1
    val metric = group.first().metric
    appendLine(period.label()+" · "+period.zone.id)
    if (metric == Metric.BLOOD_PRESSURE) appendLine("Watch estimates. Confirm with a cuff. Uncertain readings are excluded from averages.")
    val readings = group.filter { it.automatic.isNotEmpty() || it.record != null }
    for ((manual, rows) in readings.groupBy { it.record != null }) {
        appendLine(context.getString(if (manual) R.string.timeline_manual else R.string.timeline_auto))
        for ((key, points) in buckets(rows.points(), hourly)) {
            appendLine(key+" · "+stats(points, metric, fahrenheit))
            if (metric == Metric.BLOOD_PRESSURE) {
                val low = points.count { it.safety == com.heartline.shared.bp.BpSafety.LOW }
                val high = points.count { it.safety == com.heartline.shared.bp.BpSafety.VERY_HIGH }
                if (low > 0) appendLine(context.getString(R.string.result_low) + " × " + low)
                if (high > 0) appendLine(context.getString(R.string.result_high) + " × " + high)
            }
            if (!manual && metric == Metric.STRESS) {
                val high = points.mapNotNull { it.value }.count { StressIndex.level(it.toInt()) == StressLevel.HIGH }
                if (high > 0) appendLine("High stress · "+high+" samples")
            }
            if (metric == Metric.BODY_COMPOSITION) rows.firstOrNull { it.at == points.last().at }?.let {
                appendLine(label(context, it))
                it.record?.summary?.details(context.resources, fahrenheit)?.forEach { line -> appendLine(line) }
            }
        }
    }
    val other = group - readings.toSet()
    val checks = other.flatMap { it.attempts }
    if (checks.isNotEmpty()) checks.groupBy { period.date(it.tsMs) }.forEach { (day, attempts) ->
        appendLine(day.toString()+" · "+attempts.groupingBy { context.getString(it.outcome.historyLabel()) }.eachCount().entries.joinToString { it.key+" × "+it.value })
    }
    val events = other.filter { it.attempts.isEmpty() }
    if (events.isNotEmpty()) append(details(context, events))
}

internal fun ExportSnapshot.trend(context: Context, group: List<TimelineEntry>): ExportTrend? {
    val metric = group.first().metric
    val points = buckets(group.points().filter { it.value != null }, period.days == 1).values.map {
        it.first().at to it.mapNotNull { p -> p.value }.average().toFloat()
    }
    if (points.size < 2) return null
    val unit = when (metric) {
        Metric.SPO2, Metric.BODY_COMPOSITION -> "%"
        Metric.STRESS -> "/100"
        Metric.SKIN_TEMPERATURE -> if (fahrenheit) "°F" else "°C"
        Metric.BLOOD_PRESSURE -> "SYS mmHg"
        else -> "bpm"
    }
    val converted = if (metric == Metric.SKIN_TEMPERATURE && fahrenheit) points.map { it.first to (it.second * 1.8f + 32f) } else points
    return ExportTrend(context.getString(metric.label)+" · mean", unit, converted)
}
