// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import com.heartline.phone.ui.history.*
import com.heartline.shared.hr.HrContext
import com.heartline.shared.model.Metric
import com.heartline.shared.pots.OrthostaticEvent
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ReportBucketsTest {
    private val period = Period(LocalDate.of(2026, 12, 20), 1, ZoneOffset.UTC)
    private val hr = TimelineEntry(Metric.HEART_RATE, period.from, automatic = listOf(Automatic(period.from, HrContext.REST, 77)))
    private val oxygen = TimelineEntry(Metric.SPO2, period.from, automatic = listOf(Automatic(period.from, HrContext.REST, 65, lowConfidence = true)))
    private val rises = Rises(listOf(OrthostaticEvent(period.from, 61, 110)), emptyMap(), 0)
    private val source = ExportSnapshot(period, listOf(hr, oxygen), false, rises = rises, previous = listOf(hr, oxygen))

    @Test fun archivedDayAndHoursUseExclusiveEnd() {
        val date = period.end.minusDays(2)
        val filter = FilterSelection(DateFilter(30)).pickDate(date)
        assertEquals(1, filter.dates.days)
        assertEquals(1440, parseMinute("24:00"))
        assertNull(parseMinute("24:01"))
        assertNull(parseMinute("12:05:45"))
        val window = filter.dates.copy(firstMinute = 550, lastMinute = 620).period(period)
        assertEquals(70 * 60000L, window.until-window.from)
        assertTrue(window.label().contains("09:10–10:20"))
        assertEquals(window.from-86400000L, window.previous.from)
    }

    @Test fun repeatedLocalHoursStaySeparate() {
        val autumn = Period(LocalDate.of(2026, 11, 1), 1, ZoneId.of("America/New_York"))
        val points = (1..2).map { Point(autumn.from+it*3600000L, 72.0) }
        val snapshot = source.copy(period = autumn)
        assertEquals(2, snapshot.buckets(points, true).size)
        assertEquals(1, snapshot.buckets(points, false).size)
    }

    @Test fun exclusionsApplyToRelatedData() {
        val editor = ReportEditor(source, null)
        assertEquals(2, editor.count)
        assertTrue(editor.snapshot().waves)
        assertEquals(rises, editor.snapshot().rises)
        assertTrue(editor.snapshot().previous.isEmpty())
        editor.comparison = true
        editor.excluded = setOf(hr.key)
        assertEquals(listOf(oxygen), editor.snapshot().previous)
        assertNull(editor.snapshot().rises)
        assertEquals(listOf(hr), ReportEditor(source, Metric.HEART_RATE).snapshot().rows)
    }

    @Test fun uncertainSamplesCannotDistortAverages() {
        assertNull(listOf(oxygen).points().single().value)
        val line = stats(listOf(oxygen).points()+Point(period.from, 98.0), Metric.SPO2, false)
        assertTrue(line.contains("98"))
        assertTrue(line.contains("1 excluded"))
        assertFalse(line.contains("65"))
    }

    @Test fun risingHeartRateCanStandAloneAndRespectsFilters() {
        val isolated = source.copy(rows = emptyList())
        val editor = ReportEditor(isolated, Metric.HEART_RATE)
        assertEquals(1, editor.count)
        assertEquals(rises, editor.snapshot().rises)
        assertNull(ReportEditor(isolated, Metric.SPO2).snapshot().rises)
        editor.postural = false
        assertEquals(0, editor.count)
    }

    @Test fun onlyAvailablePosturalEventsAreSummarized() {
        assertTrue(rises.copy(events = emptyList()).summary(period).isEmpty())
        assertTrue(rises.summary(period).any { it.contains("+49 bpm") })
    }
}
