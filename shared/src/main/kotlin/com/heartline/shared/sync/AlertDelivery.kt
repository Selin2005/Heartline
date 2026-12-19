// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.sync

import com.heartline.shared.hr.HealthAlert
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
data class AlertPost(val alert: HealthAlert, val expiresAtMs: Long)

/** A posting receipt says nothing about whether a person saw the alert. */
@Serializable
data class AlertReceipt(val id: String, val posted: Boolean)

@Serializable
data class AlertRead(val id: String, val alertId: String)

/**
 * The watch sends the outcome of local posts inside its durable ALERT message. For an event
 * created on the phone we need a separate receipt. Subscribe before sending: the reply can
 * arrive before sendToOne returns. Storage ACKs and other events never count as a receipt.
 */
class AlertDelivery(private val transport: SyncTransport, private val now: () -> Long = System::currentTimeMillis) {
    suspend fun offer(alert: HealthAlert, deadlineMs: Long): Boolean {
        val remaining = (deadlineMs - now()).coerceIn(0, TIMEOUT_MS)
        return withTimeoutOrNull(remaining) {
            val receipt = async(start = CoroutineStart.UNDISPATCHED) {
                transport.incoming.mapNotNull { envelope ->
                    if (envelope.path != Protocol.ALERT_RECEIPT) return@mapNotNull null
                    runCatching { Protocol.json.decodeFromString<AlertReceipt>(envelope.data.decodeToString()) }.getOrNull()
                }.first { it.id == alert.id }
            }
            try {
                val data = Protocol.json.encodeToString(AlertPost(alert, deadlineMs)).encodeToByteArray()
                transport.sendToOne(Protocol.ALERT_POST, data) && receipt.await().posted
            } finally {
                receipt.cancel()
            }
        } ?: false
    }

    /** Withdraw any watch copy after a lost receipt or a read on the phone. */
    suspend fun cancel(id: String) = transport.send(Protocol.ALERT_CANCEL, id.encodeToByteArray())

    companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

/** Quiet hours apply to trend and stress notices, including a delayed phone fallback. */
fun HealthAlert.inQuietHours(
    settings: com.heartline.shared.hr.MonitorSettings,
    time: java.time.LocalTime = java.time.LocalTime.now()
): Boolean = (trend != null || vital == com.heartline.shared.hr.VitalAlert.STRESS) &&
    settings.isQuiet(time.hour * 60 + time.minute)
