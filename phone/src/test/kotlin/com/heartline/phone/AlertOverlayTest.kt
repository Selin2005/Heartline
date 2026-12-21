// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import android.content.Context
import android.os.SystemClock
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.heartline.phone.emergency.AlertOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AlertOverlayTest {
    @Test
    fun windowRequiresUserOptInAndDisappearsWhenReviewingOrCancelled() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val overlay = AlertOverlay(app, scope)
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(true)
        shadowOf(app.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(false)
        val main = StandardTestDispatcher()
        val manager = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowWindowManagerImpl>(
            app.getSystemService(WindowManager::class.java),
        )
        val initial = manager.views.size
        fun windows(expected: Int) {
            main.scheduler.advanceTimeBy(400)
            assertEquals(initial + expected, manager.views.size)
        }
        fun show() = overlay.show("practice-test", SystemClock.elapsedRealtime() + 60000, true) {}
        try {
            Dispatchers.setMain(main)
            ShadowSettings.setCanDrawOverlays(true)
            show()
            windows(0)
            app.getSharedPreferences("emergency_panel", 0).edit().putBoolean("enabled", true).apply()
            ShadowSettings.setCanDrawOverlays(false)
            show()
            windows(0)
            ShadowSettings.setCanDrawOverlays(true)
            show()
            windows(1)
            overlay.reviewing = true
            windows(0)
            overlay.reviewing = false
            windows(1)
            overlay.hide("different-session")
            windows(1)
            overlay.hide("practice-test")
            windows(0)
        } finally {
            scope.cancel()
            main.scheduler.runCurrent()
            Dispatchers.resetMain()
            ShadowSettings.setCanDrawOverlays(false)
        }
    }
}
