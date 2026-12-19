// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import com.heartline.phone.data.DemoData
import com.heartline.shared.body.BodyComposition
import com.heartline.shared.model.EcgNote
import com.heartline.shared.model.EcgPoorReason
import com.heartline.shared.model.EcgResult
import com.heartline.shared.model.MeasurementQuality
import com.heartline.shared.model.TrendPoint
import com.heartline.shared.model.interpretEcg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultInterpretationTest {
    private val fast = requireNotNull(SampleData.fastEcg.metrics)
    private val result = EcgResult.INCONCLUSIVE

    @Test fun classificationLimitNeedsEvidence() {
        for (rate in listOf(100, 101, 104, 120, 121)) {
            val interpretation = interpretEcg(result, fast, rate)
            assertEquals(rate in 101..120, interpretation.rateLimited)
            assertEquals(result, interpretation.classification)
        }
        assertFalse(interpretEcg(result, fast.copy(algorithm = 2)).rateLimited)
        assertFalse(interpretEcg(result, fast.copy(note = EcgNote.NONE)).rateLimited)
        assertEquals(MeasurementQuality.UNKNOWN, interpretEcg(result, null).quality)
        assertTrue(interpretEcg(result, fast.copy(secondOpinion = EcgResult.AFIB_SIGNS)).disagreement)
    }

    @Test fun signalFailuresOverrideFindings() {
        EcgNote.entries.forEach { note ->
            assertEquals(note, interpretEcg(result, fast.copy(note = note)).finding)
            EcgPoorReason.entries.filterNot { it == EcgPoorReason.NONE }.forEach { reason ->
                val failed = interpretEcg(result, fast.copy(note = note, poorReason = reason, longPr = true))
                assertEquals(MeasurementQuality.INVALID, failed.quality)
                assertFalse(failed.prolongedPr)
                assertEquals(EcgNote.NONE, failed.finding)
                assertFalse(failed.rateLimited)
            }
        }
    }

    @Test fun bodyRangesNeedContextAndReliableInput() {
        val sample = DemoData.demoBody(0)
        val report = BodyComposition.report(sample, null, null)
        assertTrue(report.reliable)
        assertFalse(report.hasReference)
        val floor = sample.copy(weightKg = 30f, bodyFatPercent = 6.7f, bodyFatMassKg = 2f)
        assertFalse(BodyComposition.report(floor, null, null).reliable)
        assertFalse(BodyComposition.report(sample.copy(bodyFatPercent = Float.NaN), null, null).reliable)
    }

    @Test fun spacingUsesElapsedTimeAndInvalidDataIsSkipped() {
        val p = TrendPoint(25, 117f, "mmHg", lower = 72f)
        assertEquals(0.25f, p.position(0, 100))
        assertEquals(0.5f, p.position(25, 25))
        assertFalse(p.copy(lower = Float.NaN).usable)
        assertFalse(p.copy(value = null).usable)
        assertFalse(p.copy(quality = MeasurementQuality.LIMITED).usable)
    }
}
