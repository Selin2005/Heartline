// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.Manifest.permission.*
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.common.GoogleApiAvailability
import com.heartline.phone.BuildConfig
import com.heartline.phone.ui.components.*
import com.heartline.phone.ui.theme.*
import kotlinx.coroutines.delay

@Composable
internal fun LocationRadar(point: Point?, searching: Boolean, age: Long) {
    val colors = HeartlineTheme.colors
    val reduced = LocalReduceMotion.current
    val accent = when {
        point == null -> colors.onSurfaceVariant
        point.accuracy <= 25 -> colors.statusNormal
        point.accuracy <= 50 -> colors.spo2
        point.accuracy <= 250 -> colors.statusWarn
        else -> colors.statusAlert
    }
    val radius by animateFloatAsState((point?.accuracy ?: 500).coerceIn(10, 500) / 500f,
        tween(if (reduced) 0 else 420), label = "Uncertainty")
    val phase = if (searching && !reduced) rememberInfiniteTransition(label = "Scan").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "Wave").value else 0f
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(136.dp)) {
            val r = size.minDimension / 2
            repeat(3) { drawCircle(accent.copy(alpha = .17f), r * (it + 1) / 3, style = Stroke(1.dp.toPx())) }
            drawCircle(accent.copy(alpha = .12f), r * (.18f + radius * .8f))
            if (phase > 0) drawCircle(accent.copy(alpha = 1 - phase), r * phase, style = Stroke(2.dp.toPx()))
            drawCircle(accent, 6.dp.toPx())
            val satellite = center + Offset(.53f * r, -.53f * r)
            drawLine(accent, center, satellite, 1.dp.toPx())
            drawCircle(accent, 4.dp.toPx(), satellite)
            for (sign in listOf(-1f, 1f)) drawLine(accent,
                satellite + Offset(sign * 6.dp.toPx(), sign * 6.dp.toPx()),
                satellite + Offset(sign * 14.dp.toPx(), sign * 14.dp.toPx()), 6.dp.toPx())
        }
        Text(point?.let { "±${it.accuracy} m" } ?: if (searching) "Finding location…" else "Test your location",
            style = MaterialTheme.typography.headlineMedium)
        if (point != null) {
            Text(quality(point.accuracy), color = accent)
            Text("Phone · ${point.source} · ${age / 1000}s ago", color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun LocationCheck(engine: EmergencyLocationEngine, request: () -> Unit) {
    val ctx = LocalContext.current
    var running by remember { mutableStateOf(false) }
    var point by remember { mutableStateOf<Point?>(null) }
    var age by remember { mutableLongStateOf(0L) }
    var hint by remember { mutableStateOf("A 30-second test. No messages are sent and no route is saved.") }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { running = false; resumed = false; point = null }
    }
    if (!resumed) return
    val enabled = LocationManagerCompat.isLocationEnabled(ctx.getSystemService(LocationManager::class.java))
    val fine = ctx.allowed(ACCESS_FINE_LOCATION)
    val coarse = ctx.allowed(ACCESS_COARSE_LOCATION)
    LaunchedEffect(running) {
        if (running) {
            engine.track(30000) { point = it }
            running = false
            hint = if (point == null) "No usable fix. Check location access or try outdoors with a clear view of the sky."
                else "Accuracy is estimated. Buildings and movement can affect the result."
        }
    }
    LaunchedEffect(point) {
        val current = point ?: return@LaunchedEffect
        while (current.current(ctx)) {
            age = current.age(System.currentTimeMillis(), SystemClock.elapsedRealtime())
            delay(1000)
        }
        point = null
    }
    fun open(intent: Intent) {
        if (runCatching { ctx.startActivity(intent) }.isFailure) hint = "No app available for this action."
    }
    RoundedCard {
        LocationRadar(point, running, age)
        Text(hint)
        TonalPillButton(if (!enabled) "Turn on location" else if (!coarse) "Allow location"
            else if (running) "Stop test" else "Test location accuracy", {
            when {
                !enabled -> open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                !coarse -> request()
                running -> { running = false; hint = "Test stopped." }
                else -> { point = null; hint = "Checking GPS and network signals…"; running = true }
            }
        })
        point?.let { current ->
            TextButton({ if (current.current(ctx)) open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${current.coordinates}?q=${current.coordinates}"))) }) {
                Text("Open location in Maps")
            }
        }
    }
    RoundedCard {
        Text("Location services · " + if (enabled) "On" else "Off")
        Text("Access · " + if (fine) "Precise" else if (coarse) "Approximate" else "Off")
        if (!fine) TonalPillButton("Review precise access", request)
        if (BuildConfig.DIRECT_SMS && !ctx.allowed(ACCESS_BACKGROUND_LOCATION) && Build.VERSION.SDK_INT >= 29)
            Text("For automatic alerts, allow location all the time and enable it under Delivery and permissions.")
        if (BuildConfig.DIRECT_SMS && Build.VERSION.SDK_INT >= 29)
            Text("Background access · " + if (ctx.allowed(ACCESS_BACKGROUND_LOCATION)) "Allowed" else "Off")
        val available = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == 0
        Text("Google Play services · " + if (available) "Available" else "Using Android providers")
        val restricted = ctx.getSystemService(android.app.ActivityManager::class.java)
        val limited = Build.VERSION.SDK_INT >= 28 && restricted.isBackgroundRestricted
        Text("Battery · " + if (limited) "Background use restricted" else if (ctx.getSystemService(PowerManager::class.java).isPowerSaveMode) "Power saving" else "Normal")
        Text("Watch GPS · Choose Use watch GPS on the SOS screen of a supported watch.")
        TonalPillButton("Review Android settings", { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))) })
    }
}
