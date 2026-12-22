// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.data

import android.app.NotificationManager
import android.content.Context
import com.heartline.phone.diag.DiagnosticsRepository
import com.heartline.phone.notify.PhoneNotifier
import com.heartline.phone.notify.Reminders
import com.heartline.phone.qs.QuickTilePrefs
import com.heartline.phone.update.UpdateRepository
import com.heartline.phone.widget.WidgetPrefs
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.sync.EraseScope
import com.heartline.shared.sync.Erasure
import com.heartline.shared.sync.PhoneSyncEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Destructive operations outlive the settings screen, including the return to setup after reset. */
class PrivacyManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val queue: ErasureQueue,
    private val records: RecordRepository,
    private val heart: HeartRepository,
    private val bp: BpRepository,
    private val database: HeartlineDatabase,
    private val settings: SettingsRepository,
    private val profile: ProfileRepository,
    private val diagnostics: DiagnosticsRepository,
    private val updates: UpdateRepository,
    private val sync: () -> PhoneSyncEngine,
) {
    enum class State { IDLE, BUSY, CLEARED, FAILED }

    private val mutable = MutableStateFlow(State.IDLE)
    val state = mutable.asStateFlow()
    val pending = queue.pending
    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    fun retry() = queue.retry()

    /** Called under the sync engine lock to avoid interleaving with an incoming wave or summary. */
    suspend fun deleteRecord(id: String) = withContext(Dispatchers.IO + NonCancellable) {
        val record = records.get(id) ?: return@withContext
        val reading = record.summary as? RecordSummary.BloodPressure
        val request = Erasure(UUID.randomUUID().toString(), EraseScope.RECORD, System.currentTimeMillis(), id, reading?.sessionId)
        if (reading != null) {
            org.koin.mp.KoinPlatform.getKoin().get<com.heartline.phone.emergency.EmergencyCenter>().removeReading(id)
            bp.deleteReading(id, record.entity.startedAtMs, reading.sessionId)
            database.heart().deleteReadingAlerts(id)
            notifications.cancel("bp-$id", 0)
            notifications.cancel(7004)
        }
        clearExports()
        queue.remember(request)
        records.delete(id)
        queue.retry()
    }

    private fun clearExports() {
        for (dir in listOf("reports", "exports")) check(File(context.cacheDir, dir).deleteRecursively())
    }

    fun clear(kind: EraseScope) {
        require(kind != EraseScope.RECORD)
        val current = mutable.value
        if (current == State.BUSY || !mutable.compareAndSet(current, State.BUSY)) return
        scope.launch(Dispatchers.IO) {
            try {
                if (kind == EraseScope.LOGS) {
                    diagnostics.deleteLogs()
                } else {
                    sync().eraseHistory { clearHistory(kind) }
                }
                mutable.value = State.CLEARED
            } catch (cancelled: CancellationException) {
                mutable.value = State.FAILED
                throw cancelled
            } catch (_: Exception) {
                mutable.value = State.FAILED
            }
        }
    }

    private suspend fun clearHistory(kind: EraseScope) {
        val request = Erasure(UUID.randomUUID().toString(), kind, System.currentTimeMillis())
        org.koin.mp.KoinPlatform.getKoin().get<com.heartline.phone.emergency.EmergencyCenter>().erase(kind == EraseScope.RESET)
        val alerts = heart.alerts.first()
        clearExports()
        org.koin.mp.KoinPlatform.getKoin().get<com.heartline.datalayer.DataLayerTransport>().clearAcks()
        records.deleteAll()
        bp.deleteAll()
        heart.deleteAll()
        settings.clearLimits()
        for (alert in alerts) {
            notifications.cancel(alert.id, 0)
            notifications.cancel(alert.id.hashCode())
        }
        notifications.cancel(7004)
        notifications.cancel(PhoneNotifier.WEEKLY_ID)
        notifications.cancel(PhoneNotifier.DAILY_ID)
        notifications.cancel(PhoneNotifier.CALIBRATION_ID)
        if (kind == EraseScope.RESET) {
            diagnostics.clearLocalLogs()
            diagnostics.reset()
            WidgetPrefs.reset(context)
            QuickTilePrefs.reset(context)
            updates.reset()
            profile.reset()
            settings.reset(request.resetSettings())
            Reminders.sync(context, request.resetSettings().copy(weeklySummary = false, calibrationReminder = false))
            notifications.cancelAll()
        }
        queue.remember(request)
        queue.retry()
    }
}
