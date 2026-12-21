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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("help", 0)
        val active = prefs.getLong("due", 0) > System.currentTimeMillis()
        val id = if (active) prefs.getString("id", "").orEmpty() else UUID.randomUUID().toString()
        val due = prefs.getLong("due", 0)
        val practice = id.startsWith("practice-")
        val fromNotice = intent.hasExtra("cancelId")
        setContent {
            HeartlineWearTheme {
                var confirm by remember { mutableStateOf(false) }
                var offerDialer by remember { mutableStateOf(false) }
                var busy by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf("") }
                var left by remember { mutableLongStateOf(due - System.currentTimeMillis()) }
                val scope = rememberCoroutineScope()
                fun send(action: String) {
                    if (busy) return
                    busy = true
                    status = if (action == "cancel") "Cancelling…" else "Contacting phone…"
                    scope.launch {
                        val sent =
                            runCatching {
                                    transport.sendToOne(
                                        "/hl/v1/help",
                                        "$action|$id|${System.currentTimeMillis()}"
                                            .encodeToByteArray(),
                                    )
                                }
                                .getOrDefault(false)
                        delay(if (sent) 7000 else 0)
                        if (prefs.getString("reply", "") != id) {
                            status = "Not confirmed. Check your phone now."
                            offerDialer = !practice && action != "cancel"
                        }
                    }
                }
                LaunchedEffect(id) {
                    while (true) {
                        left = due - System.currentTimeMillis()
                        if (prefs.getString("reply", "") == id) {
                            status = prefs.getString("status", "").orEmpty()
                            offerDialer = !practice && status in listOf(
                                "Review contacts on phone", "Finish setup on phone", "No active contacts",
                                "Confirm on phone", "Unavailable", "Check delivery", "Expired",
                            )
                            busy = true
                            break
                        }
                        delay(250)
                    }
                }
                val expired =
                    (active && left <= 0) ||
                        (fromNotice && (!active || id != intent.getStringExtra("cancelId")))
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
                            if (active) "Help · ${((left + 999) / 1000).coerceAtLeast(0)}s"
                            else "Request help",
                            textAlign = TextAlign.Center,
                        )
                        if (busy || expired) {
                            Text(
                                status.ifEmpty { "Check phone for status" },
                                textAlign = TextAlign.Center,
                            )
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
                            if (!active) Button({ finish() }) { Text("Cancel") }
                        }
                    }
                }
            }
        }
    }

    companion object {
        @SuppressLint("MissingPermission")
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
                val edit = prefs.edit().putString("reply", a[1]).putString("status", a[2])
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
            if (a[0] != "start" || a.size != 4 || a[1] == prefs.getString("reply", "")) return
            val due = a[2].toLongOrNull() ?: return
            val left = due - System.currentTimeMillis()
            if (left !in 1..62000) return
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
                    .setContentText(if (a[1].startsWith("practice-")) "Practice · No SMS" else "Tap to cancel SMS")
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
