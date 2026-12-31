// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.datalayer

import com.heartline.datalayer.diag.HLog
import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import com.heartline.shared.sync.Envelope
import com.heartline.shared.sync.PeerBackoff
import com.heartline.shared.sync.PeerDirectory
import com.heartline.shared.sync.PeerProbe
import com.heartline.shared.sync.SyncTransport
import android.os.SystemClock
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.common.api.ApiException
import com.heartline.shared.sync.Protocol
import com.heartline.shared.sync.ServiceRetry
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * [SyncTransport] over the Wearable Data Layer. Small payloads use MessageClient; waveforms use
 * ChannelClient streams. Inbound data is pushed in by the app's WearableListenerService through
 * [deliver], so it arrives even when no UI is running.
 *
 * Everything is logged under [TAG] (successes too) so a device log shows exactly where a link breaks.
 *
 * @param peerCapability capability advertised by the other app (see Protocol.CAPABILITY_*).
 * @param backoff when set, routine sends stop looking the other app up for a while after it
 *   wasn't reachable (the watch: it sends on every background heart-rate delivery).
 */
class DataLayerTransport(context: Context, private val peerCapability: String, private val backoff: PeerBackoff? = null) :
    SyncTransport,
    PeerDirectory {
    private val appContext = context.applicationContext
    private val retry = ServiceRetry(SystemClock::elapsedRealtime)
    private val lookupLock = Mutex()
    val restored = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    @Volatile private var observedFailure = false
    @Volatile private var lastFailure: String? = null
    private val pending by lazy { appContext.getSharedPreferences("pending_record_acks", Context.MODE_PRIVATE) }
    private val received = AtomicLong()
    private val sent = AtomicLong()
    private val failed = AtomicLong()
    @Volatile private var lastInput = 0L
    @Volatile private var lastOutput = 0L
    @Volatile var peerName: String? = null
        private set
    val waitMs get() = retry.remaining()
    val needsRetry get() = retry.reason != null || pending.all.isNotEmpty()
    val recovering = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    fun diagnostics(): String {
        fun stamp(ms: Long) = if (ms == 0L) "—" else java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0).toString().replace('T', ' ')
        val gms = runCatching {
            val api = GoogleApiAvailabilityLight.getInstance()
            api.getErrorString(api.isGooglePlayServicesAvailable(appContext))
        }.getOrDefault("Unavailable")
        val store = runCatching { appContext.packageManager.getApplicationInfo("com.android.vending", 0).enabled }.getOrNull()
        return "Wearable API · ${retry.reason ?: (lastPeers?.let { "Available" } ?: "Unchecked")}\n" +
            "Play services · $gms\nPlay Store · ${when (store) { true -> "Enabled"; false -> "Disabled"; null -> "Not visible" }}\n" +
            (lastFailure?.let { "Last error · $it\n" }.orEmpty()) +
            (if (waitMs > 0) "Reconnecting · ${(waitMs + 999) / 1000}s\n" else "") +
            "Received $received · Sent $sent · Failed $failed\n" +
            "Last received · ${stamp(lastInput)}\nLast sent · ${stamp(lastOutput)}\nLast round trip · ${stamp(lastRoundTrip)}\nPending acknowledgements · ${pending.all.size}"
    }

    private fun unavailable(error: Throwable) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        val code = (error as? ApiException)?.statusCode
        val reason = when {
            error.message?.contains("SERVICE_INVALID") == true -> "SERVICE_INVALID"
            error.message?.contains("SERVICE_VERSION_UPDATE_REQUIRED") == true -> "SERVICE_VERSION_UPDATE_REQUIRED"
            else -> "Wearable API error"
        }
        lastFailure = "$reason ($code)"
        observedFailure = true
        if (retry.failed(reason)) HLog.w(TAG, "Lookup failed: $reason ($code)")
        recovering.trySend(Unit)
    }

    fun clearAcks() = pending.edit().clear().apply()

    suspend fun retryAcks() {
        for ((key, raw) in pending.all) {
            if (raw !is String || !pending.contains(key)) continue
            if (!send(Protocol.RECORD_ACK, raw.encodeToByteArray())) break
        }
    }

    private val replies = kotlinx.coroutines.flow.MutableStateFlow("")
    @Volatile private var lastRoundTrip = 0L

    suspend fun testLink(): Boolean {
        val token = java.util.UUID.randomUUID().toString()
        if (!sendToOne("/hl/v1/link/ping", token.encodeToByteArray())) return false
        val ok = kotlinx.coroutines.withTimeoutOrNull(5000L) { replies.first { it == token } } != null
        if (ok) lastRoundTrip = System.currentTimeMillis()
        return ok
    }

    private val messages = Wearable.getMessageClient(appContext)
    private val channels = Wearable.getChannelClient(appContext)
    private val capabilities = Wearable.getCapabilityClient(appContext)
    private val nodes = Wearable.getNodeClient(appContext)
    private val inbox = MutableSharedFlow<Envelope>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.SUSPEND)

    override val incoming: Flow<Envelope> = inbox.asSharedFlow()

    suspend fun deliver(envelope: Envelope) {
        if (retry.reason == null) backoff?.reset()
        HLog.i(TAG, "received ${envelope.path} (${envelope.data.size} B)")
        received.incrementAndGet()
        lastInput = System.currentTimeMillis()
        if (envelope.path == "/hl/v1/link/pong") replies.value = envelope.data.decodeToString()
        inbox.emit(envelope)
    }

    /** Nodes running the other Heartline app (looked up now, whatever the [backoff]). */
    suspend fun peers(): Set<Node> = lookup(routine = false).orEmpty()

    /** null: a [routine] lookup while the [backoff] waits (nothing asked, nothing logged). */
    private suspend fun lookup(routine: Boolean): Set<Node>? = lookupLock.withLock {
        if (routine && (retry.remaining() > 0 || backoff?.shouldTry() == false)) return@withLock null
        try {
            val api = GoogleApiAvailabilityLight.getInstance()
            val code = if (lastPeers == null || retry.reason != null || !routine) api.isGooglePlayServicesAvailable(appContext) else 0
            if (code != 0) {
                val reason = api.getErrorString(code)
                observedFailure = true
                lastFailure = "$reason ($code)"
                if (retry.failed(reason)) HLog.w(TAG, "Google Play services unavailable: $reason ($code)")
                recovering.trySend(Unit)
                return@withLock emptySet()
            }
            val found = kotlinx.coroutines.withTimeoutOrNull(8000L) {
                capabilities.getCapability(peerCapability, CapabilityClient.FILTER_REACHABLE).await().nodes
            } ?: throw java.util.concurrent.TimeoutException()
            if (found.isNotEmpty() && observedFailure) {
                observedFailure = false
                restored.tryEmit(Unit)
                HLog.i(TAG, "Watch service reachable again")
            }
            retry.recovered()
            backoff?.onLookup(found.isNotEmpty())
            peerName = found.firstOrNull()?.displayName
            val text = "reachable=${found.size}"
            if (text != lastPeers) HLog.i(TAG, text)
            lastPeers = text
            found
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            unavailable(error)
            emptySet()
        }
    }

    @Volatile private var lastPeers: String? = null

    suspend fun connectedNodes(): List<Node> = try {
        kotlinx.coroutines.withTimeoutOrNull(8000L) { nodes.connectedNodes.await() }
            ?: throw java.util.concurrent.TimeoutException()
    } catch (error: Exception) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        unavailable(error)
        emptyList()
    }

    override suspend fun probe(): PeerProbe {
        if (peers().isNotEmpty()) return PeerProbe.REACHABLE
        val paired = retry.reason == null && connectedNodes().isNotEmpty()
        val recent = System.currentTimeMillis() - lastInput in 0..300_000L
        return when {
            retry.reason != null -> retry.problem(recent)
            recent -> PeerProbe.LIMITED
            paired -> PeerProbe.APP_MISSING
            else -> PeerProbe.NO_DEVICE
        }
    }

    /** First peer running Heartline, for remote activity launches. */
    suspend fun peerNodeId(): String? = peers().firstOrNull()?.id

    override suspend fun sendToOne(path: String, data: ByteArray) = send(path, data, single = true)

    override suspend fun send(path: String, data: ByteArray): Boolean {
        val ok = send(path, data, single = false)
        if (path == Protocol.RECORD_ACK) {
            val raw = data.decodeToString()
            val key = java.util.UUID.nameUUIDFromBytes(data).toString()
            if (ok) pending.edit().remove(key).apply()
            else {
                pending.edit().putString(key, raw).apply()
                recovering.trySend(Unit)
            }
        }
        return ok
    }

    suspend fun sendHelp(data: ByteArray, selectedPeer: (String) -> Unit) =
        send("/hl/v1/help", data, single = true, onSelected = selectedPeer)

    private suspend fun send(path: String, data: ByteArray, single: Boolean, onSelected: ((String) -> Unit)? = null): Boolean {
        val targets = lookup(routine = !single && path != "/hl/v1/help").orEmpty()
        if (targets.isEmpty()) {
            failed.incrementAndGet()
            return false
        }
        val selected = if (single) listOf(targets.sortedBy { it.id }.firstOrNull { it.isNearby } ?: targets.minBy { it.id }) else targets
        if (single) onSelected?.invoke(selected.single().id)
        return selected.map { node ->
            runCatching {
                kotlinx.coroutines.withTimeoutOrNull(8000L) { messages.sendMessage(node.id, path, data).await() }
                    ?: throw java.util.concurrent.TimeoutException()
            }
                .onSuccess {
                    sent.incrementAndGet()
                    lastOutput = System.currentTimeMillis()
                    HLog.i(TAG, "sent $path (${data.size} B)")
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    failed.incrementAndGet()
                    if (it is ApiException && it.statusCode == 17) unavailable(it)
                    else HLog.w(TAG, "Send failed: $path (${it.javaClass.simpleName})")
                }
                .isSuccess
        }.any { it }
    }

    override suspend fun sendLarge(path: String, data: ByteArray): Boolean {
        val node = (lookup(routine = true) ?: return false).firstOrNull() ?: return false.also { HLog.w(TAG, "sendLarge $path: no peer${nextLookup()}") }
        return runCatching {
            val channel = channels.openChannel(node.id, path).await()
            try {
                withContext(Dispatchers.IO) {
                    channels.getOutputStream(channel).await().use { it.write(data) }
                }
            } finally {
                closeChannel(channel)
            }
        }.onSuccess { HLog.i(TAG, "streamed $path (${data.size} B)") }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                HLog.w(TAG, "channel $path failed", it)
            }
            .isSuccess
    }

    /** Streams [input] on a channel without holding it in memory (the watch's log segments). */
    override suspend fun sendStream(path: String, input: InputStream): Boolean = input.use { from ->
        val node = lookup(routine = true)?.firstOrNull() ?: return false
        runCatching {
            val channel = channels.openChannel(node.id, path).await()
            try {
                withContext(Dispatchers.IO) {
                    channels.getOutputStream(channel).await().use { from.copyTo(it, 64 * 1024) }
                }
            } finally {
                closeChannel(channel)
            }
        }.onSuccess { HLog.i(TAG, "streamed $path ($it B)") }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                HLog.w(TAG, "stream $path failed", it)
            }
            .isSuccess
    }

    /**
     * Hands an inbound channel's stream to [read] (called from WearableListenerService
     * .onChannelOpened for large transfers that shouldn't be held in memory), then closes it.
     */
    suspend fun readChannelStream(channel: ChannelClient.Channel, read: suspend (InputStream) -> Unit) =
        consume(channel, read)

    suspend fun readChannel(channel: ChannelClient.Channel): ByteArray =
        consume(channel) { it.readBytes() }

    private suspend fun <T> consume(channel: ChannelClient.Channel, read: suspend (InputStream) -> T): T =
        try {
            withContext(Dispatchers.IO) {
                if (retry.reason == null) backoff?.reset()
                channels.getInputStream(channel).await().use { read(it) }
            }
        } finally {
            closeChannel(channel)
        }

    private fun closeChannel(channel: ChannelClient.Channel) {
        try {
            channels.close(channel).addOnFailureListener { HLog.w(TAG, "Channel close failed", it) }
        } catch (error: Exception) {
            HLog.w(TAG, "Channel close failed", error)
        }
    }

    private fun nextLookup(): String = backoff?.waitLeftMs()?.takeIf { it > 0 }?.let { ", next look in ${it / 1000} s" }.orEmpty()

    companion object {
        const val TAG = "Heartline/Sync"
    }
}
