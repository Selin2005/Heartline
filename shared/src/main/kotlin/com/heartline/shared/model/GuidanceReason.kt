// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.model

import com.heartline.shared.bp.BpEstimator
import com.heartline.shared.bp.BpSafety
import com.heartline.shared.hr.HeartBaseline
import com.heartline.shared.hr.HeartHistory
import com.heartline.shared.hr.HeartLimits
import com.heartline.shared.hr.MonitorSettings
import com.heartline.shared.profile.StressIndex
import com.heartline.shared.profile.StressLevel
import com.heartline.shared.vitals.VitalsBaseline
import com.heartline.shared.vitals.VitalsLimits

enum class GuidanceReason { OXYGEN_SIGNAL, OXYGEN_LOW, PULSE_CONTEXT, STRESS, CUFF, BP_SAFETY, ECG_CONTACT, ECG_REVIEW }

/** Advice about one reading. Sustained alerts remain the responsibility of the monitors. */
fun guidance(
    result: RecordSummary,
    settings: MonitorSettings = MonitorSettings(),
    heart: HeartLimits? = null,
    vitals: VitalsLimits? = null
): GuidanceReason? = when (result) {
    is RecordSummary.Spo2 -> {
        val limit = vitals?.takeIf { it.sensitivity == settings.alertSensitivity && !settings.health.lung }?.spo2Low
            ?: VitalsBaseline.spo2Low(settings)
        when {
            result.lowConfidence -> GuidanceReason.OXYGEN_SIGNAL
            result.percent < limit -> GuidanceReason.OXYGEN_LOW
            else -> null
        }
    }
    is RecordSummary.HeartRate -> {
        val limits = heart ?: HeartBaseline.limits(HeartHistory(), 0, settings.alertSensitivity, null, null, settings.health)
        GuidanceReason.PULSE_CONTEXT.takeIf { result.bpm !in limits.low..limits.high }
    }
    is RecordSummary.Stress -> GuidanceReason.STRESS.takeIf { StressIndex.level(result.score) == StressLevel.HIGH }
    is RecordSummary.BloodPressure -> when {
        result.safety != BpSafety.NONE -> GuidanceReason.BP_SAFETY
        result.beyondCalibration || result.rangeOnly || (result.uncertainty ?: 0) > BpEstimator.RANGE_ONLY_SD -> GuidanceReason.CUFF
        else -> null
    }
    is RecordSummary.Ecg -> {
        val interpretation = interpretEcg(result.result, result.metrics, result.averageBpm ?: result.metrics?.averageBpm)
        when {
            interpretation.quality in listOf(MeasurementQuality.INVALID, MeasurementQuality.LIMITED) -> GuidanceReason.ECG_CONTACT
            result.result == EcgResult.SINUS_RHYTHM &&
                interpretation.finding == EcgNote.NONE &&
                !interpretation.prolongedPr &&
                !interpretation.disagreement -> null
            else -> GuidanceReason.ECG_REVIEW
        }
    }
    // A single skin temperature or body composition value cannot establish a trend.
    else -> null
}
