// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.notify

import com.heartline.datalayer.diag.HLog
import com.heartline.phone.data.HeartDao
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.measure.WatchFeatures
import com.heartline.shared.hr.HeartTrend
import com.heartline.shared.sync.AlertDelivery
import com.heartline.shared.sync.Features
import com.heartline.shared.sync.inQuietHours
import com.heartline.shared.sync.SyncTransport
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Coordinate delivery from a persistent row without waiting for a receipt under the sync lock. */
class AlertDispatcher(
    private val dao: HeartDao,
    private val notifier: PhoneNotifier,
    private val features: WatchFeatures,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    transport: SyncTransport,
) {
    private val delivery = AlertDelivery(transport)
    private val active = ConcurrentHashMap.newKeySet<String>()

    suspend fun resumePending() {
        dao.pendingAlerts().forEach { dispatch(it.id) }
    }

    fun dispatch(id: String) {
        if (!active.add(id)) return
        scope.launch {
            try {
                deliver(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HLog.w(TAG, "pending alert will retry on restart", e)
            } finally {
                active.remove(id)
            }
        }
    }

    private suspend fun deliver(id: String) {
        val row = dao.alertById(id) ?: return
        val started = row.pendingSinceMs ?: return
        val alert = row.toHealthAlert()
        val preferences = settings.current()
        if (alert.inQuietHours(preferences)) {
            dao.finishDelivery(id, row.watchPosted, false)
            return
        }
        // Sensor alerts were already attempted on the watch. An old sender lacks a receipt,
        // so retain its phone fallback. Only events computed here need a new watch attempt.
        val local = alert.bpRecordId != null || alert.trend == HeartTrend.POSTURAL_RISE
        val tryWatch = local && Features.WATCH_ALERTS in features.get().orEmpty()
        val posted = if (tryWatch) {
            try {
                delivery.offer(alert, started + AlertDelivery.TIMEOUT_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HLog.w(TAG, "watch post failed, using phone", e)
                false
            }
        } else {
            alert.watchPosted
        }
        val pending = dao.alertById(id)?.pendingSinceMs != null
        if (!pending) {
            if (tryWatch) delivery.cancel(id)
            return
        }
        val phone = posted != true && notifier.alert(alert, preferences.temperatureFahrenheit)
        if (dao.finishDelivery(id, posted, phone) == 0) {
            // Read or deleted while the notification was being built.
            dismiss(id)
        } else if (tryWatch && posted == false && phone) {
            delivery.cancel(id)
        }
    }

    fun dismiss(id: String) {
        notifier.dismiss(id)
        if (Features.WATCH_ALERTS in features.get().orEmpty()) scope.launch { delivery.cancel(id) }
    }

    private companion object {
        const val TAG = "Heartline/Alert"
    }
}
