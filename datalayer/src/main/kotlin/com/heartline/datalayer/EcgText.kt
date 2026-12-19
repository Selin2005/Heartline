// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.datalayer

import android.content.res.Resources
import com.heartline.shared.model.EcgNote
import com.heartline.shared.model.EcgPoorReason
import com.heartline.shared.model.EcgResult
import com.heartline.shared.model.MeasurementQuality
import com.heartline.shared.model.ResultInterpretation

fun ResultInterpretation.headline() = when (finding) {
    EcgNote.NONE -> null
    EcgNote.EXTRA_BEATS -> R.string.finding_extra_beats
    EcgNote.FREQUENT_EXTRA_BEATS -> R.string.finding_frequent_extra_beats
    EcgNote.IRREGULAR_PATTERN -> R.string.finding_irregular_pattern
    EcgNote.NO_CLEAR_P_WAVE -> R.string.finding_no_clear_p_wave
    EcgNote.RATE_ABOVE_150 -> R.string.finding_rate_above_150
    EcgNote.FAST_REGULAR -> R.string.finding_fast_regular
    EcgNote.PAUSES -> R.string.finding_pauses
    EcgNote.NOISY_RHYTHM -> R.string.finding_noisy_rhythm
    EcgNote.EXTRA_BEATS_UPPER -> R.string.finding_extra_beats_upper
    EcgNote.EXTRA_BEATS_LOWER -> R.string.finding_extra_beats_lower
    EcgNote.EXTRA_BEATS_BOTH -> R.string.finding_extra_beats_both
    EcgNote.SINUS_FAST -> R.string.finding_sinus_fast
    EcgNote.SINUS_SLOW -> R.string.finding_sinus_slow
}

fun ResultInterpretation.meaning(res: Resources, fallback: String): String {
    val id = when (poorReason) {
        EcgPoorReason.TOO_SHORT -> R.string.contact_too_short
        EcgPoorReason.LEAD_OFF -> R.string.contact_lead_off
        EcgPoorReason.MOTION -> R.string.contact_motion
        EcgPoorReason.MUSCLE_NOISE -> R.string.contact_muscle_noise
        EcgPoorReason.LOW_AMPLITUDE -> R.string.contact_low_amplitude
        EcgPoorReason.TOO_FEW_BEATS -> R.string.contact_too_few_beats
        EcgPoorReason.NONE -> when (finding) {
            EcgNote.NONE -> if (classification == EcgResult.INCONCLUSIVE) R.string.unknown_rhythm else null
            EcgNote.EXTRA_BEATS -> R.string.meaning_extra_beats
            EcgNote.FREQUENT_EXTRA_BEATS -> R.string.meaning_frequent_extra_beats
            EcgNote.IRREGULAR_PATTERN -> R.string.meaning_irregular_pattern
            EcgNote.NO_CLEAR_P_WAVE -> R.string.meaning_no_clear_p_wave
            EcgNote.RATE_ABOVE_150 -> R.string.meaning_rate_above_150
            EcgNote.FAST_REGULAR -> R.string.meaning_fast_regular
            EcgNote.PAUSES -> R.string.meaning_pauses
            EcgNote.NOISY_RHYTHM -> R.string.meaning_noisy_rhythm
            EcgNote.EXTRA_BEATS_UPPER -> R.string.meaning_extra_beats_upper
            EcgNote.EXTRA_BEATS_LOWER -> R.string.meaning_extra_beats_lower
            EcgNote.EXTRA_BEATS_BOTH -> R.string.meaning_extra_beats_both
            EcgNote.SINUS_FAST -> R.string.meaning_sinus_fast
            EcgNote.SINUS_SLOW -> R.string.meaning_sinus_slow
        }
    }
    return listOfNotNull(
        id?.let(res::getString) ?: fallback,
        if (rateLimited) res.getString(R.string.limit_fast) else null,
        if (prolongedPr) res.getString(R.string.ecg_pr_notice) else null,
    ).joinToString(" ")
}

fun ResultInterpretation.advice(): Int? = when {
    quality == MeasurementQuality.INVALID && poorReason != EcgPoorReason.NONE -> null
    quality == MeasurementQuality.INVALID || quality == MeasurementQuality.LIMITED -> R.string.ecg_noise_advice
    finding in listOf(EcgNote.SINUS_FAST, EcgNote.SINUS_SLOW, EcgNote.FAST_REGULAR, EcgNote.RATE_ABOVE_150) ||
        classification in listOf(EcgResult.HIGH_HEART_RATE, EcgResult.LOW_HEART_RATE) -> R.string.ecg_rate_advice
    classification == EcgResult.SINUS_RHYTHM && finding == EcgNote.NONE && !prolongedPr && !disagreement -> null
    else -> R.string.ecg_review_advice
}
