// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import com.heartline.phone.ui.history.ExportSnapshot
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.GuidanceReason
import com.heartline.shared.model.guidance
import com.heartline.phone.data.AlertEntity
import com.heartline.phone.data.Spo2AttemptEntity
import com.heartline.phone.ui.history.HistoryFilter
import com.heartline.phone.ui.history.Period
import com.heartline.phone.ui.history.ResultFilter
import com.heartline.phone.ui.history.Source
import com.heartline.phone.ui.history.Timeline
import com.heartline.phone.ui.history.history
import com.heartline.phone.ui.history.withEvents
import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.VitalAlert
import com.heartline.shared.model.Metric
import com.heartline.shared.vitals.Spo2Outcome
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HistoryEventsTest {
    @Test
    fun filtersKeepReadAndUnreadNotificationsWithinTheirMetrics() {
        val period = Period(LocalDate.of(2026, 12, 19), 1, ZoneOffset.UTC)
        val rhythm = AlertEntity("rhythm", AlertKind.IRREGULAR_RHYTHM, period.from + 1, 80, 5, read = true)
        val oxygen = rhythm.copy(id = "oxygen", atMs = period.from + 3, vital = VitalAlert.SPO2_LOW, read = false)
        val attempt = Spo2AttemptEntity(period.from + 2, Spo2Outcome.MOVING, null, null)
        val default = HistoryFilter(null, Source.ALL, ResultFilter.ALL)

        fun rows(filter: HistoryFilter) = Timeline().history(period, filter)
            .withEvents(period, filter, listOf(rhythm, oxygen), listOf(attempt))
            .values.flatten().map { it.key }

        assertEquals(listOf("alert-oxygen", "alert-rhythm", "activity-${period.from}"), rows(default))
        assertEquals(listOf("alert-rhythm"), rows(default.copy(metric = Metric.HEART_RATE)))
        assertEquals(listOf("alert-rhythm"), rows(default.copy(metric = Metric.ECG)))
        assertEquals(listOf("alert-oxygen"), rows(default.copy(metric = Metric.SPO2, alertsOnly = true)))
        assertEquals(emptyList<String>(), rows(default.copy(source = Source.MANUAL)))
    }

    @Test
    fun retriesStayInTheirLocalDayAndAreSelectableAsOneGroup() {
        val period = Period(LocalDate.of(2026, 12, 19), 2, ZoneOffset.UTC)
        val filter = HistoryFilter(null, Source.ALL, ResultFilter.ALL)
        val checks = List(120) { Spo2AttemptEntity(period.from + it, Spo2Outcome.MOVING, null, null) }
        val last = checks.last().copy(tsMs = period.until - 1)
        val rows = Timeline().history(period, filter)
            .withEvents(period, filter, emptyList(), checks + last).values.flatten()
        assertEquals(2, rows.size)
        assertEquals(checks.reversed(), rows.last().attempts)
        val snapshot = ExportSnapshot(period, rows, false)
        assertEquals(listOf(last), snapshot.excluding(setOf(rows.last().key)).rows.single().attempts)
        assertEquals(2, snapshot.rows.size)
    }

    @Test
    fun uncertainSignalTakesPriorityAndNormalReadingsNeedNoGuidance() {
        assertEquals(null, guidance(RecordSummary.Spo2(98, 65, false)))
        assertEquals(GuidanceReason.OXYGEN_SIGNAL, guidance(RecordSummary.Spo2(81, 65, true)))
        assertEquals(GuidanceReason.OXYGEN_LOW, guidance(RecordSummary.Spo2(81, 65, false)))
        assertEquals(null, guidance(RecordSummary.Stress(15, null)))
        assertEquals(GuidanceReason.STRESS, guidance(RecordSummary.Stress(98, null)))
        assertEquals(null, guidance(RecordSummary.HeartRate(71, 65, 75, 12)))
        assertEquals(GuidanceReason.PULSE_CONTEXT, guidance(RecordSummary.HeartRate(180, 175, 188, 12)))
    }
}
