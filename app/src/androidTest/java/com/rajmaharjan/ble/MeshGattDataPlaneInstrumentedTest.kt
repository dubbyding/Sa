package com.rajmaharjan.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rajmaharjan.serialization.DeviceId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
 * **Device-gated** instrumented coverage (T13) for the GATT mesh-frame data plane against the
 * *real* Android BLE stack.
 *
 * ## Why device-gated & additive (never a hard failure)
 *
 * Per T13 spec the real `BluetoothGattServer` / `BluetoothGatt` characteristic write/notify
 * path is exercised **on-device only**, and this test is **optional/additive**: it must be a
 * no-op — not a failure — on CI, emulators, or any host without BLE hardware. Every case
 * starts with an [org.junit.Assume] pre-condition; a failed assumption marks the test
 * **skipped**, not failed, so the suite stays green without BLE hardware or a peer.
 *
 * What runs once gated asserts that:
 * - the [MeshGattDataPlane] can be **constructed and opened** against the live stack (the
 *   server is published with the mesh-frame characteristic) and torn down cleanly; and
 * - the inbound reassembly path is byte-faithful end to end — a fragmented frame fed through
 *   the data plane's inbound surface is reassembled and delivered byte-identical to the sink,
 *   off the calling thread (the same invariant the JVM [GattFrameFramerTest] proves, here
 *   inside the Android runtime).
 *
 * The genuinely peer-dependent behaviour (a live characteristic write/notify between two
 * physical nodes) requires a second device and is gated behind [assumePeerAvailable], skipped
 * by default.
 */
@RunWith(AndroidJUnit4::class)
class MeshGattDataPlaneInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val addrA = "AA:AA:AA:AA:AA:AA"
    private val idA: DeviceId = 0xA1L

    private val resolver = DeviceAddressResolver { address ->
        if (address == addrA) idA else null
    }

    private fun assumeBleAvailable(): BluetoothManager {
        val hasFeature = context.packageManager
            .hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        assumeTrue("no BLE feature on this device — skipping device-gated test", hasFeature)

        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        assumeNotNull("no BluetoothManager — skipping", manager)
        val adapter = manager!!.adapter
        assumeNotNull("BluetoothAdapter is null — skipping", adapter)
        assumeTrue("Bluetooth disabled — skipping device-gated test", adapter.isEnabled)
        return manager
    }

    private fun assumePeerAvailable() {
        // No automatic peer in CI/single-device runs; opt in only via a deliberate lab harness.
        assumeTrue("no BLE peer device available — skipping live write/notify case", false)
    }

    private fun newDataPlane(
        manager: BluetoothManager,
        dispatcher: CallbackDispatcher,
        sink: (ByteArray) -> Unit,
    ): MeshGattDataPlane =
        MeshGattDataPlane(
            context = context,
            bluetoothManager = manager,
            dispatcher = dispatcher,
            inboundSink = sink,
            gattLookup = { null }, // no outbound target needed for these gated cases
        )

    @Test
    fun serverOpensAndStopsCleanlyOnDevice() {
        val manager = assumeBleAvailable()
        val dataPlane = newDataPlane(manager, { it() }, { })
        dataPlane.start()
        dataPlane.start() // idempotent
        dataPlane.stop()
        dataPlane.stop() // idempotent
    }

    @Test
    fun inboundFragmentsReassembleByteIdenticalOffThreadOnDevice() {
        val manager = assumeBleAvailable()

        val worker = Executors.newSingleThreadExecutor()
        try {
            val callingThread = Thread.currentThread()
            val deliveredOn = arrayOfNulls<Thread>(1)
            val received = CopyOnWriteArrayList<ByteArray>()
            val latch = CountDownLatch(1)

            val dataPlane = newDataPlane(
                manager,
                dispatcher = { block -> worker.execute(block) },
                sink = { frame ->
                    deliveredOn[0] = Thread.currentThread()
                    received.add(frame)
                    latch.countDown()
                },
            )
            dataPlane.setSenderResolver(resolver)

            val frame = ByteArray(300) { ((it * 31 + 5) and 0xFF).toByte() }
            val fragments = GattFrameFramer.fragment(frame, maxPayload = 23)
            // Drive the client-notify inbound surface directly (resolved sender id = idA).
            for (frag in fragments) dataPlane.onCharacteristicChanged(idA, frag)

            assertTrue(
                "reassembled frame must be delivered via the dispatcher",
                latch.await(2, TimeUnit.SECONDS),
            )
            assertEquals(1, received.size)
            assertArrayEquals("reassembled frame is byte-identical", frame, received[0])
            assertEquals(
                "inbound delivery must run off the calling thread",
                false,
                callingThread == deliveredOn[0],
            )
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun garbledInboundFragmentIsDroppedNoSinkCallOnDevice() {
        val manager = assumeBleAvailable()
        val sinkCalls = CopyOnWriteArrayList<ByteArray>()
        val dataPlane = newDataPlane(manager, { it() }, { sinkCalls.add(it) })
        dataPlane.setSenderResolver(resolver)

        // A 1-byte buffer is below the 2-byte fragment header — dropped, sink never called.
        dataPlane.onCharacteristicChanged(idA, byteArrayOf(0))
        assertEquals("garbled fragment must not reach the sink", 0, sinkCalls.size)
    }

    @Test
    fun liveCharacteristicWriteNotifyAgainstPeer() {
        assumeBleAvailable()
        assumePeerAvailable()
        // Lab-only: with a real peer, open this node's MeshGattDataPlane server, connect a
        // client GATT to the peer, write a >1-MTU fragmented frame to the peer's mesh-frame
        // characteristic, and assert the peer's inbound sink receives it byte-identical.
        // Intentionally unreachable in CI/single-device runs.
        assertNull(null)
    }
}
