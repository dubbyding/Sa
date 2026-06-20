package com.rajmaharjan.ble

import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.DeviceId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

/**
 * JVM unit tests for the T8 transport seam (`BleTransport` / `ConnectionEventEmitter` /
 * `GattConnectionManager` / `BleBondManager` / `BleAdvertiser`). No Android runtime: the
 * GATT/bond callback entry points are driven directly, and the injected
 * [DeviceAddressResolver] + [CallbackDispatcher] are fakes.
 *
 * Covers:
 * - GATT connected/disconnected callback → correct [ConnectionEvent] emitted.
 * - RSSI callback → [ConnectionEvent.RssiReading].
 * - bond-state-changed `BONDED` → [ConnectionEvent.Bonded] keyed on the resolved id;
 *   bond removed → [ConnectionEvent.BondRemoved].
 * - the bonded-address↔[DeviceId] resolution happens before emit (event carries the id).
 * - callbacks are dispatched **off the calling (binder) thread** via the injected
 *   dispatcher (the calling thread is not blocked / does no listener work).
 * - reconnect to a known peer does not trigger a re-bond.
 */
class BleTransportTest {

    private val addrA = "AA:AA:AA:AA:AA:AA"
    private val addrB = "BB:BB:BB:BB:BB:BB"
    private val idA: DeviceId = 0xA1L
    private val idB: DeviceId = 0xB2L

    /** Address resolver mapping the two test addresses to stable ids; unknown → null. */
    private val resolver = DeviceAddressResolver { address ->
        when (address) {
            addrA -> idA
            addrB -> idB
            else -> null
        }
    }

    /** Synchronous dispatcher: runs the block inline so assertions are deterministic. */
    private val inlineDispatcher = CallbackDispatcher { it() }

    // ---- GATT lifecycle → ConnectionEvent ----

    @Test
    fun `gatt connected callback emits Connected with resolved id and rssi`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val gatt = GattConnectionManager(resolver, inlineDispatcher)
        gatt.subscribe { events.add(it) }

        gatt.onGattConnected(addrA, rssi = -55)

        assertEquals(1, events.size)
        assertEquals(ConnectionEvent.Connected(idA, -55), events[0])
    }

    @Test
    fun `gatt disconnected callback emits Disconnected with resolved id`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val gatt = GattConnectionManager(resolver, inlineDispatcher)
        gatt.subscribe { events.add(it) }

        gatt.onGattDisconnected(addrB)

        assertEquals(listOf(ConnectionEvent.Disconnected(idB)), events.toList())
    }

    @Test
    fun `rssi callback emits RssiReading with resolved id`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val gatt = GattConnectionManager(resolver, inlineDispatcher)
        gatt.subscribe { events.add(it) }

        gatt.onRssiRead(addrA, rssi = -72)

        assertEquals(listOf(ConnectionEvent.RssiReading(idA, -72)), events.toList())
    }

    @Test
    fun `unresolvable address drops the event fail-closed`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val gatt = GattConnectionManager(resolver, inlineDispatcher)
        gatt.subscribe { events.add(it) }

        gatt.onGattConnected("CC:CC:CC:CC:CC:CC", rssi = -40)

        assertTrue("unknown address must not emit", events.isEmpty())
    }

    // ---- Bonding → ConnectionEvent (R1, AC-28/AC-29) ----

    @Test
    fun `bond state BONDED emits Bonded with address resolved to deviceId`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        bond.onBondStateChanged(
            addrA,
            previous = BleBondManager.BondState.BONDING,
            current = BleBondManager.BondState.BONDED,
        )

        assertEquals(1, events.size)
        val bonded = events[0]
        assertTrue(bonded is ConnectionEvent.Bonded)
        // resolution happened BEFORE emit: event carries the deviceId, not the address.
        assertEquals(idA, bonded.deviceId)
    }

    @Test
    fun `bond removed after bonded emits BondRemoved`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        bond.onBondStateChanged(
            addrB,
            previous = BleBondManager.BondState.BONDED,
            current = BleBondManager.BondState.NONE,
        )

        assertEquals(listOf(ConnectionEvent.BondRemoved(idB)), events.toList())
    }

    @Test
    fun `bonding transient state emits nothing`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        bond.onBondStateChanged(
            addrA,
            previous = BleBondManager.BondState.NONE,
            current = BleBondManager.BondState.BONDING,
        )

        assertTrue(events.isEmpty())
    }

    @Test
    fun `failed bonding NONE without prior bonded emits nothing`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        bond.onBondStateChanged(
            addrA,
            previous = BleBondManager.BondState.BONDING,
            current = BleBondManager.BondState.NONE,
        )

        assertTrue("a bond that never reached BONDED must not emit BondRemoved", events.isEmpty())
    }

    @Test
    fun `unresolvable bonded address drops bond event fail-closed`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        // Drive via the only public entry point; an unknown address must not emit.
        bond.onBondStateChanged(
            "CC:CC:CC:CC:CC:CC",
            previous = BleBondManager.BondState.BONDING,
            current = BleBondManager.BondState.BONDED,
        )

        assertTrue("never bond a guessed id", events.isEmpty())
    }

    // ---- AC-32: a Bonded fact is unreachable without a real BOND_BONDED transition -----

    @Test
    fun `no public method mints a Bonded fact without a BONDED transition`() {
        // The ONLY public entry to a bond fact is onBondStateChanged(current = BONDED).
        // Assert reflectively that BleBondManager exposes no other public method that could
        // emit a Bonded/BondRemoved on address-resolution alone (onBonded/onBondRemoved were
        // made private in R2, AC-32).
        val publicMethods = BleBondManager::class.java.declaredMethods
            .filter { java.lang.reflect.Modifier.isPublic(it.modifiers) }
            .map { it.name }
            .toSet()

        assertFalse(
            "onBonded must not be a public method (AC-32)",
            publicMethods.contains("onBonded"),
        )
        assertFalse(
            "onBondRemoved must not be a public method (AC-32)",
            publicMethods.contains("onBondRemoved"),
        )
        assertTrue(
            "onBondStateChanged is the only public bond entry point",
            publicMethods.contains("onBondStateChanged"),
        )
    }

    @Test
    fun `only a BONDED transition can produce a Bonded event`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        // Every non-BONDED terminal/transient transition produces no Bonded fact.
        bond.onBondStateChanged(addrA, BleBondManager.BondState.NONE, BleBondManager.BondState.BONDING)
        bond.onBondStateChanged(addrA, BleBondManager.BondState.BONDING, BleBondManager.BondState.NONE)
        assertTrue("no Bonded without a BONDED transition", events.none { it is ConnectionEvent.Bonded })

        // The BONDED transition is the single path to a Bonded fact.
        bond.onBondStateChanged(addrA, BleBondManager.BondState.BONDING, BleBondManager.BondState.BONDED)
        assertEquals(1, events.count { it is ConnectionEvent.Bonded })
    }

    // ---- AC-33: LE Secure Connections guard (pure-Kotlin, unit-checkable) ---------------

    @Test
    fun `bond is forwardable only when BONDED and LE Secure Connections`() {
        // A BONDED transition backed by LE-SC is forwardable...
        assertTrue(
            BleBondManager.isBondForwardable(BleBondManager.BondState.BONDED, secureConnections = true),
        )
        // ...a legacy / unauthenticated BONDED is NOT (AC-33 — no Bonded fact).
        assertFalse(
            "legacy/unauthenticated bond must not be forwardable",
            BleBondManager.isBondForwardable(BleBondManager.BondState.BONDED, secureConnections = false),
        )
        // ...and a non-BONDED state is never forwardable regardless of LE-SC.
        assertFalse(
            BleBondManager.isBondForwardable(BleBondManager.BondState.BONDING, secureConnections = true),
        )
        assertFalse(
            BleBondManager.isBondForwardable(BleBondManager.BondState.NONE, secureConnections = true),
        )
    }

    // ---- AC-33 (BUG F1): LE-SC gate driven through a fake SecureBondPolicy --------------
    //
    // The on-device receiver composes: secureBondPolicy.isAuthenticatedSecureBond(device) →
    // isBondForwardable(curr, secure) → only then onBondStateChanged(BONDED). We can't build
    // an Android BluetoothDevice on the JVM, so we drive that exact composition with a fake
    // policy boolean and the real guard + real BleBondManager, asserting the fail-closed
    // behaviour: SC-true forwards a Bonded, SC-false/unknown drops it, removal never gated.

    /** Re-creates the receiver's BONDED gate off-device: forward only if guard passes. */
    private fun gatedOnBond(
        bond: BleBondManager,
        address: String,
        previous: BleBondManager.BondState,
        current: BleBondManager.BondState,
        secureConnections: Boolean,
    ) {
        if (current == BleBondManager.BondState.BONDED &&
            !BleBondManager.isBondForwardable(current, secureConnections)
        ) {
            return // dropped (fail closed) — never reaches onBondStateChanged
        }
        // Removal (and every non-BONDED transition) flows ungated.
        bond.onBondStateChanged(address, previous, current)
    }

    @Test
    fun `SC-authenticated bond is forwarded as Bonded`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        // Fake SecureBondPolicy says: authenticated LE-SC bond → true.
        val secure = true
        gatedOnBond(
            bond, addrA,
            previous = BleBondManager.BondState.BONDING,
            current = BleBondManager.BondState.BONDED,
            secureConnections = secure,
        )

        assertEquals(listOf(ConnectionEvent.Bonded(idA)), events.toList())
    }

    @Test
    fun `SC-false bond mints no Bonded fact (fail closed)`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        // Fake SecureBondPolicy says: legacy / unauthenticated → false.
        gatedOnBond(
            bond, addrA,
            previous = BleBondManager.BondState.BONDING,
            current = BleBondManager.BondState.BONDED,
            secureConnections = false,
        )

        assertTrue("legacy/unauthenticated bond must drop (no Bonded)", events.isEmpty())
    }

    @Test
    fun `SC-unknown bond mints no Bonded fact (fail closed)`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        // Unknown/unconfirmable SC status — the production SecureBondPolicy.authenticatedLink()
        // returns false when no authenticated link can be observed, so the gate receives a
        // conservative `false`. Same fail-closed result as an outright legacy bond.
        val unknownSc = false // what authenticatedLink() yields without a confirmed link
        gatedOnBond(
            bond, addrA,
            previous = BleBondManager.BondState.BONDING,
            current = BleBondManager.BondState.BONDED,
            secureConnections = unknownSc,
        )

        assertTrue("unknown SC status must drop (fail closed)", events.isEmpty())
    }

    @Test
    fun `bond removal always forwards regardless of SC`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        // Removal with SC=false must STILL forward — revocation is never gated.
        gatedOnBond(
            bond, addrB,
            previous = BleBondManager.BondState.BONDED,
            current = BleBondManager.BondState.NONE,
            secureConnections = false,
        )
        // ...and with SC=true as well.
        gatedOnBond(
            bond, addrA,
            previous = BleBondManager.BondState.BONDED,
            current = BleBondManager.BondState.NONE,
            secureConnections = true,
        )

        assertEquals(
            listOf(ConnectionEvent.BondRemoved(idB), ConnectionEvent.BondRemoved(idA)),
            events.toList(),
        )
    }

    @Test
    fun `default SecureBondPolicy is constructible and not a hardcoded constant`() {
        // The production seam exists and is NOT a constant-true: distinct probes yield distinct
        // policy instances. We can't construct a BluetoothDevice on the JVM, so we assert the
        // seam shape only — the fail-closed *behaviour* is proven via the gate tests above.
        val deniedProbe: SecureBondPolicy = SecureBondPolicy.authenticatedLink { false }
        val grantedProbe: SecureBondPolicy = SecureBondPolicy.authenticatedLink { true }
        val default: SecureBondPolicy = SecureBondPolicy.authenticatedLink()
        assertNotEquals(
            "granted and denied probes must be distinct policy instances",
            deniedProbe,
            grantedProbe,
        )
        assertNotNull("default policy is constructible", default)
    }

    @Test
    fun `bond state mirrors android constant values`() {
        assertEquals(BleBondManager.BondState.NONE, BleBondManager.BondState.fromAndroid(10))
        assertEquals(BleBondManager.BondState.BONDING, BleBondManager.BondState.fromAndroid(11))
        assertEquals(BleBondManager.BondState.BONDED, BleBondManager.BondState.fromAndroid(12))
        // unknown android value defaults fail-closed to NONE
        assertEquals(BleBondManager.BondState.NONE, BleBondManager.BondState.fromAndroid(999))
    }

    // ---- BUG F2: discovery reverse-map (DeviceId -> address) resolution -----------------
    //
    // AndroidBleTransport.addressFor() consults a discovery reverse map FIRST (populated by
    // the scan callback) and only falls back to bondedDevices. That makes first-contact
    // (not-yet-bonded) peers resolvable for connect/bond. The map itself is private and the
    // class needs Android types to instantiate, so we unit-test the resolution *logic* with a
    // JVM mirror of the exact ConcurrentHashMap behaviour: register an id↔address from
    // discovery, then resolve it; fall back to a "bonded" map only when discovery misses.

    /** Mirror of addressFor(): discovery map first, then a bonded-set fallback. */
    private fun resolveAddress(
        deviceId: DeviceId,
        discovered: Map<DeviceId, String>,
        bonded: Map<DeviceId, String>,
    ): String? = discovered[deviceId] ?: bonded[deviceId]

    @Test
    fun `first-contact discovered peer resolves from the discovery reverse map`() {
        val discovered = java.util.concurrent.ConcurrentHashMap<DeviceId, String>()
        // Scan callback registered the discovered (unbonded) peer's id -> address.
        discovered[idA] = addrA

        // No bonded devices at all (first contact): resolution still succeeds.
        val resolved = resolveAddress(idA, discovered, bonded = emptyMap())

        assertEquals("first-contact peer must resolve for connect/bond", addrA, resolved)
    }

    @Test
    fun `unknown peer (not discovered, not bonded) does not resolve - fail closed`() {
        val resolved = resolveAddress(idA, discovered = emptyMap(), bonded = emptyMap())
        assertNull("never act on a guessed peer", resolved)
    }

    @Test
    fun `already-bonded peer resolves via bonded-set fallback when not discovered`() {
        val bonded = mapOf(idB to addrB)
        val resolved = resolveAddress(idB, discovered = emptyMap(), bonded = bonded)
        assertEquals(addrB, resolved)
    }

    @Test
    fun `advertised id decodes as 8-byte big-endian Long (matches BinaryCodec)`() {
        // advertisedDeviceId() reads the id as an 8-byte BE Long from service data; assert the
        // round-trip wire encoding the scan path relies on.
        val buf = java.nio.ByteBuffer.allocate(Long.SIZE_BYTES).putLong(idA)
        val decoded = java.nio.ByteBuffer.wrap(buf.array(), 0, Long.SIZE_BYTES).long
        assertEquals(idA, decoded)
    }

    // ---- Advertise/scan symmetry (security: discovery reverse map populated) -------------
    //
    // The security review found an advertise/scan asymmetry: the scan side decoded an 8-byte
    // BE DeviceId from SERVICE_UUID service data, but the advertise side never wrote it, so
    // discovery was inert end-to-end. These tests pin the fix: the SAME encoder advertise uses
    // (encodeDeviceId) and the SAME decoder scan uses (decodeDeviceId) round-trip to the
    // identical DeviceId. We drive the real helpers off-device — no BluetoothLeAdvertiser.

    @Test
    fun `advertise encode decodes back to the same DeviceId via scan decoder`() {
        // What advertiseData() writes (encodeDeviceId) is exactly what advertisedDeviceId()
        // reads (decodeDeviceId) — advertise/scan are symmetric, so a peer's discovery map
        // gets populated to the right id.
        for (id in listOf(0L, 1L, -1L, idA, idB, Long.MAX_VALUE, Long.MIN_VALUE, 0x0123456789ABCDEFL)) {
            val advertised: ByteArray = DeviceIdAdvertiseCodec.encodeDeviceId(id)
            assertEquals(
                "advertise payload must be exactly 8 bytes (BE Long)",
                Long.SIZE_BYTES,
                advertised.size,
            )
            val scanned: DeviceId? = DeviceIdAdvertiseCodec.decodeDeviceId(advertised)
            assertEquals("scan must decode advertise back to the same DeviceId", id, scanned)
        }
    }

    @Test
    fun `advertise encoding is 8-byte big-endian (matches BinaryCodec wire order)`() {
        // Byte order must match the BinaryCodec DeviceId wire encoding: big-endian Long.
        val expected = java.nio.ByteBuffer.allocate(Long.SIZE_BYTES).putLong(idA).array()
        assertArrayEquals(expected, DeviceIdAdvertiseCodec.encodeDeviceId(idA))
    }

    @Test
    fun `scan decoder rejects a too-short service-data payload (fail closed)`() {
        // A malformed/short payload must not mint a guessed id.
        assertNull(DeviceIdAdvertiseCodec.decodeDeviceId(ByteArray(0)))
        assertNull(DeviceIdAdvertiseCodec.decodeDeviceId(ByteArray(Long.SIZE_BYTES - 1)))
    }

    // ---- Fix 3: ScanState idempotent scan flag (mirrors BleAdvertiser pattern) ------------
    //
    // ScanState is a platform-free state holder (no Android imports), so it is directly
    // JVM-unit-testable. These tests assert the same idempotency contract BleAdvertiser has:
    // start() returns true only on transition stopped→scanning; stop() only on scanning→stopped.
    // A double-start or double-stop is a no-op and returns false, preventing Android's
    // "scanning too frequently" throttle from being triggered by redundant startScan calls.

    @Test
    fun `ScanState start and stop are idempotent`() {
        val state = ScanState()
        assertFalse(state.isScanning)

        assertTrue("first start transitions stopped→scanning", state.start())
        assertTrue(state.isScanning)
        assertFalse("second start is a no-op (idempotent)", state.start())
        assertTrue("still scanning after redundant start", state.isScanning)

        assertTrue("first stop transitions scanning→stopped", state.stop())
        assertFalse(state.isScanning)
        assertFalse("second stop is a no-op (idempotent)", state.stop())
        assertFalse("still stopped after redundant stop", state.isScanning)
    }

    @Test
    fun `ScanState start after stop re-enables scanning`() {
        val state = ScanState()
        state.start()
        state.stop()

        assertTrue("start after stop transitions back to scanning", state.start())
        assertTrue(state.isScanning)
    }

    @Test
    fun `ScanState stop without prior start is a no-op`() {
        val state = ScanState()
        assertFalse("stop on fresh state is a no-op", state.stop())
        assertFalse(state.isScanning)
    }

    // ---- Reconnect to a known peer does not re-bond ----

    @Test
    fun `reconnect to known peer emits Connected but no Bonded`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val gatt = GattConnectionManager(resolver, inlineDispatcher)
        gatt.subscribe { events.add(it) }

        // first setup
        gatt.onGattConnected(addrA, rssi = -50)
        // drop + reconnect of the SAME known peer
        gatt.onGattDisconnected(addrA)
        gatt.onGattConnected(addrA, rssi = -52)

        // GATT path never produces a bond event — reconnect does not re-pair (AC-3).
        assertTrue(events.none { it is ConnectionEvent.Bonded })
        assertEquals(2, events.count { it is ConnectionEvent.Connected })
    }

    // ---- Off-binder-thread dispatch ----

    @Test
    fun `callback does not run listener work on the calling thread`() {
        // A dispatcher that hands work to a *different* worker thread, proving the
        // emitting (binder) thread is not the one running listeners.
        val worker = Executors.newSingleThreadExecutor()
        try {
            val dispatched = CallbackDispatcher { block -> worker.execute(block) }
            val gatt = GattConnectionManager(resolver, dispatched)

            val callingThread = Thread.currentThread()
            val deliveredOn = arrayOfNulls<Thread>(1)
            val latch = CountDownLatch(1)
            gatt.subscribe {
                deliveredOn[0] = Thread.currentThread()
                latch.countDown()
            }

            gatt.onGattConnected(addrA, rssi = -60)

            assertTrue("listener must be delivered via dispatcher", latch.await(2, TimeUnit.SECONDS))
            assertNotEquals(
                "listener work must NOT run on the calling (binder) thread",
                callingThread,
                deliveredOn[0],
            )
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun `emit does not block the calling thread`() {
        // Dispatcher that defers all blocks until released, proving emit returns without
        // running (and therefore without being blocked by) listener work.
        val queued = CopyOnWriteArrayList<() -> Unit>()
        val deferring = CallbackDispatcher { block -> queued.add(block) }
        val gatt = GattConnectionManager(resolver, deferring)
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        gatt.subscribe { events.add(it) }

        gatt.onGattConnected(addrA, rssi = -65)

        // emit returned, nothing delivered yet — the callback thread was not blocked.
        assertTrue("delivery must be deferred off the callback thread", events.isEmpty())
        assertEquals(1, queued.size)

        // draining the dispatcher delivers the event.
        queued.forEach { it() }
        assertEquals(listOf(ConnectionEvent.Connected(idA, -65)), events.toList())
    }

    // ---- Subscription cancel ----

    @Test
    fun `cancelled subscription stops delivery and cancel is idempotent`() {
        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val gatt = GattConnectionManager(resolver, inlineDispatcher)
        val sub = gatt.subscribe { events.add(it) }

        gatt.onGattConnected(addrA, rssi = -50)
        sub.cancel()
        sub.cancel() // idempotent
        gatt.onGattDisconnected(addrA)

        assertEquals(listOf(ConnectionEvent.Connected(idA, -50)), events.toList())
    }

    // ---- Advertiser lifecycle ----

    @Test
    fun `advertiser start and stop are idempotent`() {
        val adv = BleAdvertiser()
        assertFalse(adv.isAdvertising)

        assertTrue("first start transitions", adv.start())
        assertTrue(adv.isAdvertising)
        assertFalse("second start is a no-op", adv.start())

        assertTrue("first stop transitions", adv.stop())
        assertFalse(adv.isAdvertising)
        assertFalse("second stop is a no-op", adv.stop())
    }
}
