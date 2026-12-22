// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import com.heartline.datalayer.diag.HLog
import android.app.Application
import kotlinx.coroutines.Dispatchers
import com.heartline.phone.data.BpRepository
import com.heartline.phone.link.PhoneStatusPublisher
import com.heartline.phone.notify.Reminders
import com.heartline.phone.update.UpdateWorker
import com.heartline.phone.update.UpdateRepository
import com.heartline.phone.update.Updater
import com.heartline.phone.diag.DiagnosticsRepository
import com.heartline.phone.data.ProfileRepository
import com.heartline.shared.diag.Redactor
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import com.heartline.phone.widget.WidgetUpdater
import com.heartline.phone.data.DemoData
import com.heartline.phone.data.HeartRepository
import com.heartline.phone.data.HeartlineDatabase
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.di.APP_SCOPE
import com.heartline.phone.di.phoneModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class PhoneApplication : Application() {
    /** Removes the sample records, alert, heart-rate history and BP calibration older debug builds seeded. */
    private suspend fun purgeDemoData() {
        val db = get<HeartlineDatabase>()
        val records = db.records().deleteDemo()
        val calibrations = db.bp().deleteDemo()
        db.heart().deleteDemoAlerts()
        // Demo minutes have no ids; no real minute could have arrived before this fix (the link never worked).
        db.heart().deleteMinutes()
        HLog.i("Heartline/Data", "purged demo data: records=$records calibrations=$calibrations")
        if (calibrations > 0) get<BpRepository>().resendCalibration(orNull = true)
    }

    override fun onCreate() {
        super.onCreate()
        HLog.init(this, HLog.PHONE_BUDGET_BYTES)
        startKoin {
            androidContext(this@PhoneApplication)
            modules(phoneModule)
        }
        HLog.i("Heartline/App", "phone app ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE}) on ${android.os.Build.MODEL}, API ${android.os.Build.VERSION.SDK_INT}")
        val scope = get<CoroutineScope>(APP_SCOPE)
        scope.launch {
            val settings = get<SettingsRepository>()
            if (settings.claimDemoPurge()) purgeDemoData()
            // Only builds made with -Pheartline.demoData=true start with sample records.
            if (BuildConfig.DEMO_DATA && settings.claimDemoSeed()) {
                DemoData.seedIfEmpty(get<RecordRepository>(), HeartRepository(get()))
            }
        }
        scope.launch {
            try {
                get<com.heartline.phone.emergency.EmergencyCenter>().recover()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                HLog.w("Heartline/Emergency", "Recovery failed: ${failure.javaClass.simpleName}")
            }
        }
        scope.launch { get<com.heartline.phone.notify.AlertDispatcher>().resumePending() }
        get<PhoneStatusPublisher>().start(scope)
        scope.launch(Dispatchers.IO) {
            val link = get<com.heartline.datalayer.DataLayerTransport>()
            if (link.needsRetry) link.recovering.trySend(Unit)
            for (signal in link.recovering) {
                var delayMs = 5000L
                while (true) {
                    kotlinx.coroutines.delay(maxOf(link.waitMs, delayMs))
                    try {
                        if (link.probe() == com.heartline.shared.sync.PeerProbe.REACHABLE) {
                            link.retryAcks()
                            val sync = get<com.heartline.shared.sync.PhoneSyncEngine>()
                            sync.sendStatus(get<PhoneStatusPublisher>().current())
                            sync.sendSettings(get<SettingsRepository>().current())
                            get<ProfileRepository>().resend()
                            get<BpRepository>().resendCalibration(orNull = true)
                            link.recovering.tryReceive()
                            if (!link.needsRetry) break
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        HLog.w("Heartline/Link", "Recovery failed: ${error.javaClass.simpleName}")
                    }
                    if (!link.needsRetry) break
                    delayMs = if (link.waitMs > 0) link.waitMs else (delayMs * 2).coerceAtMost(300000L)
                }
            }
        }
        get<WidgetUpdater>().start(scope)
        scope.launch { Reminders.sync(this@PhoneApplication, get<SettingsRepository>().current()) }
        UpdateWorker.schedule(this, enabled = BuildConfig.UPDATER)
        scope.launch {
            get<UpdateRepository>().recordInstalled()
            // Deletes the downloaded update once it's installed.
            get<Updater>().cleanUp()
        }
        // Diagnostic logs: on for beta users, stable users are asked; names never reach the file.
        get<DiagnosticsRepository>().start(scope)
        get<ProfileRepository>().profile.onEach { HLog.setRedactor(Redactor.of(it)) }.launchIn(scope)
    }
}
