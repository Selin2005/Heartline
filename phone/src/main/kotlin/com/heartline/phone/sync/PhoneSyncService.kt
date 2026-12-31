// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.sync

import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.heartline.datalayer.DataLayerTransport
import com.heartline.phone.di.APP_SCOPE
import com.heartline.shared.diag.RemoteLogs
import com.heartline.shared.sync.Envelope
import com.heartline.shared.sync.PhoneSyncEngine
import com.heartline.shared.sync.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** Receives records from the watch even when the phone UI isn't running. */
class PhoneSyncService : WearableListenerService() {
    private val engine: PhoneSyncEngine by inject()
    private val transport: DataLayerTransport by inject()
    private val remoteLogs: RemoteLogs by inject()
    private val inbox: WatchLogInbox by inject()
    // App-wide scope: a save must not be cancelled when this short-lived service is destroyed.
    private val scope: CoroutineScope by inject(APP_SCOPE)

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == "/hl/v1/help/gps") {
            if (event.data.size <= 256) org.koin.mp.KoinPlatform.getKoin()
                .get<com.heartline.phone.emergency.EmergencyCenter>().acceptWatchPoint(event.sourceNodeId, event.data.decodeToString())
            return
        }
        if (event.path == "/hl/v1/help") {
            val command = event.data.decodeToString()
            scope.launch { org.koin.mp.KoinPlatform.getKoin().get<com.heartline.phone.emergency.EmergencyCenter>().command(command, event.sourceNodeId) }
            return
        }
        val envelope = Envelope(event.path, event.data)
        receive {
            transport.deliver(envelope)
            if (envelope.path != "/hl/v1/link/pong") engine.handle(envelope)
        }
    }

    private fun receive(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                com.heartline.datalayer.diag.HLog.w("Heartline/Sync", "Receive failed", error)
            }
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        receive {
            if (channel.path.startsWith(Protocol.LOGS_SEGMENT_PREFIX)) {
                // A segment of the watch's log: streamed into a file, not read into memory.
                val requestId = channel.path.removePrefix(Protocol.LOGS_SEGMENT_PREFIX)
                transport.readChannelStream(channel) { remoteLogs.onSegment(requestId, it) }
            } else if (channel.path.startsWith(Protocol.LOGS_ARCHIVE_PREFIX)) {
                // A finished log segment or raw session the watch moves here: into the archive, then acked.
                val (type, name) = channel.path.removePrefix(Protocol.LOGS_ARCHIVE_PREFIX).split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                transport.readChannelStream(channel) { inbox.receive(type, name, it) }
            } else {
                engine.handle(Envelope(channel.path, transport.readChannel(channel)))
            }
        }
    }
}
