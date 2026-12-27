// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import com.heartline.shared.sync.SetupTarget
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.heartline.datalayer.DeepLinks
import com.heartline.phone.widget.appIntent
import com.heartline.shared.nav.EntryLink
import com.heartline.shared.nav.EntryLinks
import com.heartline.shared.nav.EntrySource
import org.junit.Assert.assertEquals
import org.junit.Test
import com.heartline.phone.ui.Routes
import com.heartline.phone.ui.inboundRoute
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntryLinkTest {
    @Test
    fun watchSetupLinksUseRegisteredPhoneDestinations() {
        for ((wire, screen) in mapOf("bp/calibrate" to Routes.BP_CALIBRATION, "help/dev-mode" to Routes.DEV_MODE_HELP,
            "profile" to Routes.PROFILE, "home" to Routes.HOME, "unknown" to Routes.HOME)) {
            assertEquals(screen, inboundRoute(EntryLinks.parse(wire).route))
            assertEquals(screen, inboundRoute(screen))
        }
    }

    @Test
    fun everyWatchSetupTargetCanNavigateOnPhone() {
        val controller = NavHostController(ApplicationProvider.getApplicationContext())
        controller.navigatorProvider.addNavigator(ComposeNavigator())
        controller.graph = controller.createGraph(startDestination = Routes.HOME) {
            composable(Routes.HOME) {}
            composable(Routes.PROFILE) {}
            composable(Routes.BP_CALIBRATION) {}
            composable(Routes.DEV_MODE_HELP) {}
        }
        for (target in SetupTarget.entries) {
            val expected = when (target) {
                SetupTarget.HOME -> Routes.HOME
                SetupTarget.PROFILE -> Routes.PROFILE
                SetupTarget.BP_CALIBRATION -> Routes.BP_CALIBRATION
                SetupTarget.DEV_MODE_HELP -> Routes.DEV_MODE_HELP
            }
            controller.navigate(inboundRoute(target.phoneRoute))
            assertEquals(expected, controller.currentDestination?.route)
        }
    }

    @Test
    fun widgetTapsOpenAStandaloneScreen() {
        val intent = appIntent(ApplicationProvider.getApplicationContext(), "blood_pressure")
        val route = DeepLinks.route(intent.data, DeepLinks.PHONE_HOST)!!
        // MainActivity hands this to HeartlineApp, which opens it as the only screen: Back leaves the app.
        assertEquals(EntryLink("blood_pressure", EntrySource.WIDGET), EntryLinks.parse(route))
    }
}
