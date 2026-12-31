// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.heartline.phone.ui.OneUiBottomBar
import com.heartline.phone.ui.Routes
import com.heartline.phone.ui.ecg.EcgDetailScreen
import com.heartline.phone.ui.ecg.EcgHistoryScreen
import com.heartline.phone.ui.ecg.EcgHomeScreen
import com.heartline.phone.ui.home.HomeScreen
import com.heartline.phone.ui.onboarding.OnboardingScreen
import com.heartline.phone.ui.bp.BpCalibrationScreen
import com.heartline.phone.ui.bp.BpHomeScreen
import com.heartline.phone.ui.about.AboutScreen
import com.heartline.phone.data.AlertEntity
import com.heartline.phone.ui.history.HistoryFilter
import com.heartline.phone.ui.history.HistoryPage
import com.heartline.phone.ui.history.HistoryScreen
import com.heartline.phone.ui.history.FilterPanel
import com.heartline.phone.ui.history.FilterSelection
import com.heartline.phone.ui.history.ReportsScreen
import com.heartline.phone.ui.history.ReportInputs
import com.heartline.phone.ui.history.Timeline
import com.heartline.phone.ui.history.buildReport
import com.heartline.phone.ui.history.DateFilter
import com.heartline.phone.ui.history.Period
import com.heartline.phone.ui.history.ResultFilter
import com.heartline.phone.ui.history.Source
import com.heartline.phone.ui.history.TimelineEntry
import com.heartline.phone.ui.history.withEvents
import com.heartline.phone.ui.model.AlertUi
import com.heartline.shared.model.Metric
import java.time.LocalDate
import java.time.ZoneOffset
import com.heartline.phone.ui.body.BodyCompositionScreen
import com.heartline.phone.ui.metric.MetricDetailScreen
import com.heartline.phone.ui.profile.ProfileScreen
import com.heartline.shared.profile.Gender
import com.heartline.phone.link.WatchLinkUi
import com.heartline.shared.sync.PeerProbe
import com.heartline.shared.profile.UserProfile
import com.heartline.phone.ui.model.BpHomeUi
import com.heartline.phone.ui.model.CalibrationUi
import com.heartline.phone.ui.heart.HeartRateScreen
import com.heartline.phone.ui.model.EcgListState
import com.heartline.phone.ui.model.HeartRateUi
import com.heartline.phone.ui.model.HomeState
import com.heartline.phone.ui.settings.SettingsScreen
import com.heartline.phone.legal.BundledDoc
import com.heartline.phone.ui.legal.LegalDocumentScreen
import com.heartline.phone.ui.legal.TermsScreen
import com.heartline.phone.diag.DiagnosticsUi
import com.heartline.phone.diag.PhoneLogExporter
import com.heartline.phone.ui.diagnostics.DiagnosticsQuestion
import com.heartline.phone.ui.diagnostics.DiagnosticsScreen
import com.heartline.phone.ui.update.UpdatesScreen
import com.heartline.phone.ui.update.WhatsNewDialog
import com.heartline.phone.update.UpdateDownloadWorker
import com.heartline.phone.update.UpdateRepository
import com.heartline.phone.update.UpdatesUi
import com.heartline.shared.text.ChangelogEntry
import com.heartline.shared.update.AppVersion
import com.heartline.shared.update.GitHubAsset
import com.heartline.shared.update.Release
import com.heartline.phone.ui.theme.HeartlineTheme
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every phone screen in light and dark. */
@RunWith(Parameterized::class)
class PhoneScreenshotTest(private val theme: String) {
    private val dark = theme == "dark"

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun params() = listOf("light", "dark")
    }

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(nightMode = if (dark) NightMode.NIGHT else NightMode.NOTNIGHT),
        maxPercentDifference = 0.1,
    )

    private fun shot(name: String, fontScale: Float = 1f, content: @Composable () -> Unit) {
        paparazzi.snapshot(name = name) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale * fontScale),
            ) {
                HeartlineTheme(darkTheme = dark) { content() }
            }
        }
    }

    @Test fun home() = shot("home") {
        Scaffold(bottomBar = { OneUiBottomBar(Routes.HOME) {} }) { p ->
            Box(Modifier.padding(p)) { HomeScreen(SampleData.home, today = { com.heartline.phone.ui.history.TodayProgress(listOf(Metric.ECG,Metric.SPO2,Metric.STRESS), mapOf(Metric.SPO2 to com.heartline.shared.model.RecordSummary.Spo2(96,65,false),Metric.STRESS to com.heartline.shared.model.RecordSummary.Stress(24,null))) }) }
        }
    }

    @Test fun homeScrolled() = shot("home_scrolled") {
        HomeScreen(SampleData.home, listState = rememberLazyListState(initialFirstVisibleItemIndex = 3))
    }

    @Test fun ecgHome() = shot("ecg_home") { EcgHomeScreen(SampleData.ecgList, onShareLatest = {}, onBack = {}) }

    @Test fun ecgHistory() = shot("ecg_history") { EcgHistoryScreen(SampleData.ecgList, onBack = {}) }

    @Test fun ecgDetailSinus() = shot("ecg_detail_sinus") { EcgDetailScreen(SampleData.ecgRecords[0], onBack = {}) }

    @Test fun ecgDetailAfib() = shot("ecg_detail_afib") { EcgDetailScreen(SampleData.ecgRecords[1], onBack = {}) }

    @Test fun fastEcg() = shot("ecg_fast") { EcgDetailScreen(SampleData.fastEcg, onRepeat = {}, onBack = {}) }

    @Test fun bodyLargeFont() = shot("body_large_font", fontScale = 2f) {
        Box(Modifier.width(320.dp)) {
            BodyCompositionScreen(SampleData.body, onShare = {}, onBack = {}, animate = false)
        }
    }

    @Test fun bodyHistory() = shot("body_history") {
        BodyCompositionScreen(requireNotNull(SampleData.body.through(SampleData.body.entries[3].id)),
            onShare = {}, onBack = {}, onDelete = {}, animate = false)
    }

    @Test fun bodyProgress() = shot("body_progress") {
        BodyCompositionScreen(SampleData.body, onBack = {}, animate = false, listState = rememberLazyListState(initialFirstVisibleItemIndex = 4))
    }

    @Test fun bodyCompact() = shot("body_compact", fontScale = 1.3f) {
        Box(Modifier.width(320.dp)) {
            BodyCompositionScreen(SampleData.body, onShare = {}, onBack = {}, animate = false)
        }
    }

    @Test fun ecgDetailRecordingDetails() = shot("ecg_detail_recording") {
        EcgDetailScreen(SampleData.fastEcg, onRepeat = {}, onBack = {}, listState = rememberLazyListState(initialFirstVisibleItemIndex = 5))
    }

    @Test fun homeWatchVersion() = shot("home_watch_version") {
        HomeScreen(SampleData.home, versionMismatch = "0.0.2.115-beta.1" to "0.0.2.115-dev.60")
    }

    @Test fun homeUpdateReady() = shot("home_update_ready") { HomeScreen(SampleData.home, updateReady = "1.2.0") }

    @Test fun homeEmpty() = shot("home_empty") { HomeScreen(HomeState()) }

    @Test fun ecgHomeEmpty() = shot("ecg_home_empty") { EcgHomeScreen(EcgListState(loading = false), onBack = {}) }

    @Test fun heartRate() = shot("heart_rate") { HeartRateScreen(SampleData.heartRate, onShare = { _, _ -> }, onBack = {}) }

    @Test fun heartRateEmpty() = shot("heart_rate_empty") { HeartRateScreen(HeartRateUi(), onBack = {}) }

    @Test fun alerts() = shot("alerts") { HistoryWithAlerts(SampleData.alerts, alertsOnly = true) }

    @Test fun heartRatePostural() = shot("heart_rate_postural") { HeartRateScreen(SampleData.heartRate.copy(postural = SampleData.posturalBanner), onBack = {}) }

    @Test fun heartRatePosturalEasing() = shot("heart_rate_postural_easing") { HeartRateScreen(SampleData.heartRate.copy(postural = SampleData.posturalBannerEasing), onBack = {}) }

    @Test fun posturalReport() = shot("heart_rate_after_standing") { com.heartline.phone.ui.heart.PosturalReportScreen(SampleData.posturalReport, onBack = {}, onShare = {}) }

    @Test fun posturalReportScrolled() = shot("heart_rate_after_standing_rises") {
        com.heartline.phone.ui.heart.PosturalReportScreen(SampleData.posturalReport, onBack = {}, listState = rememberLazyListState(initialFirstVisibleItemIndex = 3))
    }

    @Test fun posturalReportEnd() = shot("heart_rate_after_standing_more") {
        com.heartline.phone.ui.heart.PosturalReportScreen(SampleData.posturalReport, onBack = {}, listState = rememberLazyListState(initialFirstVisibleItemIndex = 6))
    }

    @Test fun posturalReportEmpty() = shot("heart_rate_after_standing_empty") { com.heartline.phone.ui.heart.PosturalReportScreen(com.heartline.phone.ui.model.PosturalReportUi(), onBack = {}) }

    @Test fun riseDetail() = shot("heart_rate_rise_detail") {
        val rise = SampleData.posturalReport.rises.first()
        com.heartline.phone.ui.heart.RiseDetailScreen(rise, SampleData.riseCurve(67, 104), 30, onBack = {})
    }

    @Test fun alertsPostural() = shot("alerts_postural") { HistoryWithAlerts(listOf(SampleData.posturalAlert) + SampleData.alerts, alertsOnly = false) }

    @Test fun bloodPressure() = shot("bp_home") { BpHomeScreen(SampleData.bpHome, onShare = {}, onBack = {}) }

    @Test fun bloodPressureAccuracy() = shot("bp_home_accuracy") {
        BpHomeScreen(SampleData.bpHome, onShare = {}, onBack = {}, listState = rememberLazyListState(initialFirstVisibleItemIndex = 3))
    }

    @Test fun bloodPressureUncalibrated() = shot("bp_home_uncalibrated") { BpHomeScreen(BpHomeUi(), onBack = {}) }

    @Test fun calibrationIntro() = shot("bp_calibration_intro") { BpCalibrationScreen(CalibrationUi(), onBack = {}) }

    @Test fun calibrationWaiting() = shot("bp_calibration_waiting") {
        BpCalibrationScreen(CalibrationUi(round = 2, phase = CalibrationUi.Phase.WAITING_FOR_WATCH, completedRounds = 1), onBack = {}, animate = false)
    }

    @Test fun calibrationCuff() = shot("bp_calibration_cuff") {
        BpCalibrationScreen(CalibrationUi(round = 2, phase = CalibrationUi.Phase.ENTER_CUFF, completedRounds = 1, inputError = true), onBack = {})
    }

    @Test fun calibrationDone() = shot("bp_calibration_done") {
        BpCalibrationScreen(CalibrationUi(round = 3, phase = CalibrationUi.Phase.DONE, completedRounds = 3), onBack = {})
    }

    @Test fun spo2() = shot("spo2") { MetricDetailScreen(SampleData.metricDetail(Metric.SPO2), onShare = {}, onBack = {}) }

    @Test fun skinTemperature() = shot("skin_temperature") { MetricDetailScreen(SampleData.metricDetail(Metric.SKIN_TEMPERATURE), onShare = {}, onBack = {}) }

    @Test fun bodyComposition() = shot("body_composition") { BodyCompositionScreen(SampleData.body, onShare = {}, onBack = {}, animate = false) }

    @Test fun bodyCompositionMeasures() = shot("body_composition_measures") {
        BodyCompositionScreen(SampleData.body, onShare = {}, onBack = {}, animate = false, listState = rememberLazyListState(initialFirstVisibleItemIndex = 3), advancedOpen = true)
    }

    @Test fun bodyCompositionMore() = shot("body_composition_more") {
        BodyCompositionScreen(SampleData.body, onShare = {}, onBack = {}, animate = false, listState = rememberLazyListState(initialFirstVisibleItemIndex = 5), advancedOpen = true)
    }

    @Test fun stress() = shot("stress") { MetricDetailScreen(SampleData.metricDetail(Metric.STRESS), onShare = {}, onBack = {}) }

    private val profileToday = java.time.LocalDate.of(2026, 9, 24)

    @Test fun profile() = shot("profile") {
        ProfileScreen(
            UserProfile("Sara", "Karimi", "Sara", "1990-06-12", Gender.WOMAN, heightCm = 168f, weightKg = 61.5f),
            onBack = {},
            today = profileToday
        )
    }

    @Test fun profileErrors() = shot("profile_errors") {
        ProfileScreen(
            UserProfile(firstName = "Sam", heightCm = 34f),
            onBack = {},
            today = profileToday,
            initialShowErrors = true,
            listState = rememberLazyListState(initialFirstVisibleItemIndex = 1)
        )
    }

    @Test fun profileUnusualBodySize() = shot("profile_unusual_body_size") {
        ProfileScreen(
            UserProfile("Sam", "Rahimi", "Sam", "1994-03-02", Gender.MAN, heightCm = 143f, weightKg = 30f),
            onBack = {},
            today = profileToday,
            listState = rememberLazyListState(initialFirstVisibleItemIndex = 3)
        )
    }

    @Test fun profilePreferNotToSay() = shot("profile_prefer_not_to_say") {
        ProfileScreen(
            UserProfile("Alex", "Moradi", "Lex", "1995-01-30", Gender.PREFER_NOT_TO_SAY, heightCm = 172f, weightKg = 66f),
            onBack = {},
            today = profileToday,
            listState = rememberLazyListState(initialFirstVisibleItemIndex = 3)
        )
    }

    @Test fun about() = shot("about") { AboutScreen("0.1.0", onBack = {}) }

    @Test fun aboutLinks() = shot("about_links") {
        AboutScreen("0.1.0", onBack = {}, listState = rememberLazyListState(initialFirstVisibleItemIndex = 3))
    }

    private fun measuring(metric: Metric, step: com.heartline.phone.measure.MeasureStep, progress: Float = 0f, live: Int? = null, hint: com.heartline.shared.sync.MeasureHint = com.heartline.shared.sync.MeasureHint.NONE, summary: com.heartline.shared.model.RecordSummary? = null, issue: com.heartline.phone.measure.MeasureIssue? = null) =
        com.heartline.phone.measure.MeasureUi(metric, "s", step, 0L, progress, secondsLeft = ((1 - progress) * 30).toInt(), hint = hint, live = live, summary = summary, issue = issue)

    @Composable
    private fun Measure(ui: com.heartline.phone.measure.MeasureUi) =
        com.heartline.phone.ui.measure.MeasureScreen(ui, ui.metric, com.heartline.phone.ui.measure.MeasureActions(onShare = {}), onBack = {}, animate = false, frameMs = 1_350L)

    @Test fun measureStarting() = shot("measure_starting") { Measure(measuring(Metric.SPO2, com.heartline.phone.measure.MeasureStep.WAITING_WATCH)) }

    @Test fun measureSpo2() = shot("measure_spo2") { Measure(measuring(Metric.SPO2, com.heartline.phone.measure.MeasureStep.MEASURING, 0.55f)) }

    @Test fun measureHoldStill() = shot("measure_hold_still") {
        Measure(measuring(Metric.SPO2, com.heartline.phone.measure.MeasureStep.MEASURING, 0.4f, hint = com.heartline.shared.sync.MeasureHint.HOLD_STILL))
    }

    @Test fun measureHeartRate() = shot("measure_heart_rate") { Measure(measuring(Metric.HEART_RATE, com.heartline.phone.measure.MeasureStep.MEASURING, 0.6f, live = 68)) }

    @Test fun measureStress() = shot("measure_stress") { Measure(measuring(Metric.STRESS, com.heartline.phone.measure.MeasureStep.MEASURING, 0.35f, live = 70)) }

    @Test fun measureTemperature() = shot("measure_temperature") { Measure(measuring(Metric.SKIN_TEMPERATURE, com.heartline.phone.measure.MeasureStep.MEASURING, 0.7f)) }

    @Test fun measureBloodPressure() = shot("measure_bp") { Measure(measuring(Metric.BLOOD_PRESSURE, com.heartline.phone.measure.MeasureStep.MEASURING, 0.45f, live = 66)) }

    @Test fun measureResultOxygenGuidance() = shot("measure_result_oxygen_guidance") {
        Measure(measuring(Metric.SPO2, com.heartline.phone.measure.MeasureStep.RESULT, 1f, summary = com.heartline.shared.model.RecordSummary.Spo2(88, 65, false)))
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Test fun historyFilters() = shot("history_filters") {
        val history = HistoryFilter(Metric.SPO2, Source.MANUAL, ResultFilter.UNCERTAIN)
        androidx.compose.material3.Surface(color = HeartlineTheme.colors.background) {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
                    androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        androidx.compose.material3.BottomSheetDefaults.DragHandle()
                        FilterPanel(FilterSelection(DateFilter.recentHistory, history), LocalDate.of(2026, 9, 24)) {}
                    }
                }
            }
        }
    }

    @Test fun reportFilters() = shot("report_filters") {
        val day = LocalDate.of(2026, 9, 24)
        val dates = DateFilter(7, day)
        val now = Period(day.plusDays(2), 1, ZoneOffset.UTC)
        val oxygen = List(48) { i ->
            com.heartline.phone.data.Spo2SampleEntity(
                dates.period(now).from + i * 3600000L, 96 + i % 3, com.heartline.shared.hr.HrContext.SLEEP, false,
            )
        }
        val report = ReportInputs(Timeline(oxygen = oxygen)).buildReport(
            androidx.compose.ui.platform.LocalContext.current.resources, dates.period(now), Metric.SPO2, emptyList(), false,
        )
        ReportsScreen(dates, now, Metric.SPO2, report, false, {}, {}, {}, {}, {}, {}, null)
    }

    @Test fun monitoringHistory() = shot("monitoring_history") {
        val day = LocalDate.of(2026, 9, 24)
        val period = Period(day, 1, ZoneOffset.UTC)
        val filter = HistoryFilter(null, Source.ALL, ResultFilter.ALL)
        val attempts = List(48) {
            com.heartline.phone.data.Spo2AttemptEntity(period.from + it * 60000L, com.heartline.shared.vitals.Spo2Outcome.MOVING, null, null)
        }
        val rows = emptyMap<LocalDate, List<TimelineEntry>>().withEvents(period, filter, emptyList(), attempts)
        HistoryScreen(period, day, HistoryPage(rows, null, false), filter)
    }

    @Test fun measureResultHeartRate() = shot("measure_result_heart_rate") {
        Measure(measuring(Metric.HEART_RATE, com.heartline.phone.measure.MeasureStep.RESULT, 1f, summary = com.heartline.shared.model.RecordSummary.HeartRate(66, 61, 74, 30)))
    }

    /** A large system font (1.3×): the buttons grow instead of cutting their text. */
    @Test fun measureResultLargeFont() = shot("measure_result_large_font", fontScale = 1.3f) {
        Measure(measuring(Metric.HEART_RATE, com.heartline.phone.measure.MeasureStep.RESULT, 1f, summary = com.heartline.shared.model.RecordSummary.HeartRate(77, 74, 80, 30)))
    }

    @Test fun measureResultBloodPressure() = shot("measure_result_bp") {
        Measure(measuring(Metric.BLOOD_PRESSURE, com.heartline.phone.measure.MeasureStep.RESULT, 1f, summary = com.heartline.shared.model.RecordSummary.BloodPressure(118, 76, 64)))
    }

    @Test fun measureWatchOutdated() = shot("measure_watch_outdated") {
        Measure(measuring(Metric.STRESS, com.heartline.phone.measure.MeasureStep.FAILED, issue = com.heartline.phone.measure.MeasureIssue.WATCH_OUTDATED))
    }

    @Test fun measureMoved() = shot("measure_moved") {
        Measure(measuring(Metric.SPO2, com.heartline.phone.measure.MeasureStep.FAILED, issue = com.heartline.phone.measure.MeasureIssue.MOVING))
    }

    @Test fun calibrationRoundMeasuring() = shot("bp_calibration_round_measuring") {
        BpCalibrationScreen(
            CalibrationUi(round = 2, phase = CalibrationUi.Phase.WAITING_FOR_WATCH, completedRounds = 1, watch = measuring(Metric.BLOOD_PRESSURE, com.heartline.phone.measure.MeasureStep.MEASURING, 0.5f, live = 64).copy(round = 2)),
            onBack = {},
            animate = false,
        )
    }

    @Test fun watchServicesUnavailable() = shot("watch_services_unavailable") {
        SettingsScreen(
            initialPage = com.heartline.phone.ui.settings.SettingsPage.DEVICES,
            watchConnected = false,
            watchVersion = "1.0",
            versionName = "1.0",
            watchLink = WatchLinkUi(PeerProbe.SERVICES_UNAVAILABLE, details = "Wearable API · SERVICE_INVALID"),
        )
    }

    @Test fun settings() = shot("settings") { SettingsScreen(watchConnected = true) }

    private val setupBase = com.heartline.shared.hr.MonitorSettings()
    private val setupAnswered = setupBase.copy(
        health = com.heartline.shared.hr.HealthContext(
            com.heartline.shared.hr.Answer.YES,
            com.heartline.shared.hr.Answer.NO,
            com.heartline.shared.hr.Answer.NO,
            com.heartline.shared.hr.Answer.UNSURE,
        ),
    )

    @Test fun setupMonitoring() = shot("setup_monitoring") { com.heartline.phone.ui.onboarding.MonitoringSetupFlow(setupBase, onFinish = {}) }

    @Test fun setupParts() = shot("setup_parts") { com.heartline.phone.ui.onboarding.MonitoringSetupFlow(setupBase, onFinish = {}, startStep = 1) }

    @Test fun setupHealth() = shot("setup_health") { com.heartline.phone.ui.onboarding.MonitoringSetupFlow(setupAnswered, onFinish = {}, startStep = 2) }

    @Test fun setupOptional() = shot("setup_optional") { com.heartline.phone.ui.onboarding.MonitoringSetupFlow(setupAnswered, onFinish = {}, startStep = 3) }

    @Test fun setupSummary() = shot("setup_summary") { com.heartline.phone.ui.onboarding.MonitoringSetupFlow(setupAnswered, onFinish = {}, startStep = 4) }

    @Test fun settingsMonitoring() = shot("settings_monitoring") {
        SettingsScreen(
            com.heartline.shared.hr.MonitorSettings(dailyReminder = true),
            watchConnected = true,
            initialPage = com.heartline.phone.ui.settings.SettingsPage.MONITORING,
            heartLimits = SampleData.heartLimits,
            vitalsLimits = SampleData.vitalsLimits,
        )
    }

    @Test fun settingsMonitoringOff() = shot("settings_monitoring_off") {
        SettingsScreen(
            com.heartline.shared.hr.MonitorSettings().withMonitoring(false),
            watchConnected = true,
            initialPage = com.heartline.phone.ui.settings.SettingsPage.MONITORING,
        )
    }

    @Test fun settingsMonitoringOffConfirm() = shot("settings_monitoring_off_confirm") {
        SettingsScreen(watchConnected = true, heartLimits = SampleData.heartLimits, initialOffStep = 1)
    }

    @Test fun settingsAllDayOffConfirm() = shot("settings_all_day_off_confirm") {
        SettingsScreen(watchConnected = true, heartLimits = SampleData.heartLimits, initialOffStep = 1, initialOffAllDay = true)
    }

    @Test fun settingsMonitoringOffSure() = shot("settings_monitoring_off_sure") {
        SettingsScreen(watchConnected = true, heartLimits = SampleData.heartLimits, initialOffStep = 2)
    }

    @Test fun settingsSharing() = shot("settings_sharing") {
        SettingsScreen(watchConnected = true, initialPage = com.heartline.phone.ui.settings.SettingsPage.SHARING)
    }

    @Test fun settingsHelp() = shot("settings_help") {
        SettingsScreen(watchConnected = true, initialPage = com.heartline.phone.ui.settings.SettingsPage.HELP)
    }

    @Test fun onboarding() = shot("onboarding") { OnboardingScreen() }
    @Test fun emergencyHub() = shot("emergency_hub") {
        androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.fillMaxSize().background(HeartlineTheme.colors.background).padding(20.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
        ) {
            com.heartline.phone.emergency.EmergencyMenu(com.heartline.phone.emergency.Protection(), "Not set up", false, {}, {})
        }
    }

    @Test fun setupOverview() = shot("setup_overview") {
        com.heartline.phone.ui.onboarding.Story(com.heartline.phone.ui.onboarding.Scene.COMPLETE, "You're all set", "", "Open Heartline", {}) {
            com.heartline.phone.ui.onboarding.SetupOverview(true, setupAnswered, true, false) {}
        }
    }

    @Test fun setupLarge() = shot("setup_large", 2f) {
        com.heartline.phone.ui.onboarding.MonitoringSetupFlow(setupAnswered, onFinish = {}, startStep = 3)
    }

    @Test fun editAnswers() = shot("edit_answers") {
        com.heartline.phone.ui.onboarding.HealthPage(setupAnswered.health, {}, {}, editing = true) {}
    }

    @Test fun monitoringRtl() = shot("monitoring_rtl", 1.3f) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
            com.heartline.phone.ui.onboarding.MonitoringSetupFlow(setupAnswered, onFinish = {}, startStep = 3)
        }
    }

    @Test fun emergencyCircle() = shot("emergency_circle") {
        com.heartline.phone.ui.onboarding.TrustedContactsStep("Off", {}, {})
    }

    @Test fun accessReview() = shot("access_review") {
        com.heartline.phone.ui.onboarding.Story(com.heartline.phone.ui.onboarding.Scene.SHIELD,
            "Permissions and access", "Choose what Heartline can use. Change these choices anytime in Settings.", "Continue", {}) {
            com.heartline.phone.emergency.AccessCard(false, true, true, {}, {}, {}) {
                com.heartline.phone.ui.components.TonalPillButton("Delivery, SIM and alert panel", {})
                com.heartline.phone.ui.components.TonalPillButton("Review sensor access on watch", {})
            }
            com.heartline.phone.ui.components.TonalPillButton("Practice without sending SMS", {})
        }
    }

    @Test fun emergencyLocation() = shot("emergency_location") {
        com.heartline.phone.ui.onboarding.Story(com.heartline.phone.ui.onboarding.Scene.SHIELD,
            "Location and accuracy", "Test GPS without sending a message.", "Test location accuracy", {}) {
            com.heartline.phone.emergency.LocationRadar(com.heartline.phone.emergency.Point("0,0", 0, 12, "gps"), false, 2000)
        }
    }

    @Test fun emergencyPractice() = shot("emergency_practice") {
        island(true, false)
    }

    @Test fun alertCompact() = shot("alert_compact") { island(true, true) }

    @Test fun alertReview() = shot("alert_review") { island(false, false) }

    @Composable
    private fun island(practice: Boolean, floating: Boolean) {
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize().background(HeartlineTheme.colors.background).padding(20.dp),
            contentAlignment = androidx.compose.ui.Alignment.TopCenter,
        ) {
            com.heartline.phone.emergency.Countdown("High heart rate", android.os.SystemClock.elapsedRealtime() + 60000, practice, {}, {}, floating, 43)
        }
    }

    private val betaRelease = Release(
        version = AppVersion.parse("1.2.0-beta.1")!!,
        tag = "v1.2.0-beta.1",
        notes = "### New\n- Updates and beta versions right in the app\n- What's new after every update\n\n### Fixed\n- Smoother ECG paper scrolling",
        pageUrl = "",
        publishedAt = null,
        phoneApk = GitHubAsset("Heartline-phone-1.2.0-beta.1.apk", 60_000_000, "p"),
        watchApk = GitHubAsset("Heartline-watch-1.2.0-beta.1.apk", 20_000_000, "w"),
        checksums = GitHubAsset("SHA256SUMS", 200, "s"),
    )

    @Test fun updates() = shot("settings_updates") {
        UpdatesScreen(
            UpdatesUi("1.1.0-beta.1", enabled = true, prefs = UpdateRepository.Prefs(track = AppVersion.Channel.BETA, watchVersion = "1.1.0-beta.1"), available = betaRelease),
            onBack = {},
        )
    }

    private val updatesOnBeta = UpdatesUi("1.1.0-beta.1", enabled = true, prefs = UpdateRepository.Prefs(track = AppVersion.Channel.BETA, watchVersion = "1.1.0-beta.1"), available = betaRelease)

    @Test fun updateDownloading() = shot("update_downloading") {
        UpdatesScreen(updatesOnBeta.copy(download = UpdateDownloadWorker.State.Running("1.2.0-beta.1", 26_200_000, 60_000_000)), onBack = {})
    }

    @Test fun updateWaitingForNetwork() = shot("update_waiting") {
        UpdatesScreen(updatesOnBeta.copy(download = UpdateDownloadWorker.State.Waiting("1.2.0-beta.1", retrying = true)), onBack = {})
    }

    @Test fun updateReady() = shot("update_ready") {
        UpdatesScreen(updatesOnBeta.copy(prefs = updatesOnBeta.prefs.copy(ready = UpdateRepository.Ready("1.2.0-beta.1", "Heartline-phone-1.2.0-beta.1.apk", "00"))), onBack = {})
    }

    @Test fun updateDownloadFailed() = shot("update_failed") {
        UpdatesScreen(updatesOnBeta.copy(download = UpdateDownloadWorker.State.Failed("1.2.0-beta.1", "Checksum mismatch: the download is damaged or not an official release")), onBack = {})
    }

    @Test fun updateUpToDate() = shot("update_up_to_date") {
        UpdatesScreen(UpdatesUi("1.1.0", enabled = true, prefs = UpdateRepository.Prefs(watchVersion = "1.1.0"), upToDate = true), onBack = {})
    }

    @Test fun whatsNew() = shot("whats_new") {
        Box(Modifier.background(HeartlineTheme.colors.background)) {
            WhatsNewDialog("1.2.0-beta.1", ChangelogEntry("1.2.0-beta.1", null, betaRelease.notes))
        }
    }

    @Test fun diagnostics() = shot("diagnostics") {
        DiagnosticsScreen(DiagnosticsUi(enabled = true, keptBytes = 31_400_000), onBack = {})
    }

    @Test fun diagnosticsExporting() = shot("diagnostics_exporting") {
        DiagnosticsScreen(
            DiagnosticsUi(enabled = true, keptBytes = 31_400_000, progress = PhoneLogExporter.Progress(PhoneLogExporter.Step.WATCH, 12, 40, 11_800_000)),
            onBack = {},
        )
    }

    @Test fun diagnosticsSaved() = shot("diagnostics_saved") {
        DiagnosticsScreen(
            DiagnosticsUi(
                enabled = true,
                keptBytes = 31_400_000,
                saved = PhoneLogExporter.Result("heartline-logs-20260926-141503.zip", watchReached = true),
            ),
            onBack = {},
        )
    }

    @Test fun diagnosticsQuestion() = shot("diagnostics_question") {
        Box(Modifier.background(HeartlineTheme.colors.background)) { DiagnosticsQuestion {} }
    }

    @Test fun terms() = shot("terms") { TermsScreen(updated = false, initiallyChecked = true) }

    @Test fun legalDocument() = shot("legal") {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "settings.gradle.kts").exists() }
        LegalDocumentScreen(BundledDoc.TERMS, onBack = {}, text = java.io.File(root, "legal/TERMS_OF_USE.md").readText())
    }

    @Test fun shareSheet() = shot("share_sheet") {
        Box(Modifier.background(HeartlineTheme.colors.background).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .32f)).padding(top = 24.dp)) {
            com.heartline.phone.ui.share.ShareSheetContent(
                title = "ECG",
                subtitle = "Sep 24, 2026 · 9:41 AM · Inconclusive",
                defaultName = "Heartline_ECG_2026-09-24_09-41",
                person = "Sara Karimi",
                personalName = "Heartline_ECG_Sara-Karimi_2026-09-24_09-41",
                age = 36,
                formats = listOf(
                    com.heartline.phone.ui.share.FormatOption("PDF", "pdf"),
                    com.heartline.phone.ui.share.FormatOption("Image", "png"),
                ),
                onReview = {},
            )
        }
    }

    @Test fun shareSheetCompact() = shot("share_sheet_compact", fontScale = 1.3f) {
        Box(Modifier.width(320.dp).background(HeartlineTheme.colors.surface)) {
            com.heartline.phone.ui.share.ShareSheetContent(
                title = "Blood oxygen",
                subtitle = "Sep 24, 2026 · 9:41 AM · 97%",
                defaultName = "Heartline_SPO2_2026-09-24_09-41",
                formats = listOf(
                    com.heartline.phone.ui.share.FormatOption("PDF", "pdf"),
                    com.heartline.phone.ui.share.FormatOption("Image", "png"),
                ),
                onReview = {},
            )
        }
    }

    private val targets = listOf(
                    com.heartline.phone.share.AiTarget("com.openai.chatgpt", "ChatGPT", null, true),
                    com.heartline.phone.share.AiTarget("com.anthropic.claude", "Claude", null, true),
                    com.heartline.phone.share.AiTarget("com.google.android.apps.bard", "Gemini", null, true),
                )

    @Test fun assistantPicker() = shot("assistant_picker") {
        val bp = com.heartline.shared.model.RecordSummary.BloodPressure(85, 53, 68, 7)
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(HeartlineTheme.colors.background).padding(20.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
            com.heartline.phone.ui.history.RecordOverview(bp, false, listOf("Estimated blood pressure", "Pulse 68 bpm"))
            androidx.compose.runtime.CompositionLocalProvider(com.heartline.phone.ui.share.LocalAssistants provides targets) {
                com.heartline.phone.ui.history.Guidance(bp, onAsk = {})
            }
        }
    }

    @Test fun sharePreview() = shot("share_preview") {
        val data = com.heartline.phone.report.EcgReportBuilder(paparazzi.context).data(SampleData.ecgRecords[1])
        val bitmap = android.graphics.Bitmap.createBitmap(1190, 1684, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.scale(2f, 2f)
        com.heartline.phone.report.EcgReportPainter().draw(canvas, data)
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(HeartlineTheme.colors.background)) {
            com.heartline.phone.ui.share.PreviewHeader("Health report", "Sep 18 – Sep 24, 2026", false, {}, {})
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                com.heartline.phone.ui.share.Paper(bitmap, "ECG", false, {}, {})
            }
            com.heartline.phone.ui.share.PreviewTools(9, 14, targets, true, {}, {}, {}, {}, false)
        }
    }

    @Test fun reportRises() = shot("report_rises") {
        val day = LocalDate.of(2026, 9, 24)
        val now = Period(day, 1, ZoneOffset.UTC)
        val samples = listOf(com.heartline.phone.data.HrMinuteEntity(now.from+3600000, 76, 62, 108, null, false))
        val report = ReportInputs(Timeline(minutes = samples)).buildReport(
            androidx.compose.ui.platform.LocalContext.current.resources, now, Metric.HEART_RATE, emptyList(), false,
        )
        val events = listOf(com.heartline.shared.pots.OrthostaticEvent(now.from+3600000, 62, 108))
        ReportsScreen(DateFilter(1, day), now, Metric.HEART_RATE, report, false, {}, {}, {}, {}, {}, {}, null,
            rises = com.heartline.phone.ui.history.Rises(events, emptyMap(), 0))
    }

    @Test fun expandedCover() = shot("share_expanded") {
        com.heartline.phone.ui.share.ShareSheetContent(
            title = "Health report", subtitle = "Sep 18 – Sep 24, 2026",
            defaultName = "Heartline_Report", initiallyExpanded = true,
            formats = listOf(com.heartline.phone.ui.share.FormatOption("PDF", "pdf")), onReview = {},
        )
    }

    @Test fun shareSheetNoAi() = shot("share_sheet_no_ai") {
        Box(Modifier.background(HeartlineTheme.colors.background).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .32f)).padding(top = 24.dp)) {
            com.heartline.phone.ui.share.ShareSheetContent(
                editor = com.heartline.phone.ui.history.ReportEditor(
                    com.heartline.phone.ui.history.ExportSnapshot(
                        Period(LocalDate.of(2026, 9, 24), 7, ZoneOffset.UTC),
                        listOf(com.heartline.phone.ui.history.TimelineEntry(Metric.HEART_RATE, 0L)), false,
                    ), null,
                ),
                title = "Health report",
                subtitle = "Sep 18 – Sep 24, 2026",
                defaultName = "Heartline_Report",
                formats = listOf(com.heartline.phone.ui.share.FormatOption("PDF", "pdf")),
                onReview = {},
            )
        }
    }

    @Test fun hrChartSelected() = shot("hr_chart_selected") {
        Box(Modifier.background(HeartlineTheme.colors.surface).padding(20.dp)) {
            com.heartline.phone.ui.components.RangeBarChart(
                SampleData.heartRate.day,
                slots = 48,
                color = HeartlineTheme.colors.heartRate,
                xLabels = listOf("00", "06", "12", "18", "24"),
                label = { i -> "%02d:%02d".format(i * 30 / 60, i * 30 % 60) },
                resting = 56,
                initiallySelected = 17,
            )
        }
    }

    @Test fun hrChartWeek() = shot("hr_chart_week") {
        Box(Modifier.background(HeartlineTheme.colors.surface).padding(20.dp)) {
            com.heartline.phone.ui.components.RangeBarChart(
                SampleData.heartRate.week,
                slots = 7,
                color = HeartlineTheme.colors.heartRate,
                xLabels = SampleData.heartRate.weekLabels,
                label = { i -> SampleData.heartRate.weekDates[i] },
                resting = 56,
            )
        }
    }

    @Test fun connectWatchFound() = shot("connect_watch_found") {
        com.heartline.phone.ui.onboarding.ConnectWatchScreen(WatchLinkUi(PeerProbe.REACHABLE, "Galaxy Watch8"))
    }

    @Test fun connectWatchMissingApp() = shot("connect_watch_app_missing") {
        com.heartline.phone.ui.onboarding.ConnectWatchScreen(WatchLinkUi(PeerProbe.APP_MISSING))
    }

    @Test fun homeNoWatch() = shot("home_no_watch") { HomeScreen(SampleData.home, watchLink = WatchLinkUi(PeerProbe.NO_DEVICE)) }

    @Test fun devModeHelp() = shot("dev_mode_help") { com.heartline.phone.ui.help.DevModeHelpScreen(onBack = {}) }
}

@Composable
private fun HistoryWithAlerts(alerts: List<AlertUi>, alertsOnly: Boolean) {
    val day = LocalDate.of(2026, 9, 24)
    val period = Period(day, 30, ZoneOffset.UTC)
    val filter = HistoryFilter(null, Source.ALL, ResultFilter.ALL, alertsOnly)
    val start = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val events = alerts.mapIndexed { index, alert ->
        AlertEntity(
            alert.id, alert.kind, start + (10 - index) * 3_600_000L, alert.bpm, alert.windows,
            read = alert.read, threshold = alert.threshold, context = alert.context, trend = alert.trend,
            vital = alert.vital, value = alert.value,
        )
    }
    val automatic = com.heartline.phone.ui.history.Automatic(start + 39_600_000L, com.heartline.shared.hr.HrContext.REST, 65, range = 60..72)
    val rows = mapOf(day to listOf(TimelineEntry(Metric.HEART_RATE, automatic.at, automatic = listOf(automatic))))
    HistoryScreen(period, day, HistoryPage(rows.withEvents(period, filter, events, emptyList()), null, false), filter)
}
