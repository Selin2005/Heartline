// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui

import com.heartline.phone.ui.history.summaryRequest
import com.heartline.phone.ui.components.label
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.heartline.phone.ui.bp.BpCalibrationScreen
import com.heartline.phone.ui.bp.BpHomeScreen
import com.heartline.phone.BuildConfig
import com.heartline.phone.export.DataExporter
import com.heartline.phone.ui.about.AboutScreen
import com.heartline.phone.legal.BundledDoc
import com.heartline.phone.ui.legal.LegalDocumentScreen
import com.heartline.phone.notify.PhoneNotifier
import com.heartline.phone.ui.update.UpdatesScreen
import com.heartline.phone.ui.update.WhatsNewAfterUpdate
import androidx.compose.runtime.saveable.rememberSaveable
import com.heartline.phone.diag.DiagnosticsViewModel
import com.heartline.phone.ui.diagnostics.DiagnosticsQuestion
import com.heartline.phone.ui.diagnostics.DiagnosticsScreen
import com.heartline.phone.ui.diagnostics.rememberLogFolderPicker
import com.heartline.phone.update.UpdatesViewModel
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.heartline.phone.link.OpenResult
import com.heartline.phone.link.PhoneRoutes
import com.heartline.phone.link.WatchRoutes
import com.heartline.phone.ui.help.DevModeHelpScreen
import com.heartline.phone.ui.model.OpenOnWatchViewModel
import com.heartline.phone.ui.model.WatchLinkViewModel
import org.koin.compose.koinInject
import com.heartline.phone.ui.body.BodyCompositionScreen
import com.heartline.phone.ui.metric.MetricDetailScreen
import com.heartline.phone.ui.model.BodyCompositionViewModel
import com.heartline.phone.ui.model.MetricDetailViewModel
import com.heartline.phone.ui.model.ProfileViewModel
import com.heartline.phone.ui.profile.ProfileScreen
import com.heartline.phone.ui.model.BpHomeViewModel
import com.heartline.phone.ui.model.CalibrationViewModel
import com.heartline.phone.ui.heart.HeartRateScreen
import com.heartline.phone.ui.model.AlertsViewModel
import com.heartline.phone.ui.model.HeartRateViewModel
import com.heartline.shared.model.Metric
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.heartline.phone.ui.ecg.DeleteRecordingDialog
import com.heartline.phone.ui.ecg.SymptomsSheetContent
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.CompositionLocalProvider
import com.heartline.phone.ui.components.LocalOpenAppHome
import com.heartline.shared.nav.EntryLinks
import com.heartline.phone.qs.BpQsTile
import com.heartline.phone.qs.EcgQsTile
import com.heartline.phone.qs.HeartlineQsTile
import com.heartline.phone.qs.QuickTilePrefs
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import com.heartline.phone.emergency.openHelp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.heartline.phone.R
import com.heartline.phone.report.EcgReportBuilder
import com.heartline.phone.ui.heart.PosturalReportScreen
import com.heartline.phone.ui.heart.RiseDetailScreen
import com.heartline.phone.ui.model.PosturalViewModel
import com.heartline.phone.share.ResultSummary
import com.heartline.phone.ui.share.ShareFormat
import com.heartline.phone.ui.share.ShareRequest
import com.heartline.phone.ui.share.rememberShareSheet
import com.heartline.phone.ui.ecg.EcgDetailScreen
import androidx.compose.material.icons.rounded.Insights
import com.heartline.phone.ui.history.HistoryRoute
import com.heartline.phone.ui.history.RecordRoute
import com.heartline.phone.ui.history.ReportsRoute
import com.heartline.phone.ui.history.TodayCard
import com.heartline.phone.ui.heart.AlertDetails
import com.heartline.phone.ui.heart.metric
import com.heartline.phone.ui.settings.SettingsPage
import com.heartline.phone.data.RecordRepository
import com.heartline.shared.sync.PhoneSyncEngine
import com.heartline.phone.ui.ecg.EcgHomeScreen
import com.heartline.phone.ui.home.HomeScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.ui.model.EcgDetailViewModel
import com.heartline.phone.ui.model.EcgListViewModel
import com.heartline.phone.ui.model.HomeViewModel
import com.heartline.phone.ui.model.SettingsViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import com.heartline.phone.ui.settings.SettingsScreen
import com.heartline.phone.ui.theme.HeartlineTheme

object Routes {
    const val HOME = "home"
    const val HISTORY = "history"
    const val REPORTS = "reports"
    const val WEEK = "reports/{day}"
    const val HISTORY_FOR = "history/{kind}"
    const val REPORT_FOR = "report/{kind}"
    const val RECORD = "record/{id}"
    const val ALERT = "alerts/{id}"
    const val NOTIFICATIONS = "settings/notifications"

    fun overview(metric: Metric) = when (metric) {
        Metric.ECG -> ECG
        Metric.HEART_RATE -> HEART_RATE
        Metric.BLOOD_PRESSURE -> BLOOD_PRESSURE
        else -> metric(metric)
    }
    const val SETTINGS = "settings"
    const val MONITORING_SETUP = "monitoring_setup"
    const val ECG = "ecg"
    const val ECG_DETAIL = "ecg/{id}"
    const val HEART_RATE = "heart_rate"
    const val ALERTS = "alerts"
    const val POSTURAL = PhoneNotifier.POSTURAL_ROUTE
    const val POSTURAL_RISE = "${PhoneNotifier.POSTURAL_ROUTE}/{start}"
    const val BLOOD_PRESSURE = "blood_pressure"
    const val BP_CALIBRATION = "blood_pressure/calibration"
    const val METRIC = "metric/{metric}"
    const val PROFILE = "profile"
    const val ABOUT = "about"
    const val DEV_MODE_HELP = "help/dev_mode"
    const val DOC = "doc/{doc}"
    const val UPDATES = PhoneNotifier.UPDATES_ROUTE
    const val DIAGNOSTICS = "diagnostics"

    /** A measurement run from the phone (the watch measures, this screen follows it). */
    const val MEASURE = "measure/{metric}"

    fun measure(metric: Metric) = "measure/${metric.name}"

    fun doc(doc: BundledDoc) = "doc/${doc.route}"

    fun metric(metric: Metric) = "metric/${metric.name}"

    fun ecgDetail(id: String) = "ecg/$id"

    fun postural(start: Long) = "${PhoneNotifier.POSTURAL_ROUTE}/$start"
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector, val outline: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, R.string.tab_home, Icons.Rounded.Home, Icons.Outlined.Home),
    Tab(Routes.HISTORY, R.string.tab_history, Icons.Rounded.History, Icons.Outlined.History),
    Tab(Routes.REPORTS, R.string.tab_reports, Icons.Rounded.Insights, Icons.Outlined.Insights),
    Tab(Routes.SETTINGS, R.string.tab_settings, Icons.Rounded.Settings, Icons.Outlined.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeartlineApp(
    navController: NavHostController = rememberNavController(),
    deepLink: String? = null,
    onDeepLinkHandled: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val session = koinInject<com.heartline.phone.measure.MeasureSessionManager>()
    val linkScope = rememberCoroutineScope()
    LaunchedEffect(deepLink) {
        val link = EntryLinks.parse(deepLink ?: return@LaunchedEffect)
        val target = inboundRoute(link.route)
        if (navController.currentDestination?.route in listOf(Routes.MEASURE, Routes.BP_CALIBRATION) && session.state.value?.active == true) {
            onDeepLinkHandled()
            linkScope.launch { snackbar.showSnackbar(context.getString(R.string.dash_resume)) }
            return@LaunchedEffect
        }
        try {
            when {
                navController.currentDestination?.route == target -> Unit
                tabs.any { it.route == target } -> navController.navigateTab(target)
                // From a widget, Quick Settings or a notification the screen stands alone: Back returns
                // to wherever the user was (the home screen), not to the app's home.
                link.external && navController.currentDestination?.route == Routes.HOME -> navController.navigate(target) {
                    popUpTo(navController.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
                else -> navController.navigate(target) { launchSingleTop = true }
            }
        } catch (_: IllegalArgumentException) {
            com.heartline.datalayer.diag.HLog.w("Heartline/Navigation", "Rejected incoming destination")
            linkScope.launch { snackbar.showSnackbar("Couldn’t open this screen. Try again from Home.") }
        }
        onDeepLinkHandled()
    }
    // One opener for every "Measure on watch" button, with a snackbar saying what happened.
    val opener: OpenOnWatchViewModel = koinViewModel()
    LaunchedEffect(opener) {
        opener.events.collect { result ->
            val text = when (result) {
                OpenResult.OPENED -> R.string.open_result_opened
                OpenResult.NOTIFIED -> R.string.open_result_notified
                OpenResult.NO_WATCH -> R.string.open_result_no_watch
            }
            snackbar.showSnackbar(context.getString(text))
        }
    }
    val openOnWatch: (String) -> Unit = { opener.open(it) }
    val shareVm: com.heartline.phone.ui.share.ShareViewModel = koinViewModel()
    val sharing by shareVm.sharing.collectAsStateWithLifecycle()
    var assistants by remember { mutableStateOf(emptyList<com.heartline.phone.share.AiTarget>()) }
    LifecycleResumeEffect(sharing.aiEnabled, sharing.attachPdf) {
        assistants = if (sharing.aiEnabled) com.heartline.phone.share.AiShare.available(context) else emptyList()
        onPauseOrDispose {}
    }
    val share = rememberShareSheet(shareVm, assistants)

    val reports: EcgReportBuilder = koinInject()
    val posturalReports: com.heartline.phone.report.PosturalReportBuilder = koinInject()
    val backStack by navController.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: Routes.HOME
    val activity = LocalActivity.current
    // A screen opened on its own (from a widget…) has nothing under it: Back leaves the app.
    val standalone = backStack != null && navController.previousBackStackEntry == null && tabs.none { it.route == route }
    val goBack: () -> Unit = {
        if (navController.currentBackStackEntry == backStack) {
            if (navController.previousBackStackEntry == null) activity?.finish() else navController.popBackStack()
        }
    }
    val scope = rememberCoroutineScope()
    val sync: PhoneSyncEngine = koinInject()
    val settings: com.heartline.phone.data.SettingsRepository = koinInject()
    val preferences by settings.monitor.collectAsStateWithLifecycle(null)
    val fahrenheit = preferences?.temperatureFahrenheit == true
    val historyFor: (Metric?) -> Unit = { metric ->
        if (metric == null) navController.navigateTab(Routes.HISTORY) else navController.navigate("history/${metric.name}")
    }
    val reportsFor: (Metric?) -> Unit = { metric ->
        if (metric == null) navController.navigateTab(Routes.REPORTS) else navController.navigate("report/${metric.name}")
    }
    fun fromHistory() = navController.previousBackStackEntry?.destination?.route in listOf(Routes.HISTORY, Routes.HISTORY_FOR)
    fun shareEcg(current: com.heartline.phone.ui.model.EcgRecordUi, ask: com.heartline.phone.share.AiTarget? = null) {
        share(
            ShareRequest(
                kind = "ECG",
                destination = ask,
                title = context.getString(R.string.metric_ecg),
                subtitle = "${current.reportTime} · ${context.getString(current.result.label)}",
                formats = listOf(
                    ShareFormat("pdf", "application/pdf", R.string.share_format_pdf) { file, name, profile -> reports.export(current, profile, name, file) },
                    ShareFormat("png", "image/png", R.string.share_format_image) { file, name, profile -> reports.exportImage(current, profile, name, file) },
                ),
                text = { prompt, person -> ResultSummary.ecg(context.resources, current, person, prompt) },
            ),
        )
    }
    val showRecord: (Metric, String) -> Unit = { metric, id ->
        navController.navigate(if (metric == Metric.ECG) Routes.ecgDetail(id) else "record/$id")
    }
    val measure: (Metric) -> Unit = { metric ->
        when (metric) {
            Metric.ECG -> openOnWatch(WatchRoutes.ECG)
            Metric.BODY_COMPOSITION -> openOnWatch(WatchRoutes.quick(metric))
            else -> navController.navigate(Routes.measure(metric))
        }
    }

    if (backStack != null && route == Routes.HOME && deepLink == null) {
        var checked by rememberSaveable { mutableStateOf(false) }
        if (!checked) {
            WhatsNewAfterUpdate(
                BuildConfig.VERSION_NAME,
                onAllNotes = { navController.navigate(Routes.doc(BundledDoc.CHANGELOG)) },
                onChecked = { checked = true },
            )
        } else {
            val diagnostics: DiagnosticsViewModel = koinViewModel()
            val diagnosticsUi by diagnostics.ui.collectAsStateWithLifecycle()
            var asked by rememberSaveable { mutableStateOf(false) }
            if (diagnosticsUi.shouldAsk && !asked) {
                DiagnosticsQuestion { keep ->
                    asked = true
                    diagnostics.setEnabled(keep)
                }
            }
        }
    }
    BackHandler(enabled = standalone) { activity?.finish() }
    val openHome: () -> Unit = {
        navController.navigate(Routes.HOME) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }
    Scaffold(
        containerColor = HeartlineTheme.colors.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (tabs.any { it.route == route }) OneUiBottomBar(route) { navController.navigateTab(it) } },
    ) { padding ->
        // Only the bottom is applied (screens draw under the status bar themselves); consume it so a
        // screen's imePadding doesn't add the navigation and bottom bars on top of the keyboard.
        val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
        Box(Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom)) {
            CompositionLocalProvider(
                com.heartline.phone.ui.share.LocalAssistants provides assistants.filter { it.acceptsText },
                com.heartline.phone.ui.share.LocalPdfAssistants provides assistants.filter { sharing.attachPdf && it.acceptsPdf },
                com.heartline.phone.ui.share.LocalSending provides shareVm.request?.destination?.packageName,
                com.heartline.phone.ui.history.LocalGuidanceSettings provides settings, LocalOpenAppHome provides if (standalone) openHome else null) {
            val reduced = com.heartline.phone.ui.theme.LocalReduceMotion.current
            NavHost(navController, startDestination = Routes.HOME,
                enterTransition = {
                    if (reduced) EnterTransition.None
                    else if (tabs.any { it.route == targetState.destination.route }) fadeIn(tween(160))
                    else slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(260)) { it / 4 } + fadeIn(tween(200))
                },
                exitTransition = { if (reduced) ExitTransition.None else fadeOut(tween(140)) },
                popEnterTransition = { if (reduced) EnterTransition.None else fadeIn(tween(180)) },
                popExitTransition = { if (reduced) ExitTransition.None else slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(220)) { it / 4 } + fadeOut(tween(180)) },
            ) {
                composable(Routes.HOME) {
                    val vm: HomeViewModel = koinViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    val linkVm: WatchLinkViewModel = koinViewModel()
                    val link by linkVm.link.collectAsStateWithLifecycle()
                    LifecycleResumeEffect(Unit) {
                        linkVm.refresh()
                        onPauseOrDispose {}
                    }
                    val updatePrefs by koinInject<com.heartline.phone.update.UpdateRepository>().prefs.collectAsStateWithLifecycle(null)
                    val alertsVm: AlertsViewModel = koinViewModel()
                    val alerts by alertsVm.alerts.collectAsStateWithLifecycle()
                    val shortcut by settings.emergencyShortcut.collectAsStateWithLifecycle(false)
                    val homeContext = LocalContext.current
                    HomeScreen(
                        state,
                        emergency = if (shortcut) ({ homeContext.startActivity(homeContext.openHelp()) }) else null,
                        unread = alerts.count { !it.read },
                        onAlerts = { navController.navigate(Routes.ALERTS) },
                        today = {
                            TodayCard(onMeasure = measure, onRecord = showRecord, onSetup = { navController.navigate(Routes.SETTINGS) })
                            com.heartline.phone.emergency.AccessReview(afterUpdate = true)
                            com.heartline.phone.emergency.ContactReminder()
                        },
                        versionMismatch = updatePrefs?.watchVersion?.takeIf { it != BuildConfig.VERSION_NAME }?.let { it to BuildConfig.VERSION_NAME },
                        updateReady = updatePrefs?.ready?.version?.takeIf { it != BuildConfig.VERSION_NAME },
                        onUpdates = { navController.navigate(Routes.UPDATES) },
                        onInstallUpdate = { navController.navigate(PhoneNotifier.UPDATES_INSTALL_ROUTE) },
                        watchLink = link,
                        onWatchRetry = linkVm::refresh,
                        onOpenWatch = linkVm::openWatchApp,
                        onOpenEcg = { navController.navigate(Routes.ECG) },
                        onOpenMetric = { navController.navigate(Routes.overview(it)) },
                    )
                }
                listOf(Routes.HISTORY, Routes.HISTORY_FOR, Routes.ALERTS).forEach { path ->
                    composable(path) { entry ->
                        val metric = entry.arguments?.getString("kind")?.let(Metric::valueOf)
                        val alertsVm: AlertsViewModel = koinViewModel()
                        HistoryRoute(
                            onOpenRecord = showRecord,
                            onReports = reportsFor,
                            onOpenAlert = { navController.navigate("alerts/${android.net.Uri.encode(it)}") },
                            onMarkAllAlerts = { ids -> ids.forEach { alertsVm.markRead(it) } },
                            alertsOnly = path == Routes.ALERTS,
                            metric = metric,
                            onBack = goBack.takeIf { metric != null || path == Routes.ALERTS },
                        )
                    }
                }
                listOf(Routes.REPORTS, Routes.REPORT_FOR, Routes.WEEK).forEach { path ->
                    composable(path) { entry ->
                        ReportsRoute(
                            navigation = navController,
                            owner = entry,
                            share = share,
                            onHistory = historyFor,
                            onOpenPostural = { navController.navigate(Routes.POSTURAL) },
                            metric = entry.arguments?.getString("kind")?.let(Metric::valueOf),
                            weekEnd = entry.arguments?.getString("day")?.toLongOrNull(),
                            onBack = goBack.takeUnless { path == Routes.REPORTS },
                        )
                    }
                }
                composable(Routes.RECORD) { entry ->
                    RecordRoute(
                        id = entry.arguments?.getString("id").orEmpty(),
                        onBack = goBack,
                        share = share,
                        onRepeat = measure,
                        onViewHistory = if (fromHistory()) null else historyFor,
                        onDelete = { id ->
                            scope.launch {
                                try {
                                    sync.requestDelete(id)
                                    if (navController.currentBackStackEntry == entry) goBack()
                                } catch (e: java.io.IOException) {
                                    snackbar.showSnackbar(context.getString(R.string.dash_unavailable))
                                }
                            }
                        },
                    )
                }
                listOf(Routes.SETTINGS, Routes.NOTIFICATIONS).forEach { page ->
                composable(page) {
                    val vm: SettingsViewModel = koinViewModel()
                    val context = LocalContext.current
                    val exporter: DataExporter = koinInject()
                    val monitor = preferences ?: return@composable
                    LaunchedEffect(vm) {
                        vm.saveErrors.collect {
                            android.widget.Toast.makeText(context, "Could not save. Try again.", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    val confirmed by settings.confirmedRevision.collectAsStateWithLifecycle(null)
                    val center = koinInject<com.heartline.phone.emergency.EmergencyCenter>()
                    val features by koinInject<com.heartline.phone.measure.WatchFeatures>().advertised.collectAsStateWithLifecycle()
                    var protection by remember { mutableStateOf("Checking availability…") }
                    val statusScope = rememberCoroutineScope()
                    LifecycleResumeEffect(center) {
                        val job = statusScope.launch {
                            protection = runCatching { center.readiness(center.config()) }.getOrDefault("Temporarily unavailable")
                        }
                        onPauseOrDispose { job.cancel() }
                    }
                    val heartLimits by vm.heartLimits.collectAsStateWithLifecycle()
                    val vitalsLimits by vm.vitalsLimits.collectAsStateWithLifecycle()
                    val stressLimits by vm.stressLimits.collectAsStateWithLifecycle()
                    val sharingPrefs by vm.sharing.collectAsStateWithLifecycle()
                    val linkVm: WatchLinkViewModel = koinViewModel()
                    val link by linkVm.link.collectAsStateWithLifecycle()
                    LifecycleResumeEffect(Unit) {
                        linkVm.refresh()
                        onPauseOrDispose {}
                    }
                    val scope = rememberCoroutineScope()
                    val quickTileMetric by remember { QuickTilePrefs.metric(context) }.collectAsStateWithLifecycle(Metric.SPO2)
                    val connected = link?.probe == com.heartline.shared.sync.PeerProbe.REACHABLE
                    val linkUpdates by koinInject<com.heartline.phone.update.UpdateRepository>().prefs.collectAsStateWithLifecycle(null)
                    val synced = confirmed == monitor.updatedAtMs
                    val needsPermission = connected && monitor.passiveHeartRate &&
                        features?.contains(com.heartline.shared.sync.Features.MONITOR_PERMISSION_REQUIRED) == true
                    var attempt by remember { mutableStateOf(0) }
                    val openingRevision = remember { monitor.updatedAtMs }
                    var sending by remember { mutableStateOf(false) }
                    LaunchedEffect(connected, attempt, synced, monitor.updatedAtMs) {
                        sending = connected && !synced
                        if (sending) {
                            kotlinx.coroutines.withTimeoutOrNull(5000) {
                                if (attempt > 0 || monitor.updatedAtMs == openingRevision) vm.retrySync()
                                kotlinx.coroutines.delay(2500)
                            }
                            sending = false
                        }
                    }
                    SettingsScreen(
                        monitor,
                        emergencyStatus = protection,
                        syncLabel = when {
                            link == null -> "Saved on this phone"
                            !connected -> "Waiting for your watch"
                            needsPermission -> "Sensor permission required · Open watch"
                            features?.contains(com.heartline.shared.sync.Features.MONITOR_ACK) == false -> "Watch confirmation unavailable"
                            synced -> "Settings synced"
                            sending -> "Syncing…"
                            else -> "Could not confirm settings · Retry"
                        },
                        retrySync = when {
                            needsPermission -> ({ openOnWatch("") })
                            sending || synced || !connected -> null
                            else -> ({ attempt++ })
                        },
                        versionName = BuildConfig.VERSION_NAME,
                        watchLink = link,
                        onOpenWatch = { openOnWatch("") },
                        onDevModeHelp = { navController.navigate(Routes.DEV_MODE_HELP) },
                        onOpenAlerts = { navController.navigate(Routes.ALERTS) },
                        initialPage = if (page == Routes.NOTIFICATIONS) SettingsPage.NOTIFICATIONS else SettingsPage.MAIN,
                        onExitPage = goBack.takeIf { page == Routes.NOTIFICATIONS },
                        watchConnected = link?.let { it.probe == com.heartline.shared.sync.PeerProbe.REACHABLE },
                        onChange = vm::change,
                        onDeleteAll = { vm.deleteAll() },
                        onProfile = { navController.navigate(Routes.PROFILE) },
                        onWatch = linkVm::refresh,
                        onTestLink = linkVm::diagnose,
                        watchVersion = linkUpdates?.watchVersion,
                        onExport = {
                            share(
                                ShareRequest(
                                    kind = "Export",
                                    title = context.getString(R.string.share_title),
                                    formats = listOf(ShareFormat("csv", "text/csv", R.string.share_format_csv) { name, _, _ -> vm.exportFile(exporter, name) }),
                                    text = { _, _ -> "" },
                                    allowAi = false,
                                ),
                            )
                        },
                        onAbout = { navController.navigate(Routes.ABOUT) },
                        onUpdates = { navController.navigate(Routes.UPDATES) },
                        onDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                        diagnosticLogs = monitor.diagnosticLogs,
                        sharing = sharingPrefs,
                        onAiPrompt = vm::setAiPrompt,
                        onAiAttachPdf = vm::setAiAttachPdf,
                        onAiEnabled = vm::setAiEnabled,
                        onAiLanguage = vm::setAiLanguage,
                        onReportName = vm::setReportName,
                        quickTileMetric = quickTileMetric,
                        onQuickTileMetric = { m -> scope.launch { QuickTilePrefs.setMetric(context, m) } },
                        heartLimits = heartLimits,
                        vitalsLimits = vitalsLimits,
                        stressLimits = stressLimits,
                        onHealthAnswers = { navController.navigate(Routes.MONITORING_SETUP) },
                        onAddQuickTiles = {
                            val asked = addQuickTiles(context, HeartlineQsTile.ALL) { added ->
                                if (added) scope.launch { snackbar.showSnackbar(context.getString(R.string.settings_quick_tiles_added)) }
                            }
                            if (!asked) scope.launch { snackbar.showSnackbar(context.getString(R.string.settings_quick_tiles_manual)) }
                        },
                    )
                }
                }
                composable(Routes.MONITORING_SETUP) {
                    com.heartline.phone.ui.onboarding.MonitoringSetupRoute(onDone = goBack, onBack = goBack, editing = true)
                }
                composable(Routes.ECG) {
                    val vm: EcgListViewModel = koinViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    EcgHomeScreen(
                        state,
                        onShareLatest = state.latest?.let { record -> { shareEcg(record) } },
                        onRecordOnWatch = { openOnWatch(WatchRoutes.ECG) },
                        onBack = goBack,
                        onOpenRecord = { navController.navigate(Routes.ecgDetail(it)) },
                        onViewAll = { historyFor(Metric.ECG) },
                    )
                }
                composable(Routes.HEART_RATE) {
                    val vm: HeartRateViewModel = koinViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    HeartRateScreen(
                        state,
                        onBack = goBack,
                        onOpenPostural = { navController.navigate(Routes.POSTURAL) },
                        onMeasureOnWatch = { navController.navigate(Routes.measure(Metric.HEART_RATE)) },
                        onHistory = { historyFor(Metric.HEART_RATE) },
                        onShare = { period, activity ->
                            share(
                                ShareRequest("HeartRate", title = context.getString(R.string.metric_hr), metric = Metric.HEART_RATE,
                                    subtitle = "${state.today.minusDays(period - 1L)} – ${state.today}", text = { prompt, person ->
                                    ResultSummary.heartRate(context.resources, state, person, prompt, period, activity)
                                }),
                            )
                        },
                    )
                }
                composable(Routes.BLOOD_PRESSURE) {
                    val vm: BpHomeViewModel = koinViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    BpHomeScreen(
                        state,
                        onBack = goBack,
                        onCalibrate = { navController.navigate(Routes.BP_CALIBRATION) },
                        onMeasureOnWatch = { navController.navigate(Routes.measure(Metric.BLOOD_PRESSURE)) },
                        onValidate = vm::validateLatest,
                        onHistory = { historyFor(Metric.BLOOD_PRESSURE) },
                        onReading = { showRecord(Metric.BLOOD_PRESSURE, it) },
                        onProfileChange = vm::saveProfile,
                        onShare = {
                            share(
                                ShareRequest(
                                    "BloodPressure",
                                    title = context.getString(R.string.metric_bp),
                                    metric = Metric.BLOOD_PRESSURE,
                                    subtitle = context.getString(R.string.review_bp_scope, state.readings.take(14).size, java.time.ZoneId.systemDefault().id),
                                    // Raw pulse waves with their cuff readings, for offline analysis (tools/bp-ml).
                                    formats = listOf(
                                        ShareFormat("json", "application/json", R.string.share_format_bp_data) { name, _, _ ->
                                            vm.exportDataset(java.io.File(context.cacheDir, "exports"), name)
                                        },
                                        // Every sensor of every session, for developing the algorithm (tools/bp-ml/read_session.py).
                                        ShareFormat("zip", "application/zip", R.string.share_format_bp_sessions) { name, _, _ ->
                                            vm.exportSessions(java.io.File(context.cacheDir, "exports"), name)
                                        },
                                    ),
                                    text = { prompt, person -> ResultSummary.bp(context.resources, state, person, prompt) },
                                ),
                            )
                        },
                    )
                }
                composable(Routes.BP_CALIBRATION) {
                    val vm: CalibrationViewModel = koinViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    BpCalibrationScreen(
                        state,
                        onBack = goBack,
                        onStart = { vm.startRound() },
                        onSubmit = { s, d, p -> vm.submitCuff(s, d, p) },
                        onDone = goBack,
                        onProfileChange = vm::setProfile,
                        onAddStanding = { vm.addStandingRound() },
                        onFinish = { vm.finish() },
                        onRetryRound = { vm.retryRound() },
                        onOpenRoundOnWatch = { vm.openRoundOnWatch() },
                    )
                }
                composable(Routes.METRIC) { entry ->
                    val metric = Metric.valueOf(entry.arguments?.getString("metric") ?: Metric.SPO2.name)
                    if (metric == Metric.BODY_COMPOSITION) {
                        val vm: BodyCompositionViewModel = koinViewModel()
                        val state by vm.state.collectAsStateWithLifecycle()
                        BodyCompositionScreen(state, onShare = share, onBack = goBack, onHistory = { historyFor(metric) }, onReports = { reportsFor(metric) }, onMeasureOnWatch = { openOnWatch(WatchRoutes.quick(metric)) })
                    } else {
                        val vm: MetricDetailViewModel = koinViewModel(key = metric.name) { parametersOf(metric) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        MetricDetailScreen(state, onShare = share, onBack = goBack, onHistory = { historyFor(metric) }, onReports = { reportsFor(metric) }, onMeasureOnWatch = { navController.navigate(Routes.measure(metric)) })
                    }
                }
                composable(Routes.MEASURE) { entry ->
                    val metric = entry.arguments?.getString("metric")?.let { name -> Metric.entries.firstOrNull { it.name == name } }
                        ?.takeIf { it.measuresOnPhone } ?: Metric.HEART_RATE
                    val manager: com.heartline.phone.measure.MeasureSessionManager = koinInject()
                    val ui by manager.state.collectAsStateWithLifecycle()
                    // Starts once per visit (not again after rotation); a session already running for it continues.
                    var started by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        if (!started) {
                            manager.start(metric)
                            started = true
                        }
                    }
                    val records = koinInject<RecordRepository>()
                    val current = ui?.takeIf { it.metric == metric && it.round == null } ?: if (started) {
                        com.heartline.phone.measure.MeasureUi(
                            metric, "", com.heartline.phone.measure.MeasureStep.FAILED, 0,
                            issue = com.heartline.phone.measure.MeasureIssue.LOST,
                        )
                    } else {
                        null
                    }
                    val id = current?.recordId
                    val saved = id?.let { remember(it) { records.observe(it) }.collectAsStateWithLifecycle(null).value }
                    val result = (saved?.summary ?: current?.summary)?.let { summary ->
                        val time = (saved?.entity?.startedAtMs ?: current?.startedAtMs)?.takeIf { it > 0 }?.let { com.heartline.phone.share.reportTime(it) }
                        com.heartline.phone.ui.history.readingRequest(context, metric, summary, time, fahrenheit)
                    }
                    com.heartline.phone.ui.measure.MeasureScreen(
                        current?.copy(summary = saved?.summary ?: current.summary),
                        metric,
                        com.heartline.phone.ui.measure.MeasureActions(
                            onShare = result?.let { { share(it) } },
                            onAsk = result?.let { req -> { target -> share(req.copy(destination = target)) } },
                            onCancel = manager::cancel,
                            onRetry = { manager.start(metric) },
                            onDone = {
                                manager.dismiss()
                                goBack()
                            },
                            onOpenOnWatch = {
                                openOnWatch(com.heartline.phone.measure.MeasureSessionManager.watchRoute(metric))
                                goBack()
                            },
                            onUpdates = { navController.navigate(Routes.UPDATES) },
                            onCalibrate = { navController.navigate(Routes.BP_CALIBRATION) { popUpTo(Routes.MEASURE) { inclusive = true } } },
                            onDevModeHelp = { navController.navigate(Routes.DEV_MODE_HELP) },
                            onProfile = { navController.navigate(Routes.PROFILE) },
                        ),
                        onBack = {
                            if (current?.sessionId?.isNotEmpty() == true) manager.dismiss()
                            goBack()
                        },
                        fahrenheit = fahrenheit,
                        synced = saved != null,
                    )
                }
                composable(Routes.PROFILE) {
                    val vm: ProfileViewModel = koinViewModel()
                    val profile by vm.profile.collectAsStateWithLifecycle()
                    ProfileScreen(profile, onBack = goBack, onSave = { vm.save(it) { goBack() } })
                }
                composable(Routes.DEV_MODE_HELP) {
                    DevModeHelpScreen(onBack = goBack, onCheckOnWatch = { openOnWatch(WatchRoutes.SETUP) })
                }
                composable(Routes.ABOUT) {
                    AboutScreen(BuildConfig.VERSION_NAME, onBack = goBack, onOpenDoc = { navController.navigate(Routes.doc(it)) })
                }
                // "updates?install=true" (the "ready to install" notification) starts the installer.
                composable(
                    "${Routes.UPDATES}?install={install}",
                    arguments = listOf(navArgument("install") {
                        type = NavType.BoolType
                        defaultValue = false
                    }),
                ) { entry ->
                    val vm: UpdatesViewModel = koinViewModel()
                    val ui by vm.ui.collectAsStateWithLifecycle()
                    LaunchedEffect(vm) { vm.startActivity.collect { runCatching { context.startActivity(it) }.onFailure { vm.onPermissionUnavailable() } } }
                    LaunchedEffect(Unit) { vm.check() }
                    var installAsked by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        if (entry.arguments?.getBoolean("install") == true && !installAsked) {
                            installAsked = true
                            vm.installReady()
                        }
                    }
                    LifecycleResumeEffect(vm) {
                        vm.onResume()
                        onPauseOrDispose {}
                    }
                    UpdatesScreen(
                        ui,
                        onBack = goBack,
                        onCheck = vm::check,
                        onInstall = vm::install,
                        onCancelDownload = vm::cancelDownload,
                        onAutoCheck = { vm.setAutoCheck(it) },
                        onTrack = { vm.setTrack(it) },
                    )
                }
                composable(Routes.DIAGNOSTICS) {
                    val vm: DiagnosticsViewModel = koinViewModel()
                    val ui by vm.ui.collectAsStateWithLifecycle()
                    val pickFolder = rememberLogFolderPicker(ui.folder) { vm.export(it) }
                    val pickLocal = rememberLogFolderPicker(ui.folder) { vm.export(it, phoneOnly = true) }
                    DiagnosticsScreen(
                        ui,
                        onBack = goBack,
                        onEnabled = { vm.setEnabled(it) },
                        onExport = pickFolder,
                        onLocalExport = pickLocal,
                        onDelete = { vm.delete() },
                    )
                }
                composable(Routes.DOC) { entry ->
                    val doc = BundledDoc.fromRoute(entry.arguments?.getString("doc")) ?: BundledDoc.TERMS
                    LegalDocumentScreen(doc, onBack = goBack, onOpenDoc = { navController.navigate(Routes.doc(it)) })
                }
                composable(Routes.ALERT) { entry ->
                    val id = entry.arguments?.getString("id")
                    val vm: AlertsViewModel = koinViewModel()
                    val alerts by vm.alerts.collectAsStateWithLifecycle()
                    val alert = alerts.firstOrNull { it.id == id }
                    if (alert == null) MissingRecord(goBack) else {
                        LaunchedEffect(alert.id) { vm.markRead(alert.id) }
                        AlertDetails(
                            alert, fahrenheit, goBack,
                            onReview = {
                                val record = alert.event?.bpRecordId
                                when {
                                    record != null -> showRecord(Metric.BLOOD_PRESSURE, record)
                                    alert.trend == com.heartline.shared.hr.HeartTrend.POSTURAL_RISE -> navController.navigate(Routes.POSTURAL)
                                    else -> navController.navigate(Routes.overview(alert.metric))
                                }
                            },
                            onWatch = openOnWatch,
                            onHeart = { navController.navigate(Routes.HEART_RATE) },
                        )
                    }
                }
                composable(Routes.POSTURAL) {
                    val vm: PosturalViewModel = koinViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    PosturalReportScreen(
                        state,
                        onBack = goBack,
                        onOpenRise = { navController.navigate(Routes.postural(it)) },
                        onShare = {
                            share(
                                ShareRequest(
                                    kind = "AfterGettingUp",
                                    title = context.getString(R.string.postural_report_title),
                                    metric = Metric.HEART_RATE,
                                    subtitle = state.chartStart?.let { "$it – ${it.plusDays(29)}" }.orEmpty(),
                                    formats = listOf(
                                        ShareFormat("pdf", "application/pdf", R.string.share_format_pdf) { file, name, profile -> posturalReports.export(state, profile, name, file) },
                                    ),
                                    text = { prompt, person -> ResultSummary.postural(context.resources, state, person, prompt) },
                                ),
                            )
                        },
                    )
                }
                composable(Routes.POSTURAL_RISE) { entry ->
                    val start = entry.arguments?.getString("start")?.toLongOrNull()
                    val vm: PosturalViewModel = koinViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    val rise = state.rises.firstOrNull { it.startMs == start }
                    if (rise == null) MissingRecord(goBack) else {
                        RiseDetailScreen(
                            rise, state.curves[rise.startMs].orEmpty(), state.minRiseBpm,
                            onBack = goBack, onSymptoms = { vm.setSymptoms(rise.startMs, it) },
                            onShare = {
                                val lines = listOfNotNull(
                                    com.heartline.phone.share.reportTime(rise.startMs),
                                    context.getString(R.string.postural_rise_summary, rise.restBpm, rise.peakBpm),
                                    context.getString(if (rise.measured) R.string.postural_measured_probe else R.string.postural_measured_passive),
                                    rise.symptoms.takeIf { it.isNotEmpty() }?.joinToString { context.getString(it.label) },
                                    context.getString(R.string.not_a_diagnosis),
                                )
                                share(summaryRequest(context, "AfterGettingUp", context.getString(R.string.postural_rise_title), lines.joinToString("\n")).copy(metric = Metric.HEART_RATE))
                            },
                        )
                    }
                }
                composable(Routes.ECG_DETAIL) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    val vm: EcgDetailViewModel = koinViewModel(key = id) { parametersOf(id) }
                    val record by vm.state.collectAsStateWithLifecycle()
                    val context = LocalContext.current
                    var editing by rememberSaveable { mutableStateOf(false) }
                    var confirmDelete by remember { mutableStateOf(false) }
                    if (record == null) MissingRecord(goBack)
                    record?.let { current ->
                        EcgDetailScreen(
                            current,
                            onBack = goBack,
                            onShare = { shareEcg(current) },
                            onAsk = { shareEcg(current, it) },
                            onHistory = if (fromHistory()) null else { { historyFor(Metric.ECG) } },
                            onRepeat = { measure(Metric.ECG) },
                            onDelete = { confirmDelete = true },
                            onEditSymptoms = { editing = true },
                        )
                        if (editing) {
                            ModalBottomSheet(onDismissRequest = { editing = false }, containerColor = HeartlineTheme.colors.surface) {
                                SymptomsSheetContent(current.symptoms) {
                                    vm.updateSymptoms(it)
                                    editing = false
                                }
                            }
                        }
                        if (confirmDelete) {
                            DeleteRecordingDialog(
                                onConfirm = {
                                    confirmDelete = false
                                    vm.delete { goBack() }
                                },
                                onDismiss = { confirmDelete = false },
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

/** Offers each Quick Settings tile in turn (the system shows one dialog at a time). False when the phone can't ask. */
private fun addQuickTiles(context: android.content.Context, tiles: List<Class<out HeartlineQsTile>>, onResult: (Boolean) -> Unit): Boolean {
    val tile = tiles.firstOrNull() ?: return true
    val (label, icon) = when (tile) {
        EcgQsTile::class.java -> R.string.qs_name_ecg to R.drawable.ic_metric_ecg
        BpQsTile::class.java -> R.string.qs_name_bp to R.drawable.ic_metric_bp
        else -> R.string.qs_name_measure to R.drawable.ic_metric_spo2
    }
    return HeartlineQsTile.requestAdd(context, tile, context.getString(label), icon) { added ->
        onResult(added)
        addQuickTiles(context, tiles.drop(1), onResult)
    }
}

private fun NavHostController.navigateTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = currentDestination?.route != Routes.SETTINGS }
    launchSingleTop = true
    restoreState = route != Routes.SETTINGS
}

@Composable
fun OneUiBottomBar(selectedRoute: String, onSelect: (String) -> Unit) {
    val colors = HeartlineTheme.colors
    NavigationBar(containerColor = colors.background, tonalElevation = androidx.compose.ui.unit.Dp(0f)) {
        tabs.forEach { tab ->
            val selected = tab.route == selectedRoute
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab.route) },
                icon = { Icon(if (selected) tab.icon else tab.outline, contentDescription = null) },
                label = { Text(stringResource(tab.label), style = MaterialTheme.typography.labelMedium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.primary,
                    selectedTextColor = colors.primary,
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant,
                    indicatorColor = colors.surfaceVariant,
                ),
            )
        }
    }
}

internal fun inboundRoute(route: String): String = when {
    route == PhoneRoutes.BP_CALIBRATION || route == Routes.BP_CALIBRATION -> Routes.BP_CALIBRATION
    route == PhoneRoutes.DEV_MODE_HELP || route == Routes.DEV_MODE_HELP -> Routes.DEV_MODE_HELP
    route == PhoneRoutes.PROFILE -> Routes.PROFILE
    route in setOf(
        Routes.SETTINGS, Routes.UPDATES,
        PhoneNotifier.UPDATES_INSTALL_ROUTE, Routes.HEART_RATE, Routes.ECG, Routes.BLOOD_PRESSURE, Routes.POSTURAL,
        Routes.ALERTS, Routes.REPORTS, Routes.HISTORY,
    ) -> route
    route.matches(Regex("alerts/[a-zA-Z0-9._:-]{1,128}")) -> route
    route.matches(Regex("reports/[0-9]{1,7}")) -> route
    Metric.entries.any { route == Routes.metric(it) } -> Routes.overview(Metric.valueOf(route.substringAfter('/')))
    Metric.entries.any { it.measuresOnPhone && route == Routes.measure(it) } -> route
    else -> Routes.HOME
}

@Composable
internal fun MissingRecord(onBack: () -> Unit) {
    var waiting by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(750)
        waiting = false
    }
    com.heartline.phone.ui.components.ReachabilityScaffold(
        title = stringResource(if (waiting) R.string.dash_loading else R.string.dash_missing),
        onBack = onBack,
    ) {}
}
