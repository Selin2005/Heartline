// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.TileService
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.app.NotificationCompat
import androidx.core.location.LocationManagerCompat
import com.heartline.phone.BuildConfig
import com.heartline.phone.R
import com.heartline.phone.di.APP_SCOPE
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.mp.KoinPlatform

internal const val CHANNEL = "trusted_contacts"
internal const val NOTICE = 7198

internal fun Context.allowed(name: String) =
    checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

internal fun Context.boot() =
    runCatching { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)

internal fun Context.exact() =
    Build.VERSION.SDK_INT < 31 ||
        runCatching { getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }.getOrDefault(false)

internal fun Context.alertable(): Boolean = runCatching {
    val n = getSystemService(NotificationManager::class.java)
    n.createNotificationChannel(
        NotificationChannel(CHANNEL, "Emergency contacts", NotificationManager.IMPORTANCE_HIGH)
    )
    n.areNotificationsEnabled() &&
        (n.getNotificationChannel(CHANNEL)?.importance ?: 0) >= NotificationManager.IMPORTANCE_DEFAULT
}.getOrDefault(false)

internal fun defaultSim() = runCatching { SubscriptionManager.getDefaultSmsSubscriptionId() }.getOrDefault(-1)

internal fun Context.direct(p: Protection) =
    BuildConfig.DIRECT_SMS &&
        !BuildConfig.DEMO_DATA &&
        p.direct &&
        allowed(Manifest.permission.SEND_SMS) &&
        p.sim >= 0 &&
        defaultSim() == p.sim &&
        packageManager.hasSystemFeature(
            if (Build.VERSION.SDK_INT >= 33) PackageManager.FEATURE_TELEPHONY_MESSAGING
            else PackageManager.FEATURE_TELEPHONY
        )

internal fun Context.automatic(p: Protection) = direct(p) && exact() && alertable() && boot() >= 0

@Suppress("DEPRECATION")
internal fun Context.sms(sim: Int): SmsManager =
    if (Build.VERSION.SDK_INT >= 31) {
        getSystemService(SmsManager::class.java).createForSubscriptionId(sim)
    } else {
        SmsManager.getSmsManagerForSubscriptionId(sim)
    }

internal fun Context.openHelp(history: Boolean = false) =
    Intent(this, EmergencyActivity::class.java)
        .putExtra("history", history)
        .apply { if (this@openHelp !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

internal fun Context.command(
    action: String,
    id: String,
    who: String = "-",
    index: Int = 0,
): PendingIntent {
    val intent =
        Intent(this, HelpReceiver::class.java)
            .setAction(action)
            .setData(
                Uri.Builder()
                    .scheme("hlhelp")
                    .authority("local")
                    .appendPath(id)
                    .appendPath(who)
                    .appendPath(index.toString())
                    .build()
            )
    // Only the explicit, non-exported delivery receiver accepts carrier-supplied PDU extras.
    val flags =
        if (action != "delivery") PendingIntent.FLAG_IMMUTABLE
        else if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
    return PendingIntent.getBroadcast(this, 0, intent, flags or PendingIntent.FLAG_UPDATE_CURRENT)
}

@SuppressLint("MissingPermission")
internal fun Context.notifyHelp(
    e: Episode,
    title: String,
    body: String,
    countdown: Boolean = false,
) {
    val open =
        PendingIntent.getActivity(
            this,
            0,
            if (countdown) openHelp() else openHelp(true).putExtra("event", e.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val builder =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_heart)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setOnlyAlertOnce(countdown)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setOngoing(countdown)
            .setAutoCancel(!countdown)
    if (countdown) {
        val deadline = System.currentTimeMillis() + e.due - SystemClock.elapsedRealtime()
        val redacted = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_heart)
            .setContentTitle("Heartline countdown")
            .setContentText("Unlock to review or cancel")
            .setContentIntent(open)
            .setLocalOnly(true)
            .setOngoing(true)
            .setWhen(deadline)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .build()
        builder
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(redacted)
            .setWhen(deadline)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .addAction(0, "I'm okay", command("cancel", e.id))
            .addAction(0, "Review", open)
    }
    getSystemService(NotificationManager::class.java).notify(NOTICE, builder.build())
}

@SuppressLint("MissingPermission")
internal suspend fun Context.position(): Point? = coroutineScope {
    if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) return@coroutineScope null
    val manager = getSystemService(LocationManager::class.java)
    val enabled = runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
    val sources = listOf("gps", "fused", "network").filter { it in enabled }
    val cached = enabled.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
    val fresh = sources.map { provider ->
        async {
            try {
                withTimeoutOrNull(4500L) {
                    suspendCancellableCoroutine<android.location.Location?> { cont ->
                        val cancel = android.os.CancellationSignal()
                        cont.invokeOnCancellation { cancel.cancel() }
                        LocationManagerCompat.getCurrentLocation(manager, provider, cancel, { it.run() }) {
                            cont.resume(it)
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }.awaitAll().filterNotNull()
    val elapsed = SystemClock.elapsedRealtimeNanos()
    val now = System.currentTimeMillis()
    if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) return@coroutineScope null
    (cached + fresh).mapNotNull { loc ->
        if (loc.latitude !in -90.0..90.0 || loc.longitude !in -180.0..180.0 ||
            !loc.hasAccuracy() || !(loc.accuracy > 0 && loc.accuracy <= 3000) ||
            loc.elapsedRealtimeNanos !in (elapsed - 300_000_000_000L).coerceAtLeast(1L)..elapsed) return@mapNotNull null
        Point(loc.latitude.toString() + "," + loc.longitude, now - (elapsed - loc.elapsedRealtimeNanos) / 1_000_000,
            kotlin.math.ceil(loc.accuracy).toInt())
    }.bestFix(now)
}

class HelpReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val args = intent.data?.pathSegments ?: return
        if (args.size != 3) return
        val code = resultCode
        // Keep the CPU awake only across the asynchronous handoff from the wakeup alarm.
        val wake = if (intent.action == "expire") runCatching {
            val power = context.getSystemService(android.os.PowerManager::class.java)
            power.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Heartline:EmergencyDispatch")
                .apply { acquire(9000L) }
        }.getOrNull() else null
        val pending = goAsync()
        val koin = KoinPlatform.getKoin()
        koin.get<CoroutineScope>(APP_SCOPE).launch {
            try {
                val center = koin.get<EmergencyCenter>()
                when (intent.action) {
                    "cancel" -> center.cancel(args[0])
                    "expire" -> center.expire(args[0])
                    "delivery" -> {
                        val pdu = intent.getByteArrayExtra("pdu") ?: return@launch
                        val format = intent.getStringExtra("format") ?: return@launch
                        val report =
                            android.telephony.SmsMessage.createFromPdu(pdu, format) ?: return@launch
                        if (report.isStatusReportMessage) {
                            com.heartline.datalayer.diag.HLog.i("Heartline/Emergency", "Delivery part=${args[2]} status=${report.status}")
                            if (report.status == 0) center.receipt(args[0], args[1], args[2].toInt(), "Delivered")
                            else if (format == "3gpp" && report.status in 64..127) {
                                center.receipt(args[0], args[1], args[2].toInt(), "Undeliverable")
                            }
                        }
                    }
                    "sent" -> {
                        com.heartline.datalayer.diag.HLog.i("Heartline/Emergency", "Carrier response part=${args[2]} result=$code")
                        center.receipt(
                            args[0],
                            args[1],
                            args[2].toInt(),
                            if (code == Activity.RESULT_OK) "Sent" else carrierFailure(code),
                        )
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "Dispatch failed: ${failure.javaClass.simpleName}")
            } finally {
                runCatching { if (wake?.isHeld == true) wake.release() }
                pending.finish()
            }
        }
    }
}

class HelpTile : TileService() {
    @Suppress("DEPRECATION")
    override fun onClick() {
        val open = openHelp()
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            startActivityAndCollapse(open)
        }
    }
}
