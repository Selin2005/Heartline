// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.heartline.shared.bp.BpSessionRecorder
import com.heartline.shared.diag.LogOffload
import com.heartline.shared.model.EcgResult
import com.heartline.shared.model.RecordKind
import com.heartline.shared.model.RecordMeta
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.sync.InMemoryTransport
import com.heartline.shared.sync.Protocol
import com.heartline.shared.sync.WatchSyncEngine
import com.heartline.wear.data.WatchDatabase
import com.heartline.wear.data.WatchRecordStore
import com.heartline.wear.sync.SyncWorker
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncWorkerTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val watch = InMemoryTransport.pair().first
    private lateinit var db: WatchDatabase
    private lateinit var store: WatchRecordStore

    @Before
    fun setUp() {
        db = WatchDatabase.inMemory(context)
        store = WatchRecordStore(db.records(), folder.root, db.messages())
        startKoin {
            modules(
                module {
                    single { store }
                    single { WatchSyncEngine(watch, store) }
                    single { LogOffload(pending = { emptyList() }, send = { _, _ -> false }) }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        db.close()
    }

    private suspend fun runOnce() = TestListenableWorkerBuilder<SyncWorker>(context).build().doWork()

    @Test
    fun loneSessionRetriesUntilAcknowledged() = runBlocking {
        store.addSession(BpSessionRecorder("bp-only", "measure", 0L) { 0L }.build())
        watch.connected = false
        assertEquals(ListenableWorker.Result.retry(), runOnce())

        // A successful send without an acknowledgement must not retire the work either.
        watch.connected = true
        assertEquals(ListenableWorker.Result.retry(), runOnce())
        store.markDelivered("bp-only")
        assertEquals(ListenableWorker.Result.success(), runOnce())
    }

    @Test
    fun unfinishedSessionIsNotQueued() = runBlocking {
        val sessions = folder.newFolder(WatchRecordStore.SESSIONS)
        File(sessions, "writing.tmp").writeBytes(byteArrayOf(1))
        assertEquals(ListenableWorker.Result.success(), runOnce())
    }

    @Test
    fun recordsAndMessagesEachKeepWorkPendingButHistoryDoesNot() = runBlocking {
        val summary = RecordSummary.Ecg(71, EcgResult.SINUS_RHYTHM, 0f)
        store.add(RecordMeta("wave", RecordKind.ECG, 0, 10, 500, 5, summary), FloatArray(5))
        assertEquals(ListenableWorker.Result.retry(), runOnce())
        store.markDelivered("wave")
        assertEquals(ListenableWorker.Result.success(), runOnce())

        store.enqueueMessage("batch", Protocol.HR_BATCH, byteArrayOf(1))
        assertEquals(ListenableWorker.Result.retry(), runOnce())
        store.markDelivered("batch")
        assertEquals(ListenableWorker.Result.success(), runOnce())
    }
}
