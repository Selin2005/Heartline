// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import android.content.res.Resources
import com.heartline.phone.report.analysis
import com.heartline.shared.model.interpretEcg
import com.heartline.phone.R
import com.heartline.phone.data.AlertEntity
import com.heartline.phone.data.BpValidationEntity
import com.heartline.phone.data.HeartDao
import com.heartline.phone.data.HrMinuteEntity
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.data.Spo2AttemptEntity
import com.heartline.phone.data.StandProbeEntity
import com.heartline.phone.data.Spo2SampleEntity
import com.heartline.phone.data.StoredRecord
import com.heartline.phone.data.StressSampleEntity
import com.heartline.phone.data.TempSampleEntity
import com.heartline.phone.ui.bp.label
import com.heartline.phone.ui.components.label
import com.heartline.shared.bp.BpCategory
import com.heartline.shared.bp.BpEstimator
import com.heartline.shared.bp.BpSafety
import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.HrContext
import com.heartline.shared.hr.VitalAlert
import com.heartline.shared.model.EcgResult
import com.heartline.shared.model.Metric
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.Temperature
import com.heartline.shared.profile.StressIndex
import com.heartline.shared.profile.StressLevel
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A null end follows the local day, including after midnight and state restoration. */
internal data class DateFilter(val days: Int, val end: LocalDate? = null, val firstMinute: Int = 0, val lastMinute: Int = 1440) : java.io.Serializable {
    fun period(today: Period) = Period(end ?: today.end, days, today.zone, firstMinute, lastMinute)

    fun clearDate() = copy(end = null)

    companion object {
        val recentHistory = DateFilter(30)
    }
}

/** Half-open local-day bounds, including on 23/25-hour days. */
internal data class Period(val end: LocalDate, val days: Int, val zone: ZoneId, val firstMinute: Int = 0, val lastMinute: Int = 1440) {
    val start: LocalDate = end.minusDays(days - 1L)
    val from = start.atStartOfDay().plusMinutes(firstMinute.toLong()).atZone(zone).toInstant().toEpochMilli()
    val until = end.atStartOfDay().plusMinutes(lastMinute.toLong()).atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
    val previous get() = copy(end = start.minusDays(1))
    val dates get() = List(days) { start.plusDays(it.toLong()) }

    fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    fun label(): String = if (days == 1) end.displayDate() + hourLabel(firstMinute, lastMinute) else "${start.displayDate()} – ${end.displayDate()}"
}

internal fun LocalDate.displayDate(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

internal fun displayTime(at: Long, zone: ZoneId): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zone).format(Instant.ofEpochMilli(at))

internal fun displayInstant(at: Long, zone: ZoneId): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(zone).format(Instant.ofEpochMilli(at)) +
        " (${zone.id} ${zone.rules.getOffset(Instant.ofEpochMilli(at))})"

internal data class Timeline(
    val records: List<StoredRecord> = emptyList(),
    val minutes: List<HrMinuteEntity> = emptyList(),
    val oxygen: List<Spo2SampleEntity> = emptyList(),
    val temperatures: List<TempSampleEntity> = emptyList(),
    val stress: List<StressSampleEntity> = emptyList(),
) {
    fun inPeriod(period: Period) = Timeline(
        records.filter { it.entity.startedAtMs in period.from until period.until },
        minutes.filter { it.minuteStartMs in period.from until period.until },
        oxygen.filter { it.tsMs in period.from until period.until },
        temperatures.filter { it.tsMs in period.from until period.until },
        stress.filter { it.tsMs in period.from until period.until },
    )
}

internal fun timeline(records: RecordRepository, heart: HeartDao, from: Long, until: Long) = combine(
    records.observeRange(from, until),
    heart.minutes(from, until),
    heart.oxygenBetween(from, until),
    heart.temperaturesBetween(from, until),
    heart.stressBetween(from, until),
    ::Timeline,
)

internal enum class Source(val label: Int) {
    ALL(R.string.timeline_sources), MANUAL(R.string.timeline_manual), AUTOMATIC(R.string.timeline_auto)
}

internal enum class ResultFilter(val label: Int) {
    ALL(R.string.timeline_results),
    UNCERTAIN(R.string.timeline_uncertain),
    CONFIRMED(R.string.timeline_confirmed),
    SINUS(R.string.ecg_result_sinus),
    AFIB(R.string.ecg_result_afib),
    OTHER_ECG(R.string.timeline_other_ecg);

    fun accepts(s: RecordSummary): Boolean = when (this) {
        ALL -> true
        UNCERTAIN -> s.uncertain()
        CONFIRMED -> s is RecordSummary.BloodPressure && s.confirmed
        SINUS -> s is RecordSummary.Ecg && s.result == EcgResult.SINUS_RHYTHM
        AFIB -> s is RecordSummary.Ecg && s.result == EcgResult.AFIB_SIGNS
        OTHER_ECG -> s is RecordSummary.Ecg && s.result != EcgResult.SINUS_RHYTHM && s.result != EcgResult.AFIB_SIGNS
    }
}

internal fun RecordSummary.BloodPressure.wide(): Boolean =
    rangeOnly || (uncertainty ?: 0) > BpEstimator.RANGE_ONLY_SD

private fun RecordSummary.uncertain() = when (this) {
    is RecordSummary.Ecg -> result == null || result == EcgResult.INCONCLUSIVE || result == EcgResult.POOR_RECORDING
    is RecordSummary.Spo2 -> lowConfidence
    is RecordSummary.BloodPressure -> wide() || beyondCalibration
    else -> false
}

internal enum class EventCategory(val label: Int) {
    ALL(R.string.events_all), READINGS(R.string.events_readings), MONITORING(R.string.events_monitoring),
    CALIBRATION(R.string.bp_calibration_title), COMPARISONS(R.string.bp_accuracy_title), STANDING(R.string.timeline_stand_probe),
    UNREAD(R.string.inbox_unread), EMERGENCY(R.string.help_history);

    fun matches(entry: TimelineEntry) = when (this) {
        ALL -> true
        READINGS -> entry.record != null || entry.automatic.isNotEmpty()
        MONITORING -> entry.attempts.isNotEmpty()
        CALIBRATION -> entry.calibration
        COMPARISONS -> entry.cuff != null
        STANDING -> entry.standProbe != null
        UNREAD -> entry.alert?.read == false
        EMERGENCY -> false
    }
}

internal data class HistoryFilter(
    val metric: Metric?,
    val source: Source,
    val result: ResultFilter,
    val alertsOnly: Boolean = false,
    val category: EventCategory = EventCategory.ALL,
) : java.io.Serializable {
    fun supports(category: EventCategory) = metric == null || when (category) {
        EventCategory.CALIBRATION, EventCategory.COMPARISONS -> metric == Metric.BLOOD_PRESSURE
        EventCategory.EMERGENCY -> false
        EventCategory.STANDING -> metric == Metric.HEART_RATE
        EventCategory.MONITORING -> metric == Metric.SPO2
        else -> true
    }

    fun supports(result: ResultFilter) = when (result) {
        ResultFilter.ALL -> true
        ResultFilter.UNCERTAIN -> metric == null || metric == Metric.SPO2 ||
            (source != Source.AUTOMATIC && (metric == Metric.BLOOD_PRESSURE || metric == Metric.ECG))
        ResultFilter.CONFIRMED -> source != Source.AUTOMATIC && (metric == null || metric == Metric.BLOOD_PRESSURE)
        else -> source != Source.AUTOMATIC && (metric == null || metric == Metric.ECG)
    }

    fun compatible() = copy(
        category = if (supports(category)) category else EventCategory.ALL,
        result = if (supports(result)) result else ResultFilter.ALL,
    )
}

internal val AlertEntity.metric: Metric
    get() = when {
        bpRecordId != null -> Metric.BLOOD_PRESSURE
        vital == VitalAlert.SPO2_LOW || vital == VitalAlert.SPO2_NIGHTS -> Metric.SPO2
        vital == VitalAlert.STRESS -> Metric.STRESS
        vital == VitalAlert.TEMPERATURE || vital == VitalAlert.COMBINED -> Metric.SKIN_TEMPERATURE
        kind == AlertKind.IRREGULAR_RHYTHM -> Metric.ECG
        else -> Metric.HEART_RATE
    }

internal fun Map<LocalDate, List<TimelineEntry>>.withEvents(
    period: Period,
    filter: HistoryFilter,
    alerts: List<AlertEntity>,
    attempts: List<Spo2AttemptEntity>,
    probes: List<StandProbeEntity> = emptyList(),
    validations: List<BpValidationEntity> = emptyList(),
    calibrations: List<Long> = emptyList(),
): Map<LocalDate, List<TimelineEntry>> {
    val items = if (filter.alertsOnly) mutableListOf() else values.flatten().toMutableList()
    if (filter.source != Source.MANUAL && filter.result == ResultFilter.ALL) {
        for (alert in alerts) {
            val metric = alert.metric
            val matchesHeart = filter.metric == Metric.HEART_RATE &&
                (metric == Metric.ECG || alert.vital == VitalAlert.COMBINED)
            if (filter.metric == null || filter.metric == metric || matchesHeart) {
                items.add(TimelineEntry(metric, alert.atMs, alert = alert))
            }
        }
        if (!filter.alertsOnly && (filter.metric == null || filter.metric == Metric.SPO2)) {
            attempts.groupBy { period.date(it.tsMs) }.forEach { (day, checks) ->
                items.add(TimelineEntry(Metric.SPO2, day.atStartOfDay(period.zone).toInstant().toEpochMilli(), attempts = checks.sortedByDescending { it.tsMs }))
            }
        }
    }
    if (!filter.alertsOnly && filter.result == ResultFilter.ALL) {
        if (filter.source != Source.MANUAL && (filter.metric == null || filter.metric == Metric.HEART_RATE)) {
            probes.mapTo(items) { TimelineEntry(Metric.HEART_RATE, it.startMs, standProbe = it) }
        }
        if (filter.source != Source.AUTOMATIC && (filter.metric == null || filter.metric == Metric.BLOOD_PRESSURE)) {
            validations.mapTo(items) { TimelineEntry(Metric.BLOOD_PRESSURE, it.atMs, cuff = it) }
            calibrations.distinct().mapTo(items) { TimelineEntry(Metric.BLOOD_PRESSURE, it, calibration = true) }
        }
    }
    return items.filter(filter.category::matches).sortedByDescending { it.at }
        .groupBy { period.date(it.at) }
        .mapValues { (_, rows) -> rows.sortedBy { it.attempts.isNotEmpty() } }
}

internal data class TimelineEntry(
    val metric: Metric,
    val at: Long,
    val record: StoredRecord? = null,
    val automatic: List<Automatic> = emptyList(),
    val alert: AlertEntity? = null,
    val attempts: List<Spo2AttemptEntity> = emptyList(),
    val standProbe: StandProbeEntity? = null,
    val cuff: BpValidationEntity? = null,
    val calibration: Boolean = false,
) {
    val key: String get() = when {
        record != null -> "record-${record.id}"
        alert != null -> "alert-${alert.id}"
        attempts.isNotEmpty() -> "activity-$at"
        standProbe != null -> "stand-probe-$at"
        cuff != null -> "comparison-${cuff.id}"
        calibration -> "calibration-$at"
        else -> "auto-$metric-$at"
    }
}

internal data class Automatic(
    val at: Long,
    val context: HrContext,
    val value: Number?,
    val hrv: Double? = null,
    val lowConfidence: Boolean = false,
    val range: IntRange? = null,
    val pulse: Int? = null,
    val ambient: Float? = null,
) {
    fun describe(res: Resources, metric: Metric, fahrenheit: Boolean) = buildList {
        val label = when (context) {
            HrContext.REST -> R.string.hr_context_rest
            HrContext.ACTIVE -> R.string.hr_context_active
            HrContext.EXERCISE -> R.string.hr_context_exercise
            HrContext.SLEEP -> R.string.hr_context_sleep
        }
        add(res.getString(label))
        when (metric) {
            Metric.HEART_RATE -> add("$value bpm (${range?.first}–${range?.last})")
            Metric.SPO2 -> add("$value%")
            Metric.SKIN_TEMPERATURE -> {
                add(Temperature.format(requireNotNull(value).toDouble(), fahrenheit))
                ambient?.let { add(res.getString(R.string.timeline_ambient, Temperature.format(it.toDouble(), fahrenheit))) }
            }
            Metric.STRESS -> value?.let { add("$it/100") }
            else -> Unit
        }
        pulse?.let { add("$it bpm") }
        hrv?.let { add("HRV ${it.toInt()} ms") }
        if (lowConfidence) add(res.getString(R.string.timeline_uncertain))
    }.joinToString(" · ")
}

/** Collapse passive samples per day, retaining every sample for expansion. */
internal fun Timeline.history(period: Period, filter: HistoryFilter): Map<LocalDate, List<TimelineEntry>> {
    val items = mutableListOf<TimelineEntry>()
    if (filter.source != Source.AUTOMATIC) {
        for (r in records) {
            val metric = r.entity.kind.metric
            if ((filter.metric == null || filter.metric == metric) && filter.result.accepts(r.summary)) {
                items.add(TimelineEntry(metric, r.entity.startedAtMs, r))
            }
        }
    }
    fun <T> add(metric: Metric, samples: List<T>, map: (T) -> Automatic) {
        if (filter.source == Source.MANUAL || filter.metric != null && filter.metric != metric) return
        if (filter.result != ResultFilter.ALL && !(metric == Metric.SPO2 && filter.result == ResultFilter.UNCERTAIN)) return
        samples.asSequence().map(map)
            .filter { filter.result == ResultFilter.ALL || it.lowConfidence }
            .groupBy { period.date(it.at) }.values.forEach { raw ->
                val entries = raw.sortedByDescending { it.at }
                items.add(TimelineEntry(metric, entries.first().at, automatic = entries))
            }
    }
    add(Metric.HEART_RATE, minutes) {
        Automatic(it.minuteStartMs, it.activity, it.avgBpm, it.rmssdMs, range = it.minBpm..it.maxBpm)
    }
    add(Metric.SPO2, oxygen) { Automatic(it.tsMs, it.context, it.percent, lowConfidence = it.lowConfidence) }
    add(Metric.SKIN_TEMPERATURE, temperatures) { Automatic(it.tsMs, it.context, it.skinC, ambient = it.ambientC) }
    add(Metric.STRESS, stress) { Automatic(it.tsMs, it.context, it.score, it.rmssdMs, pulse = it.bpm) }
    return items.sortedByDescending { it.at }.groupBy { period.date(it.at) }
}

internal fun RecordSummary.Ecg.bpm() = averageBpm ?: metrics?.averageBpm

internal fun RecordSummary.displayValue(res: Resources, fahrenheit: Boolean): String = when (this) {
    is RecordSummary.Ecg -> listOfNotNull(res.getString((result ?: EcgResult.INCONCLUSIVE).label), bpm()?.let { "$it bpm" }).joinToString(" · ")
    is RecordSummary.BloodPressure -> "$systolic/$diastolic mmHg" + (uncertainty?.let { " · ±$it" } ?: "")
    is RecordSummary.HeartRate -> "$bpm bpm"
    is RecordSummary.Spo2 -> "$percent%"
    is RecordSummary.SkinTemperature -> Temperature.format(skinCelsius.toDouble(), fahrenheit)
    is RecordSummary.Stress -> "$score/100"
    is RecordSummary.BodyComposition -> res.getString(R.string.timeline_fat, bodyFatPercent)
}

internal fun RecordSummary.badge(res: Resources): String? = when {
    this is RecordSummary.BodyComposition && com.heartline.shared.body.BodyCompositionCheck.unreliable(this) -> res.getString(R.string.timeline_uncertain)
    this is RecordSummary.BloodPressure && safety != BpSafety.NONE -> res.getString(if (safety == BpSafety.LOW) R.string.result_low else R.string.result_high)
    uncertain() -> res.getString(R.string.timeline_uncertain)
    this is RecordSummary.BloodPressure && confirmed -> res.getString(R.string.bp_confirmed)
    else -> null
}

internal fun RecordSummary.details(
    res: Resources,
    fahrenheit: Boolean,
    validation: BpValidationEntity? = null,
): List<String> = buildList {
    fun line(id: Int, vararg args: Any) = add(res.getString(id, *args))
    when (val s = this@details) {
        is RecordSummary.Ecg -> {
            add(interpretEcg(s.result, s.metrics, s.bpm()).analysis(res, s.metrics).joinToString(". "))
            s.metrics?.let { line(R.string.timeline_quality, it.usablePercent) }
            if (s.symptoms.isNotEmpty()) add(s.symptoms.joinToString { res.getString(it.label) })
        }
        is RecordSummary.BloodPressure -> {
            when (s.safety) {
                BpSafety.VERY_HIGH -> line(R.string.bp_safety_high)
                BpSafety.LOW -> line(R.string.bp_safety_low)
                BpSafety.NONE -> Unit
            }
            if (s.confirmed) line(R.string.bp_confirmed)
            if (s.beyondCalibration) line(R.string.bp_beyond_calibration)
            if (s.wide()) line(R.string.bp_wide_range) else if (s.safety == BpSafety.NONE && !s.beyondCalibration) line(BpCategory.of(s.systolic, s.diastolic).label)
            line(if (s.uncertainty == null) R.string.timeline_bp_missing else R.string.timeline_bp_estimate)
            s.pulse?.let { line(R.string.measure_bp_pulse, it) }
            if (s.watchSystolic != null && s.watchDiastolic != null) {
                line(R.string.bp_refined_note, requireNotNull(s.watchSystolic), requireNotNull(s.watchDiastolic))
            }
            validation?.let { line(R.string.timeline_validation, it.cuffSystolic, it.cuffDiastolic) }
        }
        is RecordSummary.Spo2 -> {
            if (s.lowConfidence) line(R.string.measure_spo2_low_confidence)
            s.heartRate?.let { line(R.string.measure_bp_pulse, it) }
        }
        is RecordSummary.HeartRate -> {
            line(R.string.measure_hr_range, s.minBpm, s.maxBpm)
            line(R.string.timeline_samples, s.samples)
        }
        is RecordSummary.SkinTemperature -> {
            s.ambientCelsius?.let { line(R.string.timeline_ambient, Temperature.format(it.toDouble(), fahrenheit)) }
            line(R.string.timeline_skin_note)
        }
        is RecordSummary.Stress -> {
            val level = when (StressIndex.level(s.score)) {
                StressLevel.LOW -> R.string.widget_stress_low
                StressLevel.MEDIUM -> R.string.widget_stress_medium
                StressLevel.HIGH -> R.string.widget_stress_high
            }
            line(level)
            s.rmssdMs?.let { add("HRV (RMSSD) ${it.toInt()} ms") }
            s.skinConductanceMicroSiemens?.let { line(R.string.timeline_eda, it) }
        }
        is RecordSummary.BodyComposition -> {
            if (com.heartline.shared.body.BodyCompositionCheck.unreliable(s)) line(R.string.body_unreliable)
            val r = com.heartline.shared.body.BodyComposition.report(s, null, null)
            fun value(id: Int, number: Float?) {
                number?.takeIf { it.isFinite() }?.let { line(id, "%.1f".format(it)) }
            }
            value(R.string.timeline_weight, r.weightKg)
            value(R.string.timeline_height, r.heightCm)
            value(R.string.body_bmi_value, r.bmi)
            value(R.string.timeline_mass, r.fatMassKg)
            value(R.string.timeline_muscle, r.skeletalMuscleKg)
            value(R.string.timeline_muscle_percent, r.skeletalMusclePercent)
            value(R.string.timeline_water, r.bodyWaterKg)
            value(R.string.body_water_value, r.bodyWaterPercent)
            s.bmrKcal?.let { line(R.string.timeline_bmr, "%,d".format(it)) }
            value(R.string.timeline_lean, r.fatFreeMassKg)
            value(R.string.timeline_lean_percent, s.fatFreePercent ?: (100f - s.bodyFatPercent).takeIf { r.reliable })
            value(R.string.timeline_impedance, r.impedanceOhm)
            r.phaseAngleDeg?.let { line(R.string.timeline_phase, it) }
        }
    }
}

internal data class ReportInputs(
    val timeline: Timeline,
    val attempts: List<Spo2AttemptEntity> = emptyList(),
    val cuff: List<BpValidationEntity> = emptyList(),
    val calibrationValid: Boolean? = null,
)

internal fun clockLabel(min: Int) = "%02d:%02d".format(java.util.Locale.ROOT, min / 60, min % 60)

internal fun hourLabel(start: Int, end: Int) = if (start == 0 && end == 1440) "" else " · "+clockLabel(start)+"–"+clockLabel(end)

internal fun parseMinute(value: String): Int? =
    when {
        value == "24:00" -> 1440
        value.length != 5 -> null
        else -> runCatching { java.time.LocalTime.parse(value).toSecondOfDay() / 60 }.getOrNull()
    }
