// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.heartline.phone.ui.settings.SwitchRow
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.phone.ui.theme.LocalReduceMotion
import kotlinx.coroutines.*

private fun Context.overlayPrefs() = getSharedPreferences("emergency_panel", 0)

@Composable
internal fun OverlayOption() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.overlayPrefs() }
    var allowed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = Settings.canDrawOverlays(context) && prefs.getBoolean("enabled", false)
        if (!allowed) prefs.edit().remove("enabled").apply()
        onPauseOrDispose {}
    }
    SwitchRow(
        "Floating countdown", allowed,
        { enable ->
            error = false
            prefs.edit().putBoolean("enabled", enable).apply()
            allowed = enable && Settings.canDrawOverlays(context)
            if (enable && !allowed) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                runCatching { context.startActivity(intent) }.onFailure {
                    prefs.edit().remove("enabled").apply()
                    error = true
                }
            }
        },
        subtitle = when {
            error -> "Open Android special app access and allow Heartline to appear on top."
            allowed -> "Appears over other apps during practice and real countdowns. No health values are shown."
            else -> "Optional. Allow Heartline to appear on top in Android settings. SMS works independently."
        },
    )
}

private class PanelOwner : SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry
    init {
        controller.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
    }
}

/** A transient, non-focusable window. The notification and alarm never depend on this UI. */
internal class AlertOverlay(private val app: Context, private val scope: CoroutineScope) {
    var reviewing = false
    private var active: String? = null
    private var job: Job? = null

    fun hide(id: String) {
        scope.launch(Dispatchers.Main.immediate) {
            if (active == id) {
                job?.cancel()
                active = null
            }
        }
    }

    fun show(id: String, due: Long, practice: Boolean, cancel: () -> Unit) {
        scope.launch(Dispatchers.Main.immediate) {
            job?.cancel()
            active = id
            job = scope.launch(Dispatchers.Main) {
                try {
                    display(due, practice, cancel)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "Overlay unavailable: ${failure.javaClass.simpleName}")
                }
            }
        }
    }

    private suspend fun display(due: Long, practice: Boolean, cancel: () -> Unit) {
        if (!app.overlayPrefs().getBoolean("enabled", false) || !Settings.canDrawOverlays(app)) return
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val context = if (Build.VERSION.SDK_INT >= 30) {
                val display = app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
                app.createDisplayContext(display).createWindowContext(type, null)
            } else app
        val wm = context.getSystemService(WindowManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SECURE, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (8 * context.resources.displayMetrics.density).toInt()
        }
        var panel: ComposeView? = null
        var owner: PanelOwner? = null
        fun remove() {
            panel?.let {
                runCatching { wm.removeViewImmediate(it) }
                it.disposeComposition()
            }
            owner?.lifecycle?.currentState = Lifecycle.State.DESTROYED
            panel = null
            owner = null
        }
        try {
            while (currentCoroutineContext().isActive && due > SystemClock.elapsedRealtime() && Settings.canDrawOverlays(app)) {
                if (reviewing || !power.isInteractive || keyguard.isKeyguardLocked) {
                    if (panel != null) remove()
                } else if (panel == null) {
                    val lifecycle = PanelOwner()
                    owner = lifecycle
                    val view = ComposeView(context)
                    panel = view
                    view.setViewTreeLifecycleOwner(lifecycle)
                    view.setViewTreeSavedStateRegistryOwner(lifecycle)
                    view.filterTouchesWhenObscured = true
                    view.setContent {
                        HeartlineTheme(darkTheme = true) {
                            val reduced = context.getSharedPreferences("appearance", 0).getBoolean("reduce", false)
                            CompositionLocalProvider(LocalReduceMotion provides reduced) {
                                androidx.compose.foundation.layout.Box(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                    Countdown("", due, practice, cancel, { runCatching { app.startActivity(app.openHelp()) } }, floating = true)
                                }
                            }
                        }
                    }
                    wm.addView(view, params)
                }
                delay(350)
            }
        } finally {
            remove()
        }
    }
}
