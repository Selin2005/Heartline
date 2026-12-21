// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.heartline.datalayer.DataLayerTransport
import com.heartline.phone.data.HeartlineDatabase
import com.heartline.phone.data.ProfileRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.shared.hr.HealthAlert
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A single phone owns the deadline, cancellation and all carrier submissions. */
class EmergencyCenter(
    private val app: Context,
    db: HeartlineDatabase,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val transport: DataLayerTransport,
    private val scope: CoroutineScope,
) {
    val dao = db.emergency()
    private val lock = Mutex()
    private val alarms
        get() = app.getSystemService(AlarmManager::class.java)

    private var fix: Pair<String, Point>? = null

    suspend fun config(): Protection = withContext(Dispatchers.IO) {
        try {
            Vault.open(dao.directory())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "Contacts read failed: ${error.javaClass.simpleName}")
            throw error
        }
    }

    private suspend fun authorized() = settings.termsAccepted.first() && settings.onboarded.first()

    val shortcut = settings.emergencyShortcut

    suspend fun setShortcut(show: Boolean) = settings.showEmergencyShortcut(show)

    suspend fun readiness(p: Protection): String = when {
        p.contacts.isEmpty() -> "Not set up"
        !p.ready -> "Off"
        !authorized() -> "Finish setup to enable alerts"
        p.direct && com.heartline.phone.BuildConfig.DIRECT_SMS && !app.direct(p) -> "Action required"
        p.triggers.isNotEmpty() && !app.alertable() -> "Action required"
        p.triggers.isEmpty() -> "Manual SOS"
        !p.direct || !com.heartline.phone.BuildConfig.DIRECT_SMS -> "Confirm each message"
        !app.automatic(p) -> "Action required"
        else -> "Automatic alerts ready"
    }

    suspend fun save(next: Protection) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                require(
                    next.contacts.size <= 3 &&
                        next.contacts.distinctBy { it.number }.size == next.contacts.size
                )
                val p =
                    next.copy(
                        revision = UUID.randomUUID().toString(),
                        enabled = next.enabled && next.active.isNotEmpty(),
                    )
                val current = dao.directory()
                require(current == null || Vault.open(current).revision == next.revision)
                check(dao.pending() == null) { "Resolve the current alert first" }
                dao.save(Vault.seal(p))
                watch(if (p.ready) "guide|setup|on" else "guide|setup|off")
                p
            }
        }

    private fun watch(text: String) {
        scope.launch { runCatching { transport.send("/hl/v1/help", text.encodeToByteArray()) } }
    }

    internal val overlay = AlertOverlay(app, scope)
    internal data class Practice(val id: String, val due: Long)
    private val currentPractice = kotlinx.coroutines.flow.MutableStateFlow<Practice?>(null)
    internal val practice: kotlinx.coroutines.flow.StateFlow<Practice?> = currentPractice

    fun rehearse() {
        scope.launch {
            lock.withLock {
                if (dao.pending() != null || practice.value != null) return@launch
                val session = Practice("practice-" + UUID.randomUUID(), SystemClock.elapsedRealtime() + 60000)
                currentPractice.value = session
                watch("start|${session.id}|${System.currentTimeMillis() + 60000}|Simulation · No SMS")
                overlay.show(session.id, session.due, true) { finishPractice(session.id) }
                scope.launch {
                    kotlinx.coroutines.delay(60000)
                    finishPractice(session.id)
                }
            }
        }
    }

    fun finishPractice(id: String? = null) {
        val session = practice.value ?: return
        if (id != null && id != session.id) return
        if (!currentPractice.compareAndSet(session, null)) return
        overlay.hide(session.id)
        watch("end|${session.id}|Practice complete")
    }

    private fun showCountdown(e: Episode) {
        overlay.show(e.id, e.due, false) { scope.launch { cancel(e.id) } }
    }

    private suspend fun stop(e: Episode, status: String) {
        dao.update(e.copy(phase = status))
        overlay.hide(e.id)
        // The persisted transition disarms the receiver even if Android refuses cleanup.
        runCatching { alarms.cancel(app.command("expire", e.id)) }
        runCatching { app.getSystemService(NotificationManager::class.java).cancel(NOTICE) }
        fix = null
        watch("end|${e.id}|$status")
    }

    suspend fun cancel(id: String) =
        lock.withLock {
            val e = dao.pending()
            if (e?.id == id) stop(e, "Cancelled") else watch("end|$id|Too late. Check phone")
        }

    suspend fun erase(reset: Boolean) =
        lock.withLock {
            finishPractice()
            dao.pending()?.let { stop(it, "Cancelled") }
            dao.prune(Long.MAX_VALUE)
            dao.clear()
            if (reset) {
                app.getSharedPreferences("emergency_panel", 0).edit().clear().apply()
                dao.reset()
                watch("guide|setup|off")
                runCatching { Vault.erase() }
                app.getSharedPreferences("introduction", 0).edit().clear().apply()
            }
        }

    suspend fun removeReading(id: String) =
        lock.withLock {
            dao.pending()
                ?.takeIf { e -> e.items().any { it.record == id } }
                ?.let { stop(it, "Cancelled") }
        }

    suspend fun recover() =
        lock.withLock {
            dao.prune(System.currentTimeMillis() - 30L * 86400000)
            val e = dao.pending() ?: return@withLock
            if (
                e.boot != app.boot() || SystemClock.elapsedRealtime() > e.due + 5000 || !app.exact()
            )
                stop(e, "Expired")
            else if (e.due > SystemClock.elapsedRealtime()) showCountdown(e)
        }

    private fun episode(
        id: String,
        at: Long,
        signal: Signal,
        p: Protection,
        phase: String,
        from: String,
    ) =
        Episode(
            id,
            at,
            Json.encodeToString(listOf(signal)),
            phase,
            p.revision,
            SystemClock.elapsedRealtime() + 60000,
            app.boot(),
            from,
        )

    @SuppressLint("ScheduleExactAlarm")
    suspend fun observe(alert: HealthAlert) {
        val now = System.currentTimeMillis()
        val signal = alert.signal(now) ?: return
        if (alert.id.startsWith("practice-") || alert.id.contains('|')) return
        runCatching {
            lock.withLock {
                val p = config()
                if (!p.ready || signal.kind !in p.triggers || !authorized()) return
                val recent = dao.recent(now - 1800000)
                if (recent.any { e -> e.items().any { it.kind == signal.kind } }) return
                val pending = dao.pending()
                if (
                    pending != null &&
                        pending.due > SystemClock.elapsedRealtime() &&
                        pending.boot == app.boot()
                ) {
                    dao.update(
                        pending.copy(signals = Json.encodeToString(pending.items() + signal))
                    )
                    return
                }
                if (pending != null) stop(pending, "Expired")
                val auto = app.automatic(p)
                val e =
                    episode(
                        alert.id,
                        alert.atMs,
                        signal,
                        p,
                        if (auto) "Countdown" else "Manual only",
                        "Health alert",
                    )
                if (dao.insert(e) == -1L) return
                if (!auto) {
                    if (app.alertable())
                        app.notifyHelp(e, signal.kind.label, "Open to prepare individual messages")
                    return
                }
                try {
                    finishPractice()
                    app.notifyHelp(
                        e,
                        signal.kind.label,
                        "Sending a request for help in one minute",
                        true,
                    )
                    val notices = app.getSystemService(NotificationManager::class.java)
                    val posted =
                        kotlinx.coroutines.withTimeoutOrNull(1500) {
                            while (
                                notices.activeNotifications.none {
                                    it.id == NOTICE &&
                                        it.notification.channelId == CHANNEL &&
                                        it.isOngoing
                                }
                            ) {
                                kotlinx.coroutines.delay(50)
                            }
                            true
                        }
                    if (posted != true) {
                        stop(e, "Unavailable")
                        return
                    }
                    val confirmed = e.copy(due = SystemClock.elapsedRealtime() + 60000)
                    dao.update(confirmed)
                    app.notifyHelp(
                        confirmed,
                        signal.kind.label,
                        "Sending a request for help in one minute",
                        true,
                    )
                    alarms.setExactAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        confirmed.due,
                        app.command("expire", e.id),
                    )
                    showCountdown(confirmed)
                    watch(
                        "start|${e.id}|${System.currentTimeMillis() + 60000}|${signal.kind.label}"
                    )
                    if (
                        p.backgroundLocation &&
                            p.active.any { (it.fields ?: p.defaults).needsLocation } &&
                            (Build.VERSION.SDK_INT < 29 ||
                                app.allowed(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    ) {
                        scope.launch {
                            val point = app.position() ?: return@launch
                            lock.withLock { if (dao.pending()?.id == e.id) fix = e.id to point }
                        }
                    }
                } catch (_: Exception) {
                    stop(e, "Unavailable")
                }
            }
        }
    }

    suspend fun expire(id: String, early: Boolean = false) =
        lock.withLock {
            val e = dao.pending()?.takeIf { it.id == id } ?: return@withLock
            val p = runCatching { config() }.getOrNull()
            val elapsed = SystemClock.elapsedRealtime() - e.due
            if (
                e.items().isEmpty() ||
                !validDeadline(e.boot, app.boot(), -elapsed, early) ||
                    p == null ||
                    !p.ready ||
                    !app.direct(p) ||
                    p.revision != e.revision ||
                    !app.alertable() ||
                    !authorized() ||
                    !app.exact()
            ) {
                stop(e, "Expired")
                return@withLock
            }
            val point =
                fix?.takeIf {
                        it.first == id &&
                            System.currentTimeMillis() - it.second.at in 0..300000 &&
                            app.allowed(Manifest.permission.ACCESS_COARSE_LOCATION) &&
                            (Build.VERSION.SDK_INT < 29 ||
                                app.allowed(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    }
                    ?.second
            stop(e, "Submitting")
            deliver(e, p, p.active, point)
        }

    suspend fun text(e: Episode, p: Protection, contact: Contact, point: Point?): String {
        val profile = profiles.profile.first()
        return message(
            contact,
            p.defaults,
            e.items(),
            e.at,
            profile?.preferredName.orEmpty(),
            profile?.age(),
            point,
        )
    }

    suspend fun manual(
        p: Protection,
        signal: Trigger,
        recipients: Set<String>,
        point: Point?,
        id: String = UUID.randomUUID().toString(),
        from: String = "Phone",
    ): String =
        lock.withLock {
            if (!p.ready || config().revision != p.revision || !settings.termsAccepted.first())
                return@withLock "Review contacts on phone"
            if (signal != Trigger.TEST && !settings.onboarded.first())
                return@withLock "Finish setup on phone"
            val people = p.active.filter { it.id in recipients }
            if (people.isEmpty()) return@withLock "No active contacts"
            val direct = app.direct(p)
            val e =
                episode(
                    id,
                    System.currentTimeMillis(),
                    Signal(signal),
                    p,
                    if (direct) "Submitting" else "Manual only",
                    from,
                )
            if (dao.insert(e) == -1L) return@withLock "Already requested"
            if (!direct) {
                if (app.alertable())
                    app.notifyHelp(e, "Confirm on phone", "Open to send individual messages")
                return@withLock "Confirm on phone"
            }
            if (signal == Trigger.SOS) dao.pending()?.let { stop(it, "Replaced by SOS") }
            deliver(e, p, people, point)
        }

    @SuppressLint("MissingPermission")
    private suspend fun deliver(
        e: Episode,
        p: Protection,
        people: List<Contact>,
        point: Point?,
    ): String {
        var count = 0
        for (person in people) {
            runCatching {
                if (!app.direct(p)) return@runCatching
                val sms = app.sms(p.sim)
                val parts = sms.divideMessage(text(e, p, person, point))
                val rows = parts.indices.map { Receipt(e.id, person.id, it, "Unknown") }
                if (rows.isEmpty() || dao.claim(rows).any { it == -1L }) return@runCatching
                val sent = ArrayList(parts.indices.map { app.command("sent", e.id, person.id, it) })
                val delivered =
                    ArrayList(parts.indices.map { app.command("delivery", e.id, person.id, it) })
                sms.sendMultipartTextMessage(person.number, null, parts, sent, delivered)
                count++
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "SMS submission failed: ${it.javaClass.simpleName}")
            }
        }
        val result = if (count == people.size) "Submitted" else "Check delivery"
        dao.update(e.copy(phase = result))
        if (app.alertable())
            app.notifyHelp(
                e,
                result,
                "$count of ${people.size} submitted. Check individual results.",
            )
        return result
    }

    suspend fun command(command: String) {
        try {
            processCommand(command)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "Watch request failed: ${error.javaClass.simpleName}")
            val id = command.split('|').getOrNull(1) ?: return
            if (id.isNotBlank()) watch("end|$id|Unavailable")
        }
    }

    private suspend fun processCommand(command: String) {
        val args = command.split('|')
        val id = args.getOrNull(1) ?: return
        if (id.startsWith("practice-")) {
            finishPractice(id)
            return
        }
        when (args.first()) {
            "cancel" -> cancel(id)
            "now" -> expire(id, true)
            "sos" -> {
                if (runCatching { UUID.fromString(id) }.isFailure) return
                if (
                    System.currentTimeMillis() - (args.getOrNull(2)?.toLongOrNull() ?: return) !in
                        -2000L..10000L
                )
                    return
                val p = config()
                val point =
                    if (
                        p.ready &&
                            p.backgroundLocation &&
                            p.active.any { (it.fields ?: p.defaults).needsLocation } &&
                            (Build.VERSION.SDK_INT < 29 ||
                                app.allowed(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    )
                        app.position()
                    else null
                val status =
                    manual(p, Trigger.SOS, p.active.map { it.id }.toSet(), point, id, "Watch")
                watch("end|$id|$status")
            }
        }
    }
}
