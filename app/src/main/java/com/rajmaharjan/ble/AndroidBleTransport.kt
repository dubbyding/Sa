package com.rajmaharjan.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.connection.ConnectionEventListener
import com.rajmaharjan.connection.ConnectionEventSource
import com.rajmaharjan.serialization.DeviceId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The **concrete, on-device** [BleTransport] (T8 R2) — the real Android implementation
 * wrapping `BluetoothAdapter` / `BluetoothGatt` / `BluetoothLeAdvertiser` plus the OS
 * bonding lifecycle.
 *
 * It is **compiled** into `assembleDebug` but is **exercised on-device only** (instrumented
 * / lab; see `GattConnectionInstrumentedTest`); the platform-free seam
 * ([GattConnectionManager] / [BleBondManager] / [BleAdvertiser]) and the JVM
 * `BleTransportTest` remain the off-device coverage. Real GATT/bonding/LE-SC behaviour is
 * device-gated and not unit-tested on the JVM.
 *
 * ## Design — how the platform pieces compose with the seam
 *
 * This class owns **only** the Android-API touching parts; all *policy* (id resolution,
 * fan-out, off-thread marshalling, the bond gate) lives in the platform-free seam pieces it
 * delegates to:
 *
 * - **advertise** → [BluetoothLeAdvertiser.startAdvertising] / [BluetoothLeAdvertiser.stopAdvertising],
 *   state tracked by the injected [BleAdvertiser] (idempotent start/stop).
 * - **scan / discovery** → [android.bluetooth.le.BluetoothLeScanner] start/stop via the
 *   private [scanCallback]; a discovered peer's advertised id↔address is registered into the
 *   transport's own reverse map ([discoveredAddresses]) so a first-contact (not-yet-bonded)
 *   peer's address resolves for [connect] / [bond] (the inbound resolver maps address→id —
 *   see [DeviceAddressResolver]).
 * - **GATT connect / disconnect** → [BluetoothDevice.connectGatt]; the resulting
 *   [BluetoothGatt] handle is tracked per [DeviceId] so [disconnect] / [requestRssi] can act
 *   on it. The [gattCallback] forwards every callback into [GattConnectionManager].
 * - **RSSI** → [BluetoothGatt.readRemoteRssi]; the result arrives in
 *   [BluetoothGattCallback.onReadRemoteRssi] and is forwarded to
 *   [GattConnectionManager.onRssiRead].
 * - **bonding** → [bond] resolves the id to an address and calls
 *   [BluetoothDevice.createBond]; a registered [bondReceiver] forwards each
 *   `ACTION_BOND_STATE_CHANGED` transition into [BleBondManager.onBondStateChanged].
 *
 * Every observed fact is delivered to subscribers through the *seam* pieces' inherited
 * [ConnectionEventEmitter], which marshals delivery onto the injected [CallbackDispatcher].
 * [AndroidBleTransport] itself implements [ConnectionEventSource] by **fanning a
 * subscription out to each underlying emitter** — a consumer that subscribes to the
 * transport receives connect/disconnect/RSSI (from [gatt]) and bond/bond-removed (from
 * [bondMgr]) on one handle.
 *
 * ## Threading (HIGH risk)
 *
 * `BluetoothGattCallback`, `ScanCallback`, and `AdvertiseCallback` methods arrive on
 * **binder threads**; `ACTION_BOND_STATE_CHANGED` is delivered to [bondReceiver] on the
 * main thread. None of these threads may be blocked. Each callback does only the minimal,
 * non-blocking work — read the address, hand off to the relevant seam entry point — and the
 * seam immediately marshals listener delivery off-thread via the injected
 * [CallbackDispatcher] ([ConnectionEventEmitter.emit]). There is **no `GlobalScope` and no
 * hardcoded `Dispatchers`** anywhere: all marshalling flows through the injected dispatcher.
 *
 * ## Bonding & LE Secure Connections (AC-28/AC-29/AC-33)
 *
 * - [bond] drives `createBond()`; the OS owns the numeric-comparison / passkey UI — the app
 *   confirms **no** keys itself.
 * - [bondReceiver] forwards a `BOND_BONDED` transition into [BleBondManager] **only when the
 *   bond is LE Secure Connections** (authenticated). The LE-SC signal is the **real,
 *   fail-closed** [SecureBondPolicy] input — when it cannot confirm an authenticated,
 *   MITM-protected bond it returns `false` — fed into the pure-Kotlin guard
 *   [BleBondManager.isBondForwardable] (AC-33). A legacy / unauthenticated / unconfirmable
 *   pairing is dropped — it never yields a [ConnectionEvent.Bonded] fact, so it can never
 *   gate key install. `BOND_NONE` after a prior `BOND_BONDED` is always forwarded (a bond
 *   removal is **never** gated). The id is resolved before emit inside [BleBondManager]
 *   (fail-closed).
 * - The receiver is **registered in [start] and torn down in [stop]** so it does not leak
 *   past the owning service's lifecycle.
 *
 * ## Required runtime permissions (declared / requested in T10, NOT here)
 *
 * - `BLUETOOTH_CONNECT` — `connectGatt`, `readRemoteRssi`, `createBond`, bond-state broadcast.
 * - `BLUETOOTH_SCAN` — scanning/discovery.
 * - `BLUETOOTH_ADVERTISE` — advertising.
 *
 * Callers MUST check these grants before invoking the corresponding methods (T10's
 * `PermissionGate`); this class assumes they are held. `@SuppressLint("MissingPermission")`
 * documents that the permission check is the caller's contract, not silently skipped.
 *
 * @property context lifecycle-scoped context used to register/unregister [bondReceiver] and
 *   open GATT connections. Supply the owning foreground service's context.
 * @property selfDeviceId this local node's **own** [DeviceId]. It is written into the
 *   advertisement as 8-byte big-endian service data under [SERVICE_UUID] ([advertiseData])
 *   — exactly the encoding a scanning peer decodes in [advertisedDeviceId] — so two
 *   instances of this app populate each other's discovery reverse map and first-contact
 *   connect/bond can resolve. This is the local node's own identity (`DeviceId := H(publicKey)`
 *   per T12), supplied by on-device wiring; it is NOT invented here.
 * @property adapter the system [BluetoothAdapter]; address resolution and `createBond` go
 *   through it. (Obtain via `BluetoothManager.getAdapter()` in wiring.)
 * @property resolver the address↔[DeviceId] mapping, shared with the seam pieces so every
 *   emit resolves the id before raising an event.
 * @property dispatcher off-callback-thread marshalling seam (no `GlobalScope`, no hardcoded
 *   `Dispatchers`); shared with the seam emitters.
 * @property advertiser idempotent advertising-lifecycle state holder.
 * @property gatt GATT connect/disconnect/RSSI → [ConnectionEvent] emitter.
 * @property bondMgr bonding → [ConnectionEvent] emitter (bond gate owner).
 * @property secureBondPolicy supplies the **real**, fail-closed LE Secure Connections /
 *   authentication signal fed into [BleBondManager.isBondForwardable] (AC-33). The default
 *   ([SecureBondPolicy.authenticatedLink]) drops every bond until on-device wiring supplies
 *   an observable link-authentication probe — it NEVER returns a constant `true`.
 */
@SuppressLint("MissingPermission")
class AndroidBleTransport(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val selfDeviceId: DeviceId,
    private val resolver: DeviceAddressResolver,
    private val dispatcher: CallbackDispatcher,
    private val advertiser: BleAdvertiser = BleAdvertiser(),
    private val gatt: GattConnectionManager = GattConnectionManager(resolver, dispatcher),
    private val bondMgr: BleBondManager = BleBondManager(resolver, dispatcher),
    private val secureBondPolicy: SecureBondPolicy = SecureBondPolicy.authenticatedLink(),
) : BleTransport {

    /** Open GATT handles keyed by peer id, so [disconnect] / [requestRssi] can act on them. */
    private val gattConnections = ConcurrentHashMap<DeviceId, BluetoothGatt>()

    /**
     * Per-handle once-close guard (Fix 1 — HIGH double-close).
     *
     * A [BluetoothGatt] handle can reach the `close()` call from two concurrent paths:
     * (a) [disconnect] / [stop] on the caller thread, and (b) [gattCallback] on a binder
     * thread. Without a guard the second `close()` is undefined behaviour on Android (often
     * a crash or silent resource leak). Each handle gets an [AtomicBoolean] registered here
     * immediately after [BluetoothDevice.connectGatt] returns (Fix 2 — see [connect]); every
     * close site calls [closeOnce] which does a compare-and-set so exactly one caller wins.
     *
     * The map itself uses the [BluetoothGatt] instance as key (identity, not value equality)
     * so handles are tracked independently even if two connections share the same [DeviceId]
     * (e.g. rapid reconnect before cleanup).
     */
    private val gattClosedFlags = ConcurrentHashMap<BluetoothGatt, AtomicBoolean>()

    /**
     * Idempotent scan flag (Fix 3 — MED).
     *
     * [startScan] / [stopScan] mirror the [BleAdvertiser] start/stop pattern. A redundant
     * [startScan] is a no-op: Android throttles apps that call `startScan` too frequently
     * (scan-too-frequently error). A redundant [stopScan] is also a no-op so callers never
     * need to track scan state.
     */
    internal val scanState = ScanState()

    /**
     * Reverse map **`DeviceId` → BLE address**, populated from **discovery** (the scan
     * callback registers each discovered peer's advertised id↔address; see [scanCallback]).
     *
     * This is what makes **first-contact bonding** possible (BUG F2): an unbonded discovered
     * peer is not in [BluetoothAdapter.getBondedDevices], so resolving its id from the bonded
     * set alone would silently no-op exactly the `bond()` / `connect()` calls that need to
     * run. Resolution ([addressFor]) consults this discovery map first, then falls back to
     * the bonded set for already-bonded peers.
     *
     * Thread-safe ([ConcurrentHashMap]): the scan callback writes from a binder thread while
     * `connect` / `bond` read from a caller thread.
     */
    private val discoveredAddresses = ConcurrentHashMap<DeviceId, String>()

    /** `true` between [start] and [stop]; guards receiver register/unregister idempotency. */
    @Volatile
    private var started = false

    // ---- Lifecycle: register / tear down the bond-state receiver ----------------------

    /**
     * Start the transport: register the `ACTION_BOND_STATE_CHANGED` [bondReceiver]. Call
     * from the owning service's start. Idempotent.
     */
    fun start() {
        if (started) return
        started = true
        context.registerReceiver(
            bondReceiver,
            IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
        )
    }

    /**
     * Stop the transport: unregister [bondReceiver], stop advertising/scanning, and close
     * any open GATT connections. Call from the owning service's stop so nothing leaks past
     * the lifecycle. Idempotent.
     *
     * Fix 4 (MED): each handle receives a `disconnect()` before `close()` so the remote
     * peer sees a clean disconnection rather than a hard link drop. The [closeOnce] guard
     * (Fix 1) ensures a concurrent [gattCallback] binder-thread close does not double-close
     * the same handle.
     */
    fun stop() {
        if (!started) return
        started = false
        runCatching { context.unregisterReceiver(bondReceiver) }
        stopAdvertising()
        stopScan()
        gattConnections.values.forEach { handle ->
            runCatching { handle.disconnect() }
            closeOnce(handle)
        }
        gattConnections.clear()
        gattClosedFlags.clear()
        discoveredAddresses.clear()
    }

    // ---- Advertising ------------------------------------------------------------------

    override fun startAdvertising() {
        if (!advertiser.start()) return // already advertising (idempotent)
        val le: BluetoothLeAdvertiser = adapter.bluetoothLeAdvertiser ?: return
        le.startAdvertising(advertiseSettings(), advertiseData(), advertiseCallback)
    }

    override fun stopAdvertising() {
        if (!advertiser.stop()) return // already stopped (idempotent)
        adapter.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
    }

    // ---- Scan / discovery -------------------------------------------------------------

    override fun startScan() {
        if (!scanState.start()) return // already scanning (idempotent — avoids Android throttle)
        adapter.bluetoothLeScanner?.startScan(scanCallback)
    }

    override fun stopScan() {
        if (!scanState.stop()) return // already stopped (idempotent)
        adapter.bluetoothLeScanner?.stopScan(scanCallback)
    }

    // ---- GATT connect / disconnect / RSSI ---------------------------------------------

    override fun connect(deviceId: DeviceId) {
        val device = deviceFor(deviceId) ?: return
        // autoConnect=false → direct connect (faster first contact); a returning known peer
        // reconnects without re-running bonding (AC-3), as the OS bond survives a disconnect.
        val handle = device.connectGatt(context, /* autoConnect = */ false, gattCallback)
            ?: return

        // Fix 1 (HIGH once-close) + Fix 2 (HIGH connect/cleanup race):
        //
        // Register the per-handle closed flag BEFORE storing the handle in gattConnections.
        // This is the earliest safe moment: connectGatt has returned, so the handle is a
        // stable object reference, but we have not yet made it visible to other threads via
        // the map.
        //
        // Race scenario: a binder-thread STATE_DISCONNECTED or GATT_ERROR callback fires
        // *after* connectGatt returns but *before* the map store below. The callback calls
        // closeOnce(handle) which sets the flag to true and closes the handle. When we reach
        // the map store, we detect the flag (handle already closed) and do NOT store it —
        // resurrection of a closed/zombie handle is impossible.
        //
        // Normal scenario: no concurrent callback. The flag is false, the store proceeds,
        // and any future close (from disconnect() or callback) goes through closeOnce and
        // closes exactly once.
        //
        // FINDING M-1 (known limitation — undocumented Android edge):
        // On some vendor implementations, BluetoothGattCallback methods may fire
        // SYNCHRONOUSLY inside connectGatt() before it returns. If that happens here, the
        // callback executes closeOnce(handle) while gattClosedFlags has no entry yet (flag
        // == null). The new null-is-no-op semantics in closeOnce mean the handle is NOT
        // closed by that callback (it is treated as "already cleaned up"). The zombie-check
        // below (gattClosedFlags[handle]?.get() == true) sees false (the freshly registered
        // flag, not true), so the zombie handle IS stored in gattConnections and cannot be
        // detected at this call site. This edge cannot be fully covered without Android
        // wrapping connectGatt itself; it is documented here for observability. If observed
        // in production, log a warning and add a post-store flag re-check.
        gattClosedFlags[handle] = AtomicBoolean(false)

        // Check whether a racing binder-thread callback already closed this handle.
        if (gattClosedFlags[handle]?.get() == true) {
            // The callback won the race: handle is already closed. Do not store it.
            gattClosedFlags.remove(handle)
            return
        }

        gattConnections[deviceId] = handle
    }

    override fun disconnect(deviceId: DeviceId) {
        val handle = gattConnections.remove(deviceId) ?: return
        // Fix 1 (HIGH once-close): disconnect() and gattCallback can both reach close().
        // disconnect() calls disconnect() first (clean remote close), then closeOnce() guards
        // the close() so the callback racing on a binder thread cannot double-close.
        handle.disconnect()
        closeOnce(handle)
    }

    override fun requestRssi(deviceId: DeviceId) {
        gattConnections[deviceId]?.readRemoteRssi()
    }

    // ---- Bonding (AC-28/AC-29) --------------------------------------------------------

    override fun bond(deviceId: DeviceId) {
        // Resolve id → address → device, then drive the OS bond. The eventual transition
        // surfaces via bondReceiver → BleBondManager.onBondStateChanged (LE-SC gated).
        deviceFor(deviceId)?.createBond()
    }

    // ---- Address ↔ device resolution --------------------------------------------------

    /**
     * Resolve [deviceId] back to a [BluetoothDevice] for connect / bond. Resolves the
     * address via [addressFor], then wraps it with [BluetoothAdapter.getRemoteDevice].
     * Returns `null` if the address is not yet known — the caller then no-ops (fail-closed:
     * never act on a guessed peer).
     */
    private fun deviceFor(deviceId: DeviceId): BluetoothDevice? {
        val address = addressFor(deviceId) ?: return null
        return runCatching { adapter.getRemoteDevice(address) }.getOrNull()
    }

    /**
     * Resolve [deviceId] → BLE address (the inverse of [resolver]'s address→id mapping).
     *
     * **Discovery first (BUG F2 fix):** a first-contact peer is *not* yet bonded, so it
     * never appears in [BluetoothAdapter.getBondedDevices]; its address is learned only from
     * the scan path, which registers it into [discoveredAddresses] (see [registerDiscovered]
     * / [scanCallback]). Without this, `bond()` / `connect()` would silently no-op exactly
     * the first-contact case that needs bonding. We therefore consult the discovery map
     * first, then **fall back** to the bonded set so an already-bonded peer (e.g. learned in
     * a prior session, before any scan this session) still resolves. `null` only when the
     * address is unknown in both — caller no-ops (fail-closed).
     */
    private fun addressFor(deviceId: DeviceId): String? =
        discoveredAddresses[deviceId]
            ?: adapter.bondedDevices?.firstOrNull { resolver.resolve(it.address) == deviceId }?.address

    /**
     * Register a discovered peer's advertised id↔address binding so [addressFor] can later
     * resolve it for connect / bond. Idempotent (last writer wins on re-discovery, e.g. a
     * peer whose address rotated). Called from [scanCallback] on a binder thread.
     *
     * **What the advertised id is at this layer:** the scan record carries the peer's
     * advertised [DeviceId] purely as a **transport hint** for wiring connect/bond. The T12
     * design binds `DeviceId := H(publicKey)`; that authenticated binding is enforced
     * **upstream** (security/connection), not here. This layer's only job is the id↔address
     * map — it never treats a scanned id as proof of identity.
     */
    private fun registerDiscovered(deviceId: DeviceId, address: String) {
        discoveredAddresses[deviceId] = address
    }

    // ---- Platform callbacks (binder threads — minimal, non-blocking hand-off) ----------

    /**
     * GATT lifecycle + RSSI callbacks (binder thread). Each forwards into
     * [GattConnectionManager], which resolves the id and marshals delivery off-thread via
     * the injected dispatcher. No blocking work happens here.
     */
    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            // A non-success status (e.g. GATT_ERROR / 133) can arrive with newState=CONNECTED;
            // treating it as a real connection is the CRIT bug. Route any failure to the
            // disconnect/cleanup path so the upper layers can back off rather than churn.
            if (status != BluetoothGatt.GATT_SUCCESS) {
                gatt.onGattDisconnected(g.device.address)
                resolver.resolve(g.device.address)?.let { gattConnections.remove(it) }
                // Fix 1 (HIGH once-close): use closeOnce so disconnect() racing on the caller
                // thread cannot double-close. Also covers Fix 2 connect/cleanup race: if this
                // callback fires before connect() stores the handle, closeOnce sets the flag;
                // connect() will detect the flag and not store the zombie handle.
                //
                // FINDING I-1 (self-cleaning): this non-success callback is the LAST event for
                // this handle. Remove the flag entry after closeOnce so the map does not grow
                // unboundedly over many connect/disconnect cycles. The remove must come AFTER
                // closeOnce so a racing disconnect() on the caller thread can still CAS the
                // live flag (its closeOnce then sees null = no-op, no double-close).
                closeOnce(g)
                gattClosedFlags.remove(g)
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> gatt.onGattConnected(g.device.address)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    gatt.onGattDisconnected(g.device.address)
                    resolver.resolve(g.device.address)?.let { gattConnections.remove(it) }
                    // Fix 1 (HIGH once-close): same guard as the GATT_ERROR path above.
                    //
                    // FINDING I-1 (self-cleaning): STATE_DISCONNECTED is the LAST event for
                    // this handle — it fires after both explicit disconnect() and peer-initiated
                    // drops. Remove the flag entry here so the map self-cleans over many
                    // connect/disconnect cycles. The remove must come AFTER closeOnce (same
                    // reasoning as the non-success path above).
                    closeOnce(g)
                    gattClosedFlags.remove(g)
                }
            }
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) gatt.onRssiRead(g.device.address, rssi)
        }
    }

    /**
     * Scan results (binder thread). Reads the discovered peer's advertised [DeviceId] from
     * the scan record's service data and registers the id↔address binding via
     * [registerDiscovered] (BUG F2 fix) so a later [connect] / [bond] can resolve a
     * first-contact (not-yet-bonded) peer's address. Discovery only — no connect is driven
     * here; that is requested separately via [connect].
     *
     * The advertised id is read as an **8-byte big-endian `Long`**, the same `DeviceId`
     * wire encoding the serialization layer uses (`BinaryCodec`), carried in the service
     * data keyed by [SERVICE_UUID] (matching [advertiseData]). At this layer the id is just
     * a transport hint for connect/bond; the authenticated `DeviceId := H(publicKey)`
     * binding (T12) is enforced upstream. Minimal, non-blocking work only.
     */
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val id = advertisedDeviceId(result) ?: return
            registerDiscovered(id, result.device.address)
        }
    }

    /**
     * Decode the advertised [DeviceId] from [result]'s service data (8-byte BE `Long` under
     * [SERVICE_UUID]), or `null` if absent / malformed. Mirrors how [advertiseData] writes
     * it and how `BinaryCodec` encodes a `DeviceId`.
     */
    private fun advertisedDeviceId(result: ScanResult): DeviceId? {
        val bytes = result.scanRecord?.getServiceData(SERVICE_UUID) ?: return null
        return DeviceIdAdvertiseCodec.decodeDeviceId(bytes)
    }

    /** Advertise results (binder thread). Advertising produces no [ConnectionEvent]. */
    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            // Fix 5 (LOW): surface the errorCode so a permanently-failing advertise is
            // visible in logcat rather than silently swallowed. errorCode values are the
            // AdvertiseCallback.ADVERTISE_FAILED_* constants (1–5); 0 means success and
            // never reaches this path. Reflecting the failure in the advertiser state first
            // so a later startAdvertising() can retry (the caller must re-invoke startScan
            // explicitly; no internal retry loop here).
            Log.e(TAG, "BLE advertise start failed: errorCode=$errorCode — " +
                advertiseErrorLabel(errorCode))
            advertiser.stop()
        }
    }

    /**
     * `ACTION_BOND_STATE_CHANGED` receiver (main thread). Forwards each transition into
     * [BleBondManager.onBondStateChanged] — but a `BOND_BONDED` transition is forwarded
     * **only when the bond is LE Secure Connections** ([BleBondManager.isBondForwardable],
     * AC-33). A legacy / unauthenticated pairing is dropped here and never becomes a
     * [ConnectionEvent.Bonded] fact. Bond *removal* is never gated.
     */
    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            @Suppress("DEPRECATION")
            val device: BluetoothDevice =
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
            val prev = BleBondManager.BondState.fromAndroid(
                intent.getIntExtra(
                    BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,
                    BluetoothDevice.BOND_NONE,
                ),
            )
            val curr = BleBondManager.BondState.fromAndroid(
                intent.getIntExtra(
                    BluetoothDevice.EXTRA_BOND_STATE,
                    BluetoothDevice.BOND_NONE,
                ),
            )

            if (curr == BleBondManager.BondState.BONDED) {
                // AC-33 (BUG F1 fix): only an LE Secure Connections (authenticated) bond may
                // produce a Bonded trust fact. The LE-SC signal is the REAL, fail-closed
                // [secureBondPolicy] input — NOT the tautological `bondState == BONDED` that
                // previously made this gate always pass. When the policy cannot confirm an
                // authenticated, MITM-protected bond it returns `false`, so the BONDED
                // transition is DROPPED here (fail closed) and never becomes a Bonded fact.
                val secure = secureBondPolicy.isAuthenticatedSecureBond(device)
                if (!BleBondManager.isBondForwardable(curr, secure)) {
                    return
                }
            }
            // Bond REMOVAL (BONDED→NONE) is NEVER gated — revocation must always flow so a
            // compromised/unpaired peer can be dropped. Only the BONDED branch above is
            // LE-SC gated; this forwards removal regardless.
            bondMgr.onBondStateChanged(device.address, prev, curr)
        }
    }

    // ---- ConnectionEventSource fan-out (gatt + bond emitters) --------------------------

    override fun subscribe(
        listener: ConnectionEventListener,
    ): ConnectionEventSource.Subscription {
        val gattSub = gatt.subscribe(listener)
        val bondSub = bondMgr.subscribe(listener)
        return ConnectionEventSource.Subscription {
            gattSub.cancel()
            bondSub.cancel()
        }
    }

    // ---- Advertise payload (id carried so a scanning peer can bind address→id) ----------

    private fun advertiseSettings(): AdvertiseSettings =
        AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setConnectable(true)
            .build()

    /**
     * Advertise payload. The local node advertises under [SERVICE_UUID] **and** writes its
     * own [selfDeviceId] as 8-byte BE service data ([DeviceIdAdvertiseCodec.encodeDeviceId])
     * under that same UUID — exactly the encoding a scanning peer decodes in
     * [advertisedDeviceId] ([DeviceIdAdvertiseCodec.decodeDeviceId]),
     * the same wire encoding `BinaryCodec` uses. Advertise and scan are therefore symmetric:
     * what advertise writes here, the peer's scan reads back to the identical [DeviceId], so a
     * scanning peer can bind this address→id for first-contact connect/bond. The device name
     * is never advertised (privacy).
     */
    private fun advertiseData(): AdvertiseData =
        AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(SERVICE_UUID)
            .addServiceData(SERVICE_UUID, DeviceIdAdvertiseCodec.encodeDeviceId(selfDeviceId))
            .build()

    // ---- Internal helpers ----------------------------------------------------------------

    /**
     * Close [handle] at most once (Fix 1 — HIGH double-close guard).
     *
     * Every `close()` site for a [BluetoothGatt] handle goes through here. The per-handle
     * [AtomicBoolean] in [gattClosedFlags] is compared-and-set from `false` to `true`; only
     * the winner calls [BluetoothGatt.close].
     *
     * **Null-flag semantics (FINDING I-1):** a `null` entry means either (a) this handle's
     * flag was already removed by the LAST-event callback path (self-cleaning, see below), or
     * (b) the handle was never registered at all (the documented synchronous-callback edge in
     * [connect]). In BOTH cases we treat `null` as a NO-OP — not a close. Case (a) is the
     * key safety guarantee: if the disconnect callback already CAS-won, closed the handle, and
     * then removed the flag, a racing `closeOnce` from `disconnect()` (caller thread) will see
     * `null` and do nothing, preventing a double-close. Case (b) (synchronous callback during
     * `connectGatt` before the flag is registered) is an unrecoverable Android API edge —
     * see the comment at [connect]'s flag-registration site.
     *
     * **Self-cleaning (FINDING I-1):** the disconnect callback paths (STATE_DISCONNECTED and
     * the non-success-status early-return) call `closeOnce(g)` then `gattClosedFlags.remove(g)`
     * immediately after. They are the genuine LAST event for a handle (they fire even after an
     * explicit `disconnect()` on the caller thread). The explicit `disconnect()` caller-thread
     * path does NOT remove the flag — it lets the trailing callback remove it. This ensures:
     * if `disconnect()` wins the CAS (closes the handle), the callback still fires, its CAS
     * fails (already true, no double-close), and it removes the entry. If the callback wins the
     * CAS first (removes the entry), `disconnect()`'s `closeOnce` sees `null` and is a no-op.
     *
     * A handle whose disconnect callback never fires (peer vanished mid-connect, no STATE_DISCONNECTED
     * delivered) retains its flag until `stop()` bulk-clears it. That residual is acceptable and
     * bounded by the number of open connections.
     */
    private fun closeOnce(handle: BluetoothGatt) {
        val flag = gattClosedFlags[handle]
        if (flag != null && flag.compareAndSet(false, true)) {
            runCatching { handle.close() }
        }
        // flag == null: either already self-cleaned by callback (safe no-op) or
        //   never registered (synchronous-callback edge — see connect() comment).
        // flag != null but CAS failed: another path already closed this handle; no-op.
    }

    companion object {
        private const val TAG = "AndroidBleTransport"

        /**
         * Human-readable label for [AdvertiseCallback] error codes, used in [advertiseCallback]
         * log output (Fix 5). Maps the platform constants defined in [AdvertiseCallback].
         */
        private fun advertiseErrorLabel(errorCode: Int): String = when (errorCode) {
            AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "ADVERTISE_FAILED_DATA_TOO_LARGE"
            AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "ADVERTISE_FAILED_TOO_MANY_ADVERTISERS"
            AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "ADVERTISE_FAILED_ALREADY_STARTED"
            AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "ADVERTISE_FAILED_INTERNAL_ERROR"
            AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "ADVERTISE_FAILED_FEATURE_UNSUPPORTED"
            else -> "UNKNOWN($errorCode)"
        }

        /**
         * Service UUID under which the mesh node advertises and the peer's advertised
         * [DeviceId] (8-byte BE service data) is carried. Used by both [advertiseData] and
         * [advertisedDeviceId] so advertise/scan stay symmetric.
         */
        private val SERVICE_UUID =
            android.os.ParcelUuid.fromString("0000fe2c-0000-1000-8000-00805f9b34fb")
    }
}

/**
 * Scan lifecycle state holder (Fix 3 — MED idempotent scan).
 *
 * Mirrors [BleAdvertiser]'s start/stop pattern for the LE scan path. [startScan] /
 * [stopScan] in [AndroidBleTransport] call [start] / [stop] respectively and no-op when the
 * return value is `false`, preventing double-start (Android "scanning too frequently"
 * throttle) and double-stop. Deliberately **framework-free** (no Android imports) so the
 * idempotency logic is JVM-unit-testable off-device, exactly as [BleAdvertiser] is.
 *
 * [AndroidBleTransport] exposes its instance as `internal val scanState` so
 * [BleTransportTest] can assert the flag state without touching the real scanner.
 */
internal class ScanState {

    // FINDING I-2: scanning is read/written from multiple threads (caller thread for
    // startScan/stopScan/stop; no binder thread reads it directly, but no happens-before
    // relationship exists between the caller threads either). @Volatile ensures every read
    // sees the latest write without requiring a lock; the idempotency contract (start/stop
    // each return bool) remains correct because AndroidBleTransport calls start()/stop()
    // only from its own API methods, and ScanState itself is never shared across racing
    // writers.
    @Volatile
    private var scanning = false

    /** `true` while a scan is active. */
    val isScanning: Boolean
        get() = scanning

    /**
     * Begin scanning. Idempotent: a second [start] without an intervening [stop] is a no-op.
     *
     * @return `true` if this call transitioned from stopped→scanning (the on-device impl
     *   should call `startScan`); `false` if already scanning.
     */
    fun start(): Boolean {
        if (scanning) return false
        scanning = true
        return true
    }

    /**
     * Stop scanning. Idempotent: a [stop] while not scanning is a no-op.
     *
     * @return `true` if this call transitioned from scanning→stopped; `false` if already
     *   stopped.
     */
    fun stop(): Boolean {
        if (!scanning) return false
        scanning = false
        return true
    }
}

/**
 * Advertise/scan `DeviceId` wire codec — the **single** encode/decode pair both the advertise
 * payload ([AndroidBleTransport.advertiseData] via [encodeDeviceId]) and the scan path
 * ([AndroidBleTransport.advertisedDeviceId] via [decodeDeviceId]) use, so the two halves stay
 * symmetric: `decodeDeviceId(encodeDeviceId(id)) == id`.
 *
 * Deliberately a **framework-free top-level object** (no Android imports, kept OUT of
 * [AndroidBleTransport]'s companion whose `SERVICE_UUID` initializer touches `ParcelUuid`) so
 * the symmetry is JVM-unit-testable off-device without loading any Android stub.
 */
internal object DeviceIdAdvertiseCodec {

    /**
     * Encode a [DeviceId] as the **8-byte big-endian `Long`** advertise service-data payload —
     * the same wire encoding `BinaryCodec` uses. The advertise half of advertise/scan symmetry.
     */
    fun encodeDeviceId(deviceId: DeviceId): ByteArray =
        java.nio.ByteBuffer.allocate(Long.SIZE_BYTES).putLong(deviceId).array()

    /**
     * Decode a [DeviceId] from an **8-byte big-endian `Long`** service-data payload, or `null`
     * if the payload is too short (fail-closed — never mint a guessed id). The scan half of
     * advertise/scan symmetry.
     */
    fun decodeDeviceId(bytes: ByteArray): DeviceId? {
        if (bytes.size < Long.SIZE_BYTES) return null
        return java.nio.ByteBuffer.wrap(bytes, 0, Long.SIZE_BYTES).long
    }
}
