// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import com.google.android.gms.location.*
import com.heartline.datalayer.diag.HLog
import com.heartline.phone.R
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlin.math.ceil

internal fun Point.current(context: Context) = runCatching {
    usable(System.currentTimeMillis(), SystemClock.elapsedRealtime()) &&
        context.allowed(ACCESS_COARSE_LOCATION) && (!precise || context.allowed(ACCESS_FINE_LOCATION)) &&
        LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java))
}.getOrDefault(false)

internal class EmergencyLocationEngine(private val app: Context) {
    @SuppressLint("MissingPermission")
    private fun samples(duration: Long): Flow<Point> = callbackFlow {
        val manager = app.getSystemService(LocationManager::class.java)
        if (!app.allowed(ACCESS_COARSE_LOCATION) || !LocationManagerCompat.isLocationEnabled(manager)) {
            close()
            return@callbackFlow
        }
        val fine = app.allowed(ACCESS_FINE_LOCATION)
        val started = SystemClock.elapsedRealtime()
        val window = mutableListOf<Point>()
        var last: Location? = null
        var first = true
        fun accept(loc: Location) {
            val tick = SystemClock.elapsedRealtime()
            val time = loc.elapsedRealtimeNanos / 1_000_000
            if (!isActive) return
            if (loc.latitude !in -90.0..90.0 || loc.longitude !in -180.0..180.0 ||
                !loc.hasAccuracy() || !(loc.accuracy > 0 && loc.accuracy <= 500) || time !in 1..tick) return
            val speed = if (loc.hasSpeed() && loc.hasSpeedAccuracy() && loc.speedAccuracyMetersPerSecond <= 5)
                loc.speed.toDouble() else 0.0
            val now = System.currentTimeMillis()
            val candidate = Point("${loc.latitude},${loc.longitude}", now - (tick - time),
                ceil(loc.accuracy).toInt(), loc.provider ?: "Phone", time, speed, fine)
            if (!candidate.usable(now, tick)) return
            // Don't trust a single implausible jump away from a recent accurate sample.
            val prior = last
            if (prior != null && prior.accuracy <= 50 && prior.elapsedRealtimeNanos / 1_000_000 >= started) {
                val dt = (loc.elapsedRealtimeNanos - prior.elapsedRealtimeNanos) / 1e9
                if (dt in 0.0..10.0 && prior.distanceTo(loc) > prior.accuracy + loc.accuracy + 100 * dt) return
            }
            if (prior == null || loc.elapsedRealtimeNanos > prior.elapsedRealtimeNanos) last = loc
            window.removeAll { !it.usable(now, tick) || (speed > 5 && time - (it.elapsed ?: time) > 5000) }
            window.add(candidate)
            if (window.size > 64) window.removeAt(0)
            val best = window.bestFix(now, tick) ?: return
            if (first) {
                HLog.i("Heartline/Emergency", "First fix after ${tick - started} ms, ${quality(best.accuracy)}")
                first = false
            }
            trySend(best)
        }
        val main = Looper.getMainLooper()
        val listener = object : LocationListenerCompat {
            override fun onLocationChanged(location: Location) = accept(location)
        }
        val providers = manager.getProviders(true).filter { it in listOf("gps", "network", "fused") }
        HLog.i("Heartline/Emergency", "Location session: precise=$fine, providers=" + providers.joinToString())
        val req = LocationRequestCompat.Builder(1000).setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .setDurationMillis(duration).build()
        for (provider in providers) runCatching {
            LocationManagerCompat.requestLocationUpdates(manager, provider, req, listener, main)
            manager.getLastKnownLocation(provider)?.let(::accept)
        }
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) = result.locations.forEach(::accept)
        }
        val fused = runCatching {
            val client = LocationServices.getFusedLocationProviderClient(app)
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
                .setMaxUpdateAgeMillis(0).setDurationMillis(duration).setWaitForAccurateLocation(true).build()
            client.requestLocationUpdates(request, callback, main).addOnFailureListener {
                HLog.i("Heartline/Emergency", "Google location unavailable, using Android providers")
            }
            client
        }.getOrNull()
        awaitClose {
            runCatching { manager.removeUpdates(listener) }
            runCatching { fused?.removeLocationUpdates(callback) }
        }
    }.flowOn(Dispatchers.Main.immediate)

    suspend fun track(ms: Long, foreground: Boolean = false, onPoint: (Point) -> Unit) {
        if (ms <= 0 || !app.allowed(ACCESS_COARSE_LOCATION)) return
        val service = Intent(app, LocationSessionService::class.java)
        val started = foreground && runCatching { app.startForegroundService(service) != null }.getOrDefault(false)
        if (foreground && !started) HLog.i("Heartline/Emergency", "Foreground location restricted by Android")
        try {
            withTimeoutOrNull(ms) { samples(ms).collect { if (it.current(app)) onPoint(it) } }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            HLog.w("Heartline/Emergency", "Location unavailable, keeping SMS active")
        } finally {
            if (started) runCatching { app.stopService(service) }
        }
    }

    suspend fun acquire(seed: Point? = null, wait: Long = 4500): Point? {
        var best = seed?.takeIf { it.current(app) }
        if (wait > 0) coroutineScope {
            launch {
                track(wait) {
                    best = listOfNotNull(best, it).bestFix(System.currentTimeMillis(), SystemClock.elapsedRealtime())
                    if ((best?.accuracy ?: 501) <= 15 && best?.age(System.currentTimeMillis(), SystemClock.elapsedRealtime()) in 0L..15000L) cancel()
                }
            }
        }
        return best?.takeIf { it.current(app) }
    }
}

// Only used while an opted-in emergency session is active. Never restart on process death.
class LocationSessionService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching {
            val notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_heart)
                .setContentTitle("Finding emergency location").setSilent(true).setLocalOnly(true)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET).setOngoing(true).build()
            startForeground(7209, notification)
        }.onFailure { stopSelf(startId) }
        return START_NOT_STICKY
    }
}
