// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.heartline.shared.sync.EraseScope
import com.heartline.shared.sync.Erasure
import com.heartline.shared.sync.ErasureFilter
import com.heartline.shared.sync.Protocol
import com.heartline.shared.sync.SyncTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Keep only ids, cutoffs and unacknowledged commands. Transport success is not a deletion receipt. */
class ErasureQueue(private val context: Context) : ErasureFilter {
    private val prefs = context.getSharedPreferences("erasure", Context.MODE_PRIVATE)
    private val count = MutableStateFlow(requests().size)
    val pending = count.asStateFlow()

    override val throughMs get() = prefs.getLong(CUTOFF, 0)
    override fun removed(id: String) = prefs.contains("removed.$id")

    fun requests() = prefs.all.filterKeys { it.startsWith(PREFIX) }.values.map {
        Protocol.json.decodeFromString<Erasure>(it as String)
    }.sortedBy { it.throughMs }

    fun canStoreLogs() = requests().none { it.clearsLogs }

    @Synchronized
    fun remember(command: Erasure) {
        val edit = prefs.edit().putString(PREFIX + command.token, Protocol.json.encodeToString(command))
        if (command.clearsHistory) edit.putLong(CUTOFF, maxOf(throughMs, command.throughMs))
        command.recordId?.let { edit.putBoolean("removed.$it", true) }
        command.sessionId?.let { edit.putBoolean("removed.$it", true) }
        check(edit.commit())
        count.value = requests().size
    }

    @Synchronized
    fun acknowledge(token: String) {
        if (!prefs.contains(PREFIX + token)) return
        check(prefs.edit().remove(PREFIX + token).commit())
        count.value = requests().size
    }

    fun retry() {
        if (count.value == 0) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            "watch-erasure",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ErasureWorker>().build(),
        )
    }

    private companion object {
        const val PREFIX = "pending."
        const val CUTOFF = "through"
    }
}

class ErasureWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val queue: ErasureQueue by inject()
    private val transport: SyncTransport by inject()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            for (request in queue.requests()) {
                if (!transport.send(Protocol.ERASE, Protocol.json.encodeToString(request).encodeToByteArray())) break
                // Older watches know only single deletes. Leave the request pending until confirmed.
                if (request.scope == EraseScope.RECORD) {
                    val record = com.heartline.shared.sync.DeleteRecord(requireNotNull(request.recordId))
                    transport.send(Protocol.DELETE, Protocol.json.encodeToString(record).encodeToByteArray())
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withContext Result.retry()
        }
        if (queue.pending.value == 0) Result.success() else Result.retry()
    }
}
