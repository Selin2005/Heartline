// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.di

import com.heartline.datalayer.diag.HLog
import com.heartline.phone.BuildConfig
import com.heartline.phone.update.ReleaseSource
import com.heartline.phone.diag.DiagnosticsRepository
import com.heartline.phone.diag.DiagnosticsViewModel
import com.heartline.phone.diag.PhoneLogExporter
import com.heartline.shared.diag.RemoteLogs
import com.heartline.shared.diag.WatchLogArchive
import com.heartline.phone.sync.WatchLogInbox
import com.heartline.phone.update.UpdateRepository
import com.heartline.phone.update.Updater
import com.heartline.phone.update.UpdatesViewModel
import com.heartline.phone.update.WorkManagerDownloads
import com.heartline.datalayer.DataLayerTransport
import com.heartline.datalayer.RemoteOpener
import com.heartline.phone.link.PhoneStatusPublisher
import com.heartline.phone.link.WatchOpener
import com.heartline.phone.notify.Reminders
import com.heartline.phone.ui.model.WatchLinkViewModel
import com.heartline.phone.R
import com.heartline.phone.data.ErasureQueue
import com.heartline.phone.data.PrivacyManager
import com.heartline.phone.data.HeartlineDatabase
import com.heartline.phone.bp.PapageiEmbedder
import com.heartline.phone.ecg.EcgSecondOpinion
import com.heartline.phone.data.BpRepository
import com.heartline.phone.data.HeartRepository
import com.heartline.phone.data.ProfileRepository
import com.heartline.phone.export.DataExporter
import com.heartline.phone.ui.model.OnboardingViewModel
import com.heartline.phone.ui.model.OpenOnWatchViewModel
import com.heartline.phone.ui.model.BodyCompositionViewModel
import com.heartline.phone.ui.model.MetricDetailViewModel
import com.heartline.phone.ui.model.ProfileViewModel
import com.heartline.phone.ui.model.BpHomeViewModel
import com.heartline.phone.ui.model.CalibrationViewModel
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.notify.PhoneNotifier
import com.heartline.phone.notify.AlertDispatcher
import com.heartline.phone.ui.model.AlertsViewModel
import com.heartline.phone.ui.model.HeartRateViewModel
import com.heartline.phone.data.WaveStore
import com.heartline.phone.report.EcgReportBuilder
import com.heartline.phone.ui.model.EcgDetailViewModel
import com.heartline.phone.ui.model.EcgListViewModel
import com.heartline.phone.ui.model.HomeViewModel
import com.heartline.phone.ui.model.RecordFormatter
import com.heartline.phone.ui.model.SettingsViewModel
import com.heartline.shared.bp.MorphologyEmbedder
import com.heartline.shared.model.RecordMeta
import com.heartline.shared.sync.PhoneSyncEngine
import com.heartline.shared.sync.RecordSink
import com.heartline.shared.sync.Protocol
import com.heartline.shared.sync.SyncTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.RecordKind
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val APP_SCOPE = named("appScope")

/** The phone keeps up to this much of the watch's moved log segments and raw sessions. */
private const val WATCH_ARCHIVE_BYTES = 300L * 1024 * 1024

/** Raw blood-pressure session logs (filesDir). */
private const val BP_SESSIONS = "bp-sessions"

val phoneModule = module {
    single(APP_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { com.heartline.phone.emergency.EmergencyCenter(androidContext(), get(), get(), get(), get(), get(APP_SCOPE)) }
    single { HeartlineDatabase.create(androidContext()) }
    single { ErasureQueue(androidContext()) }
    single { PrivacyManager(androidContext(), get(APP_SCOPE), get(), get(), get(), get(), get(), get(), get(), get(), get()) { get() } }
    single { get<HeartlineDatabase>().records() }
    single { WaveStore(androidContext().filesDir) }
    single { RecordRepository(get(), get()) }
    single { DataLayerTransport(androidContext(), Protocol.CAPABILITY_WATCH) } bind SyncTransport::class
    single { PhoneNotifier(androidContext()) }
    single { AlertDispatcher(get(), get(), get(), get(), get(APP_SCOPE), get()) }
    single { EcgSecondOpinion.fromAssets(androidContext()) }
    single { get<HeartlineDatabase>().heart() }
    single {
        HeartRepository(
            get(),
            persist = { alert, row -> get<com.heartline.phone.emergency.EmergencyCenter>().store(alert, row) },
            onAlert = { alert -> get<AlertDispatcher>().dispatch(alert.id) },
            onRead = { get<AlertDispatcher>().dismiss(it) },
            onLimits = { limits -> get<SettingsRepository>().saveHeartLimits(limits) },
            onVitalsLimits = { limits -> get<SettingsRepository>().saveVitalsLimits(limits) },
            onStressLimits = { limits -> get<SettingsRepository>().saveStressLimits(limits) },
            watchVersion = { get<UpdateRepository>().prefs.first().watchVersion },
            settings = { get<SettingsRepository>().monitor.first() },
            age = { get<ProfileRepository>().profile.first()?.age() },
            symptomTimes = { from ->
                // Symptoms are tagged on ECGs: how the wearer felt when they took one.
                get<RecordRepository>().observe(RecordKind.ECG).first()
                    .filter { r -> r.entity.startedAtMs >= from && (r.summary as? RecordSummary.Ecg)?.symptoms?.any { it in HeartRepository.FELT } == true }
                    .map { it.entity.startedAtMs }
            },
        )
    }
    single { SettingsRepository(androidContext()) }
    single { UpdateRepository(androidContext(), BuildConfig.VERSION_NAME) }
    single { ReleaseSource("Heartline/${BuildConfig.VERSION_NAME} (Android)") }
    single { Updater(androidContext(), get(), get(), BuildConfig.VERSION_NAME, enabled = BuildConfig.UPDATER) }
    single { RemoteLogs(send = { get<PhoneSyncEngine>().requestLogs(it) }) }
    // The watch's finished log segments and raw sensor sessions, moved here as they're done.
    single { WatchLogArchive(java.io.File(androidContext().filesDir, "watch-logs"), WATCH_ARCHIVE_BYTES) }
    single { WatchLogInbox(get(), canStore = { get<ErasureQueue>().canStoreLogs() }) { ack -> get<PhoneSyncEngine>().ackArchive(ack) } }
    single {
        DiagnosticsRepository(
            androidContext(),
            get(),
            get(),
            BuildConfig.VERSION_NAME,
            get(),
            sendSettings = { settings -> get<PhoneSyncEngine>().sendSettings(settings) },
            archive = get(),
            queue = get(),
        )
    }
    single {
        PhoneLogExporter(
            androidContext(),
            get(),
            get(),
            get(),
            archive = get(),
            records = get(),
            bpSessions = java.io.File(androidContext().filesDir, BP_SESSIONS),
            bpData = { get<BpRepository>().diagnosticsFiles() },
            linkReport = {
                val center = get<com.heartline.phone.emergency.EmergencyCenter>()
                val state = runCatching { center.readiness(center.config()) }.getOrDefault("Unavailable")
                get<DataLayerTransport>().diagnostics() + " · Emergency: $state · SEND_SMS granted=" +
                    (androidContext().checkSelfPermission(android.Manifest.permission.SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            },
        )
    }
    single { get<HeartlineDatabase>().bp() }
    single {
        // PaPaGei is loaded on first use (only once there are enough cuff checks to train on).
        val papagei by lazy { PapageiEmbedder.fromAssets(androidContext()) }
        BpRepository(
            get(),
            get(),
            onSafety = { id, at, reading -> get<HeartRepository>().pressureAlert(id, at, reading) },
            embedders = { listOfNotNull(MorphologyEmbedder, papagei) },
            sessionsDir = java.io.File(androidContext().filesDir, BP_SESSIONS),
        ) { get() }
    }
    single { ProfileRepository(androidContext()) { get() } }
    single {
        val records = get<RecordRepository>()
        PhoneSyncEngine(
            get(),
            // Blood-pressure readings are also handed to the BP repository (refinement, safety notice).
            object : RecordSink by records {
                override suspend fun save(meta: RecordMeta, wave: FloatArray?) {
                    records.save(meta, wave)
                    runCatching { get<BpRepository>().onRecordSaved(meta, wave) }.onFailure { HLog.w("Heartline/BP", "refine failed", it) }
                    runCatching { get<EcgSecondOpinion>().onRecordSaved(records, meta, wave) }.onFailure { HLog.w("Heartline/ECG", "second opinion failed", it) }
                    runCatching { get<ProfileRepository>().onRecordSaved(meta) }.onFailure { HLog.w("Heartline/Body", "weight update failed", it) }
                }
            },
            get<HeartRepository>(),
            erasures = get<ErasureQueue>(),
            onEraseAck = { get<ErasureQueue>().acknowledge(it) },
            onDeleteRecord = { get<PrivacyManager>().deleteRecord(it) },
            onHello = { hello ->
                get<ErasureQueue>().retry()
                // The watch says hello on start and on every link check: reply with everything it gates on.
                HLog.i("Heartline/Link", "Watch hello: protocol=${hello.protocol} app=${hello.appVersion}")
                get<UpdateRepository>().setWatchVersion(hello.appVersion)
                get<com.heartline.phone.measure.WatchFeatures>().set(hello.features)
                val sync = get<PhoneSyncEngine>()
                // Settings changed on the watch while the phone was away may be newer than ours.
                hello.settings?.let { if (get<SettingsRepository>().applyRemote(it)) Reminders.sync(androidContext(), get<SettingsRepository>().current()) }
                sync.sendStatus(get<PhoneStatusPublisher>().current())
                sync.sendSettings(get<SettingsRepository>().current())
                get<BpRepository>().resendCalibration(orNull = true)
                get<ProfileRepository>().resend()
            },
            onAlertRead = { get<HeartRepository>().markAlertRead(it) },
            onCaptureResult = { get<BpRepository>().onCaptureResult(it) },
            onSetupRequest = { get<PhoneNotifier>().setupRequest(it.target) },
            onSettings = { incoming ->
                if (get<SettingsRepository>().applyRemote(incoming, echo = true)) {
                    val applied = get<SettingsRepository>().current()
                    Reminders.sync(androidContext(), applied)
                    if (applied != incoming) get<PhoneSyncEngine>().sendSettings(applied)
                }
            },
            // Raw blood-pressure session logs (every sensor), kept for the export.
            onSessionLog = { id, bytes ->
                val queue = get<ErasureQueue>()
                if (!queue.removed(id)) get<BpRepository>().saveSession(id, bytes, queue.throughMs)
            },
            onLogs = { requestId, text -> get<RemoteLogs>().onLogs(requestId, text) },
            onLogSegment = { requestId, input -> get<RemoteLogs>().onSegment(requestId, input) },
            onArchive = { type, name, input -> get<WatchLogInbox>().receive(type, name, input) },
            onMeasureState = { get<com.heartline.phone.measure.MeasureSessionManager>().onState(it) },
            onMeasureResult = { get<com.heartline.phone.measure.MeasureSessionManager>().onResult(it) },
            onError = { path, error -> HLog.w("Heartline/Sync", "could not handle $path", error) },
        )
    }
    single { PhoneStatusPublisher(get(), get(), get(), { get() }) }
    single { RemoteOpener(androidContext(), get()) }
    single { WatchOpener(get(), get()) { get() } }
    single { com.heartline.phone.measure.WatchFeatures(androidContext()) }
    single {
        val records = get<RecordRepository>()
        val transport = get<DataLayerTransport>()
        com.heartline.phone.measure.MeasureSessionManager(
            probe = { transport.probe() },
            features = { get<com.heartline.phone.measure.WatchFeatures>().get() },
            calibrated = { get<BpRepository>().calibration.first()?.isValid(System.currentTimeMillis()) == true },
            open = { route -> get<RemoteOpener>().open(com.heartline.datalayer.DeepLinks.watch(route)) },
            cancelOnWatch = { get<PhoneSyncEngine>().cancelMeasure(it) },
            recordSince = { metric, since ->
                val kind = com.heartline.shared.model.RecordKind.entries.firstOrNull { it.metric == metric }
                kind?.let { k -> records.observe(k).first().firstOrNull { it.entity.startedAtMs >= since }?.let { it.id to it.summary } }
            },
            scope = get(APP_SCOPE),
        )
    }
    factory {
        val ctx = androidContext()
        RecordFormatter(
            ctx.getString(R.string.date_today),
            ctx.getString(R.string.date_yesterday),
            ctx.getString(R.string.home_bp_calibration_left).replace("%1\$d", "%d"),
            ctx.getString(R.string.bp_needs_calibration),
            ctx.getString(R.string.vitals_background_title),
        )
    }
    viewModel { HomeViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { EcgListViewModel(get(), get()) }
    single { EcgReportBuilder(androidContext()) }
    single { com.heartline.phone.report.PosturalReportBuilder(androidContext(), BuildConfig.VERSION_NAME) }
    viewModel { params -> EcgDetailViewModel(params.get(), get(), get(), get()) }
    viewModel { SettingsViewModel(get(), get(), get(), get(), get()) { Reminders.sync(androidContext(), it) } }
    viewModel {
        HeartRateViewModel(
            get(),
            get(),
            profile = get<ProfileRepository>().profile.map { it?.age() to it?.calcSex },
            settings = get<SettingsRepository>().monitor,
            watchLimits = get<SettingsRepository>().heartLimits,
            checks = get<RecordRepository>().observe(com.heartline.shared.model.RecordKind.HEART_RATE).map { list ->
                list.mapNotNull { r -> (r.summary as? com.heartline.shared.model.RecordSummary.HeartRate)?.let { r.entity.startedAtMs to it } }
            },
        )
    }
    viewModel {
        com.heartline.phone.ui.model.PosturalViewModel(get(), get(), age = get<ProfileRepository>().profile.map { it?.age() })
    }
    viewModel { UpdatesViewModel(get(), get(), BuildConfig.VERSION_NAME, WorkManagerDownloads(androidContext()), get()) }
    viewModel { DiagnosticsViewModel(get(), get(), get()) }
    viewModel { BpHomeViewModel(get(), get()) }
    viewModel { CalibrationViewModel(get(), openOnWatch = { get<WatchOpener>().open(it) }, measure = get()) }
    viewModel { params ->
        val settings = get<SettingsRepository>()
        MetricDetailViewModel(params.get(), get(), get(), get(), settings.vitalsLimits, settings.stressLimits, settings.monitor.map { it.spo2Interval }, fahrenheit = settings.monitor.map { it.temperatureFahrenheit })
    }
    viewModel { BodyCompositionViewModel(get(), get(), get()) }
    viewModel { ProfileViewModel(get()) }
    viewModel { OpenOnWatchViewModel(get()) }
    viewModel { WatchLinkViewModel(get(), get()) }
    viewModel { com.heartline.phone.ui.share.ShareViewModel(get(), get()) }
    viewModel { OnboardingViewModel(get()) }
    viewModel { com.heartline.phone.ui.model.MonitoringSetupViewModel(get(), get()) { Reminders.sync(androidContext(), it) } }
    single { DataExporter(androidContext()) }
    single { com.heartline.phone.widget.WidgetDataSource(get(), get(), get(), { get() }, profiles = get(), settings = get()) }
    single { com.heartline.phone.widget.WidgetUpdater(androidContext(), get(), get(), get(), get(), get()) }
    viewModel {
        AlertsViewModel(
            get(),
            get(),
            get<RecordRepository>().observe(RecordKind.ECG).map { list ->
                list.mapNotNull { r -> (r.summary as? RecordSummary.Ecg)?.result?.let { r.entity.startedAtMs to it } }
            },
        )
    }
}
