package com.rajmaharjan.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import com.rajmaharjan.MeshNode
import com.rajmaharjan.serialization.DeviceId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The **GATT mesh-frame data plane** (T13, PLAN §15 D7/D8) — the production path that carries
 * serialized mesh frames over BLE, bridged to the two `MeshNode` seams. It is **dumb bytes
 * only**: it moves serialized frames between peers and never verifies, decides, or installs
 * anything. **All trust gates stay in [MeshNode]** (signature verify, channel play/relay, the
 * bonded + `deviceId == H(publicKey)` install gate). This component cannot bypass them — it
 * has no access to keys, the channel decider, or the pairing authority; its inbound side hands
 * raw bytes to [MeshNode.onInbound] and its outbound side sends whatever bytes [MeshNode]'s
 * [MeshNode.PacketLink] gives it.
 *
 * ## Relationship to the FROZEN T8 transport
 *
 * The FROZEN [AndroidBleTransport] carries only connection-lifecycle + bonding and exposes no
 * data path; it is **not edited**. This component reuses the same advertised [SERVICE_UUID]
 * and adds **one** mesh-frame characteristic ([MESH_FRAME_CHARACTERISTIC_UUID]) under it. The
 * client side resolves a `nextHop` `DeviceId` to its open [BluetoothGatt] handle via an
 * **injected lookup** ([gattLookup]) — the open handles live in the transport's connection
 * map, which this component reads through the seam rather than by editing the transport.
 *
 * ## Characteristic
 *
 * - **UUID** [MESH_FRAME_CHARACTERISTIC_UUID] (`0000fe2d-…`), a sibling of [SERVICE_UUID].
 * - **WRITE / WRITE_NO_RESPONSE** — a client writes a (fragment of a) frame to a peer's server.
 * - **NOTIFY** (+ CCCD [CCCD_UUID] `00002902-…`) — a server pushes a (fragment of a) frame to
 *   subscribed clients.
 *
 * ## Inbound (server + client-notify) → [MeshNode.onInbound]
 *
 * Both inbound surfaces — `onCharacteristicWriteRequest` on the [BluetoothGattServer] and
 * `onCharacteristicChanged` on a client [BluetoothGatt] — feed bytes through a
 * [GattFrameFramer.Reassembler] keyed by sender, and call the injected [inboundSink] (wired to
 * [MeshNode.onInbound] by T14) with the **byte-identical reassembled original frame**. The
 * fragment header is a transport envelope, stripped before the sink (NO wire-model change).
 *
 * ## Outbound: [GattDataPlaneLink] (a [MeshNode.PacketLink])
 *
 * [link] is the [MeshNode.PacketLink] the orchestrator sends through. It resolves `nextHop` →
 * open [BluetoothGatt] via [gattLookup], fragments the frame with [GattFrameFramer] when it
 * exceeds the negotiated payload, and `writeCharacteristic`s each fragment.
 *
 * ## MTU & fragmentation (NO FROZEN change)
 *
 * A larger MTU is requested on a freshly-connected client handle ([onClientConnected] →
 * [BluetoothGatt.requestMtu]); the negotiated value updates the per-handle payload budget
 * ([onMtuChanged]). A frame that fits the budget is one write/notification; otherwise it is
 * split behind the transport-layer fragment header held entirely in [GattFrameFramer] and
 * reassembled on the far side. The wire models `BinaryCodec` produces are never modified.
 *
 * ## Threading (HIGH risk — binder callbacks)
 *
 * [BluetoothGattServerCallback] and [BluetoothGattCallback] methods arrive on **binder
 * threads** and MUST NOT be blocked. Every inbound delivery to [inboundSink] (and the
 * reassembly work feeding it) is marshalled off the binder thread through the injected
 * [CallbackDispatcher] — there is **no `GlobalScope` and no hardcoded `Dispatchers`**. The
 * server/client callbacks themselves do only minimal, non-blocking work before handing off.
 *
 * @param context lifecycle-scoped context (the owning foreground service) used to open the
 *   [BluetoothGattServer].
 * @param bluetoothManager system [BluetoothManager] used to open the GATT server.
 * @param dispatcher off-binder-thread marshalling seam (shared with the rest of `ble`); never
 *   `GlobalScope`, never a hardcoded `Dispatchers`.
 * @param inboundSink receives each reassembled, byte-identical frame. Wired to
 *   [MeshNode.onInbound] by T14. The data plane performs no verify/channel/install before it.
 * @param gattLookup resolves a `nextHop` [DeviceId] to its open [BluetoothGatt] handle from
 *   the transport's connection map. Injected so the FROZEN [AndroidBleTransport] is not edited.
 * @param limits bounded-reassembly caps (DoS guard) applied to both inbound reassemblers.
 * @param onDrop observability sink for dropped inbound fragments (carries the sender id + a
 *   typed reason; never frame payload). Default no-op; T14 supplies a logging sink.
 * @param defaultPayload the conservative per-write payload budget used until an MTU is
 *   negotiated (default ATT MTU 23 → 20 usable payload bytes, minus the ATT write header).
 */
@SuppressLint("MissingPermission")
class MeshGattDataPlane(
    private val context: Context,
    private val bluetoothManager: BluetoothManager,
    private val dispatcher: CallbackDispatcher,
    private val inboundSink: (frame: ByteArray) -> Unit,
    private val gattLookup: (DeviceId) -> BluetoothGatt?,
    private val limits: GattFrameFramer.Limits = GattFrameFramer.Limits(),
    private val onDrop: (sender: DeviceId, reason: GattFrameFramer.DropReason) -> Unit =
        { _, _ -> },
    private val defaultPayload: Int = DEFAULT_PAYLOAD,
) {

    /** Open GATT server; non-null between [start] and [stop]. */
    @Volatile
    private var server: BluetoothGattServer? = null

    /** The single mesh-frame characteristic (NOTIFY source for server pushes). */
    @Volatile
    private var meshCharacteristic: BluetoothGattCharacteristic? = null

    /**
     * Lifecycle gate guarding inbound work marshalled off the binder thread against the
     * stop()/start() race. See [InboundLifecycleGate].
     */
    private val gate = InboundLifecycleGate()

    /** `true` between [start] and [stop]; guards lifecycle idempotency. */
    private val started: Boolean
        get() = gate.isOpen

    /** Per-handle negotiated usable payload budget (bytes), keyed by GATT handle identity. */
    private val payloadBudgets = ConcurrentHashMap<BluetoothGatt, Int>()

    /**
     * Map of [DeviceId] → [BluetoothDevice] for remote clients that have written CCCD 0x0001
     * (notifications enabled) for the mesh-frame characteristic. Only these devices receive
     * server→client notifications via [notifyCharacteristicChanged]. Updated on
     * [onDescriptorWriteRequest] (CCCD write) and cleared on [stop].
     *
     * Keyed by [DeviceId] (a stable Long) rather than [BluetoothDevice] so the outbound
     * [link] can look up by `nextHop` (a [DeviceId]) directly — avoiding the previous bug
     * where `nextHop.toString()` (decimal) was compared against a MAC-address string and
     * always returned null. Thread-safe: [ConcurrentHashMap] because [serverCallback] binder
     * threads write into it while [link]/[stop] may read/clear from caller threads.
     */
    private val notifySubscriberMap = ConcurrentHashMap<DeviceId, BluetoothDevice>()

    /**
     * Inbound reassembler for writes arriving at the **server** (clients → us). Keyed by the
     * resolved sender [DeviceId]. Touched only on the dispatcher worker (see [deliverInbound]).
     */
    private val serverReassembler =
        GattFrameFramer.Reassembler<DeviceId>(limits, onDrop)

    /**
     * Inbound reassembler for notifications arriving at our **client** handles (peer servers →
     * us). Keyed by the resolved sender [DeviceId]. Touched only on the dispatcher worker.
     */
    private val clientReassembler =
        GattFrameFramer.Reassembler<DeviceId>(limits, onDrop)

    /**
     * Address→id resolution for inbound server-side senders. The server callback gives a
     * [BluetoothDevice] (raw address); we resolve it to a stable [DeviceId] for per-sender
     * reassembly keying. Defaults to a never-resolving resolver (fail-closed) until wiring
     * supplies the shared transport resolver via [setSenderResolver].
     */
    @Volatile
    private var senderResolver: DeviceAddressResolver = DeviceAddressResolver { null }

    /**
     * Supply the address→[DeviceId] resolver (shared with the transport) so inbound server
     * writes can be keyed per sender. Optional; until set, every server-side write is dropped
     * (its sender cannot be resolved). An unresolved address is always dropped (fail-closed:
     * never mis-attribute a frame to a guessed peer).
     */
    fun setSenderResolver(resolver: DeviceAddressResolver) {
        senderResolver = resolver
    }

    // ---- Lifecycle -------------------------------------------------------------------

    /**
     * Open the [BluetoothGattServer] and publish the mesh-frame service + characteristic.
     * Call from the owning service's start. Idempotent.
     */
    fun start() {
        if (started) return
        val gattServer = bluetoothManager.openGattServer(context, serverCallback) ?: return
        val characteristic = BluetoothGattCharacteristic(
            MESH_FRAME_CHARACTERISTIC_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )
        characteristic.addDescriptor(
            BluetoothGattDescriptor(
                CCCD_UUID,
                BluetoothGattDescriptor.PERMISSION_READ or
                    BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )
        val service = BluetoothGattService(
            MESH_SERVICE_UUID,
            BluetoothGattService.SERVICE_TYPE_PRIMARY,
        )
        service.addCharacteristic(characteristic)
        gattServer.addService(service)
        meshCharacteristic = characteristic
        server = gattServer
        gate.open()
    }

    /**
     * Close the GATT server and clear in-flight state — the negotiated MTU budgets **and** both
     * inbound reassemblers' partial assemblies — so nothing leaks past the lifecycle. Call from
     * the owning service's stop. Idempotent.
     */
    fun stop() {
        if (!started) return
        // Close the gate: bumps the generation so any inbound work queued before this stop
        // runs with a stale generation and is dropped at the dispatcher worker (deliverInbound).
        gate.close()
        runCatching { server?.close() }
        server = null
        meshCharacteristic = null
        // Fix 3: clear all per-handle budgets on stop so nothing leaks across lifecycle.
        payloadBudgets.clear()
        // Clear the notify subscriber map so stale device references don't outlive the server.
        notifySubscriberMap.clear()
        // Drop any in-flight partial reassemblies so nothing leaks across stop/start
        // (observably emits CLEARED drops via the shared onDrop sink).
        serverReassembler.clear()
        clientReassembler.clear()
    }

    // ---- Client-side connect / MTU hooks (driven by wiring, not by editing the transport) ----

    /**
     * Notify the data plane that a client [BluetoothGatt] handle connected, so it can request
     * a larger MTU. Call from the wiring after a successful connect. No-op if the request
     * cannot be issued; the conservative [defaultPayload] budget remains in effect until an
     * MTU is negotiated.
     */
    fun onClientConnected(gatt: BluetoothGatt) {
        payloadBudgets[gatt] = defaultPayload
        runCatching { gatt.requestMtu(PREFERRED_MTU) }
    }

    /**
     * Record a negotiated MTU for [gatt]. The usable payload budget becomes
     * `mtu - ATT_WRITE_OVERHEAD` (clamped to at least [GattFrameFramer.HEADER_SIZE]+1 so at
     * least one frame byte fits per fragment). Call from the client `onMtuChanged` callback.
     */
    fun onMtuChanged(gatt: BluetoothGatt, mtu: Int) {
        val usable = (mtu - ATT_WRITE_OVERHEAD)
            .coerceAtLeast(GattFrameFramer.HEADER_SIZE + 1)
        payloadBudgets[gatt] = usable
    }

    /** Forget a disconnected client handle's MTU budget. Call from the client teardown. */
    fun onClientDisconnected(gatt: BluetoothGatt) {
        payloadBudgets.remove(gatt)
    }

    // ---- Outbound link (a MeshNode.PacketLink) ----------------------------------------

    /**
     * The [MeshNode.PacketLink] the orchestrator sends through. Resolves `nextHop` → open
     * [BluetoothGatt] (via [gattLookup]), fragments the frame to the handle's negotiated
     * payload budget, and writes each fragment to the peer's mesh-frame characteristic. A
     * `nextHop` with no open handle is a no-op (forward-fail is decided upstream in routing).
     *
     * Dumb bytes only: it sends exactly the frame [MeshNode] handed it, unmodified except for
     * the transport fragment envelope which the peer strips before its own `onInbound`.
     */
    val link: MeshNode.PacketLink = MeshNode.PacketLink { nextHop, frame ->
        // Client path: this node as GATT client writing to the peer's server characteristic.
        // The two paths (client-write vs server-notify) are mutually exclusive based on whether
        // a client handle exists — if gatt != null we MUST NOT fall through to the server path
        // even when service discovery is still pending (characteristic == null).
        val gatt = gattLookup(nextHop)
        if (gatt != null) {
            val characteristic = gatt
                .getService(MESH_SERVICE_UUID)
                ?.getCharacteristic(MESH_FRAME_CHARACTERISTIC_UUID)
            if (characteristic == null) {
                // Service discovery pending or failed — abort rather than falling through to the
                // server-notify path, which is wrong when a client handle already exists.
                Log.w(TAG, "client handle exists for $nextHop but characteristic not found — aborting send")
                return@PacketLink
            }
            val budget = payloadBudgets[gatt] ?: defaultPayload
            for (fragment in GattFrameFramer.fragment(frame, budget)) {
                writeFragment(gatt, characteristic, fragment)
            }
            return@PacketLink // delivered via client write; no additional server notify needed
        }
        // Server path: this node as GATT server notifying subscribed clients.
        // Used when the peer connected TO US and enabled CCCD, but we have no outbound client
        // handle for the nextHop (e.g. only the server-side connection exists for this peer).
        // Look up by DeviceId directly — avoids the previous bug where nextHop.toString()
        // produced a decimal string (e.g. "161") that could never match a MAC-address string.
        val targetDevice = notifySubscriberMap[nextHop]
        if (targetDevice == null) {
            Log.w(TAG, "notifyFragment: no subscriber found for nextHop=$nextHop — not broadcasting")
            return@PacketLink
        }
        for (fragment in GattFrameFramer.fragment(frame, defaultPayload)) {
            notifyFragment(targetDevice, fragment)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeFragment(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        fragment: ByteArray,
    ) {
        // Fix 2: check the writeCharacteristic result; log on failure so loss is observable.
        val ok: Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                fragment,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = fragment
            gatt.writeCharacteristic(characteristic)
        }
        if (!ok) {
            Log.w(TAG, "writeCharacteristic failed — fragment dropped (device=${gatt.device?.address})")
        }
    }

    /**
     * Push a server-originated fragment to a specific subscribed client via NOTIFY.
     * Called from the server→client outbound path when it is this node acting as a GATT
     * server (the peer opened a subscription via CCCD). Only [device] receives the
     * notification — never broadcasts to all subscribers.
     *
     * Platform note: [BluetoothGattServer.notifyCharacteristicChanged] is the standard
     * mechanism for server→client pushes on NOTIFY characteristics; it requires the client
     * to have written CCCD 0x0001 first (tracked in [notifySubscriberMap]).
     */
    @Suppress("DEPRECATION")
    private fun notifyFragment(device: BluetoothDevice, fragment: ByteArray) {
        val s = server ?: return
        val characteristic = meshCharacteristic ?: return
        val ok: Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            s.notifyCharacteristicChanged(device, characteristic, /* confirm= */ false, fragment)
                .let { it == BluetoothStatusCodes.SUCCESS }
        } else {
            characteristic.value = fragment
            s.notifyCharacteristicChanged(device, characteristic, /* confirm= */ false)
        }
        if (!ok) {
            Log.w(TAG, "notifyCharacteristicChanged failed — fragment dropped (device=${device.address})")
        }
    }

    /**
     * Route a client-side `onCharacteristicChanged` (peer server → us, NOTIFY) into the
     * inbound path. Call from the client [BluetoothGattCallback]; [senderId] is the resolved
     * peer id. Marshalled off the binder thread.
     */
    fun onCharacteristicChanged(senderId: DeviceId, value: ByteArray) {
        deliverInbound(clientReassembler, senderId, value)
    }

    // ---- GATT server callback (binder thread — minimal, non-blocking hand-off) ----------

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            // Fix 4: validate the characteristic UUID BEFORE sending the ACK so we return the
            // correct status code (GATT_SUCCESS for mesh-frame, GATT_REQUEST_NOT_SUPPORTED
            // for unknown). The response is still sent promptly (no blocking work before it).
            val knownCharacteristic = characteristic.uuid == MESH_FRAME_CHARACTERISTIC_UUID
            if (responseNeeded) {
                val status = if (knownCharacteristic) BluetoothGatt.GATT_SUCCESS
                    else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                runCatching {
                    server?.sendResponse(device, requestId, status, offset, null)
                }
            }
            if (!knownCharacteristic) return
            val bytes = value ?: return
            // Resolve sender id BEFORE handing off; an unresolved address is dropped
            // (fail-closed — never mis-attribute a frame to a guessed peer).
            val senderId = resolveSender(device) ?: return
            deliverInbound(serverReassembler, senderId, bytes)
        }

        /**
         * Fix 1 (HIGH): handle CCCD descriptor writes so clients can enable NOTIFY.
         *
         * The standard BLE NOTIFY subscription flow requires the client to write the CCCD
         * descriptor (UUID 0x2902) with value 0x0001 (notifications enabled) or 0x0000
         * (disabled). Without this override, the [BluetoothGattServer] does NOT send a GATT
         * response, causing the client's write to time out and the subscription to silently
         * fail — the NOTIFY path is dead.
         *
         * This handler:
         * 1. ACKs known CCCD descriptor writes with GATT_SUCCESS; unknown descriptor UUIDs
         *    receive GATT_REQUEST_NOT_SUPPORTED (non-blocking — no work done on the binder
         *    thread beyond flag setting and the response call).
         * 2. Stores the device in [notifySubscriberMap] (keyed by resolved [DeviceId]) when it
         *    writes 0x0001 (notifications enabled) and removes it when it writes 0x0000
         *    (disabled), so [notifyFragment] / [notifyCharacteristicChanged] only pushes to
         *    subscribed clients.
         */
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            // Only ACK CCCD writes for the mesh-frame characteristic; unknown descriptors get
            // GATT_REQUEST_NOT_SUPPORTED (mirrors the Fix 4 check in onCharacteristicWriteRequest).
            val knownDescriptor = descriptor.uuid == CCCD_UUID &&
                descriptor.characteristic?.uuid == MESH_FRAME_CHARACTERISTIC_UUID
            if (responseNeeded) {
                val status = if (knownDescriptor) BluetoothGatt.GATT_SUCCESS
                    else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                runCatching {
                    server?.sendResponse(device, requestId, status, offset, null)
                }
            }
            if (!knownDescriptor) return
            // 0x0001 = notifications enabled; 0x0000 = disabled (BT spec Vol 3, Part G, §3.3.3.3).
            val enabled = value != null &&
                value.size >= 2 &&
                value[0] == 0x01.toByte() &&
                value[1] == 0x00.toByte()
            if (enabled) {
                // Resolve BLE address → DeviceId so the outbound link can look up by nextHop
                // (a DeviceId) directly. If the peer is not yet known (resolver returns null),
                // we drop the subscription rather than storing with a guessed id — fail-closed
                // is safer than mis-routing a notification to the wrong peer. The subscriber
                // will re-enable CCCD once the resolver has the mapping (after discovery).
                val deviceId = resolveSender(device)
                if (deviceId == null) {
                    Log.w(TAG, "onDescriptorWriteRequest: cannot resolve DeviceId for ${device.address} — skipping subscriber registration")
                } else {
                    notifySubscriberMap[deviceId] = device
                }
            } else {
                // On unsubscribe, remove by resolving to DeviceId; if unresolvable, attempt
                // removal by value scan (defensive cleanup) but log for observability.
                val deviceId = resolveSender(device)
                if (deviceId != null) {
                    notifySubscriberMap.remove(deviceId)
                } else {
                    // Defensive: scan and remove by BluetoothDevice reference in case the
                    // resolver no longer has the mapping at unsubscribe time.
                    notifySubscriberMap.values.removeIf { it.address == device.address }
                    Log.w(TAG, "onDescriptorWriteRequest: cannot resolve DeviceId for ${device.address} on unsubscribe — removed by address scan")
                }
            }
        }
    }

    private fun resolveSender(device: BluetoothDevice): DeviceId? =
        senderResolver.resolve(device.address)

    /**
     * The lifecycle window for inbound work marshalled off the binder thread — a pure-Kotlin
     * (no-Android) gate that closes the stop()/start() race. It tracks two coupled facts:
     *
     * - **open/closed**: `true` exactly between [start] and [stop] (also drives `started`).
     * - **generation**: a monotonic counter bumped on every [open] and every [close].
     *
     * Inbound work captures [currentGeneration] at **post** time and re-checks [isRunnable]
     * when it finally **runs** on the dispatcher worker. Work is runnable only if the gate is
     * still open **and** the generation has not advanced since it was posted — so a callback
     * queued before a stop (or before a later stop→start cycle, which advances the generation
     * twice) is dropped instead of recreating a cleared partial or reaching [inboundSink]
     * while stopped.
     *
     * It is a self-contained, JVM-unit-testable nucleus of the lifecycle guard: the real
     * [MeshGattDataPlane] (which needs Android to construct) holds one of these, and the same
     * gate type is exercised directly off-device.
     */
    internal class InboundLifecycleGate {
        @Volatile
        private var open = false

        @Volatile
        private var generation: Long = 0L

        /** `true` exactly between [open] and [close]. */
        val isOpen: Boolean
            get() = open

        /** The current lifecycle generation. Capture this at inbound-post time. */
        fun currentGeneration(): Long = generation

        /**
         * `true` iff posted inbound work may run: the gate is still open **and** no
         * [open]/[close] has advanced the generation since [postedGeneration] was captured.
         */
        fun isRunnable(postedGeneration: Long): Boolean =
            open && generation == postedGeneration

        /** Mirror of [MeshGattDataPlane.start]'s lifecycle effect: open + bump generation. */
        fun open() {
            generation++
            open = true
        }

        /** Mirror of [MeshGattDataPlane.stop]'s lifecycle effect: close + bump generation. */
        fun close() {
            open = false
            generation++
        }
    }

    /**
     * Marshal one inbound fragment off the binder thread, reassemble per sender, and on
     * completion hand the byte-identical original frame to [inboundSink]. All reassembly +
     * sink work runs on the dispatcher worker, never on the calling binder thread.
     */
    private fun deliverInbound(
        reassembler: GattFrameFramer.Reassembler<DeviceId>,
        senderId: DeviceId,
        fragment: ByteArray,
    ) {
        // Copy now: the platform may recycle the callback buffer after we return.
        val owned = fragment.copyOf()
        // Capture the lifecycle generation at POST time; re-check it at the START of the worker
        // block. A fragment queued before stop() can otherwise execute after stop() —
        // recreating a partial assembly the reassemblers' clear() just dropped, or invoking
        // inboundSink while stopped. If the data plane was stopped (or cycled stop→start)
        // between post and run, the captured generation is stale → drop the work and touch
        // neither the reassembler nor the sink. This preserves clear()-on-stop.
        val postedGeneration = gate.currentGeneration()
        dispatcher.dispatch {
            if (!gate.isRunnable(postedGeneration)) return@dispatch
            val frame = reassembler.accept(senderId, owned) ?: return@dispatch
            inboundSink(frame)
        }
    }

    companion object {
        private const val TAG = "MeshGattDataPlane"

        /**
         * The mesh service UUID — the **same** advertised service the FROZEN
         * [AndroidBleTransport] uses (`0000fe2c-…`); the mesh-frame characteristic is a
         * sibling under it.
         */
        val MESH_SERVICE_UUID: UUID =
            UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb")

        /** Backwards-compatible alias used in KDoc references. */
        val SERVICE_UUID: UUID get() = MESH_SERVICE_UUID

        /** The single mesh-frame data characteristic (sibling of [MESH_SERVICE_UUID]). */
        val MESH_FRAME_CHARACTERISTIC_UUID: UUID =
            UUID.fromString("0000fe2d-0000-1000-8000-00805f9b34fb")

        /** Standard Client Characteristic Configuration Descriptor (for NOTIFY enable). */
        val CCCD_UUID: UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** MTU we request on connect; the negotiated value may be lower. */
        const val PREFERRED_MTU: Int = 517

        /** Bytes the ATT write header consumes; usable payload = MTU − this. */
        const val ATT_WRITE_OVERHEAD: Int = 3

        /** Usable payload before an MTU is negotiated (default ATT MTU 23 − 3). */
        const val DEFAULT_PAYLOAD: Int = 20
    }
}
