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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.mp.KoinPlatform

internal const val CHANNEL = "trusted_contacts"
internal const val NOTICE = 7198

internal fun Context.allowed(name: String) =
    checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

internal fun Context.boot() =
    Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

internal fun Context.exact() =
    Build.VERSION.SDK_INT < 31 ||
        getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

internal fun Context.alertable(): Boolean {
    val n = getSystemService(NotificationManager::class.java)
    n.createNotificationChannel(
        NotificationChannel(CHANNEL, "Emergency contacts", NotificationManager.IMPORTANCE_HIGH)
    )
    return n.areNotificationsEnabled() &&
        n.getNotificationChannel(CHANNEL).importance >= NotificationManager.IMPORTANCE_DEFAULT
}

internal fun defaultSim() = SubscriptionManager.getDefaultSmsSubscriptionId()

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
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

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
            openHelp(),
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
        builder
            .setWhen(System.currentTimeMillis() + e.due - SystemClock.elapsedRealtime())
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .addAction(0, "I'm okay", command("cancel", e.id))
            .addAction(0, "Review", open)
    }
    getSystemService(NotificationManager::class.java).notify(NOTICE, builder.build())
}

@SuppressLint("MissingPermission")
internal suspend fun Context.position(): Point? {
    if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
    return runCatching {
            val manager = getSystemService(LocationManager::class.java)
            val providers = manager.getProviders(true)
            val provider =
                listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                    .firstOrNull { it in providers }
            val fresh =
                provider?.let {
                    withTimeoutOrNull(4500) {
                        suspendCancellableCoroutine<android.location.Location?> { cont ->
                            val cancel = android.os.CancellationSignal()
                            cont.invokeOnCancellation { cancel.cancel() }
                            LocationManagerCompat.getCurrentLocation(
                                manager,
                                it,
                                cancel,
                                { r -> r.run() },
                            ) { loc ->
                                cont.resume(loc)
                            }
                        }
                    }
                }
            (providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() } +
                    listOfNotNull(fresh))
                .filter {
                    (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) in
                        0L..300000000000L && it.hasAccuracy() && it.accuracy <= 3000
                }
                .maxByOrNull { it.elapsedRealtimeNanos }
                ?.let { Point("${it.latitude},${it.longitude}", it.time, it.accuracy.toInt()) }
        }
        .getOrNull()
}

class HelpReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val args = intent.data?.pathSegments ?: return
        if (args.size != 3) return
        val code = resultCode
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
                        if (report.isStatusReportMessage && report.status == 0) {
                            center.dao.result(args[0], args[1], args[2].toInt(), "Delivered")
                        }
                    }
                    "sent" ->
                        center.dao.result(
                            args[0],
                            args[1],
                            args[2].toInt(),
                            if (code == Activity.RESULT_OK) "Sent" else "Failed",
                        )
                }
            } finally {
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
