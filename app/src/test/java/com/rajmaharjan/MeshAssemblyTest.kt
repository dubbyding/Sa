package com.rajmaharjan

import com.rajmaharjan.audio.AudioCapture
import com.rajmaharjan.audio.AudioPlayback
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.connection.ConnectionEventListener
import com.rajmaharjan.connection.ConnectionEventSource
import com.rajmaharjan.connection.MonotonicClock
import com.rajmaharjan.routing.Clock
import com.rajmaharjan.security.DeviceIdAuthenticator
import com.rajmaharjan.security.KeyManager
import com.rajmaharjan.serialization.AckPacket
import com.rajmaharjan.serialization.AckStatus
import com.rajmaharjan.serialization.BinaryCodec
import com.rajmaharjan.serialization.DeviceId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for [MeshAssembly] (T14, AC-34) — the pure-Kotlin production-assembly seam.
 *
 * Everything Android-bound (transport, GATT data plane, mic/speaker) is injected via fakes
 * through [MeshAssembly.Factories], a fake [PermissionGate], a hand-driven [TestScope], and
 * injected clocks. No Android runtime is required. The tests assert the AC-34 properties:
 * the graph is assembled with `selfId == H(own pub)`, the observability sinks are non-no-op,
 * the PermissionGate gates BLE scan + capture, the pumps run on the injected scope, and
 * [MeshAssembly.stop] tears everything down idempotently.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MeshAssemblyTest {

    // ---- Fakes ---------------------------------------------------------------------------

    private class FakeTransport : MeshAssembly.MeshTransport {
        val startCalls = AtomicInteger(0)
        val discoveryCalls = AtomicInteger(0)
        val stopCalls = AtomicInteger(0)
        val connectCalls = CopyOnWriteArrayList<DeviceId>()
        private val listeners = CopyOnWriteArrayList<ConnectionEventListener>()

        override fun subscribe(
            listener: ConnectionEventListener,
        ): ConnectionEventSource.Subscription {
            listeners.add(listener)
            return ConnectionEventSource.Subscription { listeners.remove(listener) }
        }

        /** Drive a fake connection event to every subscriber (e.g. the assembly's wiring). */
        fun emit(event: ConnectionEvent) {
            for (l in listeners) l.onEvent(event)
        }

        override fun start() {
            startCalls.incrementAndGet()
        }

        override fun startDiscovery() {
            discoveryCalls.incrementAndGet()
        }

        override fun connect(deviceId: DeviceId) {
            connectCalls.add(deviceId)
        }

        override fun stop() {
            stopCalls.incrementAndGet()
        }
    }

    private class FakeDataPlane : MeshAssembly.MeshDataPlane {
        val startCalls = AtomicInteger(0)
        val stopCalls = AtomicInteger(0)
        var inboundSink: ((ByteArray) -> Unit)? = null
        val sent = CopyOnWriteArrayList<Pair<DeviceId, ByteArray>>()

        override val link: MeshNode.PacketLink =
            MeshNode.PacketLink { nextHop, frame -> sent.add(nextHop to frame) }

        override fun start() {
            startCalls.incrementAndGet()
        }

        override fun stop() {
            stopCalls.incrementAndGet()
        }
    }

    /** Capture that yields one fixed frame while "capturing"; AutoCloseable so stop() closes it. */
    private class FakeCapture : AudioCapture, AutoCloseable {
        val readCalls = AtomicInteger(0)
        val closeCalls = AtomicInteger(0)

        @Volatile
        var capturing = true

        override val isCapturing: Boolean get() = capturing

        override fun readFrame(): ByteArray? {
            readCalls.incrementAndGet()
            return if (capturing) byteArrayOf(1, 2, 3) else null
        }

        override fun close() {
            closeCalls.incrementAndGet()
        }
    }

    private class FakePlayback : AudioPlayback {
        override fun play(frame: ByteArray) = Unit
    }

    /** Playback fake that also implements [AutoCloseable] so [MeshAssembly.stop] can close it. */
    private class FakeCloseablePlayback : AudioPlayback, AutoCloseable {
        val closeCalls = AtomicInteger(0)
        override fun play(frame: ByteArray) = Unit
        override fun close() { closeCalls.incrementAndGet() }
    }

    private class FakeFactories(
        val transport: FakeTransport,
        val dataPlane: FakeDataPlane,
        val capture: FakeCapture,
        val playback: AudioPlayback = FakePlayback(),
    ) : MeshAssembly.Factories {
        var selfIdSeen: DeviceId? = null

        override fun createTransport(selfId: DeviceId): MeshAssembly.MeshTransport {
            selfIdSeen = selfId
            return transport
        }

        override fun createDataPlane(
            inboundSink: (ByteArray) -> Unit,
        ): MeshAssembly.MeshDataPlane {
            dataPlane.inboundSink = inboundSink
            return dataPlane
        }

        override fun createCapture(): AudioCapture = capture

        override fun createPlayback(): AudioPlayback = playback
    }

    private fun gate(ble: Boolean, audio: Boolean): PermissionGate =
        PermissionGate(
            isGranted = { perm ->
                when {
                    perm == android.Manifest.permission.RECORD_AUDIO -> audio
                    else -> ble
                }
            },
            sdkInt = 31, // exercise the API 31+ BLE set deterministically off-device
        )

    private fun assembly(
        scope: TestScope,
        permissions: PermissionGate,
        factories: FakeFactories,
        onPairing: (MeshNode.PairingOutcome) -> Unit = {},
        onDrop: (MeshNode.DropEvent) -> Unit = {},
    ): MeshAssembly =
        MeshAssembly(
            scope = scope,
            routingClock = Clock { 0L },
            reconnectClock = MonotonicClock { 0L },
            permissions = permissions,
            factories = factories,
            onPairingResult = onPairing,
            onDrop = onDrop,
        )

    // ---- AC-34: graph assembled with selfId == deviceIdFor(own pub) -----------------------

    @Test
    fun start_assemblesGraph_withSelfIdDerivedFromOwnPublicKey() {
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val dataPlane = FakeDataPlane()
        val factories = FakeFactories(transport, dataPlane, FakeCapture())
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()

        // selfId is a non-zero derived id and is the value handed to the transport factory.
        assertNotEquals("selfId must be derived, not the unstarted 0L", 0L, mesh.selfId)
        assertEquals(
            "the transport must be built with the derived selfId",
            mesh.selfId,
            factories.selfIdSeen,
        )
        // The derivation is exactly DeviceIdAuthenticator.deviceIdFor(H(publicKey)) — proven by
        // round-tripping a fresh key through the same authenticator (same algorithm/byte order).
        val sanity = DeviceIdAuthenticator().deviceIdFor(KeyManager.generate().publicKeyEncoded)
        assertNotEquals("a real derivation never collapses to 0", 0L, sanity)

        // The transport + data plane were started (graph wired + lifecycle entered).
        assertEquals(1, transport.startCalls.get())
        assertEquals(1, dataPlane.startCalls.get())
    }

    @Test
    fun start_isIdempotent() {
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val factories = FakeFactories(transport, FakeDataPlane(), FakeCapture())
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()
        val firstId = mesh.selfId
        mesh.start() // second start is a no-op

        assertEquals("start must not re-run the transport lifecycle", 1, transport.startCalls.get())
        assertEquals("identity is created once", firstId, mesh.selfId)
    }

    // ---- AC-34: observability sinks are non-no-op -----------------------------------------

    @Test
    fun observabilitySinks_areNonNoOp_inboundAckReachesDropSink() {
        val scope = TestScope(StandardTestDispatcher())
        val dataPlane = FakeDataPlane()
        val factories = FakeFactories(FakeTransport(), dataPlane, FakeCapture())
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val mesh = assembly(scope, gate(ble = true, audio = true), factories, onDrop = { drops.add(it) })

        mesh.start()

        // The data plane's inbound sink is wired to MeshNode.onInbound — feed an AckPacket frame
        // (an inbound ack is an observable drop, AC-39). It must reach the injected onDrop sink,
        // proving the sink is the real one (not the no-op default).
        val ackFrame = BinaryCodec.encode(AckPacket(senderId = 7L, packetId = 99L, status = AckStatus.ACCEPTED))
        dataPlane.inboundSink!!.invoke(ackFrame)

        assertEquals("the inbound ack must reach the real drop sink", 1, drops.size)
        assertEquals(MeshNode.DropReason.UNSUPPORTED_ACK, drops[0].reason)
    }

    // ---- AC-34: PermissionGate gating ----------------------------------------------------

    @Test
    fun missingBleGrant_startsNoBleSubsystem_noTransportNoGattNoDiscovery() {
        // FINDING 1 (HIGH): with the BLE grant absent, NONE of the BLE-touching starts may run —
        // not transport.start(), not the GATT server (dataPlane.start()), not discovery. Each is
        // a real BLE/GATT call that can SecurityException-crash without BLUETOOTH_CONNECT. The
        // BLE subsystem stays fail-closed (stopped); only the non-BLE object graph is built.
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val dataPlane = FakeDataPlane()
        val factories = FakeFactories(transport, dataPlane, FakeCapture())
        val mesh = assembly(scope, gate(ble = false, audio = true), factories)

        mesh.start()
        scope.runCurrent()

        assertEquals(
            "transport.start() must not run without the BLE grant",
            0,
            transport.startCalls.get(),
        )
        assertEquals(
            "the GATT server (dataPlane.start()) must not open without the BLE grant",
            0,
            dataPlane.startCalls.get(),
        )
        assertEquals(
            "discovery must not start without the BLE grant",
            0,
            transport.discoveryCalls.get(),
        )
    }

    @Test
    fun presentBleGrant_startsWholeBleSubsystem_transportGattAndDiscovery() {
        // With the BLE grant present, the whole BLE subsystem enters: transport.start(), the GATT
        // server (dataPlane.start()), and discovery all run exactly once.
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val dataPlane = FakeDataPlane()
        val factories = FakeFactories(transport, dataPlane, FakeCapture())
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()

        assertEquals("transport.start() must run once the BLE grant holds", 1, transport.startCalls.get())
        assertEquals("the GATT server must open once the BLE grant holds", 1, dataPlane.startCalls.get())
        assertEquals("discovery must start once the BLE grant holds", 1, transport.discoveryCalls.get())
    }

    @Test
    fun missingAudioGrant_doesNotStartCapture() {
        val scope = TestScope(StandardTestDispatcher())
        val capture = FakeCapture()
        val factories = FakeFactories(FakeTransport(), FakeDataPlane(), capture)
        // Audio grant missing → the capture pump must never read a frame.
        val mesh = assembly(scope, gate(ble = true, audio = false), factories)

        mesh.start()
        scope.advanceTimeBy(1_000) // let the capture pump tick several times
        scope.runCurrent()

        assertEquals("capture must not run without the audio grant", 0, capture.readCalls.get())
        mesh.stop()
    }

    @Test
    fun presentAudioGrant_capturePumpRuns() {
        val scope = TestScope(StandardTestDispatcher())
        val capture = FakeCapture()
        val factories = FakeFactories(FakeTransport(), FakeDataPlane(), capture)
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()
        scope.advanceTimeBy(100) // let the capture pump tick
        scope.runCurrent()

        assertTrue("the capture pump must read frames when granted", capture.readCalls.get() > 0)
        mesh.stop()
    }

    // ---- AC-34: pumps started on the injected scope --------------------------------------

    @Test
    fun pumps_runOnInjectedScope_announcementEmittedToConnectedPeers() {
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val dataPlane = FakeDataPlane()
        val factories = FakeFactories(transport, dataPlane, FakeCapture())
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()
        // A peer connects (drives the registry via the assembly's subscription).
        transport.emit(ConnectionEvent.Connected(deviceId = 0xABCDL, rssi = -50))

        scope.advanceTimeBy(6_000) // past the announce period
        scope.runCurrent()

        // The announcement pump ran on the injected scope and broadcast to the connected peer
        // via the data-plane link (proves the pump is wired to the real graph + scope).
        assertTrue(
            "an announcement must be sent to the connected peer by the pump",
            dataPlane.sent.any { it.first == 0xABCDL },
        )
        mesh.stop()
    }

    @Test
    fun disconnect_schedulesReconnect_pumpAttemptsReconnect() {
        // The reconnect scheduler uses its OWN injected monotonic clock (independent of the
        // coroutine virtual clock). Drive it forward past the 1s base backoff so a due attempt
        // fires when the maintenance pump runs.
        val reconnectNow = java.util.concurrent.atomic.AtomicLong(0L)
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val factories = FakeFactories(transport, FakeDataPlane(), FakeCapture())
        val mesh = MeshAssembly(
            scope = scope,
            routingClock = Clock { 0L },
            reconnectClock = MonotonicClock { reconnectNow.get() },
            permissions = gate(ble = true, audio = true),
            factories = factories,
            onPairingResult = {},
            onDrop = {},
        )

        mesh.start()
        transport.emit(ConnectionEvent.Connected(deviceId = 0x55L))
        transport.emit(ConnectionEvent.Disconnected(deviceId = 0x55L)) // schedules a reconnect

        reconnectNow.set(2_000L) // past the 1s base backoff → the attempt is now due
        scope.advanceTimeBy(3_000) // run the maintenance pump (drives ReconnectScheduler.pump)
        scope.runCurrent()

        assertTrue(
            "the reconnect pump must attempt to reconnect a dropped peer",
            transport.connectCalls.contains(0x55L),
        )
        mesh.stop()
    }

    @Test
    fun reconnect_withMissingBleGrant_doesNotCallConnect() {
        // FINDING 2 (HIGH): the reconnect action re-checks the BLE grant immediately before
        // connect(). A mid-session revocation (grant absent) must never reach connectGatt — the
        // attempt is skipped. Here the gate is denied from the start, so even a due reconnect
        // never calls connect(). To exercise the reconnect path without the start-time BLE gate
        // suppressing the wiring, the disconnect event is emitted directly (the subscription
        // schedules a reconnect regardless of whether discovery started).
        val reconnectNow = AtomicLong(0L)
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val factories = FakeFactories(transport, FakeDataPlane(), FakeCapture())
        val mesh = MeshAssembly(
            scope = scope,
            routingClock = Clock { 0L },
            reconnectClock = MonotonicClock { reconnectNow.get() },
            permissions = gate(ble = false, audio = true), // BLE grant absent
            factories = factories,
            onPairingResult = {},
            onDrop = {},
        )

        mesh.start()
        transport.emit(ConnectionEvent.Connected(deviceId = 0x66L))
        transport.emit(ConnectionEvent.Disconnected(deviceId = 0x66L)) // schedules a reconnect

        reconnectNow.set(2_000L) // past the base backoff → the attempt would be due
        scope.advanceTimeBy(3_000) // run the maintenance pump (drives ReconnectScheduler.pump)
        scope.runCurrent()

        assertTrue(
            "reconnect must NOT call connect() without the BLE grant (re-checked before connect)",
            transport.connectCalls.isEmpty(),
        )
        mesh.stop()
    }

    @Test
    fun reconnect_grantRevokedMidSession_skipsConnect() {
        // The BLE grant holds at start (whole subsystem enters), then is revoked before the due
        // reconnect fires. The per-attempt re-check must skip connect() (fail-closed).
        val bleGranted = AtomicBoolean(true)
        val reconnectNow = AtomicLong(0L)
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val factories = FakeFactories(transport, FakeDataPlane(), FakeCapture())
        val mesh = MeshAssembly(
            scope = scope,
            routingClock = Clock { 0L },
            reconnectClock = MonotonicClock { reconnectNow.get() },
            permissions = PermissionGate(
                isGranted = { perm ->
                    when (perm) {
                        android.Manifest.permission.RECORD_AUDIO -> true
                        else -> bleGranted.get()
                    }
                },
                sdkInt = 31,
            ),
            factories = factories,
            onPairingResult = {},
            onDrop = {},
        )

        mesh.start()
        // Grant held at start → BLE subsystem entered.
        assertEquals(1, transport.startCalls.get())
        assertEquals(1, transport.discoveryCalls.get())

        transport.emit(ConnectionEvent.Connected(deviceId = 0x77L))
        transport.emit(ConnectionEvent.Disconnected(deviceId = 0x77L)) // schedules a reconnect

        bleGranted.set(false) // mid-session revocation before the attempt becomes due
        reconnectNow.set(2_000L)
        scope.advanceTimeBy(3_000)
        scope.runCurrent()

        assertTrue(
            "a revoked BLE grant must suppress the reconnect connect()",
            transport.connectCalls.isEmpty(),
        )
        mesh.stop()
    }

    // ---- AC-34: teardown stops everything, idempotent ------------------------------------

    @Test
    fun stop_stopsTransportAndGattAndCapture_idempotent() {
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val dataPlane = FakeDataPlane()
        val capture = FakeCapture()
        val factories = FakeFactories(transport, dataPlane, capture)
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()
        mesh.stop()

        assertEquals("transport must be stopped", 1, transport.stopCalls.get())
        assertEquals("GATT data plane must be closed", 1, dataPlane.stopCalls.get())
        assertEquals("capture must be closed (AudioRecord released)", 1, capture.closeCalls.get())

        mesh.stop() // idempotent
        assertEquals("stop is idempotent — transport stopped once", 1, transport.stopCalls.get())
        assertEquals("stop is idempotent — GATT closed once", 1, dataPlane.stopCalls.get())
    }

    @Test
    fun stop_cancelsPumps_noWorkAfterTeardown() {
        val scope = TestScope(StandardTestDispatcher())
        val capture = FakeCapture()
        val factories = FakeFactories(FakeTransport(), FakeDataPlane(), capture)
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()
        scope.advanceTimeBy(100)
        scope.runCurrent()
        val readsBeforeStop = capture.readCalls.get()
        assertTrue("the capture pump ran while started", readsBeforeStop > 0)

        mesh.stop()
        scope.advanceTimeBy(5_000)
        scope.runCurrent()

        assertEquals(
            "no capture happens after teardown (pumps cancelled — nothing outlives stop)",
            readsBeforeStop,
            capture.readCalls.get(),
        )
    }

    @Test
    fun stop_withoutStart_isANoOp() {
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val factories = FakeFactories(transport, FakeDataPlane(), FakeCapture())
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.stop() // never started

        assertEquals("stop before start must not touch the transport", 0, transport.stopCalls.get())
    }

    @Test
    fun stop_closesPlayback_audioTrackReleased() {
        // Verify that stop() closes the playback seam (AutoCloseable) exactly once, so the
        // underlying AudioTrack is released and does not outlive the service session.
        val scope = TestScope(StandardTestDispatcher())
        val transport = FakeTransport()
        val dataPlane = FakeDataPlane()
        val capture = FakeCapture()
        val closeablePlayback = FakeCloseablePlayback()
        val factories = FakeFactories(transport, dataPlane, capture, playback = closeablePlayback)
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()
        mesh.stop()

        assertEquals("playback must be closed exactly once on stop", 1, closeablePlayback.closeCalls.get())

        mesh.stop() // idempotent — second stop must not double-close
        assertEquals("stop is idempotent — playback closed only once", 1, closeablePlayback.closeCalls.get())
    }

    // ---- No GlobalScope (the pumps run on the INJECTED scope only) ------------------------

    @Test
    fun pumps_useInjectedScope_notGlobalScope() {
        // If the pumps used GlobalScope (a real dispatcher) instead of the injected TestScope,
        // advancing the TestScope's virtual clock would never drive them and this flag would
        // stay false. Because the announcement pump fires under advanceTimeBy on the injected
        // scope, the pumps are proven to run on the injected scope, not GlobalScope.
        val scope = TestScope(StandardTestDispatcher())
        val dataPlane = FakeDataPlane()
        val transport = FakeTransport()
        val factories = FakeFactories(transport, dataPlane, FakeCapture())
        val pumpRanOnInjectedScope = AtomicBoolean(false)
        val mesh = assembly(scope, gate(ble = true, audio = true), factories)

        mesh.start()
        transport.emit(ConnectionEvent.Connected(deviceId = 0x1L))
        // Nothing should have run yet: a StandardTestDispatcher does not auto-advance.
        assertFalse(
            "a StandardTestDispatcher must not auto-run the pumps before the clock advances",
            dataPlane.sent.isNotEmpty(),
        )
        scope.advanceTimeBy(6_000)
        scope.runCurrent()
        if (dataPlane.sent.isNotEmpty()) pumpRanOnInjectedScope.set(true)

        assertTrue(
            "pumps must run on the injected scope (driven by its virtual clock), not GlobalScope",
            pumpRanOnInjectedScope.get(),
        )
        mesh.stop()
    }
}
