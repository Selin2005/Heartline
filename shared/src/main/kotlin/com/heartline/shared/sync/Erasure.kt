// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.sync

import com.heartline.shared.hr.HrBatch
import com.heartline.shared.hr.MonitorSettings
import kotlinx.serialization.Serializable

@Serializable
enum class EraseScope { RECORD, HISTORY, LOGS, RESET }

/** A fixed cut-off makes retries safe for measurements taken after the user confirmed. */
@Serializable
data class Erasure(
    val token: String,
    val scope: EraseScope,
    val throughMs: Long,
    val recordId: String? = null,
    val sessionId: String? = null
) {
    init {
        require(token.isNotBlank() && throughMs > 0)
        require(scope != EraseScope.RECORD || !recordId.isNullOrBlank())
    }

    val clearsHistory get() = scope == EraseScope.HISTORY || scope == EraseScope.RESET
    val clearsLogs get() = scope == EraseScope.LOGS || scope == EraseScope.RESET

    /** Do not restart monitoring until consent and setup have been completed again. */
    fun resetSettings() = MonitorSettings(updatedAtMs = throughMs, backgroundHeartRate = false).withMonitoring(false)
}

/** A deleted recording can still arrive on a slow channel after the user has left the screen. */
interface ErasureFilter {
    val throughMs: Long
    fun removed(id: String): Boolean

    fun accepts(id: String?, atMs: Long) = (id == null || !removed(id)) && (throughMs == 0L || atMs > throughMs)

    fun remaining(batch: HrBatch): HrBatch? {
        val cutoff = throughMs
        if (cutoff == 0L) return batch
        val filtered = batch.copy(
            minutes = batch.minutes.filter { it.minuteStartMs > cutoff },
            spo2 = batch.spo2.filter { it.tsMs > cutoff },
            spo2Attempts = batch.spo2Attempts.filter { it.tsMs > cutoff },
            skinTemp = batch.skinTemp.filter { it.tsMs > cutoff },
            stress = batch.stress.filter { it.tsMs > cutoff },
            stands = batch.stands.filter { it.startMs > cutoff }
        )
        return filtered.takeIf {
            it.minutes.isNotEmpty() ||
                it.spo2.isNotEmpty() ||
                it.spo2Attempts.isNotEmpty() ||
                it.skinTemp.isNotEmpty() ||
                it.stress.isNotEmpty() ||
                it.stands.isNotEmpty()
        }
    }
}
