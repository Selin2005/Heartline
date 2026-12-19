// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared

import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.HealthAlert
import com.heartline.shared.model.Temperature
import com.heartline.shared.sync.AlertDelivery
import com.heartline.shared.sync.AlertReceipt
import com.heartline.shared.sync.Envelope
import com.heartline.shared.sync.Protocol
import com.heartline.shared.sync.SyncTransport
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertDeliveryTest {
    private val event = HealthAlert("event", AlertKind.HIGH_HEART_RATE, 100, 120)

    private class Peer(val posted: Boolean?) : SyncTransport {
        override val incoming = MutableSharedFlow<Envelope>(extraBufferCapacity = 5)
        override suspend fun send(path: String, data: ByteArray): Boolean {
            assertEquals(Protocol.ALERT_POST, path)
            fun receipt(id: String, success: Boolean) =
                Envelope(Protocol.ALERT_RECEIPT, Protocol.json.encodeToString(AlertReceipt(id, success)).encodeToByteArray())
            incoming.emit(receipt("other", true))
            incoming.emit(Envelope(Protocol.ALERT_RECEIPT, byteArrayOf()))
            posted?.let { incoming.emit(receipt("event", it)) }
            return true
        }
    }

    @Test fun onlyMatchingPostingReceiptSuppressesPhone() = runTest {
        assertTrue(AlertDelivery(Peer(true)) { 0L }.offer(event, 10000L))
        assertFalse(AlertDelivery(Peer(false)) { 0L }.offer(event, 10000L))
        assertFalse(AlertDelivery(Peer(null)) { 0L }.offer(event, 10000L))
        assertFalse(AlertDelivery(Peer(true)) { 10001L }.offer(event, 10000L))
    }

    @Test fun temperatureOffsetAppliesOnlyToAbsoluteValues() {
        assertEquals(95.0, Temperature.value(35.0, true), 0.001)
        assertEquals(-1.8, Temperature.value(-1.0, true, delta = true), 0.001)
    }
}
