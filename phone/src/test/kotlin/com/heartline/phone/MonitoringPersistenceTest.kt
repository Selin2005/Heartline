// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.heartline.phone.data.SettingsRepository
import com.heartline.shared.hr.MonitorSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MonitoringPersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun setupAndConcurrentChangesSurviveReopeningAndReconnect() = runBlocking {
        val store = SettingsRepository(context) { 50L }
        store.step(3)
        val setup = store.update(completeSetup = true) { it.withMonitoring(false) }
        val reopened = SettingsRepository(context) { 50L }
        assertFalse(reopened.current().heartMonitoring)
        assertEquals(4, reopened.introduction.first())
        assertEquals(MonitorSettings.SETUP_VERSION, reopened.monitoringSetupVersion.first())
        reopened.applyRemote(setup, echo = true)
        assertEquals(setup.updatedAtMs, reopened.confirmedRevision.first())
        val sleep = launch { reopened.update { it.copy(sleepStartMinute = 1355) } }
        val oxygen = launch { store.update { it.copy(spo2EveryMinutes = 30) } }
        sleep.join()
        oxygen.join()
        assertFalse(store.applyRemote(setup, echo = true))
        assertNull(store.confirmedRevision.first())
        assertTrue(store.applyRemote(setup.copy(updatedAtMs = 100L, haptics = !setup.haptics)))
        val saved = reopened.current()
        assertEquals(1355, saved.sleepStartMinute)
        assertEquals(30, saved.spo2Interval)
        assertEquals(!setup.haptics, saved.haptics)
        assertNull(store.confirmedRevision.first())
        reopened.applyRemote(saved, echo = true)
        assertEquals(saved.updatedAtMs, store.confirmedRevision.first())
        val local = store.update { it.copy(sleepEndMinute = 395) }
        val simultaneous = saved.copy(stressMonitoring = !saved.stressMonitoring, updatedAtMs = local.updatedAtMs)
        assertTrue(reopened.applyRemote(simultaneous, echo = true))
        val resolved = reopened.current()
        assertTrue(resolved.updatedAtMs > simultaneous.updatedAtMs)
        assertEquals(395, resolved.sleepEndMinute)
        assertEquals(simultaneous.stressMonitoring, resolved.stressMonitoring)
        store.showEmergencyShortcut(true)
        assertTrue(reopened.emergencyShortcut.first())
        assertEquals(resolved, reopened.current())
    }
}
