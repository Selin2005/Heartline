// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import androidx.room.withTransaction
import com.heartline.datalayer.diag.HLog
import com.heartline.phone.data.AlertEntity
import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.heartline.shared.sync.SyncTransport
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
    private val db: HeartlineDatabase,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val transport: SyncTransport,
    private val scope: CoroutineScope,
    private val readProtection: (Directory?) -> Protection = Vault::open,
) {
    val dao = db.emergency()
    private val lock = Mutex()
    private val alarms
        get() = app.getSystemService(AlarmManager::class.java)

    private var sampling: kotlinx.coroutines.Job? = null
    private var refinement: kotlinx.coroutines.Job? = null
    @Volatile private var fix: Pair<String, Point>? = null

    suspend fun config(): Protection = withContext(Dispatchers.IO) {
        try {
            readProtection(dao.directory())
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

    suspend fun readiness(p: Protection, setup: Boolean = false): String = when {
        p.contacts.isEmpty() -> "Not set up"
        !p.ready -> "Off"
        !setup && !authorized() -> "Finish setup to enable alerts"
        p.direct && com.heartline.phone.BuildConfig.DIRECT_SMS && !app.allowed(Manifest.permission.SEND_SMS) -> "Action required · Allow SMS"
        p.direct && com.heartline.phone.BuildConfig.DIRECT_SMS && defaultSim() != p.sim -> "Action required · Confirm your default SMS SIM"
        p.direct && com.heartline.phone.BuildConfig.DIRECT_SMS && !app.direct(p) -> "Action required · SMS unavailable"
        p.triggers.isNotEmpty() && !app.alertable() -> "Action required · Allow emergency notifications"
        p.triggers.isEmpty() -> "Manual SOS"
        !p.direct || !com.heartline.phone.BuildConfig.DIRECT_SMS -> "Confirm each message"
        !app.automatic(p) -> "Action required · Check exact alarms"
        setup -> "Configured · Finish setup to enable"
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
                db.withTransaction {
                    dao.save(Vault.seal(p))
                    check(Vault.open(dao.directory()) == p)
                }
                refinement?.cancel()
                watchSession = null
                HLog.i("Heartline/Emergency", "Contacts verified after save: active=${p.active.size}")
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
        sampling?.cancel()
        sampling = null
        if (status != "Submitting") watchSession = null
        fix = null
        locationStatus.value = null
        HLog.i("Heartline/Emergency", "Countdown ended: $status")
        if (status != "Submitting") publish(e.copy(phase = status))
    }

    private fun publish(e: Episode) {
        if (e.phase == "Detected" || e.phase == "Checking" || e.phase == "Submitting") return
        val order = when (e.phase) {
            "Submitted", "Unknown", "Check delivery" -> 2
            "Partial" -> 3
            "Sent", "Failed" -> 4
            else -> 5
        }
        val status = if (e.phase == "Manual only") "Confirm on phone" else e.phase
        watch("end|${e.id}|$status|$order")
    }

    private suspend fun manualFallback(e: Episode, reason: String) {
        stop(e, "Manual only")
        HLog.w("Heartline/Emergency", "Automatic dispatch stopped: $reason")
        if (app.alertable()) runCatching {
            app.notifyHelp(e, "Automatic SMS unavailable", "Open Heartline to review and send manually")
        }
    }

    suspend fun cancel(id: String) =
        lock.withLock {
            val e = dao.pending()
            if (e?.id == id) stop(e, "Cancelled")
            else dao.event(id)?.let(::publish) ?: watch("end|$id|Too late. Check phone")
        }

    suspend fun erase(reset: Boolean) =
        lock.withLock {
            refinement?.cancel()
            watchSession = null
            finishPractice()
            dao.pending()?.let { stop(it, "Cancelled") }
            app.getSystemService(NotificationManager::class.java).cancel(NOTICE)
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
            db.withTransaction {
                for (e in dao.recent(Long.MIN_VALUE)) {
                    val kept = e.items().filterNot { it.record == id }
                    if (kept.size == e.items().size) continue
                    val clean = e.copy(signals = Json.encodeToString(kept))
                    if (kept.isEmpty() && e.phase == "Countdown") stop(clean, "Cancelled")
                    else dao.update(clean)
                }
            }
        }

    @SuppressLint("ScheduleExactAlarm")
    private fun schedule(e: Episode) {
        alarms.setExactAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, e.due, app.command("expire", e.id),
        )
        showCountdown(e)
        announce(e)
        // A live process can also finish the countdown. Both paths re-check the same locked row.
        scope.launch {
            kotlinx.coroutines.delay((e.due - SystemClock.elapsedRealtime()).coerceAtLeast(1))
            try {
                expire(e.id)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                HLog.w("Heartline/Emergency", "Live deadline failed: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun announce(e: Episode) {
        val end = System.currentTimeMillis() + e.due - SystemClock.elapsedRealtime()
        watch("start|${e.id}|$end|${e.items().joinToString { it.kind.label }}")
    }

    suspend fun recover() {
        lock.withLock {
            dao.prune(System.currentTimeMillis() - 30L * 86400000)
            val e = dao.pending()
            if (e != null) {
                val p = runCatching { config() }.getOrNull()
                val left = e.due - SystemClock.elapsedRealtime()
                when {
                    p == null || !e.eligible(p, app.boot()) || !app.automatic(p) || !authorized() ||
                        left !in -30000L..60000L -> manualFallback(e, "recovery checks")
                    left <= 0 -> expireLocked(e.id, false)
                    else -> try {
                        app.notifyHelp(e, "Emergency countdown", "Review or cancel the request", true)
                        schedule(e)
                        sampleCountdown(e, p)
                    } catch (_: Exception) {
                        manualFallback(e, "alarm unavailable")
                    }
                }
            }
            for (item in dao.unfinished()) {
                if (item.phase == "Waiting for settings") {
                    retrySettings(item.id)
                } else if (item.phase == "Submitting") {
                    // Never replay a carrier handoff whose outcome is uncertain.
                    val unknown = item.copy(phase = "Unknown")
                    dao.update(unknown)
                    publish(unknown)
                } else {
                    val p = runCatching { config() }.getOrNull()
                    if (p != null && item.eligible(p, app.boot()) && authorized() &&
                        System.currentTimeMillis() - item.at in 0L..120000L
                    ) {
                        val detected = item.copy(phase = "Detected")
                        dao.update(detected)
                        begin(detected, p)
                    } else dao.update(item.copy(phase = "Expired"))
                }
            }
        }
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

    // Bind retries to the exact encrypted directory that existed when the alert arrived.
    private fun Directory.token() = UUID.nameUUIDFromBytes(payload).toString()

    private fun retrySettings(id: String) {
        scope.launch(Dispatchers.IO) {
            for (seconds in listOf(1L, 5L, 15L, 30L, 60L)) {
                kotlinx.coroutines.delay(seconds * 1000)
                try {
                    lock.withLock {
                        val item = dao.event(id)?.takeIf { it.phase == "Waiting for settings" } ?: return@launch
                        val same = item.boot >= 0 && app.boot() == item.boot && dao.directory()?.token() == item.revision
                        if (!same || System.currentTimeMillis() - item.at !in 0L..120000L || !authorized()) {
                            dao.update(item.copy(phase = "Expired"))
                            return@launch
                        }
                        val p = config()
                        val checked = item.copy(revision = p.revision, phase = "Detected")
                        if (checked.eligible(p, app.boot())) {
                            dao.update(checked)
                            begin(checked, p)
                        } else dao.update(item.copy(phase = "Off"))
                        return@launch
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    HLog.w("Heartline/Emergency", "Settings retry failed: ${error.javaClass.simpleName}")
                }
            }
            try {
                lock.withLock {
                    dao.event(id)?.takeIf { it.phase == "Waiting for settings" }?.let {
                        dao.update(it.copy(phase = "Unavailable"))
                    }
                }
            } catch (failure: android.database.sqlite.SQLiteException) {
                HLog.w("Heartline/Emergency", "Cannot close deferred alert: ${failure.javaClass.simpleName}")
            }
        }
    }

    /** The alert and its durable dispatch intent commit together, including on a watch resend. */
    suspend fun store(alert: HealthAlert, row: AlertEntity): Long {
        val signal = alert.signal(System.currentTimeMillis())
        if (signal == null || alert.id.startsWith("practice-") || '|' in alert.id) return db.heart().insertAlert(row)
        return lock.withLock {
            val p = try {
                config()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (p == null && authorized()) {
                val directory = dao.directory() ?: return@withLock db.heart().insertAlert(row)
                val waiting = episode(alert.id, alert.atMs, signal, Protection(revision = directory.token()), "Waiting for settings", "Health alert")
                val result = db.withTransaction {
                    val inserted = db.heart().insertAlert(row)
                    if (inserted != -1L) dao.insert(waiting)
                    inserted
                }
                if (result != -1L) {
                    retrySettings(alert.id)
                    if (dao.pending() == null && app.alertable()) runCatching {
                        app.notifyHelp(waiting, "Emergency settings unavailable", "No SMS sent. Check contacts and call directly if needed.")
                    }
                }
                return@withLock result
            }
            if (p == null || !p.ready || signal.kind !in p.triggers || !authorized()) {
                return@withLock db.heart().insertAlert(row)
            }
            val item = episode(alert.id, alert.atMs, signal, p, "Detected", "Health alert")
            val inserted = db.withTransaction {
                val result = db.heart().insertAlert(row)
                if (result != -1L && dao.insert(item) != -1L) result to true else result to false
            }
            if (inserted.second) begin(item, p)
            inserted.first
        }
    }

    private suspend fun begin(item: Episode, p: Protection) {
        val signal = item.items().first()
        val pending = dao.pending()
        if (pending != null && pending.due <= SystemClock.elapsedRealtime()) expireLocked(pending.id, false)
        val recent = dao.recent(System.currentTimeMillis() - 1800000)
        if (recent.any { it.blocks(signal.kind) }) {
            dao.discard(item.id)
            return
        }
        val current = dao.pending()
        if (current != null && current.eligible(p, app.boot())) {
            val merged = current.copy(signals = Json.encodeToString((current.items().filterNot { it.kind == signal.kind } + signal)))
            db.withTransaction {
                dao.update(merged)
                dao.discard(item.id)
            }
            runCatching { app.notifyHelp(merged, "Emergency countdown", merged.items().joinToString { it.kind.label }, true) }
            announce(merged)
            return
        }
        if (current != null) stop(current, "Expired")
        finishPractice()
        watchSession = null
        refinement?.cancel()
        val e = item.copy(phase = "Checking")
        dao.update(e)
        if (!app.automatic(p)) {
            manualFallback(e, "manual confirmation needed")
            return
        }
        try {
            app.notifyHelp(
                e,
                signal.kind.label,
                "SMS in 60 seconds. Open to cancel or send now.",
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
                manualFallback(e, "notification or alarm unavailable")
                return
            }
            val confirmed = e.copy(phase = "Countdown", due = SystemClock.elapsedRealtime() + 60000)
            dao.update(confirmed)
            app.notifyHelp(
                confirmed,
                signal.kind.label,
                "SMS in 60 seconds. Open to cancel or send now.",
                true,
            )
            schedule(confirmed)
            sampleCountdown(confirmed, p)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            manualFallback(e, "notification or alarm unavailable")
        }
    }

    private fun backgroundAccess(p: Protection) = p.backgroundLocation &&
        (Build.VERSION.SDK_INT < 29 || app.allowed(Manifest.permission.ACCESS_BACKGROUND_LOCATION))

    internal val locationStatus = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    internal val gps = EmergencyLocationEngine(app)
    internal suspend fun locate() = gps.acquire()

    private data class WatchSession(val id: String, val peer: String, val until: Long, val point: Point? = null)
    @Volatile private var watchSession: WatchSession? = null
    private fun watchPoint(id: String): Point? {
        val now = SystemClock.elapsedRealtime()
        val session = watchSession ?: return null
        if (session.id != id || now > session.until) return null
        return session.point?.takeIf { it.usable(System.currentTimeMillis(), now) }
    }

    @Synchronized private fun requestWatch(id: String, peer: String, duration: Long) {
        if (duration <= 0) return
        watchSession = WatchSession(id, peer, SystemClock.elapsedRealtime() + duration)
        runCatching {
            com.google.android.gms.wearable.Wearable.getMessageClient(app)
                .sendMessage(peer, "/hl/v1/help/gps-request", "$id|$duration".encodeToByteArray())
        }
    }

    @Synchronized
    internal fun acceptWatchPoint(peer: String, body: String) {
        val session = watchSession ?: return
        if (session.peer != peer || SystemClock.elapsedRealtime() > session.until) return
        val point = parseWatchPoint(body, session.id, System.currentTimeMillis(), SystemClock.elapsedRealtime()) ?: return
        if (session.point?.elapsed?.let { it >= (point.elapsed ?: 0L) } == true) return
        if (watchSession === session) {
            watchSession = session.copy(point = point)
            if (locationStatus.value != null) locationStatus.value = "Watch · ±" + point.accuracy + " m"
        }
    }

    private fun sampleCountdown(e: Episode, p: Protection) {
        sampling?.cancel()
        locationStatus.value = when {
            !p.locationSelected() -> null
            !backgroundAccess(p) || !app.allowed(Manifest.permission.ACCESS_COARSE_LOCATION) -> "Phone location unavailable"
            else -> "Finding phone location…"
        }
        if (!backgroundAccess(p) || !p.locationSelected()) return
        sampling = scope.launch(Dispatchers.IO) {
            gps.track(e.due - SystemClock.elapsedRealtime(), foreground = true) { point ->
                if (backgroundAccess(p)) {
                    fix = e.id to point
                    if (watchPoint(e.id) == null) locationStatus.value = "Phone · ±" + point.accuracy + " m · " + quality(point.accuracy)
                }
            }
        }
    }

    suspend fun expire(id: String, early: Boolean = false) = lock.withLock { expireLocked(id, early) }

    private suspend fun expireLocked(id: String, early: Boolean) {
        val e = dao.pending()?.takeIf { it.id == id } ?: return
        val p = runCatching { config() }.getOrNull()
        if (p == null || !e.eligible(p, app.boot()) || !app.automatic(p) || !authorized() ||
            !validDeadline(e.boot, app.boot(), e.due - SystemClock.elapsedRealtime(), early)
        ) {
            manualFallback(e, "deadline or permissions")
            return
        }
        val point = watchPoint(id) ?: fix?.takeIf { it.first == id && backgroundAccess(p) }?.second?.takeIf { it.current(app) }
        stop(e, "Submitting")
        deliver(e, p, p.active, point, automatic = !early)
    }

    suspend fun text(e: Episode, p: Protection, contact: Contact, point: Point?, automatic: Boolean = false): String {
        if (e.origin == "Location update") return message(contact, p.defaults, emptyList(), e.at,
            point = point, automatic = true, update = true)
        val profile = if (e.isTest()) null else profiles.profile.first()
        val current = point?.takeIf { if (it.source == "Watch") it.usable(System.currentTimeMillis(), SystemClock.elapsedRealtime()) else it.current(app) }
        return message(
            contact,
            p.defaults,
            e.items(),
            e.at,
            profile?.preferredName.orEmpty(),
            profile?.age(),
            current?.let { it.copy(at = System.currentTimeMillis() - it.age(System.currentTimeMillis(), SystemClock.elapsedRealtime())) },
            automatic,
        )
    }

    suspend fun manual(
        p: Protection,
        signal: Trigger,
        recipients: Set<String>,
        point: Point?,
        id: String = UUID.randomUUID().toString(),
        from: String = "Phone",
        watchPeer: String? = null,
        immediate: Boolean = false,
    ): String =
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            lock.withLock {
                if (!p.ready || config().revision != p.revision || !settings.termsAccepted.first())
                    return@withLock "Review contacts on phone"
                if (signal != Trigger.TEST && !settings.onboarded.first())
                    return@withLock "Finish setup on phone"
                val people = p.active.filter { it.id in recipients }
                if (people.isEmpty()) return@withLock "No active contacts"
                val direct = app.direct(p)
                if (signal == Trigger.SOS) {
                    val other = dao.recent(System.currentTimeMillis() - 10000L).firstOrNull {
                        it.id != id && it.items().any { s -> s.kind == Trigger.SOS } &&
                            it.phase in deliveryPhases && it.revision == p.revision
                    }
                    if (other != null) return@withLock "Already requested"
                }
                val e =
                    episode(
                        id,
                        System.currentTimeMillis(),
                        Signal(signal),
                        p,
                        if (direct) "Submitting" else "Manual only",
                        from,
                    )
                val pending = if (direct && signal == Trigger.SOS) dao.pending() else null
                val inserted = db.withTransaction {
                    if (dao.insert(e) == -1L) return@withTransaction false
                    pending?.let { dao.update(it.copy(phase = "Replaced by SOS")) }
                    true
                }
                if (!inserted) return@withLock "Already requested"
                if (signal == Trigger.SAFE || signal == Trigger.SOS) {
                    refinement?.cancel()
                    watchSession = null
                }
                if (direct && signal == Trigger.SOS) {
                    finishPractice()
                    pending?.let { stop(it, "Replaced by SOS") }
                }
                if (!direct) {
                    HLog.i("Heartline/Emergency", "Requires confirmation in Messages")
                    if (dao.pending() == null && app.alertable())
                        app.notifyHelp(e, "Confirm on phone", "Open to send individual messages")
                    return@withLock "Confirm on phone"
                }
                val canLocate = from == "Phone" || (p.backgroundLocation &&
                    (Build.VERSION.SDK_INT < 29 || app.allowed(Manifest.permission.ACCESS_BACKGROUND_LOCATION)))
                val wantsPosition = signal == Trigger.SOS && people.any { (it.fields ?: p.defaults).needsLocation }
                val wantsUpdate = people.any { (it.fields ?: p.defaults).run { needsLocation && followUp } }
                if (wantsPosition && watchPeer != null) requestWatch(id, watchPeer, if (wantsUpdate) 64500 else 4500)
                val location = if (wantsPosition) {
                    val end = SystemClock.elapsedRealtime() + 4500
                    val local = if (canLocate) gps.acquire(point, if (immediate) 0 else 4500) else null
                    while (watchPeer != null && watchPoint(id) == null && SystemClock.elapsedRealtime() < end)
                        kotlinx.coroutines.delay(80)
                    watchPoint(id) ?: local
                } else null
                deliver(e, p, people, location)
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun deliver(
        e: Episode,
        p: Protection,
        people: List<Contact>,
        point: Point?,
        automatic: Boolean = false,
    ): String {
        var count = 0
        val expected = people.map { Receipt(e.id, it.id, -1, "Unknown") }
        if (dao.claim(expected).any { it == -1L }) return "Already requested"
        for (person in people) {
            var handingOff = false
            runCatching {
                if (!app.direct(p)) {
                    HLog.w("Heartline/Emergency", "SMS unavailable: permission or default SIM changed")
                    return@runCatching
                }
                val sms = app.sms(p.sim)
                val body = text(e, p, person, point, automatic)
                val parts = smsParts(body)
                check(parts.size in 1..255)
                HLog.i("Heartline/Emergency", "Prepared SMS parts=${parts.size}")
                val rows = parts.indices.map { Receipt(e.id, person.id, it, "Unknown") }
                if (rows.isEmpty()) return@runCatching
                db.withTransaction {
                    check(dao.claim(rows).none { it == -1L })
                    dao.removePlaceholder(e.id, person.id)
                }
                val sent = ArrayList(parts.indices.map { app.command("sent", e.id, person.id, it) })
                val delivered =
                    ArrayList(parts.indices.map { app.command("delivery", e.id, person.id, it) })
                if (!app.direct(p)) return@runCatching
                if (e.origin == "Health alert" && (!app.automatic(p) || !authorized() ||
                        !validDeadline(e.boot, app.boot(), e.due - SystemClock.elapsedRealtime(), true))) return@runCatching
                if (e.origin == "Location update" && ((point?.source != "Watch" && !canRefine(p)) || SystemClock.elapsedRealtime() >= e.due)) return@runCatching
                handingOff = true
                sms.sendMultipartTextMessage(person.number, null, parts, sent, delivered)
                count++
                dao.updateParts(e.id, person.id, "Submitted")
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "SMS submission failed: ${it.javaClass.simpleName}")
            }
            if (!handingOff) dao.updateParts(e.id, person.id, "Failed")
        }
        val result = deliveryState(dao.parts(e.id))
        HLog.i("Heartline/Emergency", "Handoff: $result, submitted=$count of ${people.size}")
        val next = e.copy(phase = result)
        dao.update(next)
        publish(next)
        if (dao.pending() == null && app.alertable()) runCatching {
            app.notifyHelp(
                e,
                deliveryLabel(result),
                "$count of ${people.size} submitted. Check individual results.",
            )
        }
        HLog.i("Heartline/Emergency", "Location quality: " + (point?.let { quality(it.accuracy) } ?: "unavailable"))
        if (count > 0 && e.canPrepare() && !e.isTest()) refine(e, p, people, point)
        if (watchSession?.id == e.id && refinement?.isActive != true) watchSession = null
        return result
    }

    // Best effort only. Never persist coordinates or replay a refinement after process death.
    private fun canRefine(p: Protection): Boolean {
        if (!app.allowed(Manifest.permission.ACCESS_FINE_LOCATION)) return false
        if (backgroundAccess(p)) return true
        val state = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(state)
        return state.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun refine(parent: Episode, p: Protection, people: List<Contact>, original: Point?) {
        refinement?.cancel()
        val opted = people.filter { (it.fields ?: p.defaults).run { needsLocation && followUp } }
        if (opted.isEmpty() || original != null && original.accuracy <= 2) return
        val deadline = SystemClock.elapsedRealtime() + 60_000
        refinement = scope.launch(Dispatchers.IO) {
            try {
                val local = kotlinx.coroutines.flow.MutableStateFlow<Point?>(null)
                val sampler = if (canRefine(p) && original?.source != "Watch") launch {
                    gps.track(60000, foreground = backgroundAccess(p)) { local.value = it }
                } else null
                try {
                    while (SystemClock.elapsedRealtime() < deadline) {
                        kotlinx.coroutines.delay(1000)
                        if (!canRefine(p)) sampler?.cancel()
                        if (sampler?.isActive != true && watchSession?.id != parent.id && local.value == null) return@launch
                        val next = (watchPoint(parent.id) ?: local.value?.takeIf { canRefine(p) && it.current(app) })
                            ?.takeIf { it.improves(original) } ?: continue
                        lock.withLock {
                            if (!app.direct(p) || !authorized() || config().revision != p.revision ||
                                dao.event(parent.id)?.signals != parent.signals || dao.pending() != null) return@launch
                            val receipts = dao.parts(parent.id).groupBy { it.person }
                            val receivers = opted.filter { person ->
                                receipts[person.id].orEmpty().confirmedForUpdate()
                            }
                            if (receivers.isEmpty()) return@withLock
                            if (SystemClock.elapsedRealtime() >= deadline) return@launch
                            val update = parent.copy(id = "location-" + parent.id, at = System.currentTimeMillis(),
                                origin = "Location update", signals = "[]", phase = "Submitting", due = deadline)
                            if (dao.insert(update) != -1L) deliver(update, p, receivers, next, automatic = true)
                            return@launch
                        }
                    }
                } finally {
                    sampler?.cancel()
                    if (watchSession?.id == parent.id) watchSession = null
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                HLog.w("Heartline/Emergency", "Optional location update unavailable")
            }
        }
    }

    suspend fun receipt(id: String, person: String, index: Int, state: String) = lock.withLock {
        if (index < 0) return@withLock
        val updated = db.withTransaction {
            val event = dao.event(id) ?: return@withTransaction null
            val changed = if (state == "Undeliverable") dao.undeliverable(id, person, index)
                else dao.result(id, person, index, state)
            if (changed == 0) return@withTransaction null
            val next = event.copy(phase = deliveryState(dao.parts(id)))
            dao.update(next)
            next
        } ?: return@withLock
        publish(updated)
        if (updated.phase in setOf("Failed", "Partial") && dao.pending() == null && app.alertable()) {
            app.notifyHelp(updated, "Check emergency messages", "Some SMS failed. Review individual results.")
        }
    }

    suspend fun command(command: String, peer: String? = null) {
        try {
            processCommand(command, peer)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "Watch request failed: ${error.javaClass.simpleName}")
            val id = command.split('|').getOrNull(1) ?: return
            if (id.isNotBlank()) watch("end|$id|Unavailable|0")
        }
    }

    private suspend fun processCommand(command: String, peer: String?) {
        val args = command.split('|')
        val id = args.getOrNull(1) ?: return
        if (id.startsWith("practice-")) {
            if (practice.value?.id == id && args.first() == "cancel") finishPractice(id)
            else if (practice.value?.id != id) watch("end|$id|Practice complete")
            return
        }
        when (args.first()) {
            "status" -> dao.event(id)?.let {
                if (it.phase == "Countdown") announce(it) else publish(it)
            } ?: watch("end|$id|Unavailable|0")
            "gps-stop" -> lock.withLock {
                if (watchSession?.peer == peer && watchSession?.id == id) {
                    watchSession = null
                    locationStatus.value = "Watch location off"
                }
            }
            "gps" -> lock.withLock {
                val e = dao.pending()?.takeIf { it.id == id } ?: return@withLock
                val p = config()
                if (peer != null && p.locationSelected() && e.eligible(p, app.boot()) && watchSession == null) {
                    requestWatch(id, peer, e.due - SystemClock.elapsedRealtime())
                }
            }
            "cancel" -> cancel(id)
            "now" -> {
                expire(id, true)
                dao.event(id)?.let(::publish) ?: watch("end|$id|Unavailable|0")
            }
            "sos" -> {
                if (runCatching { UUID.fromString(id) }.isFailure) return
                if (
                    System.currentTimeMillis() - (args.getOrNull(2)?.toLongOrNull() ?: return) !in
                        -2000L..10000L
                )
                    return
                val p = config()
                val status = manual(p, Trigger.SOS, p.active.map { it.id }.toSet(), null, id, "Watch", peer?.takeIf { args.getOrNull(3) == "gps" })
                dao.event(id)?.let(::publish) ?: watch("end|$id|$status")
            }
        }
    }
}
