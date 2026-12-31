// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.location.LocationListenerCompat
import com.google.android.gms.wearable.Wearable

/** One foreground request. Never use the companion-backed fused provider as a watch fix. */
internal object WatchPosition {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var visible: HelpActivity? = null
    @Volatile private var ticket: Pair<String, String>? = null
    private var warm: Location? = null
    private var warming: (() -> Unit)? = null

    @SuppressLint("MissingPermission")
    fun prepare() {
        val ctx = visible ?: return
        val manager = ctx.getSystemService(LocationManager::class.java)
        warming?.invoke()
        warm = null
        val listener = object : LocationListenerCompat {
            override fun onLocationChanged(location: Location) {
                if (visible === ctx && location.provider == "gps") warm = location
            }
        }
        runCatching {
            manager.requestLocationUpdates("gps", 1000L, 0f, listener, Looper.getMainLooper())
            warming = { runCatching { manager.removeUpdates(listener) } }
            val current = warming
            main.postDelayed({
                if (warming === current) {
                    current?.invoke()
                    warming = null
                    warm = null
                }
            }, 30000)
        }
    }

    private var remove: (() -> Unit)? = null

    @Synchronized fun arm(id: String, peer: String) {
        if (visible == null) return
        remove?.invoke()
        remove = null
        ticket = id to peer
        val current = ticket
        main.postDelayed({ if (ticket === current) stop(id) }, 70000)
    }

    @Synchronized fun stop(id: String) {
        warming?.invoke()
        warming = null
        warm = null
        if (ticket?.first != id) return
        ticket = null
        remove?.invoke()
        remove = null
    }

    @SuppressLint("MissingPermission")
    fun request(peer: String, message: String) {
        main.post {
            val context = visible ?: return@post
            val id = message.substringBefore('|')
            val duration = message.substringAfter('|').toLongOrNull()?.takeIf { it in 1..65000 } ?: return@post
            if (ticket != (id to peer) || remove != null) return@post
            val manager = context.getSystemService(LocationManager::class.java)
            val listener = object : LocationListenerCompat {
                override fun onLocationChanged(location: Location) {
                    if (visible !== context || ticket != (id to peer)) return
                    val age = SystemClock.elapsedRealtime() - location.elapsedRealtimeNanos / 1_000_000
                    if (age !in 0..15000 || location.provider != "gps" || !location.hasAccuracy() ||
                        !(location.accuracy > 0 && location.accuracy <= 500)) return
                    val payload = listOf(id, System.currentTimeMillis() - age, location.latitude,
                        location.longitude, kotlin.math.ceil(location.accuracy).toInt()).joinToString("|")
                    runCatching { Wearable.getMessageClient(context).sendMessage(peer, "/hl/v1/help/gps", payload.encodeToByteArray()) }
                }
            }
            runCatching {
                warming?.invoke()
                warming = null
                warm?.let(listener::onLocationChanged)
                warm = null
                manager.requestLocationUpdates("gps", 1500L, 0f, listener, Looper.getMainLooper())
                remove = { runCatching { manager.removeUpdates(listener) } }
                val current = ticket
                main.postDelayed({ if (ticket === current) stop(id) }, duration)
            }.onFailure { stop(id) }
        }
    }
}
