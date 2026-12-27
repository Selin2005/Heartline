// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.Manifest.permission.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.heartline.phone.BuildConfig
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.model.WatchLinkViewModel
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.mp.KoinPlatform

internal fun Context.reviewedAccess() {
    getSharedPreferences("access", 0).edit().putInt("reviewed", BuildConfig.VERSION_CODE).apply()
}

internal fun Protection.locationSelected() = active.any { (it.fields ?: defaults).needsLocation }

@Composable
internal fun AccessReview(afterUpdate: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("access", 0) }
    var seen by remember { mutableStateOf(prefs.getInt("reviewed", -1) == BuildConfig.VERSION_CODE) }
    if (afterUpdate && seen) return
    val center = remember { KoinPlatform.getKoin().get<EmergencyCenter>() }
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var protection by remember { mutableStateOf<Protection?>(null) }
    var failed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        revision++
        val job = scope.launch {
            protection = runCatching { center.config() }.getOrNull()
            failed = protection == null
        }
        onPauseOrDispose { job.cancel() }
    }
    val p = protection
    if (p == null && !failed) return
    val sms = BuildConfig.DIRECT_SMS && !BuildConfig.DEMO_DATA && p != null && p.active.isNotEmpty()
    val location = p?.locationSelected() == true
    val notifications = remember(revision) { context.alertable() }
    val precise = context.allowed(ACCESS_FINE_LOCATION)
    val automatic = sms && p.triggers.isNotEmpty()
    val background = Build.VERSION.SDK_INT < 29 || context.allowed(ACCESS_BACKGROUND_LOCATION)
    val overlayMissing = context.getSharedPreferences("emergency_panel", 0).getBoolean("enabled", false) &&
        !Settings.canDrawOverlays(context)
    val missing = overlayMissing || failed || !notifications || (location && !precise) ||
        (sms && (p.direct || automatic) && !context.direct(p)) ||
        (automatic && (!context.exact() || (location && p.backgroundLocation && !background)))
    if (afterUpdate && !missing) {
        LaunchedEffect(Unit) { context.reviewedAccess(); seen = true }
        return
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { revision++ }
    val host = androidx.activity.compose.LocalActivity.current
    fun open(intent: Intent) {
        error = runCatching { context.startActivity(intent) }.isFailure
    }
    fun settings() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
    fun ask(permission: String) {
        if (context.allowed(permission) || (prefs.getBoolean(permission, false) &&
                host?.shouldShowRequestPermissionRationale(permission) == false)) return settings()
        prefs.edit().putBoolean(permission, true).apply()
        request.launch(if (permission == ACCESS_FINE_LOCATION) arrayOf(ACCESS_COARSE_LOCATION, permission) else arrayOf(permission))
    }
    AccessCard(notifications, sms && !context.allowed(SEND_SMS), location && !precise,
        onNotifications = {
            if (Build.VERSION.SDK_INT >= 33 && !context.allowed(POST_NOTIFICATIONS)) ask(POST_NOTIFICATIONS)
            else open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }, onSms = { ask(SEND_SMS) }, onLocation = { ask(ACCESS_FINE_LOCATION) }) {
            if (failed) Text("Couldn’t load your contacts. Open Emergency to retry.")
            if (overlayMissing) Text("Review permission to display the countdown over other apps.")
            if (sms && p.direct && !context.direct(p)) Text("Review SMS access and confirm your default SIM.")
            if (automatic && !context.exact()) Text("Allow alarms in Delivery settings for the 60-second countdown.")
            if (automatic && location && precise && !background) Text("Review background location separately for automatic alerts.")
            TonalPillButton("Delivery, SIM and alert panel", { open(context.openHelp().putExtra("delivery", true)) })
            if (!afterUpdate) {
                val watch: WatchLinkViewModel = koinViewModel()
                TonalPillButton("Review sensor access on watch", { watch.openWatchApp() })
            }
            if (error) Text("Open Android settings to review app permissions.")
            if (afterUpdate) TextButton({ context.reviewedAccess(); seen = true }) { Text("Dismiss for this version") }
    }
}

@Composable
internal fun AccessCard(
    notifications: Boolean,
    needsSms: Boolean,
    needsPrecise: Boolean,
    onNotifications: () -> Unit,
    onSms: () -> Unit,
    onLocation: () -> Unit,
    extra: @Composable () -> Unit,
) {
    RoundedCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Phone and watch", style = MaterialTheme.typography.titleMedium)
            if (notifications) Text("Notifications · Allowed")
            else TonalPillButton("Review notifications", onNotifications)
            if (needsSms) {
                Text("Allow SMS for direct delivery. You still choose and confirm the SIM separately.")
                TonalPillButton("Allow SMS", onSms)
            }
            if (needsPrecise) {
                Text("Precise location can help trusted contacts find you. Messages can still go without it.")
                TonalPillButton("Allow precise location", onLocation)
            }
            extra()
        }
    }
}
