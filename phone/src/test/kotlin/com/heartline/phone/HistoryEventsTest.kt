// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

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

        assertEquals(listOf("alert-oxygen", "oxygen-attempt-${attempt.tsMs}", "alert-rhythm"), rows(default))
        assertEquals(listOf("alert-rhythm"), rows(default.copy(metric = Metric.HEART_RATE)))
        assertEquals(listOf("alert-rhythm"), rows(default.copy(metric = Metric.ECG)))
        assertEquals(listOf("alert-oxygen"), rows(default.copy(metric = Metric.SPO2, alertsOnly = true)))
        assertEquals(emptyList<String>(), rows(default.copy(source = Source.MANUAL)))
    }
}
