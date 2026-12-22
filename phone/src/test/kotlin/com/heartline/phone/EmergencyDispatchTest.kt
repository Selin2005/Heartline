// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.heartline.phone.data.*
import com.heartline.phone.emergency.*
import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.HealthAlert
import com.heartline.shared.sync.InMemoryTransport
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSubscriptionManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class EmergencyDispatchTest {
    @Test
    fun replayCancelRecoveryAndRevocation() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HeartlineDatabase.inMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val settings = SettingsRepository(app)
            settings.acceptTerms()
            settings.setOnboarded()
            shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.POST_NOTIFICATIONS)
            shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING, true)
            ShadowSubscriptionManager.setDefaultSmsSubscriptionId(3)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 2)
            val person = Contact(number = "+12025550101")
            val config = Protection(true, listOf(person), triggers = setOf(Trigger.HIGH), direct = true, sim = 3)
            fun center() = EmergencyCenter(
                app, db, ProfileRepository(app) { error("No profile changes") }, settings,
                InMemoryTransport.pair().first, scope,
            ) { config }
            val phone = center()
            val dao = db.emergency()
            val repo = HeartRepository(db.heart(), persist = phone::store)
            fun alert(id: String) = HealthAlert(id, AlertKind.HIGH_HEART_RATE, System.currentTimeMillis(), 141, threshold = 120)
            assertEquals("Automatic alerts ready", phone.readiness(config))
            val test = config.copy(direct = false)
            val manual = EmergencyCenter(
                app, db, ProfileRepository(app) { error("No profile changes") }, settings,
                InMemoryTransport.pair().first, scope,
            ) { test }
            assertEquals("Confirm on phone", manual.manual(test, Trigger.TEST, setOf(person.id), null, "draft"))
            assertTrue(requireNotNull(dao.event("draft")).canPrepare())
            assertTrue(dao.parts("draft").isEmpty())
            dao.save(Directory(payload = byteArrayOf(1, 2, 3)))
            val unavailable = EmergencyCenter(
                app, db, ProfileRepository(app) { error("No profile changes") }, settings,
                InMemoryTransport.pair().first, scope,
            ) { throw java.security.ProviderException() }
            HeartRepository(db.heart(), persist = unavailable::store).saveAlert(alert("locked"))
            assertEquals("Waiting for settings", dao.event("locked")?.phase)
            dao.reset()
            assertTrue(dao.parts("locked").isEmpty())
            repo.saveAlert(alert("first"))
            val pending = requireNotNull(dao.pending())
            phone.cancel(pending.id)
            repo.saveAlert(alert("first"))
            phone.expire("first", true)
            assertTrue(dao.parts("first").isEmpty())
            assertEquals("Cancelled", dao.event("first")?.phase)
            repo.saveAlert(alert("second"))
            assertEquals("second", dao.pending()?.id)
            ShadowSubscriptionManager.setDefaultSmsSubscriptionId(4)
            phone.expire("second", true)
            assertEquals("Manual only", dao.event("second")?.phase)
            assertTrue(dao.parts("second").isEmpty())
            ShadowSubscriptionManager.setDefaultSmsSubscriptionId(3)
            repo.saveAlert(alert("third"))
            val third = requireNotNull(dao.pending())
            dao.update(third.copy(due = SystemClock.elapsedRealtime() - 31000))
            center().recover()
            assertEquals("Manual only", dao.event("third")?.phase)
            assertTrue(dao.parts("third").isEmpty())
            repo.saveAlert(alert("fourth"))
            val fourth = requireNotNull(dao.pending())
            dao.update(fourth.copy(due = SystemClock.elapsedRealtime() - 15000))
            val restarted = center()
            restarted.recover()
            assertEquals("Submitted", dao.event("fourth")?.phase)
            val parts = dao.parts("fourth")
            assertTrue(parts.isNotEmpty())
            restarted.expire("fourth")
            assertEquals(parts, dao.parts("fourth"))
            for (part in parts) restarted.receipt(part.event, part.person, part.part, "Delivered")
            assertEquals("Delivered", dao.event("fourth")?.phase)
            repo.saveAlert(alert("fifth"))
            assertNull(dao.pending())
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
