// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.report

import android.content.Context
import com.heartline.phone.R
import com.heartline.phone.report.interpretation
import com.heartline.phone.report.analysis
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.model.EcgRecordUi
import com.heartline.shared.design.Palette
import com.heartline.shared.model.Severity
import com.heartline.shared.profile.UserProfile
import java.io.File

/** Builds and exports the localised ECG report for a record. */
class EcgReportBuilder(private val context: Context, private val exporter: EcgPdfExporter = EcgPdfExporter(context)) {
    /** [name] is the name to print (the user's choice in Settings, or null); [profile] adds the age. */
    fun data(record: EcgRecordUi, profile: UserProfile? = null, name: String? = null): EcgReportData {
        val symptoms = record.symptoms.joinToString { context.getString(it.label) }.ifEmpty { context.getString(R.string.ecg_no_symptoms) }
        return EcgReportData(
            title = context.getString(R.string.report_title),
            result = context.getString(record.result.label),
            resultColor = when (record.result.severity) {
                Severity.NORMAL -> Palette.Light.STATUS_NORMAL
                Severity.WARN -> Palette.Light.STATUS_WARN
                Severity.ALERT -> Palette.Light.STATUS_ALERT
                Severity.NEUTRAL -> Palette.Light.ON_SURFACE_VARIANT
            }.toInt(),
            recordedAt = listOfNotNull(patient(profile, name), record.reportTime).joinToString(" · "),
            details = listOf(
                context.getString(R.string.ecg_avg_hr) to (record.summaryBpm?.let { context.getString(R.string.ecg_bpm_value, it) } ?: "–"),
                context.getString(R.string.ecg_duration) to "${record.durationSec} ${context.getString(R.string.unit_seconds)}",
                context.getString(R.string.ecg_symptoms) to symptoms,
            ),
            explanation = record.interpretation.analysis(context.resources, record.metrics).joinToString(". "),
            disclaimer = context.getString(R.string.not_a_diagnosis),
            footer = context.getString(R.string.report_footer, record.sampleRateHz),
            samples = record.samples?.takeIf { record.sampleRateHz > 0 } ?: FloatArray(0),
            waveNote = record.waveNote?.let { context.getString(it) },
            sampleRateHz = record.sampleRateHz,
            recordingDetails = record.detailMetrics?.let { EcgDetailRows.rows(context.resources, it.copy(secondOpinion = null)) }.orEmpty(),
            noisySeconds = record.metrics?.noisySeconds.orEmpty(),
        )
    }

    private fun patient(profile: UserProfile?, name: String?): String? {
        val age = profile?.age()?.let { context.resources.getQuantityString(R.plurals.profile_age, it, it) }
        return listOfNotNull(name?.takeIf { it.isNotBlank() }, age).joinToString(", ").ifEmpty { null }
    }

    fun export(record: EcgRecordUi, profile: UserProfile? = null, name: String? = null, fileName: String = "heartline-ecg-${record.id.take(8)}.pdf"): File =
        exporter.export(data(record, profile, name), fileName)

    fun exportImage(record: EcgRecordUi, profile: UserProfile? = null, name: String? = null, fileName: String = "heartline-ecg-${record.id.take(8)}.png"): File =
        exporter.exportImage(data(record, profile, name), fileName)

    fun shareIntent(file: File) = exporter.shareIntent(file, context.getString(R.string.report_title))
}
