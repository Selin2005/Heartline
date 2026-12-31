// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Text
import com.heartline.datalayer.DataLayerTransport
import com.heartline.wear.ui.theme.HeartlineWearTheme
import com.heartline.wear.ui.theme.WearColors
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** Commands are live only. Never put an SOS in the record sync queue. */
class HelpActivity : ComponentActivity() {
    private val transport: DataLayerTransport by inject()

    private var currentRequest = ""

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("request", currentRequest)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("help", 0)
        val active = prefs.getLong("due", 0) > System.currentTimeMillis()
        val id = intent.getStringExtra("cancelId") ?: savedInstanceState?.getString("request")
            ?: if (active) prefs.getString("id", "").orEmpty() else UUID.randomUUID().toString()
        currentRequest = id
        val due = prefs.getLong("due", 0)
        val practice = id.startsWith("practice-")
        val fromNotice = intent.hasExtra("cancelId")
        setContent {
            HeartlineWearTheme {
                var confirm by remember { mutableStateOf(false) }
                var offerDialer by remember { mutableStateOf(false) }
                var busy by remember { mutableStateOf(prefs.getString("submitted", null) == id) }
                var status by remember { mutableStateOf("") }
                var left by remember { mutableLongStateOf(due - System.currentTimeMillis()) }
                var matched by remember { mutableStateOf(prefs.getString("id", null) == id) }
                val scope = rememberCoroutineScope()
                var gps by remember { mutableStateOf(false) }
                val grantGps = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    gps = it[android.Manifest.permission.ACCESS_FINE_LOCATION] == true
                    if (!gps) status = "Precise watch location is off. SMS can still be requested."
                }
                LaunchedEffect(gps) {
                    if (gps && !practice && !busy) WatchPosition.prepare()
                    if (gps && active && !practice && !busy) runCatching {
                        transport.sendHelp("gps|$id".encodeToByteArray()) { WatchPosition.arm(id, it) }
                    }
                }
                fun send(action: String) {
                    if (busy && action != "status") return
                    if (action == "cancel" || action == "now") {
                        if (prefs.getString("id", null) != id || prefs.getLong("due", 0L) <= System.currentTimeMillis()) {
                            status = "Countdown ended. Check your phone."
                            busy = true
                            return
                        }
                    }
                    busy = true
                    if (action == "sos" || action == "now") prefs.edit().putString("submitted", id).apply()
                    status = if (action == "cancel") "Cancelling…" else "Contacting phone…"
                    scope.launch {
                        val sent =
                            runCatching {
                                    val withGps = gps && action == "sos"
                                    val data = "$action|$id|" + System.currentTimeMillis() + if (withGps) "|gps" else ""
                                    transport.sendHelp(data.encodeToByteArray()) {
                                        if (withGps) WatchPosition.arm(id, it)
                                    }
                                }
                                .getOrDefault(false)
                        delay(if (sent) 7000 else 0)
                        if (!prefs.contains("result:$id")) {
                            status = "Not confirmed. Check your phone now."
                            offerDialer = !practice && action != "cancel"
                        }
                    }
                }
                LaunchedEffect(id) {
                    var retries = 0
                    while (true) {
                        matched = prefs.getString("id", null) == id
                        left = if (matched) prefs.getLong("due", 0) - System.currentTimeMillis() else 0L
                        if (!matched && (active || fromNotice) && !prefs.contains("result:$id")) {
                            status = "This countdown is no longer active. Check your phone."
                            break
                        }
                        if (prefs.contains("result:$id")) {
                            status = prefs.getString("result:$id", "").orEmpty()
                            offerDialer = !practice && status in listOf(
                                "Review contacts on phone", "Finish setup on phone", "No active contacts",
                                "Confirm on phone", "Unavailable", "Check delivery", "Expired", "Failed", "Partial", "Unknown",
                            )
                            busy = true
                            if (status in setOf("Delivered", "Cancelled", "Failed", "Practice complete", "Expired", "Replaced by SOS")) break
                        }
                        if (!practice && (busy || (active && left <= 0)) && ++retries % 40 == 0 && retries <= 240) {
                            launch { runCatching { transport.sendToOne("/hl/v1/help", "status|$id".encodeToByteArray()) } }
                        }
                        delay(250)
                    }
                }
                val expired =
                    (active && left <= 0) ||
                        (fromNotice && (!active || !matched))
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (active && !expired)
                        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                            drawArc(
                                WearColors.warn,
                                -90f,
                                360f * (left / 60000f).coerceIn(0f, 1f),
                                false,
                                style = Stroke(4.dp.toPx()),
                            )
                        }
                    Column(
                        Modifier.fillMaxWidth(0.82f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (practice) Text("Simulation · No SMS")
                        Text(
                            if (active && !expired) "Help · ${((left + 999) / 1000).coerceAtLeast(0)}s"
                            else "Request help",
                            textAlign = TextAlign.Center,
                        )
                        if (busy || expired) {
                            Text(
                                when (status) {
                                    "Submitted" -> "Submitted to carrier. Waiting for confirmation."
                                    "Sent" -> "Sent. Delivery not confirmed."
                                    "Partial" -> "Some messages failed. Check contacts on your phone."
                                    "Unknown" -> "Delivery unknown. Check your phone before retrying."
                                    else -> status.ifEmpty { "Check phone for status" }
                                },
                                textAlign = TextAlign.Center,
                            )
                            if (active && left > 0 && !prefs.contains("result:$id") && status.startsWith("Not confirmed")) {
                                Button({ busy = false; send("cancel") }) { Text("Retry cancel") }
                            }
                            if (!practice && status !in setOf("Delivered", "Failed", "Cancelled")) {
                                Button({ send("status") }) { Text("Check status") }
                            }
                            if (offerDialer) {
                                Button({
                                    runCatching { startActivity(Intent(Intent.ACTION_DIAL)) }.onFailure {
                                        status = "Dialer unavailable. Use another phone to call for help."
                                        offerDialer = false
                                    }
                                }) { Text("Open dialer") }
                            }
                            Button({ finish() }) { Text("Close") }
                        } else {
                            if (active) Button({ send("cancel") }) { Text("I'm okay") }
                            if (confirm)
                                Text("Request SMS via phone?", textAlign = TextAlign.Center)
                            if (!practice)
                                Button({
                                    if (confirm) send(if (active) "now" else "sos")
                                    else confirm = true
                                }) {
                                    Text(
                                        if (confirm) "Confirm"
                                        else if (active) "Send now" else "SOS"
                                    )
                                }
                            if (status.isNotBlank() && !gps) Text(status, textAlign = TextAlign.Center)
                            if (!practice && !confirm && packageManager.hasSystemFeature("android.hardware.location.gps")) {
                                Button({
                                    if (gps) {
                                        gps = false
                                        WatchPosition.stop(id)
                                        if (active) scope.launch {
                                            runCatching { transport.sendToOne("/hl/v1/help", "gps-stop|$id".encodeToByteArray()) }
                                        }
                                    } else grantGps.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,
                                        android.Manifest.permission.ACCESS_FINE_LOCATION))
                                }) { Text(if (gps) "Watch GPS on" else "Use watch GPS") }
                                Text("Keep this screen open for watch location. SMS needs your phone.", textAlign = TextAlign.Center)
                            }
                            if (!active) Button({ finish() }) { Text("Cancel") }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        WatchPosition.visible = this
    }

    override fun onPause() {
        if (WatchPosition.visible === this) {
            WatchPosition.stop(currentRequest)
            WatchPosition.visible = null
        }
        super.onPause()
    }

    companion object {
        @SuppressLint("MissingPermission")
        @Synchronized
        fun receive(ctx: Context, data: String) {
            val a = data.split('|')
            if (a.size < 3) return
            val prefs = ctx.getSharedPreferences("help", 0)
            if (a[0] == "guide") {
                prefs.edit().putBoolean("guide", a[2] == "on").apply()
                return
            }
            val manager = ctx.getSystemService(NotificationManager::class.java)
            if (a[0] == "end") {
                val id = a[1]
                if (a[2] in setOf("Cancelled", "Expired", "Failed", "Unavailable", "Replaced by SOS")) WatchPosition.stop(id)
                val rank = a.getOrNull(3)?.toIntOrNull() ?: if (a[2] == "Submitting") 1 else 2
                if (rank < prefs.getInt("rank:$id", -1)) return
                val edit = prefs.edit().putString("result:$id", a[2]).putInt("rank:$id", rank)
                    .putLong("received:$id", System.currentTimeMillis())
                prefs.all.forEach { (key, time) ->
                    if (key.startsWith("received:") && time is Long && System.currentTimeMillis() - time > 86400000L && key != "received:$id") {
                        val old = key.substringAfter(':')
                        edit.remove(key).remove("result:$old").remove("rank:$old")
                    }
                }
                if (prefs.getString("id", "") == a[1]) {
                    manager.cancel(7198)
                    edit.remove("due")
                }
                edit.apply()
                return
            }
            if (
                a[1].startsWith("practice-") &&
                    prefs.getLong("due", 0) > System.currentTimeMillis() &&
                    !prefs.getString("id", "").orEmpty().startsWith("practice-")
            )
                return
            if (a[0] != "start" || a.size != 4 || prefs.getInt("rank:${a[1]}", -1) > 0) return
            val due = a[2].toLongOrNull() ?: return
            val left = due - System.currentTimeMillis()
            if (left !in 1..62000) return
            val existing = prefs.getLong("due", 0)
            if (existing > System.currentTimeMillis() && existing > due &&
                prefs.getString("id", "") != a[1] && !prefs.getString("id", "").orEmpty().startsWith("practice-")
            ) return
            prefs.edit().putString("id", a[1]).putLong("due", due).apply()
            manager.createNotificationChannel(
                NotificationChannel(
                    "help",
                    "Emergency contacts",
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
            val open =
                PendingIntent.getActivity(
                    ctx,
                    7198,
                    Intent(ctx, HelpActivity::class.java).putExtra("cancelId", a[1]),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            manager.notify(
                7198,
                NotificationCompat.Builder(ctx, "help")
                    .setSmallIcon(R.drawable.ic_heart)
                    .setContentTitle(a[3])
                    .setContentText(if (a[1].startsWith("practice-")) "Practice · No SMS" else "Open to cancel or send now")
                    .setLocalOnly(true)
                    .setContentIntent(open)
                    .setUsesChronometer(true)
                    .setWhen(due)
                    .setChronometerCountDown(true)
                    .setTimeoutAfter(left)
                    .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                    .build(),
            )
        }
    }
}
