package com.rajmaharjan

import com.rajmaharjan.audio.AudioCapture
import com.rajmaharjan.audio.AudioPipeline
import com.rajmaharjan.audio.AudioPlayback
import com.rajmaharjan.audio.Codec
import com.rajmaharjan.audio.PassThroughCodec
import com.rajmaharjan.audio.PlaybackGate
import com.rajmaharjan.channel.ChannelRegistry
import com.rajmaharjan.channel.PlayRelayDecider
import com.rajmaharjan.connection.ConnectionEventSource
import com.rajmaharjan.connection.MonotonicClock
import com.rajmaharjan.connection.PeerRegistry
import com.rajmaharjan.connection.ReconnectAction
import com.rajmaharjan.connection.ReconnectScheduler
import com.rajmaharjan.routing.Clock
import com.rajmaharjan.routing.RoutingEngine
import com.rajmaharjan.routing.RoutingTable
import com.rajmaharjan.security.AuthenticatedPairingManager
import com.rajmaharjan.security.DeviceIdAuthenticator
import com.rajmaharjan.security.IdentityBoundPairingAuthority
import com.rajmaharjan.security.KeyManager
import com.rajmaharjan.security.PacketSigner
import com.rajmaharjan.security.PeerKeyStore
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.ui.bridge.MeshStatePublisher
import com.rajmaharjan.ui.viewmodel.StateMappers
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Pure-Kotlin **assembly + teardown seam** for the production mesh runtime (T14, AC-34) —
 * the testable nucleus the [MeshForegroundService] hosts. The service supplies the real,
 * Android-bound collaborators (BLE transport, GATT data plane, mic/speaker) behind the
 * injected [Factories], plus its lifecycle [scope], a real clock, and a real
 * [PermissionGate]; this class wires the full object graph, installs **real** observability
 * sinks, gates every BLE/mic start on the [PermissionGate], launches the periodic pumps on
 * the injected scope, and tears everything down on [stop].
 *
 * ## Why a separate, factory-injected class (JVM-testable — AC-34)
 *
 * The genuinely Android-bound construction (`Context`, `BluetoothManager`, `AudioRecord`,
 * `AudioTrack`, the `BluetoothGattServer`) lives behind [Factories] so a JVM test can
 * substitute fakes and assert, **without any Android runtime**, that:
 * - the graph is assembled with `selfId == DeviceIdAuthenticator().deviceIdFor(own pub)`
 *   (the single owner of local-identity creation; in-memory only — AC-15);
 * - the observability sinks are **non-no-op** — a drop / pairing verdict reaches the
 *   injected [onDrop] / [onPairingResult];
 * - the [PermissionGate] is consulted **before** any BLE/GATT call — a missing BLE grant
 *   starts **none** of the BLE subsystem (no transport start, no GATT server, no scan); the
 *   reconnect action re-checks the grant before every `connect()`; a missing audio grant
 *   does not start capture;
 * - the pumps are launched on the injected [scope] (no `GlobalScope`, no hardcoded
 *   `Dispatchers`); and
 * - [stop] stops the transport, closes the GATT server, and stops capture — idempotently,
 *   so nothing outlives the service.
 *
 * ## Local identity (PLAN D9, AC-15)
 *
 * [start] is the **single owner** of identity creation: it generates a session keypair
 * ([KeyManager.generate]) and derives `selfId = DeviceIdAuthenticator().deviceIdFor(pub)`
 * — the same canonical `DeviceId := H(publicKey)` derivation honest peers use, so this
 * node's advertised id is self-authenticating. The key is in-memory only (no persistence);
 * the derived [selfId] is passed to [MeshNode], [RoutingEngine], and the transport.
 *
 * ## Observability (GUARDS Observability / Privacy — no key material)
 *
 * The pairing and drop sinks injected into [MeshNode] log only non-secret context
 * (deviceId, drop reason, sequence) — **never** key material. They are real sinks supplied
 * by the service, not the no-op defaults [MeshNode] falls back to.
 *
 * ## Threading / lifecycle
 *
 * The pumps run on the injected [scope] (the service's `SupervisorJob` scope). [stop]
 * cancels the pump jobs and tears down the Android collaborators; the service additionally
 * cancels the whole scope in `onDestroy`. No `GlobalScope`; no work outlives the service.
 *
 * @param scope the lifecycle-scoped coroutine scope the pumps run on (the service's
 *   `SupervisorJob` scope). Never `GlobalScope`.
 * @param routingClock injected wall-clock for route freshness/expiry (deterministic in tests).
 * @param reconnectClock injected monotonic clock for reconnect backoff (deterministic in tests).
 * @param permissions the runtime permission gate consulted before every BLE/mic start.
 * @param factories the Android-bound collaborator factories (real in production; fakes in tests).
 * @param onPairingResult real observability sink for pairing verdicts (non-secret only).
 * @param onDrop real observability sink for dropped inbound packets (non-secret only).
 * @param statePublisher optional **additive** UI-state publisher (T3): when supplied, the
 *   assembly tees its existing `ConnectionEvent` listener + pairing sink into it and publishes
 *   the declared channels. Observation only — it never alters protocol, security, ordering, or
 *   the capture pump. `null` (default, and in JVM tests) disables all UI teeing.
 * @param defaultChannelId the channel the capture pump sends on (single-channel v1 default).
 * @param defaultTtl initial hop budget for captured audio packets.
 */
class MeshAssembly(
    private val scope: CoroutineScope,
    private val routingClock: Clock,
    private val reconnectClock: MonotonicClock,
    private val permissions: PermissionGate,
    private val factories: Factories,
    private val onPairingResult: (MeshNode.PairingOutcome) -> Unit,
    private val onDrop: (MeshNode.DropEvent) -> Unit,
    private val statePublisher: MeshStatePublisher? = null,
    private val defaultChannelId: ChannelId = DEFAULT_CHANNEL_ID,
    private val defaultTtl: Int = DEFAULT_TTL,
    private val capturePeriodMillis: Long = DEFAULT_CAPTURE_PERIOD_MILLIS,
    private val announcePeriodMillis: Long = DEFAULT_ANNOUNCE_PERIOD_MILLIS,
    private val maintenancePeriodMillis: Long = DEFAULT_MAINTENANCE_PERIOD_MILLIS,
) {

    /**
     * The Android-bound collaborators [MeshAssembly] composes, behind factory seams so the
     * assembly stays pure-Kotlin and JVM-testable. Production wiring (the service) supplies
     * factories backed by real `Context`/`BluetoothManager`/`AudioRecord`/`AudioTrack`/
     * `BluetoothGattServer`; tests supply fakes. The factories receive the derived [selfId]
     * (and the assembled inbound sink for the data plane) so the transport advertises the
     * correct identity and the data plane delivers inbound frames to [MeshNode.onInbound].
     */
    interface Factories {
        /**
         * Build the BLE transport for this node's [selfId]. The returned [MeshTransport]
         * is the seam over the real `AndroidBleTransport` (start/scan/advertise/stop +
         * the [ConnectionEventSource] the [PeerRegistry] subscribes to).
         */
        fun createTransport(selfId: DeviceId): MeshTransport

        /**
         * Build the GATT mesh-frame data plane bridged to [inboundSink] (wired to
         * [MeshNode.onInbound]). The returned [MeshDataPlane] exposes the outbound
         * [MeshNode.PacketLink] and start/stop lifecycle.
         */
        fun createDataPlane(inboundSink: (ByteArray) -> Unit): MeshDataPlane

        /** Build the mic-backed capture seam (real `AudioRecord` in production). */
        fun createCapture(): AudioCapture

        /** Build the speaker-backed playback seam (real `AudioTrack` in production). */
        fun createPlayback(): AudioPlayback

        /** The audio codec (defaults to the pass-through stub until a real codec is chosen). */
        fun createCodec(): Codec = PassThroughCodec()
    }

    /**
     * Transport seam the assembly drives: a [ConnectionEventSource] (so [PeerRegistry] can
     * subscribe) plus the scan/advertise/connect/stop lifecycle the pumps and teardown use.
     * Backed by the real `AndroidBleTransport` in production; a recording fake in tests.
     */
    interface MeshTransport : ConnectionEventSource {
        /** Register the transport (e.g. bond-state receiver). Idempotent. */
        fun start()

        /** Begin scanning + advertising for peers. Consulted only after the BLE grant holds. */
        fun startDiscovery()

        /** Open (or re-open) a GATT connection to a known peer (reconnect path; no re-pair). */
        fun connect(deviceId: DeviceId)

        /** Tear the transport down: stop scan/advertise, close GATT, unregister receivers. */
        fun stop()
    }

    /**
     * GATT data-plane seam: the outbound [MeshNode.PacketLink] plus start/stop. Backed by
     * the real [com.rajmaharjan.ble.MeshGattDataPlane] in production; a fake in tests.
     */
    interface MeshDataPlane {
        /** The outbound send seam [MeshNode] uses. */
        val link: MeshNode.PacketLink

        /** Open the GATT server + publish the mesh-frame characteristic. Idempotent. */
        fun start()

        /** Close the GATT server + drop in-flight reassembly. Idempotent. */
        fun stop()
    }

    // ---- Assembled graph (populated by start(); null before start / after stop) ----------

    /** This node's derived local id (`H(own publicKey)`), set at [start]. */
    var selfId: DeviceId = 0L
        private set

    private var keyManager: KeyManager? = null
    private var transport: MeshTransport? = null
    private var dataPlane: MeshDataPlane? = null
    private var capture: AudioCapture? = null
    private var playback: AudioPlayback? = null
    private var peerRegistry: PeerRegistry? = null
    private var routingEngine: RoutingEngine? = null
    private var reconnectScheduler: ReconnectScheduler? = null
    private var meshNode: MeshNode? = null
    private var eventSubscription: ConnectionEventSource.Subscription? = null
    private val pumpJobs = mutableListOf<Job>()

    /**
     * The channel registry, retained so the UI-state publisher can read declared channels and
     * the ViewModel-driven subscription action can mutate subscriptions (the ViewModel is the
     * sole caller — AC-UI-16). Set in [start]; cleared in [stop].
     */
    private var channelRegistry: ChannelRegistry? = null

    /**
     * Additive UI-only push-to-talk flag (T3). Mirrors the user's PTT control state for the UI;
     * v1 ships the control + visual contract only — it does NOT re-gate the FROZEN capture pump
     * (audio path frozen per GOAL). Thread-safe; flipped from the service's control intents.
     */
    private val transmitting = AtomicBoolean(false)

    /** `true` between [start] and [stop]; guards idempotency. `@Volatile` so the pump threads
     *  on [Dispatchers.Default] see the write from [stop] without a memory-barrier delay. */
    @Volatile private var started = false

    /**
     * Assemble + start the mesh: create the local identity, build the object graph, install
     * the real observability sinks, gate BLE/mic starts on the [PermissionGate], and launch
     * the pumps on the injected [scope] (AC-34). Idempotent — a second call is a no-op.
     */
    fun start() {
        if (started) return
        started = true

        // (1) LOCAL IDENTITY (PLAN D9, AC-15) — single owner; in-memory only.
        val km = KeyManager.generate()
        keyManager = km
        val deviceIdAuthenticator = DeviceIdAuthenticator()
        selfId = deviceIdAuthenticator.deviceIdFor(km.publicKeyEncoded)

        // (2) OBJECT GRAPH (AC-34).
        val registry = PeerRegistry()
        peerRegistry = registry

        val routingTable = RoutingTable(routingClock)
        val engine = RoutingEngine(selfId = selfId, table = routingTable, costSource = registry)
        routingEngine = engine

        // Subscribe to the default channel so this node plays received group audio, not just
        // relays it. Without subscribe(), PlayRelayDecider.decide() returns Relay-only for a
        // group channel the node is not subscribed to, and no audio ever plays locally.
        val channelRegistry = ChannelRegistry().apply {
            declareGroup(defaultChannelId)
            subscribe(defaultChannelId)
        }
        this.channelRegistry = channelRegistry
        val playRelayDecider = PlayRelayDecider(channelRegistry)

        // Security graph: signer over this node's key, store, bond-gated pairing authority.
        val peerKeyStore = PeerKeyStore()
        val packetSigner = PacketSigner(km, peerKeyStore)
        val authenticatedPairingManager =
            AuthenticatedPairingManager(peerKeyStore, registry) // bond provider = PeerRegistry
        val pairingAuthority =
            IdentityBoundPairingAuthority(deviceIdAuthenticator, authenticatedPairingManager)

        // Audio pipeline: real capture/playback seams (device-gated, behind the interfaces).
        val audioCapture = factories.createCapture()
        capture = audioCapture
        val audioPlayback = factories.createPlayback()
        playback = audioPlayback
        val audioPipeline = AudioPipeline(
            capture = audioCapture,
            playback = audioPlayback,
            codec = factories.createCodec(),
            // The play gate is already decided upstream by MeshNode's PlayRelayDecider; the
            // pipeline only plays when MeshNode passes decision = true.
            gate = PlaybackGate { decision -> decision == true },
        )

        // Build the transport, then the data plane (its inbound sink bridges to MeshNode),
        // then MeshNode (which needs the data plane's outbound link).
        val meshTransport = factories.createTransport(selfId)
        transport = meshTransport

        // MeshNode is referenced by the data plane's inbound sink, so build it after the node
        // via a holder the sink closes over.
        val nodeHolder = arrayOfNulls<MeshNode>(1)
        val meshDataPlane = factories.createDataPlane { frame -> nodeHolder[0]?.onInbound(frame) }
        dataPlane = meshDataPlane

        val node = MeshNode(
            selfId = selfId,
            packetSigner = packetSigner,
            routingEngine = engine,
            routingTable = routingTable,
            playRelayDecider = playRelayDecider,
            audioPipeline = audioPipeline,
            pairingAuthority = pairingAuthority,
            link = meshDataPlane.link,
            // (3) REAL sinks — never no-op in production. Additive UI tee (T3): the existing
            // observability sink runs first/unchanged, then the verdict is mirrored to the UI
            // pairing SharedFlow (one-shot). The UI tee is purely additive — it cannot alter the
            // pairing verdict (the authority already decided it).
            onPairingResult = { outcome ->
                onPairingResult(outcome)
                statePublisher?.publishPairingOutcome(outcome)
            },
            onDrop = onDrop,
            nextPacketId = AtomicLong(routingClock.nowMillis()).let { c -> { c.getAndIncrement() } },
        )
        nodeHolder[0] = node
        meshNode = node

        // Subscribe the registry to the transport's connection events (connect/disconnect/
        // rssi/bond → PeerRegistry). On disconnect, also purge routes via the gone peer.
        eventSubscription = meshTransport.subscribe { event ->
            registry.onEvent(event)
            // Additive UI tee (T3): mirror the SAME event into the UI peer reducer (observation
            // only — the registry above remains the authoritative consumer; this changes nothing
            // about routing/reconnect/bond logic below).
            statePublisher?.publishConnectionEvent(event)
            when (event) {
                is com.rajmaharjan.connection.ConnectionEvent.Disconnected -> {
                    reconnectScheduler?.onDisconnected(event.deviceId)
                    engine.removeRoutesVia(event.deviceId)
                }
                is com.rajmaharjan.connection.ConnectionEvent.Connected ->
                    reconnectScheduler?.onConnected(event.deviceId)
                else -> Unit
            }
        }

        // Reconnect scheduler: the action reconnects a known peer via the transport (no re-pair).
        // FINDING 2 (HIGH): re-check the BLE grant immediately before EVERY reconnect connect()
        // — a mid-session revocation must not reach connectGatt under @SuppressLint. Fail-closed:
        // without the grant the attempt is skipped (connect is never called).
        reconnectScheduler = ReconnectScheduler(
            clock = reconnectClock,
            action = ReconnectAction { deviceId ->
                if (permissions.hasBlePermissions()) {
                    meshTransport.connect(deviceId)
                }
            },
        )

        // (4) PermissionGate BEFORE every BLE/GATT call (GUARDS: always check before BLE calls).
        // FINDING 1 (HIGH): gate ALL BLE-touching starts on the BLE grant, fail-closed. Both
        // meshTransport.start() (registers the transport / bond receiver) and
        // meshDataPlane.start() (opens a BluetoothGattServer — needs BLUETOOTH_CONNECT on API31+)
        // are real BLE calls and must NOT run without the grant, alongside startDiscovery(). With
        // the grant absent the BLE subsystem stays stopped; the non-BLE object graph above is
        // already built. (T15's activity requests the grant; on grant the service re-starts and a
        // fresh start() enters the BLE subsystem.)
        if (permissions.hasBlePermissions()) {
            meshTransport.start()
            meshDataPlane.start()
            meshTransport.startDiscovery()
        }
        // Capture is started lazily inside the capture pump, also gated on the audio grant.

        // (5) PUMPS on the injected scope (PLAN D10; AC-22, AC-36). No GlobalScope.
        launchPumps(node, engine, registry)

        // (6) Additive UI-state wiring (T3): register the ViewModel-driven subscribe action (the
        // ViewModel is the SOLE caller — AC-UI-16) and publish the initial declared channels.
        statePublisher?.let { pub ->
            pub.setSubscriptionAction { channelId ->
                // Single-active-channel v1: subscribe the chosen channel, unsubscribe the others,
                // then re-publish. The registry remains the sole owner of subscription state.
                channelRegistry?.let { reg ->
                    publishedChannelIds.forEach { existing ->
                        if (existing != channelId) reg.unsubscribe(existing)
                    }
                    reg.subscribe(channelId)
                    pub.publishChannels(channelSnapshots())
                }
            }
            pub.publishChannels(channelSnapshots())
        }
    }

    /**
     * Set the additive UI push-to-talk flag (T3). Control + visual contract only — it does NOT
     * touch the FROZEN capture pump (audio path frozen per GOAL). Thread-safe; no-op after stop.
     */
    fun setTransmitting(value: Boolean) {
        if (!started) return
        transmitting.set(value)
    }

    /** `true` while the user is holding PTT (additive UI-only flag; capture pump unaffected). */
    fun isTransmitting(): Boolean = transmitting.get()

    /**
     * The channel ids whose kind/subscription the UI snapshot reports. In v1 the only declared
     * channel is [defaultChannelId]; kept as a single source so the subscribe action and the
     * snapshot agree on which channels to publish.
     */
    private val publishedChannelIds: List<ChannelId> get() = listOf(defaultChannelId)

    /** Build the declared-channel snapshots for the UI publisher from the live registry. */
    private fun channelSnapshots(): List<StateMappers.ChannelSnapshot> {
        val reg = channelRegistry ?: return emptyList()
        return publishedChannelIds.mapNotNull { id ->
            val kind = reg.kindOf(id) ?: return@mapNotNull null
            StateMappers.ChannelSnapshot(id = id, kind = kind, subscribed = reg.isSubscribed(id))
        }
    }

    /**
     * Launch the periodic pumps on the injected [scope]:
     * - **capture → [MeshNode.captureAndSend]** (only while the audio grant holds — AC-22:
     *   a capture dropout returns `null` and is non-fatal; the loop continues);
     * - **periodic announcement** ([MeshNode.announce] over [PeerRegistry.connectedPeers]) — AC-36;
     * - **route maintenance** ([RoutingEngine.pruneExpiredRoutes] + `removeRoutesVia` for each
     *   expired destination) and the **reconnect pump** ([ReconnectScheduler.pump]).
     *
     * Each loop checks [CoroutineScope.isActive] so cancelling the scope stops the pump.
     */
    private fun launchPumps(node: MeshNode, engine: RoutingEngine, registry: PeerRegistry) {
        // Capture pump (gated on the audio grant; resumes on its own each tick).
        // The blocking AudioRecord.read() already provides natural per-frame timing (~20 ms at
        // 8 kHz / 320-byte frames); a second delay on top would double the inter-frame gap.
        // A minimal coroutine yield is kept so cancellation is checked on every iteration
        // even when capture is not active (audio grant absent or dropout).
        pumpJobs += scope.launch {
            while (isActive) {
                // Guard: stop() sets started = false before cancelling pump jobs. An iteration
                // already past the while-check short-circuits here so no collaborator call
                // races with teardown.
                if (!started) return@launch
                if (permissions.hasAudioPermission()) {
                    // runCatching guards the stop-window race: stop() sets started=false and
                    // calls keyManager.destroy() (nulls the keypair) while this tick may be
                    // mid-sign() on a Dispatchers.Default thread. A dropped capture tick during
                    // shutdown is non-fatal — the pump already tolerates dropouts.
                    runCatching {
                        node.captureAndSend(
                            destinationId = MeshNode.BROADCAST_DEVICE_ID, // flood to all connected peers
                            channelId = defaultChannelId,
                            ttl = defaultTtl,
                            connectedPeers = registry.connectedPeers(),
                        )
                    }
                }
                // Suspend every iteration (both grant present and absent). This is the loop's
                // sole suspension/cancellation point: AudioRecord.read() does NOT reliably block
                // (it returns immediately when the record is null / not yet recording, and in JVM
                // tests there is no real device), so without this delay the granted path is a tight
                // busy-loop that pins a CPU core in production and never yields under a virtual-time
                // test dispatcher. The ~capturePeriodMillis cadence is acceptable on top of any real
                // read latency.
                delay(capturePeriodMillis)
            }
        }
        // Announcement pump.
        pumpJobs += scope.launch {
            while (isActive) {
                // Guard: short-circuit if stop() has already flipped started to false.
                if (!started) return@launch
                node.announce(registry.connectedPeers())
                delay(announcePeriodMillis)
            }
        }
        // Route-expiry + reconnect maintenance pump.
        pumpJobs += scope.launch {
            while (isActive) {
                // Guard: short-circuit if stop() has already flipped started to false.
                if (!started) return@launch
                for (expired in engine.pruneExpiredRoutes()) {
                    engine.removeRoutesVia(expired)
                }
                reconnectScheduler?.pump()
                delay(maintenancePeriodMillis)
            }
        }
    }

    /**
     * Tear everything down (AC-34, clean teardown): cancel the pump jobs, cancel the event
     * subscription, stop the transport, close the GATT server, stop/close capture and
     * playback, and destroy the key material. Idempotent — safe to call when never started
     * or twice. Nothing outlives the service.
     *
     * ## Cancel-then-guard teardown (NOT join)
     *
     * [stop] uses **cancel-then-guard**, not cancelAndJoin:
     * 1. `started` is flipped to `false` first. Each pump loop body checks `if (!started)
     *    return@launch` at its very first line, so an iteration already past the
     *    `while (isActive)` check short-circuits before touching any collaborator.
     * 2. `pumpJobs.forEach { it.cancel() }` marks jobs as Cancelling and clears any
     *    pending delay from the dispatcher.
     *
     * `runBlocking { cancelAndJoin }` is intentionally NOT used: it deadlocks against a
     * [kotlinx.coroutines.test.StandardTestDispatcher] (the runBlocking event loop cannot
     * drive the virtual-time scheduler — both block each other).
     *
     * A pump call that has passed the guard but not yet completed when [stop] returns is
     * safe: [MeshDataPlane.stop] and [MeshTransport.stop] are idempotent / no-op after
     * teardown, so a late `link.send` or `transport.connect` resolves harmlessly.
     * (Verified: [MeshGattDataPlane.stop] closes the server and sets internal state to
     * no-op; subsequent send calls on the closed characteristic are dropped by the OS.)
     */
    fun stop() {
        if (!started) return
        started = false

        // Cancel each pump: marks each job as Cancelling and removes any pending delay from
        // the dispatcher. The started-false guard in each pump body is the primary protection
        // against a call racing with teardown; cancel() ensures the loop exits promptly.
        pumpJobs.forEach { it.cancel() }
        pumpJobs.clear()
        eventSubscription?.cancel()
        eventSubscription = null

        // Additive UI teardown (T3): stop driving the bus. Unregister the subscription action so a
        // late UI call cannot reach the torn-down registry, and drop the UI transmit flag. The
        // service additionally calls MeshStateBus.reset(); both are idempotent.
        statePublisher?.setSubscriptionAction(null)
        transmitting.set(false)

        transport?.stop()
        dataPlane?.stop()
        // Capture is an interface seam; the device-backed impl releases AudioRecord on stop.
        (capture as? AutoCloseable)?.let { runCatchingClose(it) }
        // Playback is an interface seam; the device-backed impl releases AudioTrack on close.
        (playback as? AutoCloseable)?.let { runCatchingClose(it) }

        // Destroy the in-memory session keypair so it is not retained after teardown.
        keyManager?.destroy()
        keyManager = null

        transport = null
        dataPlane = null
        capture = null
        playback = null
        peerRegistry = null
        routingEngine = null
        reconnectScheduler = null
        meshNode = null
        channelRegistry = null
    }

    private fun runCatchingClose(closeable: AutoCloseable) {
        try {
            closeable.close()
        } catch (_: Exception) {
            // Teardown is best-effort; a failing close must never abort the rest of stop().
        }
    }

    companion object {
        /** Single-channel v1 default group channel. */
        const val DEFAULT_CHANNEL_ID: ChannelId = 1

        /** Default initial hop budget for captured audio packets. */
        const val DEFAULT_TTL: Int = 8

        /** Capture-loop cadence (ms). */
        const val DEFAULT_CAPTURE_PERIOD_MILLIS: Long = 20L

        /** Periodic-announcement cadence (ms). */
        const val DEFAULT_ANNOUNCE_PERIOD_MILLIS: Long = 5_000L

        /** Route-expiry + reconnect maintenance cadence (ms). */
        const val DEFAULT_MAINTENANCE_PERIOD_MILLIS: Long = 1_000L
    }
}
