// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import com.heartline.phone.emergency.*
import com.heartline.shared.hr.*
import org.junit.Assert.*
import org.junit.Test

class EmergencyTest {
    @Test
    fun emergencyBackAndLocationChoices() {
        assertEquals(EmergencyPage.CONTACTS, EmergencyPage.CONTACT.parent)
        assertEquals(EmergencyPage.PRACTICE, EmergencyPage.EXPLORE.parent)
        for (page in EmergencyPage.entries) assertEquals(EmergencyPage.ROOT, page.parent.parent)
        val p = Protection(contacts = listOf(Contact()), defaults = Fields(link = true))
        assertTrue(p.locationSelected())
        assertFalse(p.copy(contacts = listOf(Contact(active = false))).locationSelected())
        assertFalse(p.copy(contacts = listOf(Contact(fields = Fields()))).locationSelected())
    }

    @Test
    fun locationBalancesPrecisionAndAge() {
        val gps = Point("1,2", 399000, 12)
        val coarse = Point("3,4", 400000, 400)
        assertEquals(gps, listOf(coarse, gps, gps.copy(at = 0), gps.copy(at = 400001)).bestFix(400000))
        assertEquals(coarse, listOf(coarse, gps.copy(at = 100000)).bestFix(400000))
        assertTrue(gps.copy(at = 400001).improves(coarse))
        assertFalse(gps.copy(at = 400001, accuracy = 51).improves(coarse))
        assertFalse(gps.improves(coarse))
        assertNull(listOf(gps.copy(accuracy = 0)).bestFix(400000))
    }

    @Test
    fun persianSosHasOneTimeAndPrivateLocationUpdate() {
        val f = Fields(link = true, type = true, note = "private")
        val a = Contact(persian = true)
        val pt = Point("1,2", 0, 400)
        val body = message(a, f, listOf(Signal(Trigger.SOS)), 0, point = pt, now = 120000)
        assertEquals(1, Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").findAll(body).count())
        assertFalse("درخواست کمک" in body)
        assertTrue(body.endsWith("ارسال دستی از طریق Heartline"))
        assertTrue("دقت پایین" in body && "2 دقیقه پیش" in body)
        val update = message(a, f, emptyList(), 0, "Alex", 21, pt, automatic = true, update = true)
        assertFalse("private" in update || "Alex" in update)
        assertTrue(update.endsWith("ارسال خودکار توسط Heartline"))
        assertFalse(f.followUp)
    }

    @Test
    fun staleMovingAndUnreliablePositionsNeverWin() {
        val fix = Point("1,2", 0, 500, elapsed = 1000)
        assertTrue(fix.usable(0, 121000))
        assertFalse(fix.usable(0, 121001))
        assertFalse(fix.copy(speed = 20.0).usable(0, 11000))
        assertFalse(fix.copy(accuracy = 501).usable(0, 11000))
        assertTrue(fix.copy(accuracy = 50).improves(null))
        assertFalse(fix.improves(null))
        assertEquals("Very low accuracy", quality(400))
    }

    @Test
    fun locationUpdatesRequirePositiveConfirmationOfEveryPart() {
        val sent = Receipt("e", "p", 0, "Sent")
        assertTrue(listOf(sent, sent.copy(part = 1, status = "Delivered")).confirmedForUpdate())
        for (status in listOf("Unknown", "Submitted", "Failed", "Queued", "Undeliverable"))
            assertFalse(listOf(sent, sent.copy(part = 1, status = status)).confirmedForUpdate())
        assertFalse(emptyList<Receipt>().confirmedForUpdate())
    }

    @Test
    fun watchFixMustMatchFreshRequestAndValidCoordinates() {
        val payload = "id|1000|35.0|50.0|12"
        assertEquals("Watch", parseWatchPoint(payload, "id", 2000, 10000)?.source)
        assertNull(parseWatchPoint(payload, "other", 2000, 10000))
        assertNull(parseWatchPoint(payload, "id", 20000, 20000))
        assertNull(parseWatchPoint("id|1000|NaN|50|12", "id", 2000, 10000))
        assertNull(parseWatchPoint("id|1000|35|50|501", "id", 2000, 10000))
    }

    @Test
    fun allMessageStylesRespectRecipientChoicesAndTestPrivacy() {
        for (style in SmsStyle.entries) for (fa in listOf(false, true)) {
            val fields = Fields(name = false, link = false, value = false, style = style, note = "my note")
            val contact = Contact(persian = fa, fields = fields)
            for (trigger in Trigger.entries) {
                val body = message(contact, Fields(link = true), listOf(Signal(trigger, "secret")), 0,
                    "Alex", 32, Point("12.34,56.78", 0, 20))
                assertFalse(listOf("Alex", "secret", "12.34", "maps.google").any { it in body })
                if (trigger in listOf(Trigger.SAFE, Trigger.TEST) || style == SmsStyle.Essential)
                    assertFalse("my note" in body)
                assertEquals(body, smsParts(body).joinToString(""))
            }
        }
    }

    @Test
    fun carrierErrorDetailStillCountsAsFailure() {
        val noService = carrierFailure(android.telephony.SmsManager.RESULT_ERROR_NO_SERVICE)
        val receipt = Receipt("alert", "first", 0, noService)
        assertTrue(noService.contains("service"))
        assertEquals("Failed", deliveryState(listOf(receipt)))
        assertEquals("Partial", deliveryState(listOf(receipt, receipt.copy(person = "second", status = "Sent"))))
    }

    @Test
    fun pickerRemovesDirectionMarksAndNormalizesPersianDigits() {
        assertEquals("+98 912", normalizeDigits("\u200f+۹۸\u00a0۹۱۲\u200e"))
    }

    @Test
    fun smsSegmentationDoesNotNeedTelephonyOrSimAccess() {
        assertEquals(1, smsParts("A".repeat(160)).size)
        assertEquals(2, smsParts("A".repeat(161)).size)
        assertEquals(2, smsParts("^".repeat(81)).size)
        assertEquals(1, smsParts("ش".repeat(70)).size)
        assertEquals(2, smsParts("ش".repeat(71)).size)
        val mixed = "ا".repeat(66) + "📍" + "کمک Heartline ".repeat(20)
        val parts = smsParts(mixed)
        assertEquals(mixed, parts.joinToString(""))
        assertTrue(parts.all { it.length <= 67 && !it.last().isHighSurrogate() && !it.first().isLowSurrogate() })
    }

    @Test
    fun manualTestIsPrivateAndDoesNotEnableSafeBroadcast() {
        val test = Episode("event", 1, """[{"kind":"TEST"}]""", "Manual only", "a", 60, 7, "Phone")
        assertTrue(test.canPrepare())
        assertFalse(test.copy(signals = """[{"kind":"SAFE"}]""").canPrepare())
        val text = message(Contact(), Fields(name = true, note = "secret"), test.items(), 1, "person", 22, null)
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("person"))
        assertTrue(text.contains("TEST ONLY"))
    }

    @Test
    fun confirmedAlertsHaveAnIndependentCooldownAndRequireTheOriginalSettings() {
        val p = Protection(enabled = true, contacts = listOf(Contact()), triggers = setOf(Trigger.HIGH))
        val e = Episode("event", 1, """[{"kind":"HIGH"}]""", "Submitted", p.revision, 60, 7, "Health alert")
        assertTrue(e.eligible(p, 7))
        assertFalse(e.eligible(p, 8))
        assertFalse(e.eligible(p.copy(revision = "changed"), 7))
        assertFalse(e.eligible(p.copy(enabled = false), 7))
        assertFalse(e.copy(signals = """[{"kind":"TEST"}]""").eligible(p, 7))
        assertTrue(e.blocks(Trigger.HIGH))
        assertFalse(e.blocks(Trigger.LOW))
        for (status in listOf("Failed", "Cancelled", "Expired", "Manual only", "Unavailable")) {
            assertFalse(e.copy(phase = status).blocks(Trigger.HIGH))
        }
    }

    @Test
    fun threeRecipientsAndMultipleSegmentsDoNotImplyDelivery() {
        val parts = listOf("a", "b", "c").flatMap { id -> (0..2).map { Receipt("event", id, it, "Delivered") } }
        assertEquals("Delivered", deliveryState(parts))
        assertEquals("Submitted", deliveryState(parts + Receipt("event", "a", 3, "Submitted")))
        assertEquals("Partial", deliveryState(parts + Receipt("event", "a", 3, "Failed")))
        assertEquals("Failed", deliveryState(parts.map { it.copy(status = "Failed") }))
        assertEquals("Unknown", deliveryState(emptyList()))
        assertEquals("+989123456789", normalizeDigits("+۹۸۹۱۲٣٤٥٦٧٨٩"))
    }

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
        assertTrue(validDeadline(3, 3, -15000, false))
        assertTrue(validDeadline(3, 3, -30000, false))
        assertFalse(validDeadline(3, 3, -30001, false))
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
            "ممکن است به کمک نیاز داشته باشم. لطفاً همین حالا تماس بگیرید.\nارسال دستی از طریق Heartline",
            hidden,
        )
        val visible = message(Contact(), fields, signals, 0, "Alex", 34, point)
        assertTrue(listOf("Alex", "Age 34", "88%", "maps.google.com").all { it in visible })
        assertFalse("maps.google.com" in message(Contact(), fields, signals, 0))
        assertFalse("Alex" in message(Contact(), fields, listOf(Signal(Trigger.TEST)), 0, "Alex"))
        assertFalse(Protection().ready)
    }
}
