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

data class Point(val coordinates: String, val at: Long, val accuracy: Int)

// Allow for movement since capture. Discard old fixes even when GPS reported low uncertainty.
internal fun List<Point>.bestFix(now: Long) = filter { now - it.at in 0L..300_000L && it.accuracy in 1..3000 }
    .minByOrNull { it.accuracy + (now - it.at) / 500.0 }

internal fun Point.improves(previous: Point) =
    at > previous.at && accuracy in 1..50 && accuracy * 2 < previous.accuracy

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
    return buildList {
            val footer = if (automatic) t("Sent automatically by Heartline", "ارسال خودکار توسط Heartline")
                else t("Sent manually via Heartline", "ارسال دستی از طریق Heartline")
            if (!update) {
                if (kind == Trigger.TEST) {
                    add(t("TEST ONLY. No help needed.", "فقط آزمایش است. نیازی به کمک نیست."))
                    add(footer)
                    return@buildList
                }
                if (f.name && name.isNotBlank()) add(t("This is $name.", "من $name هستم."))
                if (kind == Trigger.SAFE) {
                    add(
                        t(
                            "I'm okay now. Thank you for checking in.",
                            "حالم خوب است. ممنون که پیگیر بودید.",
                        )
                    )
                    add(footer)
                    return@buildList
                }
                add(
                    t(
                        "I may need help. Please call me now.",
                        "ممکن است به کمک نیاز داشته باشم. لطفاً همین حالا تماس بگیرید.",
                    )
                )
                if (f.age && age != null) add(t("Age $age", "سن $age"))
                if (f.time) add(t("Alert time: ", "زمان هشدار: ") + date(at))
                for (s in signals) {
                    if (s.kind == Trigger.SOS) continue
                    if (f.type) add(t("Alert: ", "هشدار: ") + t(s.kind.label, s.kind.fa))
                    if (f.value && s.value.isNotBlank()) {
                        add(
                            if (s.kind == Trigger.PRESSURE) t("Estimated ", "تخمینی ") + s.value
                            else t("Reading: ", "مقدار ثبت‌شده: ") + s.value
                        )
                    }
                    if (f.assessment && s.kind != Trigger.SOS) {
                        add(
                            when (s.kind) {
                                Trigger.PRESSURE ->
                                    t("Confirm with an arm cuff.", "با فشارسنج بازویی بررسی شود.")
                                Trigger.OXYGEN ->
                                    t("Low after repeat checks.", "پس از بررسی مجدد پایین بود.")
                                else -> t("Outside the heart rate limit.", "خارج از محدودهٔ ضربان قلب.")
                            }
                        )
                    }
                }
            } else add(t("More precise location for my previous alert", "موقعیت دقیق‌تر برای هشدار قبلی من"))
            if (point != null && f.needsLocation) {
                val minutes = (now - point.at) / 60000
                val label = when {
                    point.accuracy <= 20 -> t("Location", "موقعیت")
                    point.accuracy <= 50 -> t("Estimated location", "موقعیت تخمینی")
                    point.accuracy <= 150 -> t("Approximate location", "موقعیت تقریبی")
                    point.accuracy <= 500 -> t("Low accuracy", "دقت پایین")
                    else -> t("Very rough location", "موقعیت بسیار تقریبی")
                }
                add(label + " ±" + point.accuracy + t(" m", " متر") +
                    if (minutes > 0) t(" ($minutes min ago)", " ($minutes دقیقه پیش)") else "")
                if (f.location) add(point.coordinates)
                if (f.link) add("https://maps.google.com/?q=${point.coordinates}")
            }
            if (!update && f.note.isNotBlank()) add(f.note)
            add(footer)
        }
        .joinToString("\n")
}

/** Monotonic time is valid only on the same boot. A late alarm cannot resurrect an incident. */
internal fun validDeadline(boot: Int, currentBoot: Int, remaining: Long, early: Boolean): Boolean =
    boot >= 0 && boot == currentBoot && remaining in -30000L..(if (early) 60000L else 0L)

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
