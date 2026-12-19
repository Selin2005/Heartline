// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.report

import android.content.res.Resources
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
