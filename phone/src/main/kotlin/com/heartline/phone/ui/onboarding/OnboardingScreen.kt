// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heartline.phone.R
import com.heartline.phone.emergency.EmergencyCenter
import com.heartline.phone.emergency.openHelp
import com.heartline.phone.link.WatchLinkUi
import com.heartline.phone.ui.components.PillButton
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.components.WatchLinkCard
import com.heartline.phone.ui.model.ProfileViewModel
import com.heartline.phone.ui.model.WatchLinkViewModel
import com.heartline.phone.ui.profile.ProfileScreen
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.sync.PeerProbe
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@Composable
fun Splash() {
    Box(
        Modifier.fillMaxSize().background(HeartlineTheme.colors.background),
        contentAlignment = Alignment.Center,
    ) {
        Illustration(Scene.BRAND)
    }
}

@Composable
internal fun Story(
    scene: Scene,
    title: String,
    body: String,
    action: String,
    proceed: () -> Unit,
    skip: (() -> Unit)? = null,
    extra: @Composable () -> Unit = {},
) {
    val c = HeartlineTheme.colors
    Column(
        Modifier.fillMaxSize()
            .background(c.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        ) {
            if (scene == Scene.DEVICES)
                Text(
                    "Heartline",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.onBackground,
                )
            Illustration(scene, if (scene == Scene.DEVICES) 252 else 184)
            Text(
                title,
                style = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Center,
                color = c.onBackground,
            )
            if (body.isNotEmpty()) Text(
                body,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = c.onSurfaceVariant,
            )
            extra()
        }
        Spacer(Modifier.height(12.dp))
        PillButton(action, proceed)
        if (skip != null) {
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.TextButton(skip, Modifier.fillMaxWidth()) { Text("Maybe later") }
        }
    }
}

@Composable
fun OnboardingScreen(onGetStarted: () -> Unit = {}) {
    Story(
        Scene.DEVICES,
        stringResource(R.string.onboarding_title),
        stringResource(R.string.onboarding_body),
        "Get started",
        onGetStarted,
    )
}

@Composable
fun ConnectWatchScreen(
    link: WatchLinkUi?,
    onRetry: () -> Unit = {},
    onOpenWatch: () -> Unit = {},
    onContinue: () -> Unit = {},
) {
    val ready = link?.probe == PeerProbe.REACHABLE
    Story(
        if (ready) Scene.LINKED else Scene.DEVICES,
        stringResource(R.string.onboarding_watch_title),
        stringResource(R.string.onboarding_watch_body),
        stringResource(if (ready) R.string.action_continue else R.string.action_skip_for_now),
        onContinue,
    ) {
        WatchLinkCard(link, onRetry = onRetry, onOpenWatch = onOpenWatch)
    }
}

@Composable
fun OnboardingFlow(step: Int, move: (Int) -> Unit, onFinished: () -> Unit) {
    val ctx = LocalContext.current
    val profileVm: ProfileViewModel = koinViewModel()
    val profile by profileVm.profile.collectAsStateWithLifecycle()
    val watch: WatchLinkViewModel = koinViewModel()
    val link by watch.link.collectAsStateWithLifecycle()
    val monitoring: com.heartline.phone.ui.model.MonitoringSetupViewModel = koinViewModel()
    val current by monitoring.current.collectAsStateWithLifecycle()
    val center = remember { org.koin.mp.KoinPlatform.getKoin().get<EmergencyCenter>() }
    var readiness by remember { mutableStateOf("Checking…") }
    var notices by remember { mutableStateOf(false) }
    val permission =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) {
            notices = it
        }
    val scope = rememberCoroutineScope()
    val configure =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
        ) {
            move(5)
        }
    LifecycleResumeEffect(step) {
        if (step >= 2) watch.refresh()
        notices =
            ctx.getSystemService(android.app.NotificationManager::class.java)
                .areNotificationsEnabled()
        val job = scope.launch { readiness = runCatching { center.readiness(center.config(), setup = true) }.getOrDefault("Review emergency settings") }
        onPauseOrDispose { job.cancel() }
    }
    val setupDone by koinViewModel<com.heartline.phone.ui.model.OnboardingViewModel>().monitoringSetup.collectAsStateWithLifecycle()
    val next = { move(step + 1) }
    val back = { move(step - 1) }
    androidx.activity.compose.BackHandler(step > 1, back)
    val connected = link?.probe == PeerProbe.REACHABLE
    var review by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    if (step == 6 && review != 0) {
        androidx.activity.compose.BackHandler { review = 0 }
        when (review) {
            2 -> ConnectWatchScreen(link, watch::refresh, watch::openWatchApp) { review = 0 }
            3 -> MonitoringSetupRoute(onDone = { review = 0 }, onBack = { review = 0 }, revisit = true)
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        key(step) {
            when (step) {
                1 ->
                    ProfileScreen(
                        setup = true,
                        profile = profile,
                        onSave = { profileVm.save(it, next) },
                    )
                2 -> ConnectWatchScreen(link, watch::refresh, watch::openWatchApp, next)
                3 -> if (setupDone == null) androidx.compose.material3.CircularProgressIndicator() else MonitoringSetupRoute(onDone = next, onBack = back, revisit = (setupDone ?: 0) > 0)
                4 ->
                    Story(
                        Scene.CIRCLE,
                        "Stay connected",
                        "Choose trusted people to contact by SMS. Decide which details to include and practice cancelling an alert.",
                        "Set up emergency contacts",
                        { configure.launch(ctx.openHelp().setFlags(0)) },
                        next,
                    )
                5 ->
                    Story(Scene.SHIELD, "Health notifications",
                        if (notices) "Notifications are allowed on this phone." else "Allow notifications to see health alerts and reminders on this phone.",
                        if (notices) "Continue" else "Continue without notifications", next) {
                        if (!notices)
                            TonalPillButton(
                                "Allow health notifications",
                                {
                                    if (android.os.Build.VERSION.SDK_INT >= 33)
                                        permission.launch(
                                            android.Manifest.permission.POST_NOTIFICATIONS
                                        )
                                    else
                                        ctx.startActivity(
                                            android.content
                                                .Intent(
                                                    android.provider.Settings
                                                        .ACTION_APP_NOTIFICATION_SETTINGS
                                                )
                                                .putExtra(
                                                    android.provider.Settings.EXTRA_APP_PACKAGE,
                                                    ctx.packageName,
                                                )
                                        )
                                },
                            )
                    }
                else ->
                    Story(
                        Scene.COMPLETE,
                        "You're all set" +
                            profile
                                ?.preferredName
                                ?.takeIf { it.isNotBlank() }
                                ?.let { ", $it" }
                                .orEmpty(),
                        "",
                        "Open Heartline",
                        {
                            ctx.getSharedPreferences("introduction", 0)
                                .edit()
                                .putBoolean("seen", true)
                                .apply()
                            onFinished()
                        },
                    ) {
                        SetupOverview(connected, current, notices, false, readiness) { destination ->
                            when (destination) {
                                4 -> ctx.startActivity(ctx.openHelp().setFlags(0))
                                5 -> ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                                else -> review = destination
                            }
                        }
                    }
            }
        }
        if (step != 3)
            androidx.compose.material3.LinearProgressIndicator(
                progress = { step / 6f },
                modifier =
                    Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .height(2.dp),
                color = HeartlineTheme.colors.ecg,
                trackColor = HeartlineTheme.colors.divider,
            )
    }
}

/** Read-only tour for people who have already completed setup. */
@Composable
internal fun ExploreHeartline(exit: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler { if (page == 0) exit() else page-- }
    val steps =
        listOf(
            Triple(
                Scene.DEVICES,
                "Phone and watch",
                "Record on your watch. Open Hostory on your phone to explore individual readings and Reports to share a summary.",
            ),
            Triple(
                Scene.MONITOR,
                "Health monitoring",
                "In Settings, choose which signals to monitor. Your watch needs sensor access and permission to show alerts.",
            ),
            Triple(
                Scene.CIRCLE,
                "Trusted contacts",
                "Choose up to three contacts. When direct SMS is on, tap I’m okay before the countdown ends to cancel. Practice first using the simulation.",
            ),
            Triple(
                Scene.SHIELD,
                "Privacy",
                "Each person can receive different details. Review message contents and permissions before enabling direct SMS.",
            ),
        )
    val (scene, title, body) = steps[page]
    key(page) {
        Story(
            scene,
            title,
            body,
            if (page == steps.lastIndex) "Done" else "Continue",
            { if (page == steps.lastIndex) exit() else page++ },
            exit,
        )
    }
}

@Composable
internal fun SetupOverview(connected: Boolean, current: com.heartline.shared.hr.MonitorSettings?, notices: Boolean, ready: Boolean, readiness: String? = null, edit: (Int) -> Unit) {
    val count = current?.run { listOf(heartActive, spo2Active, skinTempActive, stressActive).count { it } }
    val lines = listOf(
        "Watch" to if (connected) "Connected" else "Connect later",
        "Monitoring" to when {
            current == null -> "Checking…"
            !current.heartMonitoring -> "Off"
            else -> "$count selected"
        },
        "Notifications" to if (notices) "Allowed" else "Off",
        "Emergency" to (readiness ?: if (ready) "Contacts configured" else "Not enabled"),
    )
    com.heartline.phone.ui.components.RoundedCard(contentPadding = 0.dp) {
        lines.forEachIndexed { index, (label, value) ->
            com.heartline.phone.ui.components.CardRow(label, subtitle = value, trailing = { Text("›", style = MaterialTheme.typography.titleLarge) },
                showDivider = index < lines.lastIndex, onClick = { edit(listOf(2, 3, 5, 4)[index]) })
        }
    }
}
