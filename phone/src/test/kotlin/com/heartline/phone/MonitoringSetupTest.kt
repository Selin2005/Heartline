// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import com.heartline.phone.data.StressSampleEntity
import com.heartline.phone.ui.model.BackgroundStress
import com.heartline.phone.ui.model.RecordFormatter
import com.heartline.phone.ui.onboarding.MonitoringSetup
import com.heartline.shared.hr.Answer
import com.heartline.shared.hr.HealthContext
import com.heartline.shared.hr.HrContext
import com.heartline.shared.hr.MonitorSettings
import com.heartline.shared.stress.StressLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class MonitoringSetupTest {
    private val answered = HealthContext(Answer.NO, Answer.NO, Answer.NO, Answer.NO)

    @Test
    fun skippingOptionalChangesPreservesRequiredAnswersAndRecommendedInterval() {
        val existing = MonitorSettings(quietStartMinute = 22 * 60, quietEndMinute = 7 * 60)
        val health = answered.copy(lungCondition = Answer.YES)
        val draft = MonitoringSetup.withHealth(existing, health).copy(
            spo2Monitoring = false, spo2EveryMinutes = 60, quietStartMinute = 0, quietEndMinute = 0,
        )
        val resolved = MonitoringSetup.skipOptional(existing, draft)
        assertFalse(resolved.spo2Monitoring)
        assertEquals(health, resolved.health)
        assertEquals(30, resolved.spo2Interval)
        assertEquals(existing.quietStartMinute, resolved.quietStartMinute)
        assertEquals(existing.quietEndMinute, resolved.quietEndMinute)
    }

    @Test
    fun answersAdaptTheSwitchesAndAreListedInTheSummary() {
        val base = MonitorSettings()
        val af = MonitoringSetup.apply(base, true, base.copy(health = answered.copy(atrialFibrillation = Answer.YES)))
        assertTrue(af.heartActive && !af.rhythmActive && !af.stressActive)
        // Older watches read the old rhythm switch: it follows the answer.
        assertFalse(af.irregularRhythmEnabled)
        assertEquals(listOf(R.string.setup_adjust_af), MonitoringSetup.adjustments(af))
        // Only the heart: the parts keep the wearer's choice.
        val heartOnly = MonitoringSetup.apply(base, true, base.copy(health = answered, spo2Monitoring = false, skinTempMonitoring = false, stressMonitoring = false))
        assertTrue(heartOnly.heartActive && !heartOnly.spo2Active && !heartOnly.skinTempActive && !heartOnly.stressActive)
        assertTrue(MonitoringSetup.adjustments(heartOnly).isEmpty())
        // "Not now": everything off, all-day heart rate keeps recording.
        val off = MonitoringSetup.apply(base, false, base.copy(health = answered))
        assertFalse(off.heartMonitoring || off.heartActive)
        assertTrue(off.passiveHeartRate)
    }

    @Test
    fun aLungConditionProposesBloodOxygenEveryHalfHour() {
        val base = MonitorSettings()
        assertEquals(60, base.spo2Interval)
        // Yes to a lung condition proposes 30 minutes; the setup keeps it.
        val lung = MonitoringSetup.withHealth(base, answered.copy(lungCondition = Answer.YES))
        assertEquals(30, lung.spo2Interval)
        assertEquals(30, MonitoringSetup.apply(base, true, lung).spo2EveryMinutes)
        // Turned back on the optional page, other answers don't bring it back.
        val back = MonitoringSetup.withHealth(lung.copy(spo2EveryMinutes = 60), lung.health.copy(heartDevice = Answer.NO))
        assertEquals(60, back.spo2Interval)
        // Other answers leave the interval alone.
        assertEquals(60, MonitoringSetup.withHealth(base, answered).spo2Interval)
        // Settings: the switch and its opposite.
        assertEquals(30, com.heartline.phone.ui.settings.SettingChange.Spo2Often(true).applyTo(base).spo2Interval)
        assertEquals(60, com.heartline.phone.ui.settings.SettingChange.Spo2Often(false).applyTo(lung).spo2Interval)
    }

    @Test
    fun stressCardShowsTodayInSlotsAndTheWeek() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 10, 2)
        fun at(day: LocalDate, hour: Int, minute: Int) = day.atTime(hour, minute).toInstant(zone).toEpochMilli()
        val samples = listOf(
            StressSampleEntity(at(today.minusDays(1), 10, 0), 40.0, 66, 40, HrContext.REST),
            StressSampleEntity(at(today, 7, 0), 40.0, 66, 30, HrContext.REST),
            StressSampleEntity(at(today, 14, 15), 20.0, 78, 80, HrContext.REST),
            StressSampleEntity(at(today, 3, 0), 60.0, 55, null, HrContext.SLEEP),
        )
        val formatter = RecordFormatter("Today", "Yesterday", zone = zone, locale = java.util.Locale.US, today = { today })
        val ui = BackgroundStress.ui(samples, StressLimits(confidence = 0.9, usualNightRmssd = 58.0, lastNightRmssd = 61.0), today, formatter, zone)!!
        assertEquals(30, ui.today[0])
        assertEquals(80, ui.today[(14 - 7) * 4 + 1])
        assertEquals(55, ui.todayAverage)
        assertEquals(15, ui.highMinutes)
        assertEquals(listOf(null, null, null, null, null, 40, 55), ui.week)
        assertEquals(61, ui.lastNightRmssd)
        assertFalse(ui.learning)
        assertNull(BackgroundStress.ui(emptyList(), null, today, formatter, zone))
    }

    @Test
    fun editingAnswersPreservesRemoteChangesAndDisabledMonitoring() {
        val base = MonitorSettings(health = answered)
        val edited = base.copy(health = answered.copy(heartDevice = Answer.YES))
        val remote = base.withMonitoring(false).copy(health = answered.copy(pregnant = true), sleepStartMinute = 1315, spo2EveryMinutes = 30)
        val merged = MonitoringSetup.merge(base, edited, remote, answersOnly = true)
        assertFalse(merged.heartMonitoring)
        assertTrue(merged.health.pregnant)
        assertTrue(merged.health.device)
        assertEquals(1315, merged.sleepStartMinute)
        assertEquals(30, merged.spo2Interval)
    }

    @Test
    fun overnightScheduleKeepsMinutePrecision() {
        assertEquals("22:45–06:15", MonitoringSetup.hoursLabel(MonitoringSetup.Hours(1365, 375)))
        assertNull(MonitoringSetup.hoursLabel(MonitoringSetup.Hours(0, 0)))
        val base = MonitorSettings()
        val remote = base.copy(stressNotifications = !base.stressNotifications)
        val merged = MonitoringSetup.merge(base, base.copy(sleepStartMinute = 1365, sleepEndMinute = 375), remote, false)
        assertEquals(remote.stressNotifications, merged.stressNotifications)
        assertTrue(merged.isUsualSleep(1365))
        assertTrue(merged.isUsualSleep(374))
        assertFalse(merged.isUsualSleep(375))
    }
}
