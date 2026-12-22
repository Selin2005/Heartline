// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.sync

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString

/** What the transport can see of the other device before any message is exchanged. */
enum class PeerProbe {
    /** No phone is connected to the watch at all (Bluetooth off, out of range, not paired). */
    NO_DEVICE,

    /** A phone is connected, but it doesn't advertise the Heartline capability: app not installed. */
    APP_MISSING,

    /** Heartline is installed on a connected phone. */
    REACHABLE,
    SERVICES_UNAVAILABLE,
    LIMITED,
    UPDATE_REQUIRED
}

interface PeerDirectory {
    suspend fun probe(): PeerProbe
}

enum class LinkStage {
    CHECKING,
    SERVICES_UNAVAILABLE,
    LIMITED,
    UPDATE_REQUIRED,
    NO_DEVICE,
    APP_MISSING,
    NO_RESPONSE,
    INCOMPATIBLE,
    CONNECTED
}

/** A [PhoneStatus] and when it arrived (watch clock). */
data class StampedStatus(val status: PhoneStatus, val receivedAtMs: Long)

data class LinkState(val stage: LinkStage, val status: PhoneStatus? = null)

/**
 * Watch-side handshake: find the phone, say hello, and wait for a fresh [PhoneStatus].
 * [latest] is fed by the sync engine's onStatus callback.
 */
class WatchLinkChecker(
    private val directory: PeerDirectory,
    private val transport: SyncTransport,
    private val latest: StateFlow<StampedStatus?>,
    private val hello: () -> Hello,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeoutMs: Long = 8_000,
    private val reuseMs: Long = 5 * 60_000L,
    private val log: (String) -> Unit = {}
) {
    @Volatile private var answeredAtMs: Long? = null

    /**
     * [reuseRecent]: a routine re-check (the app came back to the screen) doesn't say hello again
     * when the phone answered one less than [reuseMs] ago in this process; each hello costs the
     * phone four messages back, and the watch sent one on every screen-on.
     */
    suspend fun check(reuseRecent: Boolean = false): LinkState {
        val probe = directory.probe()
        log("probe=$probe")
        when (probe) {
            PeerProbe.NO_DEVICE -> return LinkState(LinkStage.NO_DEVICE)
            PeerProbe.APP_MISSING -> return LinkState(LinkStage.APP_MISSING)
            PeerProbe.SERVICES_UNAVAILABLE -> return LinkState(LinkStage.SERVICES_UNAVAILABLE)
            PeerProbe.UPDATE_REQUIRED -> return LinkState(LinkStage.UPDATE_REQUIRED)
            PeerProbe.LIMITED -> return LinkState(LinkStage.LIMITED)
            PeerProbe.REACHABLE -> Unit
        }
        val answered = answeredAtMs
        val recent = latest.value
        if (reuseRecent && answered != null && clock() - answered < reuseMs && recent != null && recent.status.isCompatible()) {
            log("hello skipped: the phone answered ${(clock() - answered) / 1000} s ago")
            return LinkState(LinkStage.CONNECTED, recent.status)
        }
        val askedAt = clock()
        val sent = transport.send(Protocol.HELLO, Protocol.json.encodeToString(hello()).encodeToByteArray())
        log("hello sent=$sent")
        if (!sent) return LinkState(LinkStage.NO_RESPONSE)
        val reply = withTimeoutOrNull(timeoutMs) { latest.first { it != null && it.receivedAtMs >= askedAt } }
        log("reply=${reply?.status}")
        return when {
            reply == null -> LinkState(LinkStage.NO_RESPONSE)
            !reply.status.isCompatible() -> LinkState(LinkStage.INCOMPATIBLE, reply.status)
            else -> LinkState(LinkStage.CONNECTED, reply.status).also { answeredAtMs = clock() }
        }
    }
}

/** A failed service call is never evidence that a device is unpaired. */
class ServiceRetry(private val clock: () -> Long) {
    private val waits = longArrayOf(5, 15, 30, 60, 300)
    private var step = 0

    @Volatile private var next = 0L

    @Volatile var reason: String? = null
        private set

    fun remaining() = (next - clock()).coerceAtLeast(0L)

    @Synchronized
    fun failed(code: String): Boolean {
        val changed = reason != code
        reason = code
        if (changed) step = 0
        if (changed || remaining() == 0L) {
            next = clock() + waits[step] * 1000
            step = (step + 1).coerceAtMost(waits.lastIndex)
        }
        return changed
    }

    @Synchronized
    fun recovered() {
        next = 0L
        step = 0
        reason = null
    }

    fun problem(recentInput: Boolean): PeerProbe = when {
        reason == "SERVICE_VERSION_UPDATE_REQUIRED" -> PeerProbe.UPDATE_REQUIRED
        recentInput -> PeerProbe.LIMITED
        else -> PeerProbe.SERVICES_UNAVAILABLE
    }
}
