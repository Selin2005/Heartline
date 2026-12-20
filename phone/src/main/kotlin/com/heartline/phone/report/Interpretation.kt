// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.report

import android.content.res.Resources
import com.heartline.phone.R
import com.heartline.phone.ui.components.label
import com.heartline.shared.model.EcgResult
import com.heartline.shared.model.EcgMetrics
import com.heartline.shared.model.MeasurementQuality
import com.heartline.datalayer.advice
import com.heartline.datalayer.meaning
import com.heartline.phone.ui.components.explanation
import com.heartline.phone.ui.model.EcgRecordUi
import com.heartline.shared.model.ResultInterpretation
import com.heartline.shared.model.interpretEcg

internal val EcgRecordUi.detailMetrics get() = displayMetrics?.let { metrics ->
    val interpreted = interpretation
    metrics.copy(note = interpreted.finding, longPr = interpreted.prolongedPr)
}

internal val EcgRecordUi.interpretation get() = interpretEcg(result, displayMetrics, summaryBpm)

internal fun ResultInterpretation.explain(res: Resources, includeOpinion: Boolean = true) = listOfNotNull(
    meaning(res, res.getString(classification.explanation)),
    advice()?.let(res::getString),
    if (includeOpinion && disagreement) res.getString(com.heartline.datalayer.R.string.ecg_disagreement) else null,
).joinToString(" ")

internal fun ResultInterpretation.analysis(res: Resources, metrics: EcgMetrics?): List<String> {
    val phone = metrics?.secondOpinion
    val score = metrics?.secondOpinionAfProbability?.takeIf {
        phone != null && phone != EcgResult.POOR_RECORDING && quality == MeasurementQuality.USABLE && it in 0.0..1.0
    }
    val assessment = phone?.let { res.getString(it.label) } ?: res.getString(R.string.analysis_missing)
    val comparison = when {
        disagreement -> res.getString(com.heartline.datalayer.R.string.ecg_disagreement)
        phone == classification && quality == MeasurementQuality.USABLE -> res.getString(R.string.analysis_agree)
        else -> null
    }
    return listOf(
        res.getString(R.string.analysis_watch, res.getString(classification.label)),
        res.getString(R.string.analysis_phone, assessment) + (score?.let {
            " · " + res.getString(R.string.analysis_score, java.text.NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }.format(it))
        } ?: ""),
        listOfNotNull(comparison, explain(res, includeOpinion = false)).joinToString(" "),
    )
}
