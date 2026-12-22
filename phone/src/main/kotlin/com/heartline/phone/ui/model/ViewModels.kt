// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.model

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.heartline.phone.data.BpRepository
import com.heartline.phone.export.DataExporter
import com.heartline.phone.data.HeartRepository
import com.heartline.shared.model.RecordSummary
import com.heartline.phone.data.RecordRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.shared.hr.MonitorSettings
import com.heartline.shared.model.Metric
import com.heartline.phone.data.ProfileRepository
import com.heartline.phone.ui.settings.SettingChange
import com.heartline.phone.link.OpenResult
import com.heartline.phone.link.PhoneStatusPublisher
import com.heartline.phone.link.WatchLinkUi
import com.heartline.phone.link.WatchOpener
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import com.heartline.shared.model.RecordKind
import com.heartline.shared.model.Symptom
import com.heartline.shared.sync.PhoneSyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val WHILE_SUBSCRIBED = SharingStarted.WhileSubscribed(5_000)

/** ECG list for the ECG home and history screens; the latest record also carries its waveform. */
@OptIn(ExperimentalCoroutinesApi::class)
class EcgListViewModel(private val repository: RecordRepository, private val formatter: RecordFormatter) : ViewModel() {
    val state: StateFlow<EcgListState> = repository.observe(RecordKind.ECG)
        .flatMapLatest { records ->
            flow {
                val latestWave = records.firstOrNull()?.let { repository.displayWave(it) }
                emit(
                    EcgListState(
                        records.mapIndexed { i, r -> formatter.ecg(r, if (i == 0) latestWave else null) },
                        loading = false,
                    ),
                )
            }
        }
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, EcgListState())
}

@OptIn(ExperimentalCoroutinesApi::class)
class EcgDetailViewModel(
    private val id: String,
    private val repository: RecordRepository,
    private val sync: PhoneSyncEngine,
    private val formatter: RecordFormatter,
) : ViewModel() {
    val state: StateFlow<EcgRecordUi?> = repository.observe(id)
        .flatMapLatest { record -> flow { emit(record?.let { formatter.ecg(it, repository.displayWave(it)) }) } }
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, null)

    fun updateSymptoms(symptoms: List<Symptom>) = viewModelScope.launch { repository.updateEcgSymptoms(id, symptoms, null) }

    /** Deletes here and asks the watch to drop its copy too. */
    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        sync.requestDelete(id)
        onDone()
    }
}

class HomeViewModel(
    repository: RecordRepository,
    heart: HeartRepository,
    settings: SettingsRepository,
    bp: BpRepository,
    formatter: RecordFormatter,
    profiles: com.heartline.phone.data.ProfileRepository? = null,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val profile = profiles?.profile ?: kotlinx.coroutines.flow.flowOf(null)

    private val others = combine(
        repository.observe(RecordKind.SPO2),
        repository.observe(RecordKind.SKIN_TEMPERATURE),
        repository.observe(RecordKind.BODY_COMPOSITION),
        repository.observe(RecordKind.STRESS),
        combine(heart.backgroundLatest, settings.monitor) { latest, prefs -> latest to prefs.temperatureFahrenheit },
    ) { spo2, temp, body, stress, (background, fahrenheit) ->
        buildMap {
            listOf(Metric.SPO2 to spo2, Metric.SKIN_TEMPERATURE to temp, Metric.BODY_COMPOSITION to body, Metric.STRESS to stress).forEach { (metric, list) ->
                MetricFormat.readings(list.take(8), formatter, fahrenheit).firstOrNull()?.let { r ->
                    put(metric, TileValue(r.value, r.unit, "${r.date} ${r.time}", r.details.firstOrNull()?.second))
                }
                // The watch's background reading, when newer than the last measurement.
                BackgroundReadings.tile(metric, background, list.firstOrNull()?.entity?.startedAtMs ?: 0, formatter, fahrenheit)?.let { put(metric, it) }
            }
        }
    }

    val state: StateFlow<HomeState> = combine(
        repository.observe(RecordKind.ECG),
        heart.latestMinute,
        settings.monitor,
        combine(bp.readings, bp.calibration) { r, c -> r to c },
        others,
    ) { records, minute, _, (bpReadings, calibration), otherTiles ->
        val latest = records.firstOrNull()
        val tiles = buildMap {
            putAll(otherTiles)
            bpReadings.firstOrNull()?.let { r ->
                val s = r.summary as RecordSummary.BloodPressure
                val detail = if (calibration?.isValid(now()) == true) {
                    formatter.calibrationDaysLeft(calibration.daysLeft(now()))
                } else {
                    formatter.calibrationNeeded
                }
                put(
                    Metric.BLOOD_PRESSURE,
                    TileValue("${s.systolic}/${s.diastolic}", "mmHg", "${formatter.date(r.entity.startedAtMs)} ${formatter.time(r.entity.startedAtMs)}", detail),
                )
            }
            minute?.let {
                put(Metric.HEART_RATE, TileValue("${it.avgBpm}", "bpm", "${formatter.date(it.minuteStartMs)} ${formatter.time(it.minuteStartMs)}"))
            }
        }
        HomeState(
            latestEcg = latest?.let { formatter.ecg(it, repository.displayWave(it)) },
            tiles = tiles,
        )
    }.combine(profile) { home, p ->
        val local = java.time.Instant.ofEpochMilli(now()).atZone(java.time.ZoneId.systemDefault())
        home.copy(
            name = p?.displayName?.takeIf { it.isNotBlank() },
            dayPart = com.heartline.shared.profile.DayPart.of(local.hour),
            birthday = p?.isBirthday(local.toLocalDate()) == true,
        )
    }.stateIn(viewModelScope, WHILE_SUBSCRIBED, HomeState())
}

class SettingsViewModel(
    private val repository: RecordRepository,
    private val heart: HeartRepository,
    private val privacy: com.heartline.phone.data.PrivacyManager,
    private val settings: SettingsRepository,
    private val sync: PhoneSyncEngine,
    private val onApplied: (MonitorSettings) -> Unit = {},
) : ViewModel() {
    val heartLimits: StateFlow<com.heartline.shared.hr.HeartLimits?> = settings.heartLimits.stateIn(viewModelScope, WHILE_SUBSCRIBED, null)

    val vitalsLimits: StateFlow<com.heartline.shared.vitals.VitalsLimits?> = settings.vitalsLimits.stateIn(viewModelScope, WHILE_SUBSCRIBED, null)

    val stressLimits: StateFlow<com.heartline.shared.stress.StressLimits?> = settings.stressLimits.stateIn(viewModelScope, WHILE_SUBSCRIBED, null)

    val sharing: StateFlow<SettingsRepository.SharingPrefs> = settings.sharing.stateIn(viewModelScope, WHILE_SUBSCRIBED, SettingsRepository.SharingPrefs())

    fun setAiPrompt(prompt: String?) = viewModelScope.launch { settings.setAiPrompt(prompt) }

    fun setAiLanguage(code: String) = viewModelScope.launch { settings.setAiLanguage(code) }
    fun setAiEnabled(on: Boolean) = viewModelScope.launch { settings.setAiEnabled(on) }
    fun setAiAttachPdf(on: Boolean) = viewModelScope.launch { settings.setAiAttachPdf(on) }

    fun setReportName(choice: com.heartline.shared.profile.ReportName) = viewModelScope.launch { settings.setReportName(choice) }

    suspend fun retrySync() = runCatching { sync.sendSettings(settings.current()) }.getOrDefault(false)

    private val failure = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val saveErrors: kotlinx.coroutines.flow.Flow<Unit> = failure

    fun change(change: SettingChange) = viewModelScope.launch {
        val next = try {
            settings.update { change.applyTo(it) }
        } catch (_: java.io.IOException) {
            failure.emit(Unit)
            return@launch
        }
        onApplied(next)
        runCatching { sync.sendSettings(next) }
    }

    fun export(exporter: DataExporter, onReady: (Intent) -> Unit) = viewModelScope.launch {
        val file = withContext(Dispatchers.IO) { exporter.export(repository.all(), background = heart.backgroundAll()) }
        onReady(exporter.shareIntent(file))
    }

    /** The CSV under a chosen name, for the share sheet. */
    suspend fun exportFile(exporter: DataExporter, fileName: String) = withContext(Dispatchers.IO) {
        exporter.export(repository.all(), fileName, heart.backgroundAll())
    }

    fun deleteAll() = privacy.clear(com.heartline.shared.sync.EraseScope.HISTORY)
}

/** "Record on watch" buttons: asks the watch to show a tap-to-open notification. */
/** "Measure on watch" buttons: opens the screen on the watch and reports how it went. */
class OpenOnWatchViewModel(private val opener: WatchOpener) : ViewModel() {
    private val results = MutableSharedFlow<OpenResult>(extraBufferCapacity = 4)
    val events: SharedFlow<OpenResult> = results.asSharedFlow()

    fun open(route: String) = viewModelScope.launch { results.emit(opener.open(route)) }
}

/** The watch connection card (Home, onboarding). Re-probed whenever the screen asks. */
class WatchLinkViewModel(private val opener: WatchOpener, status: PhoneStatusPublisher) : ViewModel() {
    private val probe = MutableStateFlow<WatchLinkUi?>(null)
    val link: StateFlow<WatchLinkUi?> = probe.asStateFlow()
    val setupComplete: StateFlow<Boolean> = status.status.map { it.setupComplete }.stateIn(viewModelScope, WHILE_SUBSCRIBED, false)

    private var checking: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            opener.restored.collect {
                if (checking?.isActive != true && probe.subscriptionCount.value > 0) refresh()
            }
        }
    }

    fun refresh() = check(false)
    fun diagnose() = check(true)

    private fun check(test: Boolean): kotlinx.coroutines.Job {
        checking?.cancel()
        return viewModelScope.launch {
            if (test) probe.value = null
            var state = opener.probe()
            if (test && state.probe == com.heartline.shared.sync.PeerProbe.REACHABLE) {
                val replied = opener.checkReply()
                state = opener.probe()
                if (!replied && state.probe == com.heartline.shared.sync.PeerProbe.REACHABLE) {
                    state = state.copy(probe = com.heartline.shared.sync.PeerProbe.LIMITED, details = "No reply · Check the watch app version\n" + state.details)
                }
            }
            probe.value = state
        }.also { checking = it }
    }

    fun openWatchApp() = viewModelScope.launch { opener.open("") }
}

class OnboardingViewModel(private val settings: SettingsRepository) : ViewModel() {
    val step = settings.introduction.map<Int, Int?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun move(index: Int) = viewModelScope.launch { settings.step(index) }

    val onboarded: StateFlow<Boolean?> = settings.onboarded.map<Boolean, Boolean?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null while loading; the accepted terms version otherwise (0 = never accepted). */
    val acceptedTerms: StateFlow<Int?> = settings.acceptedTermsVersion.map<Int, Int?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun finish() = viewModelScope.launch { settings.setOnboarded() }

    fun acceptTerms() = viewModelScope.launch { settings.acceptTerms() }

    /** Null while loading; the monitoring setup version gone through (0 = never). */
    val monitoringSetup: StateFlow<Int?> = settings.monitoringSetupVersion.map<Int, Int?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

/**
 * The monitoring setup (first run, once after an update, and Settings → Your health answers):
 * saves the chosen settings, sends them to the watch and marks the setup done.
 */
class MonitoringSetupViewModel(
    private val settings: SettingsRepository,
    private val sync: PhoneSyncEngine,
    private val onApplied: (MonitorSettings) -> Unit = {},
) : ViewModel() {
    /** Null while loading. */
    val current: StateFlow<MonitorSettings?> = settings.monitor.map<MonitorSettings, MonitorSettings?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun completeUpgrade() = viewModelScope.launch { settings.setMonitoringSetupDone() }

    fun finish(base: MonitorSettings, result: MonitorSettings, editing: Boolean, upgrade: Boolean, failed: () -> Unit, onDone: () -> Unit) = viewModelScope.launch {
        val next = try {
            settings.update(completeSetup = !editing) {
                com.heartline.phone.ui.onboarding.MonitoringSetup.merge(base, result, it, editing || upgrade)
            }
        } catch (_: java.io.IOException) {
            failed()
            return@launch
        }
        onApplied(next)
        onDone()
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            kotlinx.coroutines.withTimeoutOrNull(5000) { runCatching { sync.sendSettings(next) } }
        }
    }
}
