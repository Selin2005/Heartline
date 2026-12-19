// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.model

enum class MeasurementQuality { USABLE, LIMITED, INVALID, UNKNOWN }

data class ResultInterpretation(
    val classification: EcgResult,
    val finding: EcgNote,
    val quality: MeasurementQuality,
    val poorReason: EcgPoorReason,
    val rateLimited: Boolean,
    val prolongedPr: Boolean,
    val disagreement: Boolean
)

/** Presentation only. Never infer a rhythm from the rate or replace a stored classification. */
fun interpretEcg(result: EcgResult?, metrics: EcgMetrics?, bpm: Int? = metrics?.averageBpm): ResultInterpretation {
    val classification = result ?: EcgResult.INCONCLUSIVE
    val reason = metrics?.poorReason ?: EcgPoorReason.NONE
    val quality = when {
        classification == EcgResult.POOR_RECORDING || reason != EcgPoorReason.NONE -> MeasurementQuality.INVALID
        metrics == null -> MeasurementQuality.UNKNOWN
        metrics.note == EcgNote.NOISY_RHYTHM -> MeasurementQuality.LIMITED
        else -> MeasurementQuality.USABLE
    }
    val note = metrics?.note?.takeUnless { quality == MeasurementQuality.INVALID } ?: EcgNote.NONE
    return ResultInterpretation(
        classification,
        note,
        quality,
        reason,
        result == EcgResult.INCONCLUSIVE &&
            note == EcgNote.SINUS_FAST &&
            metrics != null &&
            metrics.algorithm >= 3 &&
            bpm != null &&
            bpm in 101..120,
        metrics?.longPr == true && quality == MeasurementQuality.USABLE,
        result != null && metrics?.secondOpinion != null && metrics.secondOpinion != result
    )
}
