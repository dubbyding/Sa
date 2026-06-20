package com.rajmaharjan.ble

import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.connection.ConnectionEventListener
import com.rajmaharjan.connection.ConnectionEventSource
import com.rajmaharjan.serialization.DeviceId
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The **transport seam** for the `ble` layer (T8).
 *
 * This is the single interface behind which *all* GATT/BluetoothAdapter-touching code
 * lives. The connection/routing logic depends only on this seam (plus the platform-free
 * [ConnectionEventSource] contract from T7), so:
 *
 * - the real Android implementation ([AndroidBleTransport]) is exercised **only
 *   on-device** (instrumented, device-gated — see `GattConnectionInstrumentedTest`); and
 * - a fake implementation can drive [ConnectionEvent]s synchronously in **JVM unit
 *   tests** with no Android runtime (see `BleTransportTest`).
 *
 * ## Responsibilities of the seam
 *
 * - **advertise** the local node so peers can discover it ([startAdvertising] /
 *   [stopAdvertising]).
 * - **scan / discovery** of nearby peers ([startScan] / [stopScan]).
 * - **GATT connect / disconnect** lifecycle to a peer ([connect] / [disconnect]).
 * - **request an RSSI** reading for a connected peer ([requestRssi]).
 * - **drive OS bonding** for a peer ([bond] — R1; see [BleBondManager]).
 * - **emit** all observed lifecycle facts (connect/disconnect/RSSI/bond) into the T7
 *   [ConnectionEventSource] contract, so the connection layer never imports an Android
 *   type. The seam *is* a [ConnectionEventSource]: consumers [ConnectionEventSource.subscribe]
 *   and receive [ConnectionEvent]s.
 *
 * ## Why the seam emits the T7 contract
 *
 * The connection layer ([com.rajmaharjan.connection.PeerRegistry] /
 * [com.rajmaharjan.connection.ReconnectScheduler]) keys purely on [DeviceId] and reacts
 * to [ConnectionEvent]s. T8 is the *only* producer of those events from real OS state.
 * Keeping production wiring and tests on the same contract means the connection layer is
 * fully testable off-device: tests substitute a fake [BleTransport] that emits crafted
 * events; production substitutes [AndroidBleTransport].
 *
 * ## Address ↔ DeviceId resolution (R1)
 *
 * The OS works in raw BLE MAC addresses; the connection layer works in [DeviceId]. The
 * transport owns the address↔id mapping ([DeviceAddressResolver]) and resolves it
 * **before** emitting any event — most importantly [ConnectionEvent.Bonded], which is
 * the authenticated-identity signal that gates key install (AC-28/AC-29).
 *
 * ## Threading
 *
 * GATT/bond callbacks arrive on **binder threads** and MUST NOT be blocked. The seam
 * never invokes listeners on the calling (callback) thread directly; it marshals every
 * emission through an injected [CallbackDispatcher] (see [emit]). No `GlobalScope`, no
 * hardcoded `Dispatchers`.
 */
interface BleTransport : ConnectionEventSource {

    /** Begin BLE advertising so peers can discover this node. Idempotent. */
    fun startAdvertising()

    /** Stop BLE advertising. Idempotent. */
    fun stopAdvertising()

    /** Begin scanning/discovery for nearby peers. Idempotent. */
    fun startScan()

    /** Stop scanning/discovery. Idempotent. */
    fun stopScan()

    /**
     * Open (or re-open) a GATT connection to [deviceId]. For a *known* peer this
     * reconnects without re-running pairing/bonding (AC-3). A successful connect surfaces
     * as [ConnectionEvent.Connected]; a drop as [ConnectionEvent.Disconnected].
     */
    fun connect(deviceId: DeviceId)

    /** Close the GATT connection to [deviceId]. Idempotent. */
    fun disconnect(deviceId: DeviceId)

    /**
     * Request a fresh RSSI reading for [deviceId]; the result surfaces asynchronously as
     * [ConnectionEvent.RssiReading] once the platform reports it (AC-4).
     */
    fun requestRssi(deviceId: DeviceId)

    /**
     * Drive OS-level BLE **bonding** with [deviceId] (R1, AC-28). This delegates to
     * `BluetoothDevice.createBond()` using LE Secure Connections; the OS owns the
     * numeric-comparison / passkey UI. The eventual result surfaces as
     * [ConnectionEvent.Bonded] (success) — the app never confirms keys itself.
     */
    fun bond(deviceId: DeviceId)
}

/**
 * Resolves raw BLE MAC addresses (what the OS hands back in GATT / bond callbacks) to
 * the stable [DeviceId] the connection layer keys on, and back.
 *
 * Kept as a seam so the GATT/bond managers can resolve ids **before** emitting events
 * without importing Android types, and so JVM tests can supply a deterministic mapping.
 *
 * Production wiring derives this mapping during discovery (a scanned peer advertises its
 * id, paired to its address). For an *unknown* address the resolver returns `null` — the
 * caller MUST NOT emit an event keyed on a guessed id; an unresolvable bond is dropped
 * rather than emitted against the wrong peer (fail-closed: the bond gates key install).
 */
fun interface DeviceAddressResolver {
    /** @return the [DeviceId] bound to BLE [address], or `null` if not yet known. */
    fun resolve(address: String): DeviceId?
}

/**
 * Off-callback-thread marshalling seam.
 *
 * GATT/bond callbacks arrive on binder threads that MUST NOT be blocked (kotlin.md
 * "Concurrency", android.md "Lifecycle & Threading"). Every [ConnectionEvent] emission
 * is handed to this dispatcher instead of being delivered inline on the callback thread.
 *
 * Production wiring supplies an implementation backed by a single background worker
 * (e.g. a serial `Executor` / `HandlerThread`), scoped to the owning service's
 * lifecycle and torn down on stop — **never** `GlobalScope` and never a hardcoded
 * `Dispatchers` reference, so the seam stays injectable and unit-testable. JVM tests
 * supply a fake (either synchronous-inline for assertion simplicity, or a recording
 * dispatcher that proves work was handed *off* the calling thread rather than run on it).
 */
fun interface CallbackDispatcher {
    /** Run [block] off the calling (binder/callback) thread. Must not block the caller. */
    fun dispatch(block: () -> Unit)
}

/**
 * Reusable, platform-free base that fans [ConnectionEvent]s out to subscribed listeners
 * via an injected [CallbackDispatcher].
 *
 * Both the real Android pieces ([GattConnectionManager], [BleBondManager],
 * [BleAdvertiser]) and JVM-test fakes build on this so the *fan-out + off-thread
 * marshalling* contract is implemented exactly once. It is a concrete
 * [ConnectionEventSource]: callers subscribe; producers call [emit] from a callback
 * thread and the event is delivered to every listener **on the dispatcher**, never on
 * the calling thread.
 *
 * Listener storage is a [CopyOnWriteArrayList] so a callback-thread [emit] and a
 * lifecycle-thread [subscribe]/cancel never need a lock and never throw
 * `ConcurrentModificationException`.
 */
open class ConnectionEventEmitter(
    private val dispatcher: CallbackDispatcher,
) : ConnectionEventSource {

    private val listeners = CopyOnWriteArrayList<ConnectionEventListener>()

    final override fun subscribe(
        listener: ConnectionEventListener,
    ): ConnectionEventSource.Subscription {
        listeners.add(listener)
        // Idempotent cancel: removing an already-removed listener is a harmless no-op.
        return ConnectionEventSource.Subscription { listeners.remove(listener) }
    }

    /**
     * Emit [event] to every current listener **off the calling thread**.
     *
     * Producers call this directly from a binder/GATT callback thread; the actual
     * listener delivery is marshalled onto the injected [CallbackDispatcher], so the
     * callback thread is never blocked by listener work (T7 listeners "must not block",
     * but the transport guarantees off-thread delivery regardless).
     */
    protected fun emit(event: ConnectionEvent) {
        dispatcher.dispatch {
            for (listener in listeners) {
                listener.onEvent(event)
            }
        }
    }
}
