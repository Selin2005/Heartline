// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.heartline.datalayer.DataLayerTransport
import com.heartline.shared.diag.LogOffload
import com.heartline.shared.sync.Envelope
import com.heartline.shared.sync.WatchSyncEngine
import com.heartline.wear.data.WatchRecordStore
import com.heartline.wear.di.APP_SCOPE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Pushes the outbox to the phone; retried with backoff until everything is acked. */
class SyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params),
    KoinComponent {
    private val engine: WatchSyncEngine by inject()
    private val store: WatchRecordStore by inject()
    private val logs: LogOffload by inject()

    override suspend fun doWork(): Result {
        engine.flush()
        // Log segments and raw sensor sessions that haven't reached the phone yet.
        logs.run()
        // Heart-rate batches and alerts wait in the outbox too: retried like records, not left for the next delivery.
        val waiting = store.pending().isNotEmpty() || store.pendingMessages().isNotEmpty()
        return if (!waiting && !logs.stalled) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "heartline-sync"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** Receives acks and delete requests from the phone. */
class WatchSyncService : WearableListenerService() {
    private val engine: WatchSyncEngine by inject()
    private val transport: DataLayerTransport by inject()
    private val scope: CoroutineScope by inject(APP_SCOPE)

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == "/hl/v1/link/ping") {
            val token = event.data
            if (token.size == 36) scope.launch { transport.sendToOne("/hl/v1/link/pong", token) }
            return
        }
        if (event.path == "/hl/v1/help/gps-request") {
            com.heartline.wear.WatchPosition.request(event.sourceNodeId, event.data.decodeToString())
            return
        }
        if (event.path == "/hl/v1/help") {
            com.heartline.wear.HelpActivity.receive(this, event.data.decodeToString())
            return
        }
        val envelope = Envelope(event.path, event.data)
        receive {
            transport.deliver(envelope)
            engine.handle(envelope)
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
        receive { engine.handle(Envelope(channel.path, transport.readChannel(channel))) }
    }
}
