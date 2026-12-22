// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear.data

import android.app.NotificationManager
import android.content.Context
import com.heartline.datalayer.diag.HLog
import com.heartline.shared.sync.EraseScope
import com.heartline.shared.sync.Erasure
import com.heartline.shared.sync.PhoneStatus
import com.heartline.wear.bp.WatchBpStore
import com.heartline.wear.diag.RawCapture
import com.heartline.wear.link.WatchLinkStore
import com.heartline.wear.monitor.BackgroundHeart
import com.heartline.wear.monitor.BackgroundMonitoring
import com.heartline.wear.monitor.WatchNotifier
import com.heartline.wear.monitor.WatchSettingsStore
import com.heartline.wear.quick.WatchProfileStore
import com.heartline.wear.tile.TileUpdates
import com.heartline.wear.ui.LauncherPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Only acknowledge once the local copy has been removed. Replayed commands just repeat the receipt. */
class WatchErasure(
    private val context: Context,
    private val records: WatchRecordStore,
    private val heart: BackgroundHeart,
    private val settings: WatchSettingsStore,
    private val bp: WatchBpStore,
    private val profile: WatchProfileStore,
    private val link: WatchLinkStore,
    private val launcher: LauncherPrefs,
    private val tiles: TileUpdates,
) {
    private val lock = Mutex()
    private val seen = context.getSharedPreferences("erasure", Context.MODE_PRIVATE)

    suspend fun apply(request: Erasure) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (seen.contains(request.token)) return@withLock
            val notifications = context.getSystemService(NotificationManager::class.java)
            request.recordId?.let { id ->
                records.delete(id)
                request.sessionId?.let {
                    records.deleteSession(it)
                    bp.clearHistory()
                }
                notifications.cancel("bp-$id", 0)
            }
            if (request.clearsHistory) {
                records.deleteThrough(request.throughMs)
                if ((bp.calibration.value?.createdAtMs ?: 0) <= request.throughMs) bp.setCalibration(null)
                bp.clearHistory()
                bp.setPendingCapture(null)
                val reset = request.scope == EraseScope.RESET
                heart.clearHistory {
                    settings.clearHistory(if (reset) request.resetSettings() else settings.settings.value)
                }
                context.getSharedPreferences("help", Context.MODE_PRIVATE).edit().clear().apply()
                notifications.cancel(7198)
                context.getSharedPreferences("watch_alerts", Context.MODE_PRIVATE).edit().clear().apply()
                notifications.activeNotifications.filter {
                    it.notification.channelId == WatchNotifier.CHANNEL_ALERTS && it.postTime <= request.throughMs
                }.forEach { notifications.cancel(it.tag, it.id) }
                if (reset) {
                    launcher.reset()
                    profile.reset()
                    link.update(PhoneStatus())
                    BackgroundMonitoring.sync(context, settings.settings.value)
                }
            }
            if (request.clearsLogs) {
                HLog.clear()
                RawCapture.clear()
                val cache = File(context.cacheDir, "logcat.log.gz")
                check(!cache.exists() || cache.delete())
            }
            check(seen.edit().putBoolean(request.token, true).commit())
            tiles.requestAll("erasure")
        }
    }
}
