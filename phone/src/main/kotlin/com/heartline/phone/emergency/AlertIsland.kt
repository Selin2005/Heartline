// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.animation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.heartline.phone.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay

internal fun secondsLeft(due: Long, now: Long) = ((due - now).coerceIn(0, 60000) + 999) / 1000

@Composable
internal fun Countdown(
    title: String,
    due: Long,
    simulation: Boolean,
    cancel: () -> Unit,
    send: () -> Unit,
    floating: Boolean = false,
    previewSeconds: Long? = null,
    location: String? = null,
) {
    val preview = previewSeconds != null || LocalInspectionMode.current
    val reduced = LocalReduceMotion.current || preview || !android.animation.ValueAnimator.areAnimatorsEnabled()
    var expanded by rememberSaveable(due, floating) { mutableStateOf(!floating && reduced) }
    var seconds by remember(due) { mutableLongStateOf(if (preview) previewSeconds ?: 60L else secondsLeft(due, SystemClock.elapsedRealtime())) }
    val entrance = remember(due) { Animatable(if (reduced) 1f else 0.4f) }
    LaunchedEffect(due, reduced) {
        if (reduced) entrance.snapTo(1f)
        else {
            entrance.animateTo(1f, spring(0.73f, 450f))
            if (!floating) expanded = true
        }
    }
    val onExpired by rememberUpdatedState(cancel)
    LaunchedEffect(due) {
        if (preview) return@LaunchedEffect
        while (seconds > 0) {
            delay(100)
            seconds = secondsLeft(due, SystemClock.elapsedRealtime())
        }
        if (simulation) onExpired()
    }
    val accent = if (simulation) Color(0xFF61E6C0) else Color(0xFFFF627B)
    val motion = if (reduced) Modifier else Modifier.animateContentSize(spring(0.83f, 420f), Alignment.TopCenter)
    val progress by animateFloatAsState(seconds / 60f, tween(if (reduced) 0 else 950, easing = LinearEasing), label = "Deadline")
    Box(Modifier.wrapContentSize(), contentAlignment = Alignment.TopCenter) {
        Surface(
            modifier = Modifier.widthIn(max = 400.dp).graphicsLayer {
                alpha = entrance.value.coerceIn(0f, 1f)
                scaleX = 0.68f + entrance.value * 0.32f
                scaleY = 0.58f + entrance.value * 0.42f
                translationY = -12.dp.toPx() * (1f - entrance.value)
            },
            shape = RoundedCornerShape(30.dp),
            color = Color(0xFF060608),
            contentColor = Color.White,
            shadowElevation = 10.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        ) {
            Column(motion.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                        val beat = if (reduced || seconds == 0L) null else rememberInfiniteTransition(label = "Pulse").animateFloat(
                            1f, 1.18f, infiniteRepeatable(keyframes {
                                durationMillis = 1300
                                1.18f at 140
                                1f at 280
                                1.10f at 410
                                1f at 570
                                1f at 1300
                            }), label = "Heart",
                        )
                        Canvas(Modifier.size(34.dp)) {
                            val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(accent.copy(alpha = 0.18f), style = stroke)
                            drawArc(accent, -90f, 360f * progress, false, style = stroke)
                        }
                        Icon(Icons.Rounded.Favorite, null, Modifier.size(16.dp).graphicsLayer {
                            scaleX = beat?.value ?: 1f
                            scaleY = scaleX
                        }, tint = accent)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(if (simulation) "Practice" else "SOS", color = accent, style = MaterialTheme.typography.titleSmall, modifier = Modifier.widthIn(max = 108.dp))
                    if (expanded && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f) {
                        val phase = if (reduced) null else rememberInfiniteTransition(label = "Signal").animateFloat(
                            0f, 6.283185f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "Sweep",
                        )
                        Canvas(Modifier.weight(1f).height(24.dp).padding(horizontal = 12.dp)) {
                            repeat(13) { index ->
                                val x = size.width * (index + 0.5f) / 13
                                val wave = kotlin.math.sin(index * 0.82f - (phase?.value ?: 0f))
                                val h = (0.13f + wave * wave * 0.73f) * size.height / 2
                                drawLine(accent, center.copy(x = x, y = center.y - h), center.copy(x = x, y = center.y + h),
                                    strokeWidth = minOf(2.5.dp.toPx(), size.width / 20), cap = StrokeCap.Round)
                            }
                        }
                    } else Spacer(Modifier.width(14.dp))
                    AnimatedContent(seconds, transitionSpec = {
                        if (reduced) EnterTransition.None togetherWith ExitTransition.None
                        else (slideInVertically { it / 2 } + fadeIn(tween(160))) togetherWith
                            (slideOutVertically { -it / 2 } + fadeOut(tween(120)))
                    }, label = "Seconds") {
                        Text("${it / 60}:${(it % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
                    }
                    IconButton(onClick = { expanded = !expanded }) {
                        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "Collapse" else "Expand")
                    }
                }
                if (expanded) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (simulation) "Simulation · No SMS" else if (floating) "Heartline emergency alert" else title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            when {
                                simulation -> "Practice stopping the countdown. Nobody will be contacted."
                                seconds == 0L -> "Check delivery in Heartline."
                                else -> "Heartline will try to send a private SMS to each active contact."
                            },
                            color = Color(0xFFCBCBD1), style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!simulation && !floating && location != null)
                            Text(location, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        if (seconds > 0) Button(
                            onClick = cancel,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (simulation) accent else Color.White, contentColor = Color.Black),
                        ) { Text(if (simulation) "Stop practice" else "I'm okay · Cancel alert") }
                        if (!simulation && seconds > 0) OutlinedButton(onClick = send, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (floating) "Open Heartline" else "Send help now", color = if (floating) Color.White else accent)
                        }
                    }
                }
            }
        }
    }
}
