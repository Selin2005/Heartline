// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear.di

import com.heartline.datalayer.diag.HLog
import kotlinx.coroutines.launch
import com.heartline.wear.diag.WatchLogExporter
import com.heartline.wear.diag.RawCapture
import com.heartline.shared.diag.LogFiles
import com.heartline.shared.diag.LogOffload
import com.heartline.datalayer.DataLayerTransport
import com.heartline.shared.sync.PeerBackoff
import com.heartline.shared.sync.Protocol
import com.heartline.shared.sync.SyncTransport
import com.heartline.shared.sync.WatchSyncEngine
import com.heartline.wear.BuildConfig
import com.heartline.wear.data.WatchDatabase
import com.heartline.wear.data.WatchRecordStore
import com.heartline.wear.bp.BpMeasureViewModel
import com.heartline.wear.bp.WatchBpStore
import com.heartline.wear.sensor.AndroidImuRecorder
import com.heartline.wear.sensor.BpAuxSensors
import com.heartline.wear.sensor.SdkBpAuxSensors
import com.heartline.shared.model.Metric
import com.heartline.wear.ecg.EcgMeasureViewModel
import com.heartline.wear.quick.QuickMeasureViewModel
import com.heartline.wear.quick.QuickSources
import com.heartline.wear.quick.WatchProfileStore
import com.heartline.wear.sensor.FakeQuickSource
import com.heartline.wear.sensor.StressSource
import com.heartline.wear.sensor.sdk.SdkBiaSource
import com.heartline.wear.sensor.sdk.SdkSkinTempSource
import com.heartline.wear.sensor.sdk.SdkSpo2Source
import com.heartline.wear.sensor.sdk.readSkinConductance
import com.heartline.wear.sensor.FakePpgSource
import com.heartline.wear.sensor.PpgSource
import com.heartline.wear.sensor.sdk.SdkPpgSource
import com.heartline.wear.monitor.BackgroundHeart
import com.heartline.wear.monitor.BackgroundMonitoring
import com.heartline.wear.monitor.WatchMonitorOutput
import com.heartline.wear.monitor.WatchNotifier
import com.heartline.wear.monitor.WatchSettingsStore
import com.heartline.wear.sensor.FakeHrSource
import com.heartline.wear.sensor.HrSource
import com.heartline.wear.sensor.sdk.SdkHrSource
import com.heartline.wear.ui.HeartRateViewModel
import com.heartline.wear.ui.WatchSettingsViewModel
import com.heartline.wear.sensor.EcgSource
import com.heartline.wear.sensor.FakeEcgSource
import com.heartline.wear.sensor.FakeSensorGateway
import com.heartline.wear.sensor.SyncScheduler
import com.heartline.wear.sensor.sdk.SdkEcgSource
import com.heartline.wear.sync.SyncWorker
import com.heartline.wear.sensor.GatewayState
import com.heartline.wear.sensor.SensorGateway
import com.heartline.wear.sensor.sdk.SdkSensorGateway
import com.heartline.wear.ui.HistoryViewModel
import com.heartline.wear.ui.LauncherViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.encodeToString
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.heartline.datalayer.RemoteOpener
import com.heartline.shared.sync.Hello
import com.heartline.shared.sync.WatchLinkChecker
import com.heartline.wear.MainActivity
import com.heartline.wear.link.AppForeground
import com.heartline.wear.link.PhoneOpener
import com.heartline.wear.link.WatchCommandBus
import com.heartline.wear.link.WatchLinkStore
import com.heartline.wear.ui.setup.SetupGateViewModel
import com.heartline.wear.ui.setup.SetupPermissions
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val APP_SCOPE = named("appScope")

val wearModule = module {
    single(APP_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { WatchDatabase.create(androidContext()) }
    single { com.heartline.wear.data.WatchErasure(androidContext(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { get<WatchDatabase>().records() }
    single { get<WatchDatabase>().messages() }
    single { WatchRecordStore(get(), androidContext().filesDir, get()) }
    single { WatchSettingsStore(androidContext()) }
    single { WatchNotifier(androidContext()) { get<WatchSettingsStore>().settings.value } }
    single { WatchMonitorOutput(get(), get(), get(), get()) } bind com.heartline.wear.monitor.MonitorOutput::class
    single {
        val store = get<WatchSettingsStore>()
        val profile = get<WatchProfileStore>()
        BackgroundHeart(get<WatchMonitorOutput>(), store::activityAt, { profile.profile.value?.age() }, { profile.profile.value?.calcSex }, steps = store::stepsAt) { store.settings.value }
    }
    single<HrSource> {
        if (BuildConfig.USE_FAKE_SENSORS) FakeHrSource() else SdkHrSource(get<SensorGateway>() as SdkSensorGateway)
    }
    single { DataLayerTransport(androidContext(), Protocol.CAPABILITY_PHONE, PeerBackoff()) } bind SyncTransport::class
    single {
        WatchSyncEngine(
            get(),
            get<WatchRecordStore>(),
            onErase = { get<com.heartline.wear.data.WatchErasure>().apply(it) },
            onAlertPost = { get<WatchNotifier>().alert(it.alert, it.expiresAtMs) },
            onAlertCancel = { get<WatchNotifier>().dismiss(it) },
            onRemoteDelete = { get<WatchRecordStore>().delete(it) },
            onSettings = { settings ->
                val store = get<WatchSettingsStore>()
                if (store.offer(settings)) BackgroundMonitoring.sync(androidContext(), settings)
                get<WatchSyncEngine>().sendSettings(store.settings.value)
            },
            onCalibration = { get<WatchBpStore>().setCalibration(it) },
            onProfile = { get<WatchProfileStore>().update(it) },
            // The phone opens screens directly; these messages are the fallback. In the foreground
            // they navigate at once, in the background they leave one deep-linking notification.
            onOpen = { route -> if (AppForeground.resumed) get<WatchCommandBus>().post(route) else get<WatchNotifier>().openRequest(route) },
            onCaptureRequest = { request ->
                get<WatchBpStore>().setPendingCapture(request)
                if (AppForeground.resumed) {
                    get<WatchCommandBus>().post(MainActivity.ROUTE_BP_CALIBRATION)
                } else {
                    get<WatchNotifier>().calibrationRequest(request.round)
                }
            },
            onStatus = { get<WatchLinkStore>().update(it) },
            // The phone's Export logs: answer on a channel, off the listener's thread.
            onLogRequest = { request ->
                get<CoroutineScope>(APP_SCOPE).launch(Dispatchers.IO) {
                    val engine = get<WatchSyncEngine>()
                    val exporter = get<WatchLogExporter>()
                    val segment = request.segment
                    when {
                        request.delete -> {
                            HLog.clear()
                            RawCapture.clear()
                        }
                        request.manifest -> engine.sendLogs(request.requestId, Protocol.json.encodeToString(exporter.manifest()).encodeToByteArray())
                        // A segment that's gone (trimmed since the manifest) goes out empty; the phone marks it missing.
                        segment != null -> engine.sendLogSegment(request.requestId, exporter.segment(segment)?.inputStream() ?: ByteArray(0).inputStream())
                        else -> engine.sendLogs(request.requestId, exporter.wholeLog().encodeToByteArray())
                    }
                }
            },
            onArchiveAck = { get<LogOffload>().onAck(it) },
            onMeasureCancel = { get<com.heartline.wear.remote.RemoteMeasureCoordinator>().onCancel(it.sessionId) },
            onError = { path, error -> HLog.w("Heartline/Sync", "could not handle $path", error) },
        )
    }
    single { WatchLogExporter(androidContext(), get(), get()) }
    // Finished log segments and raw sessions go to the phone, oldest first, and are deleted once it confirms.
    single {
        LogOffload(
            pending = {
                (HLog.segmentFiles().map { LogFiles.LOG to it } + RawCapture.files().map { LogFiles.RAW to it })
                    .sortedBy { it.second.lastModified() }
            },
            send = { type, file -> file.exists() && get<WatchSyncEngine>().sendArchive(type, file.name, file.inputStream()) },
        )
    }
    single { WatchLinkStore(androidContext()) }
    single {
        com.heartline.wear.remote.RemoteMeasureCoordinator(
            sendState = { get<WatchSyncEngine>().sendMeasureState(it) },
            sendResult = { result ->
                // Through the outbox: it reaches the phone even after a moment out of range.
                get<com.heartline.wear.data.WatchRecordStore>().enqueueMessage(
                    result.id,
                    Protocol.MEASURE_RESULT,
                    Protocol.json.encodeToString(result).encodeToByteArray(),
                )
                get<SyncScheduler>().schedule()
            },
            scope = get(APP_SCOPE),
        )
    }
    single { WatchCommandBus() }
    single { RemoteOpener(androidContext(), get()) }
    single { PhoneOpener(get(), get()) }
    single {
        WatchLinkChecker(
            get<DataLayerTransport>(),
            get(),
            get<WatchLinkStore>().latest,
            hello = {
                Hello(
                    appVersion = BuildConfig.VERSION_NAME,
                    capabilities = (get<SensorGateway>().state.value as? GatewayState.Connected)?.trackers
                        ?.let { com.heartline.shared.sensor.MetricRequirements.supportedMetrics(it) }.orEmpty(),
                    sensorServiceVersion = (get<SensorGateway>().state.value as? GatewayState.Connected)?.serviceVersion,
                    deviceName = Build.MODEL,
                    settings = get<WatchSettingsStore>().settings.value,
                    features = buildList {
                        add(com.heartline.shared.sync.Features.MONITOR_ACK)
                        add(com.heartline.shared.sync.Features.WATCH_ALERTS)
                        add(com.heartline.shared.sync.Features.REMOTE_MEASURE)
                        if (!BackgroundMonitoring.canRun(androidContext()) || !BackgroundMonitoring.hasBackgroundPermission(androidContext())) {
                            add(com.heartline.shared.sync.Features.MONITOR_PERMISSION_REQUIRED)
                        }
                    },
                )
            },
            log = { HLog.i("Heartline/Link", it) },
        )
    }
    single<SensorGateway> {
        // Debug builds use real sensors when the build flag is off; see BuildConfig.USE_FAKE_SENSORS.
        if (BuildConfig.USE_FAKE_SENSORS) FakeSensorGateway() else SdkSensorGateway(androidContext()) { get<HrSource>().isActive }
    }
    single<EcgSource> {
        if (BuildConfig.USE_FAKE_SENSORS) FakeEcgSource() else SdkEcgSource(get<SensorGateway>() as SdkSensorGateway)
    }
    single { SyncScheduler { SyncWorker.enqueue(androidContext()) } }
    single { WatchBpStore(androidContext()) }
    single { WatchProfileStore(androidContext()) }
    single { com.heartline.wear.tile.TileUpdates(androidContext(), get(), get(), get()) }
    single { com.heartline.wear.tile.TileDataLoader(androidContext(), get(), get(), get(), get()) }
    single {
        val hr = StressSource(
            get(),
            skinConductance = { (get<SensorGateway>() as? SdkSensorGateway)?.readSkinConductance() },
            scorer = { rmssd, bpm ->
                val history = get<WatchSettingsStore>().stress
                val today = java.time.LocalDate.now().toEpochDay()
                com.heartline.shared.stress.StressBaseline.score(rmssd, bpm, com.heartline.shared.stress.StressBaseline.normal(history, today))
            },
        )
        if (BuildConfig.USE_FAKE_SENSORS) {
            QuickSources(FakeQuickSource.all() + hr)
        } else {
            val gateway = get<SensorGateway>() as SdkSensorGateway
            QuickSources(listOf(SdkSpo2Source(gateway), SdkSkinTempSource(gateway), SdkBiaSource(gateway), hr))
        }
    }
    single<PpgSource> {
        if (BuildConfig.USE_FAKE_SENSORS) FakePpgSource() else SdkPpgSource(get<SensorGateway>() as SdkSensorGateway)
    }
    single { com.heartline.wear.ui.LauncherPrefs(androidContext()) }
    viewModel { LauncherViewModel(get(), get(), get(), get(), get()) }
    viewModel {
        val context = androidContext()
        SetupGateViewModel(get(), get(), get(), get()) {
            SetupPermissions.required.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        }
    }
    viewModel { HistoryViewModel(get()) }
    viewModel { HeartRateViewModel(get()) }
    viewModel { com.heartline.wear.remote.HeartRateCheckViewModel(get(), get(), get()) }
    viewModel {
        WatchSettingsViewModel(get(), get()) { changed ->
            BackgroundMonitoring.sync(androidContext(), changed)
            get<WatchSyncEngine>().sendSettings(changed)
        }
    }
    viewModel {
        val gateway = get<SensorGateway>() as? SdkSensorGateway
        BpMeasureViewModel(
            get(),
            get(),
            get(),
            get(),
            imu = AndroidImuRecorder(androidContext()),
            ecg = get<EcgSource>(),
            aux = if (BuildConfig.USE_FAKE_SENSORS || gateway == null) BpAuxSensors.NONE else SdkBpAuxSensors(gateway),
            heightCm = { get<WatchProfileStore>().profile.value?.heightCm?.toDouble()?.takeIf { it > 0 } },
            device = Build.MODEL,
            appVersion = BuildConfig.VERSION_NAME,
        )
    }
    viewModel { params -> QuickMeasureViewModel(get<QuickSources>()[params.get<Metric>()]!!, get(), get(), get()) }
    viewModel { EcgMeasureViewModel(get(), get(), get(), onResult = get<WatchSettingsStore>()::noteEcg) }
}
