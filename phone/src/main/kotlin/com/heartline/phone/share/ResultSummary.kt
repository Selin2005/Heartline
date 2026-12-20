// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.share

import android.content.res.Resources
import com.heartline.shared.hr.HrContext
import com.heartline.shared.bp.BpSafety
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.heartline.phone.R
import com.heartline.phone.report.EcgDetailRows
import com.heartline.phone.report.interpretation
import com.heartline.phone.report.detailMetrics
import com.heartline.phone.report.analysis
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.model.BpHomeUi
import com.heartline.phone.ui.model.EcgRecordUi
import com.heartline.phone.ui.model.HeartRateUi

internal fun reportTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(ms).atZone(zone)
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).format(time) + " " + time.offset.id
}

/**
 * Plain-text summaries sent to an AI assistant: the user's prompt first, then the measured values
 * in a compact, unambiguous form, and a reminder that this is wellness data, not a diagnosis.
 */
object ResultSummary {
    fun prompt(res: Resources, custom: String?) = custom?.takeIf { it.isNotBlank() } ?: res.getString(R.string.ai_default_prompt)

    fun ecg(res: Resources, record: EcgRecordUi, person: String?, prompt: String): String = buildString {
        appendLine(prompt)
        appendLine()
        appendLine(res.getString(R.string.ai_ecg_header))
        person?.let { appendLine(res.getString(R.string.ai_person, it)) }
        appendLine("${res.getString(R.string.ai_result)}: ${res.getString(record.result.label)}")
        appendLine("${res.getString(R.string.ai_recorded)}: ${record.reportTime}")
        record.summaryBpm?.let { appendLine("${res.getString(R.string.ecg_avg_hr)}: $it bpm") }
        record.waveNote?.let { appendLine(res.getString(it)) }
        record.detailMetrics?.let { m -> EcgDetailRows.rows(res, m.copy(secondOpinion = null)).forEach { (k, v) -> appendLine("$k: $v") } }
        if (record.symptoms.isNotEmpty()) appendLine("${res.getString(R.string.ecg_symptoms)}: ${record.symptoms.joinToString { res.getString(it.label) }}")
        appendLine("${res.getString(R.string.ai_about_result)}: ${record.interpretation.analysis(res, record.metrics).joinToString(". ")}")
        appendLine()
        append(res.getString(R.string.ai_disclaimer))
    }

    fun bp(res: Resources, state: BpHomeUi, person: String?, prompt: String): String = buildString {
        appendLine(prompt)
        appendLine()
        appendLine(res.getString(R.string.ai_bp_header))
        person?.let { appendLine(res.getString(R.string.ai_person, it)) }
        val readings = state.readings.take(14)
        appendLine(res.getString(R.string.review_bp_scope, readings.size, ZoneId.systemDefault().id))
        readings.forEach { r ->
            val recorded = if (r.atMs > 0) reportTime(r.atMs) else "${r.date} ${r.time}"
            appendLine("$recorded: ${r.systolic}/${r.diastolic} mmHg${r.uncertainty?.let { " (±$it)" }.orEmpty()}${r.pulse?.let { ", pulse $it bpm" }.orEmpty()}")
            if (r.watchSystolic != null && r.watchDiastolic != null) {
                appendLine(res.getString(R.string.review_bp_refined, r.watchSystolic, r.watchDiastolic))
            }
            if (r.confirmed) appendLine(res.getString(R.string.bp_confirmed))
            if (r.beyondCalibration) appendLine(res.getString(R.string.bp_beyond_calibration))
            if (r.wideRange) appendLine(res.getString(R.string.bp_wide_range))
            when (r.safety) {
                BpSafety.VERY_HIGH -> appendLine(res.getString(R.string.bp_safety_high))
                BpSafety.LOW -> appendLine(res.getString(R.string.bp_safety_low))
                BpSafety.NONE -> Unit
            }
        }
        state.average7?.let { appendLine("${res.getString(R.string.bp_avg7)}: ${it.first}/${it.second} mmHg") }
        state.average30?.let { appendLine("${res.getString(R.string.bp_avg30)}: ${it.first}/${it.second} mmHg") }
        state.accuracy?.let { a ->
            appendLine(res.getString(R.string.ai_bp_accuracy, a.count, a.meanDiffSys, a.sdSys, a.meanDiffDia, a.sdDia))
        }
        appendLine(res.getString(R.string.ai_bp_method))
        appendLine()
        append(res.getString(R.string.ai_disclaimer))
    }

    fun heartRate(
        res: Resources,
        state: HeartRateUi,
        person: String?,
        prompt: String,
        periodDays: Int = 7,
        activity: HrContext? = null,
    ): String = buildString {
        val today = state.today
        val from = today.minusDays(periodDays - 1L)
        val buckets = when (periodDays) {
            1 -> if (activity == null) state.day else state.dayByActivity[activity].orEmpty()
            7 -> state.week
            30 -> state.month
            else -> error("Unsupported range")
        }
        appendLine(prompt)
        appendLine()
        appendLine(res.getString(R.string.review_hr_period, "$from – $today", ZoneId.systemDefault().id))
        person?.let { appendLine(res.getString(R.string.ai_person, it)) }
        if (periodDays == 1 && activity != null) {
            appendLine(res.getString(when (activity) {
                HrContext.REST -> R.string.hr_context_rest
                HrContext.ACTIVE -> R.string.hr_context_active
                HrContext.EXERCISE -> R.string.hr_context_exercise
                HrContext.SLEEP -> R.string.hr_context_sleep
            }))
        }
        if (buckets.isEmpty()) appendLine(res.getString(R.string.review_hr_empty))
        buckets.forEach { b ->
            val label = if (periodDays == 1) {
                val start = java.time.LocalTime.MIDNIGHT.plusMinutes(30L * b.index)
                "$start–${start.plusMinutes(30)}"
            } else {
                from.plusDays(b.index.toLong()).toString()
            }
            appendLine("$label · ${b.min}–${b.max} bpm")
        }
        if (periodDays == 1 && activity == null) {
            state.restingBpm?.let { appendLine("${res.getString(R.string.hr_resting)}: $it bpm") }
            state.hrvTodayMs?.let { appendLine("HRV (RMSSD): $it ms") }
        }
        appendLine()
        append(res.getString(R.string.ai_disclaimer))
    }

    /** The report of rises after getting up, for AI apps: the summary and each rise, no conclusions. */
    fun postural(res: Resources, state: com.heartline.phone.ui.model.PosturalReportUi, person: String?, prompt: String): String = buildString {
        appendLine(prompt)
        appendLine()
        appendLine(res.getString(R.string.postural_report_title_pdf))
        person?.let { appendLine(res.getString(R.string.ai_person, it)) }
        appendLine(res.getString(state.statusText))
        if (!state.available) return@buildString
        appendLine(res.getString(R.string.postural_report_guidance))
        appendLine(res.getString(R.string.review_rise_period))
        appendLine("${res.getString(R.string.postural_before_label)}: ${state.previousDays}")
        appendLine("${res.getString(R.string.postural_rises_label)}: ${state.riseCount}")
        appendLine("${res.getString(R.string.postural_days_label)}: ${res.getString(R.string.postural_days_value, state.days, com.heartline.phone.ui.model.PosturalSummaries.PATTERN_DAYS)}")
        state.medianRiseBpm?.let { appendLine("${res.getString(R.string.postural_report_rise)}: +$it bpm (${state.medianRestBpm} → ${state.medianPeakBpm} bpm)") }
        appendLine(res.getString(R.string.review_rise_list))
        state.chartStart?.let { appendLine("$it – ${it.plusDays(29)} · ${ZoneId.systemDefault().id}") }
        state.rises.forEach { r ->
            val felt = r.symptoms.joinToString { res.getString(it.label) }
            appendLine("${reportTime(r.startMs)}: ${r.restBpm} → ${r.peakBpm} bpm (+${r.riseBpm})" + if (felt.isNotEmpty()) " · $felt" else "")
        }
        appendLine()
        append(res.getString(R.string.ai_disclaimer))
    }
}
