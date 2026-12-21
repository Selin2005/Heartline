// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import com.heartline.phone.emergency.*
import com.heartline.shared.hr.*
import org.junit.Assert.*
import org.junit.Test

class EmergencyTest {
    @Test(expected = kotlinx.coroutines.CancellationException::class)
    fun leavingSettingsIsNotAnUnlockFailure() {
        contactFailure(kotlinx.coroutines.CancellationException())
    }

    @Test
    fun damagedRecordsCannotPrepareMessages() {
        val broken = Episode("event", 1, "[{", "Manual only", "rev", 0, 0, "test")
        assertFalse(broken.canPrepare())
        assertFalse(broken.copy(signals = "[]").canPrepare())
        assertThrows(InvalidContactData::class.java) { Vault.open(Directory(payload = ByteArray(12))) }
        assertFalse(contactFailure(MissingContactKey()).contains("unlock", ignoreCase = true))
    }

    @Test
    fun countdownRoundsUpAndNeverRunsPastTheDeadline() {
        assertEquals(60L, secondsLeft(61000, 0))
        assertEquals(60L, secondsLeft(60000, 1))
        assertEquals(1L, secondsLeft(60000, 59999))
        assertEquals(0L, secondsLeft(60000, 60000))
        assertEquals(0L, secondsLeft(60000, 90000))
    }

    @Test
    fun deadlineCannotSendTooSoonOrAfterReboot() {
        assertFalse(validDeadline(3, 3, 1, false))
        assertTrue(validDeadline(3, 3, 0, false))
        assertTrue(validDeadline(3, 3, 59000, true))
        assertFalse(validDeadline(3, 4, 0, false))
        assertFalse(validDeadline(3, 3, -5001, false))
        assertFalse(validDeadline(-1, -1, 0, false))
    }

    @Test
    fun allPartsMustArriveBeforeShowingDelivered() {
        val first = Receipt("event", "person", 0, "Delivered")
        for (status in listOf("Failed", "Unknown", "Sent", "Delivered")) {
            assertEquals(
                status,
                combinedStatus(listOf(first, first.copy(part = 1, status = status))),
            )
        }
    }

    private val alert =
        HealthAlert("watch", AlertKind.HIGH_HEART_RATE, 1000000, 141, threshold = 120)

    @Test
    fun onlyEligibleFreshAlerts() {
        assertEquals(Trigger.HIGH, alert.signal(alert.atMs)?.kind)
        assertEquals(
            Trigger.LOW,
            alert.copy(kind = AlertKind.LOW_HEART_RATE, bpm = 39).signal(alert.atMs)?.kind,
        )
        assertNull(alert.signal(alert.atMs + 120001))
        assertNull(alert.signal(alert.atMs - 1))
        assertNull(alert.copy(kind = AlertKind.IRREGULAR_RHYTHM).signal(alert.atMs))
        assertNull(alert.copy(trend = HeartTrend.ELEVATED_RESTING).signal(alert.atMs))
        for (vital in VitalAlert.entries) {
            val result = alert.copy(vital = vital, value = 88f).signal(alert.atMs)
            if (vital == VitalAlert.SPO2_LOW) assertEquals(Trigger.OXYGEN, result?.kind)
            else assertNull(result)
        }
        assertNull(alert.copy(bpRecordId = "r").signal(alert.atMs))
        assertEquals(
            Trigger.PRESSURE,
            alert.copy(bpRecordId = "r", bpSystolic = 80, bpDiastolic = 51).signal(alert.atMs)?.kind,
        )
    }

    @Test
    fun recipientPrivacyAndLanguage() {
        val fields = Fields(age = true, location = true, value = true, link = true)
        val a = Contact(fields = Fields(name = false, time = false), persian = true)
        val point = Point("1.234,2.345", 0, 30)
        val signals = listOf(Signal(Trigger.OXYGEN, "88%"))
        val hidden = message(a, fields, signals, 0, "Alex", 34, point)
        assertEquals(
            "Heartline\nممکن است به کمک نیاز داشته باشم. لطفاً همین حالا تماس بگیرید.",
            hidden,
        )
        val visible = message(Contact(), fields, signals, 0, "Alex", 34, point)
        assertTrue(listOf("Alex", "Age 34", "88%", "maps.google.com").all { it in visible })
        assertFalse("maps.google.com" in message(Contact(), fields, signals, 0))
        assertFalse("Alex" in message(Contact(), fields, listOf(Signal(Trigger.TEST)), 0, "Alex"))
        assertFalse(Protection().ready)
    }
}
