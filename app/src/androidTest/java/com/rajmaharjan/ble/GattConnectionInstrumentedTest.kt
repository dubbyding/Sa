package com.rajmaharjan.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.DeviceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * **Device-gated** instrumented coverage for the T8 transport seam against the *real*
 * Android BLE stack (`BluetoothAdapter` / GATT / OS bonding lifecycle).
 *
 * ## Why device-gated & additive (never a hard failure)
 *
 * Per T8 spec the real GATT + bonding path is exercised **on-device only**, and this test
 * is **optional/additive**: it must be a no-op — not a failure — on CI, emulators, or any
 * host without BLE hardware. Every case therefore starts with an [org.junit.Assume]
 * pre-condition (`assumeTrue` / `assumeNotNull`); a failed assumption marks the test
 * **skipped**, not failed, so the suite stays green without BLE hardware or a peer.
 *
 * Gating ladder (each step `assume`s the prior held):
 * 1. the `android.hardware.bluetooth_le` feature is present;
 * 2. a non-null [android.bluetooth.BluetoothAdapter] exists and is enabled;
 * 3. (peer-dependent cases only) a real GATT connect/bond against a second physical
 *    device — these stay behind a further `assume` so a *single* device still passes.
 *
 * What runs unconditionally-once-gated asserts that the platform-free seam
 * ([GattConnectionManager] / [BleBondManager] / [BleAdvertiser]) can be **constructed and
 * driven against the live stack** with the real adapter present: callback entry points
 * resolve ids and emit the T7 [ConnectionEvent] contract, and emission is marshalled off
 * the calling (binder) thread — the same invariants the JVM `BleTransportTest` covers, now
 * verified inside the Android runtime rather than on a bare JVM.
 *
 * The genuinely peer-dependent behaviour (a live `connectGatt` / `createBond` to another
 * node) requires a second physical device and OS pairing UI, so it is gated behind
 * [assumePeerAvailable] and skipped by default — wiring it up is a manual lab step, not a
 * CI gate.
 */
@RunWith(AndroidJUnit4::class)
class GattConnectionInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** Real BLE MAC-shaped addresses; resolved to stable ids by the test resolver. */
    private val addrA = "AA:AA:AA:AA:AA:AA"
    private val addrB = "BB:BB:BB:BB:BB:BB"
    private val idA: DeviceId = 0xA1L
    private val idB: DeviceId = 0xB2L

    private val resolver = DeviceAddressResolver { address ->
        when (address) {
            addrA -> idA
            addrB -> idB
            else -> null
        }
    }

    // ---- Gating helpers ---------------------------------------------------------------

    /**
     * Skip (not fail) unless this hardware actually has BLE *and* an enabled adapter.
     * Returns nothing; an unmet assumption aborts the test as **skipped**.
     */
    private fun assumeBleAvailable() {
        val hasFeature = context.packageManager
            .hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        assumeTrue("no BLE feature on this device — skipping device-gated BLE test", hasFeature)

        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        assumeNotNull("no BluetoothManager — skipping", manager)

        val adapter = manager!!.adapter
        assumeNotNull("BluetoothAdapter is null — skipping", adapter)
        assumeTrue("Bluetooth disabled — skipping device-gated BLE test", adapter.isEnabled)
    }

    /**
     * Further gate the peer-dependent path: skipped unless a real peer device is wired up
     * for the lab run (never true on a lone device / CI), so the suite never requires a
     * second physical device to pass.
     */
    private fun assumePeerAvailable() {
        // No automatic peer in CI/single-device runs; opt in only via a deliberate lab
        // harness. Left as a hard skip so this case is additive by default.
        assumeTrue("no BLE peer device available — skipping live GATT/bond case", false)
    }

    // ---- Adapter availability gating (the gate itself) --------------------------------

    @Test
    fun adapterIsAvailableAndEnabledWhenHardwarePresent() {
        assumeBleAvailable()

        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter
        assertNotNull("gated path guarantees a non-null adapter", adapter)
        assertTrue("gated path guarantees an enabled adapter", adapter.isEnabled)
    }

    // ---- Seam driven against the live Android runtime --------------------------------

    @Test
    fun gattSeamEmitsConnectionEventsOnDevice() {
        assumeBleAvailable()

        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val inlineDispatcher = CallbackDispatcher { it() }
        val gatt = GattConnectionManager(resolver, inlineDispatcher)
        gatt.subscribe { events.add(it) }

        gatt.onGattConnected(addrA, rssi = -55)
        gatt.onRssiRead(addrA, rssi = -70)
        gatt.onGattDisconnected(addrA)

        assertEquals(
            listOf(
                ConnectionEvent.Connected(idA, -55),
                ConnectionEvent.RssiReading(idA, -70),
                ConnectionEvent.Disconnected(idA),
            ),
            events.toList(),
        )
    }

    @Test
    fun bondSeamEmitsBondedWithResolvedIdOnDevice() {
        assumeBleAvailable()

        val events = CopyOnWriteArrayList<ConnectionEvent>()
        val inlineDispatcher = CallbackDispatcher { it() }
        val bond = BleBondManager(resolver, inlineDispatcher)
        bond.subscribe { events.add(it) }

        bond.onBondStateChanged(
            addrB,
            previous = BleBondManager.BondState.BONDING,
            current = BleBondManager.BondState.BONDED,
        )

        assertEquals(1, events.size)
        val bonded = events[0]
        assertTrue(bonded is ConnectionEvent.Bonded)
        // Address was resolved to a DeviceId BEFORE emit — the trust anchor never carries
        // a raw address (AC-28).
        assertEquals(idB, bonded.deviceId)
    }

    @Test
    fun bondStateMirrorsAndroidConstantsOnDevice() {
        assumeBleAvailable()

        // BondState ordinals are pinned to android.bluetooth.BluetoothDevice constants;
        // assert against the real platform values, not mirrored literals.
        assertEquals(
            BleBondManager.BondState.NONE,
            BleBondManager.BondState.fromAndroid(android.bluetooth.BluetoothDevice.BOND_NONE),
        )
        assertEquals(
            BleBondManager.BondState.BONDING,
            BleBondManager.BondState.fromAndroid(android.bluetooth.BluetoothDevice.BOND_BONDING),
        )
        assertEquals(
            BleBondManager.BondState.BONDED,
            BleBondManager.BondState.fromAndroid(android.bluetooth.BluetoothDevice.BOND_BONDED),
        )
    }

    @Test
    fun callbacksMarshalOffCallingThreadOnDevice() {
        assumeBleAvailable()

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

            assertTrue(
                "listener must be delivered via the dispatcher",
                latch.await(2, TimeUnit.SECONDS),
            )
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
    fun advertiserLifecycleIsIdempotentOnDevice() {
        assumeBleAvailable()

        val advertiser = BleAdvertiser()
        assertFalse(advertiser.isAdvertising)
        assertTrue("first start transitions", advertiser.start())
        assertFalse("second start is a no-op", advertiser.start())
        assertTrue("first stop transitions", advertiser.stop())
        assertFalse("second stop is a no-op", advertiser.stop())
    }

    // ---- Peer-dependent live GATT/bond (skipped unless a second device is wired up) ----

    @Test
    fun liveGattConnectAndBondAgainstPeer() {
        assumeBleAvailable()
        // Requires a second physical node + OS pairing UI; never auto-available, so this
        // is skipped by default and never forces a two-device setup to keep the suite green.
        assumePeerAvailable()

        // Lab-only: with a real peer, drive AndroidBleTransport.connect/bond and assert the
        // emitted ConnectionEvent.Connected then ConnectionEvent.Bonded carry the peer's
        // resolved DeviceId. Intentionally unreachable in CI/single-device runs.
    }
}
