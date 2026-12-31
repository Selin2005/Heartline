// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.HealthAlert
import com.heartline.shared.hr.VitalAlert
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.serialization.Serializable

enum class Trigger(val label: String, val fa: String) {
    HIGH("Sustained high heart rate", "ضربان بالای پایدار"),
    LOW("Sustained low heart rate", "ضربان پایین پایدار"),
    OXYGEN("Low blood oxygen", "افت اکسیژن خون"),
    PRESSURE("Repeated blood pressure alert", "هشدار تکراری فشار خون"),
    SOS("Request for help", "درخواست کمک"),
    SAFE("I'm okay", "حالم خوب است"),
    TEST("Test message", "پیام آزمایشی"),
}

@Serializable
enum class SmsStyle { Essential, Standard, Detailed }

@Serializable
data class Fields(
    val name: Boolean = true,
    val age: Boolean = false,
    val time: Boolean = true,
    val type: Boolean = false,
    val value: Boolean = false,
    val assessment: Boolean = false,
    val location: Boolean = false,
    val link: Boolean = false,
    val note: String = "",
    val followUp: Boolean = false,
    val style: SmsStyle = SmsStyle.Standard,
) {
    val needsLocation
        get() = location || link
}

@Serializable
data class Contact(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val number: String = "",
    val relation: String = "",
    val active: Boolean = true,
    val persian: Boolean = false,
    val fields: Fields? = null,
)

@Serializable
data class Protection(
    val enabled: Boolean = false,
    val contacts: List<Contact> = emptyList(),
    val defaults: Fields = Fields(),
    val triggers: Set<Trigger> = emptySet(),
    val sim: Int = -1,
    val backgroundLocation: Boolean = false,
    val direct: Boolean = false,
    val revision: String = UUID.randomUUID().toString(),
) {
    val active
        get() = contacts.filter { it.active }

    val ready
        get() = enabled && active.size in 1..3
}

@Serializable
data class Signal(val kind: Trigger, val value: String = "", val record: String? = null)

fun HealthAlert.signal(now: Long): Signal? {
    if (now - atMs !in 0L..120000L || trend != null || id.startsWith("demo")) return null
    if (bpRecordId != null) {
        if (bpSystolic == null || bpDiastolic == null || vital != null) return null
        return Signal(Trigger.PRESSURE, "$bpSystolic/$bpDiastolic mmHg", bpRecordId)
    }
    if (vital != null) {
        val percent = value ?: return null
        if (vital != VitalAlert.SPO2_LOW || !(percent > 0 && percent <= 100)) return null
        return Signal(Trigger.OXYGEN, "${percent.toInt()}%")
    }
    val rate = bpm ?: return null
    val limit = threshold ?: return null
    return when {
        kind == AlertKind.HIGH_HEART_RATE && rate > limit -> Signal(Trigger.HIGH, "$rate bpm")
        kind == AlertKind.LOW_HEART_RATE && rate in 1 until limit ->
            Signal(Trigger.LOW, "$rate bpm")
        else -> null
    }
}

data class Point(
    val coordinates: String,
    val at: Long,
    val accuracy: Int,
    val source: String = "Phone",
    val elapsed: Long? = null,
    val speed: Double = 0.0,
    val precise: Boolean = false,
) {
    fun age(now: Long, tick: Long) = elapsed?.let { tick - it } ?: (now - at)
    fun usable(now: Long, tick: Long): Boolean {
        val age = age(now, tick)
        return age in 0L..120_000L && accuracy in 1..500 && speed.isFinite() && speed in 0.0..120.0 &&
            (age <= 5000 || speed * age / 1000 <= 150)
    }
}

internal fun List<Point>.bestFix(now: Long, tick: Long = 0L) =
    filter { it.usable(now, tick) }.minByOrNull {
        val age = it.age(now, tick)
        it.accuracy + age * maxOf(1.5, it.speed) / 1000 + if (age > 60000) 500 else 0
    }

internal fun Point.improves(previous: Point?) = accuracy in 1..50 && (previous == null ||
    (if (elapsed != null && previous.elapsed != null) elapsed > previous.elapsed else at > previous.at) &&
        (accuracy * 2 <= previous.accuracy || source == "Watch" && previous.source != "Watch"))

internal fun quality(meters: Int) = when {
    meters <= 10 -> "Excellent"
    meters <= 25 -> "Very good"
    meters <= 50 -> "Good"
    meters <= 100 -> "Approximate"
    meters <= 250 -> "Low accuracy"
    meters <= 500 -> "Very low accuracy"
    else -> "Unreliable"
}

internal fun parseWatchPoint(body: String, id: String, now: Long, tick: Long): Point? {
    val fields = body.split('|')
    if (fields.size != 5 || fields[0] != id) return null
    val age = now - (fields[1].toLongOrNull() ?: return null)
    val lat = fields[2].toDoubleOrNull() ?: return null
    val lon = fields[3].toDoubleOrNull() ?: return null
    val accuracy = fields[4].toIntOrNull() ?: return null
    if (age !in -2000L..15000L || lat !in -90.0..90.0 || lon !in -180.0..180.0 || accuracy !in 1..500) return null
    return Point("$lat,$lon", now - age, accuracy, "Watch", tick - age.coerceAtLeast(0))
}

fun message(
    contact: Contact,
    defaults: Fields,
    signals: List<Signal>,
    at: Long,
    name: String = "",
    age: Int? = null,
    point: Point? = null,
    automatic: Boolean = false,
    update: Boolean = false,
    now: Long = System.currentTimeMillis(),
): String {
    val f = contact.fields ?: defaults
    fun t(en: String, fa: String) = if (contact.persian) fa else en
    fun date(ms: Long) =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm XXX")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(ms))
    val kind = if (update) Trigger.SOS else signals.first().kind
    val short = f.style == SmsStyle.Essential
    val detailed = f.style == SmsStyle.Detailed
    val footer = if (automatic) t("Sent automatically by Heartline", "ارسال خودکار توسط Heartline")
        else t("Sent manually via Heartline", "ارسال دستی از طریق Heartline")
    if (kind == Trigger.TEST) return t("TEST ONLY. No help needed.", "پیام آزمایشی است. نیازی به کمک نیست.") + "\n" + footer
    val who = if (f.name && name.isNotBlank()) t("This is $name. ", "من $name هستم. ") else ""
    if (kind == Trigger.SAFE) return who + t("I'm safe now. Thank you for checking on me.",
        "حالم خوب است و دیگر به کمک نیاز ندارم. ممنون که پیگیرم بودید.") + "\n" + footer
    return buildList {
        if (update) add(t("Location update for my previous alert", "موقعیت تازه برای هشدار قبلی من"))
        else {
            add(who + if (kind == Trigger.SOS) t("I need help. Please call me now.", "به کمک نیاز دارم. لطفاً همین حالا با من تماس بگیرید.")
                else t("I may need help. Please call me now.", "ممکن است به کمک نیاز داشته باشم. لطفاً همین حالا تماس بگیرید."))
            if (!short) {
                for (s in signals) {
                    if (s.kind == Trigger.SOS) continue
                    val value = if (f.value && s.value.isNotBlank())
                        (if (s.kind == Trigger.PRESSURE) t("Estimated ", "تخمینی ") else "") + s.value else ""
                    val label = if (f.type) t(s.kind.label, s.kind.fa) else if (value.isNotEmpty()) t("Reading", "مقدار ثبت‌شده") else ""
                    if (label.isNotEmpty()) add(listOf(label, value).filter { it.isNotEmpty() }.joinToString(": "))
                    if (f.assessment) add(when (s.kind) {
                        Trigger.PRESSURE -> t("Confirm with an upper-arm cuff.", "برای بررسی فشار خون از فشارسنج بازویی استفاده شود.")
                        Trigger.OXYGEN -> t("Oxygen remained low on repeat checks.", "در بررسی‌های تکراری، اکسیژن خون پایین بود.")
                        else -> t("Heart rate stayed outside the set limits.", "ضربان قلب برای مدتی خارج از محدوده تعیین‌شده بود.")
                    })
                }
                if (f.age && age != null) add(t("Age $age", "سن: $age سال"))
                if (f.time) add(t("Alert time: ", "زمان هشدار: ") + date(at))
            }
            if (detailed) add(t("If I don't answer or have severe symptoms, contact local emergency services.",
                "اگر پاسخ ندادم یا علائم شدید داشتم، با اورژانس تماس بگیرید."))
        }
        if (f.needsLocation) {
            if (point == null || point.accuracy !in 1..500) add(t("Location unavailable.", "موقعیت فعلی در دسترس نیست."))
            else {
                val minutes = (now - point.at).coerceAtLeast(0) / 60000
                val source = if (point.source == "Watch") t("Watch", "ساعت") else t("Phone", "گوشی")
                val label = if (minutes > 0) t("Last known $source location ($minutes min ago)", "آخرین موقعیت $source ($minutes دقیقه پیش)")
                    else t("$source location", "موقعیت $source")
                val warning = if (point.accuracy > 100) t(" (low accuracy)", " (دقت پایین)") else ""
                add(label + t(", estimated accuracy ", "، دقت تخمینی ") + point.accuracy + t(" m", " متر") + warning)
                if (f.location) add(point.coordinates)
                if (f.link) add("https://maps.google.com/?q=" + point.coordinates)
            }
        }
        if (!update && !short && f.note.isNotBlank()) add(f.note)
        add(footer)
    }.joinToString("\n")
}

/** Monotonic time is valid only on the same boot. A late alarm cannot resurrect an incident. */
internal fun validDeadline(boot: Int, currentBoot: Int, remaining: Long, early: Boolean): Boolean =
    boot >= 0 && boot == currentBoot && remaining in -30000L..(if (early) 60000L else 0L)

internal fun deliveryLabel(state: String): String = when (state) {
    "Submitted" -> "Submitted to carrier · awaiting confirmation"
    "Submitting" -> "Preparing messages"
    "Manual only" -> "Confirm each message on your phone"
    "Partial" -> "Partially sent · review recipients"
    "Unknown", "Check delivery" -> "Delivery unknown · check before retrying"
    "Failed" -> "Failed · call for help if needed"
    "Sent" -> "Sent · delivery not confirmed"
    else -> state
}

internal fun carrierFailure(code: Int): String = when (code) {
    android.telephony.SmsManager.RESULT_ERROR_RADIO_OFF -> "Failed · Mobile radio off"
    android.telephony.SmsManager.RESULT_ERROR_NO_SERVICE -> "Failed · No mobile service"
    android.telephony.SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "Failed · SMS limit reached"
    android.telephony.SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED,
    android.telephony.SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> "Failed · Number blocked"
    else -> "Failed · SMS error $code"
}

internal fun Receipt.failed() = status == "Failed" || status.startsWith("Failed · ")

/** A contact's delivery status is only as good as the least certain SMS segment. */
internal fun combinedStatus(parts: List<Receipt>): String =
    when {
        parts.isEmpty() -> "Unknown"
        parts.any { it.failed() } -> "Failed"
        parts.any { it.status == "Unknown" } -> "Unknown"
        parts.all { it.status == "Delivered" } -> "Delivered"
        parts.any { it.status == "Submitted" } -> "Submitted"
        else -> "Sent"
    }

internal fun List<Receipt>.confirmedForUpdate() =
    isNotEmpty() && all { it.part >= 0 && it.status in setOf("Sent", "Delivered") }

internal fun deliveryState(parts: List<Receipt>): String = when {
    parts.isEmpty() -> "Unknown"
    parts.all { it.failed() } -> "Failed"
    parts.any { it.failed() } -> "Partial"
    else -> combinedStatus(parts)
}

internal val deliveryPhases = setOf("Submitted", "Sent", "Delivered", "Partial", "Unknown", "Check delivery")

internal fun Episode.blocks(kind: Trigger) =
    phase in deliveryPhases && items().any { it.kind == kind }

internal fun Episode.eligible(p: Protection, currentBoot: Int): Boolean {
    val signals = items()
    return boot >= 0 && boot == currentBoot && revision == p.revision && p.ready &&
        signals.isNotEmpty() && signals.all { it.kind in p.triggers && it.kind in Trigger.entries.take(4) }
}
