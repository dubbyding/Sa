package com.rajmaharjan.ble

import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.DeviceId

/**
 * Translates raw GATT lifecycle + RSSI callbacks into the T7 [ConnectionEvent] contract
 * (AC-1, AC-2, AC-3, AC-4), behind the [BleTransport] seam.
 *
 * ## What it owns
 *
 * - the **GATT connect / disconnect lifecycle** for known peers; and
 * - **RSSI** readings requested via `BluetoothGatt.readRemoteRssi()`.
 *
 * It does **not** own bonding — that is [BleBondManager] (R1). A GATT connect does not
 * imply a bond ([ConnectionEvent.Connected] vs [ConnectionEvent.Bonded]); identity trust
 * comes only from the OS bond state.
 *
 * ## Reconnect without re-pairing (AC-3)
 *
 * Reconnecting a *known* peer goes straight to `connectGatt` — bonding is owned by the OS
 * and survives a disconnect, so a returning peer never re-runs the pairing prompt. This
 * class therefore never invokes bonding on a reconnect path; it only emits
 * connect/disconnect/RSSI.
 *
 * ## Threading (HIGH risk)
 *
 * `BluetoothGattCallback` methods (`onConnectionStateChange`, `onReadRemoteRssi`, …)
 * arrive on **binder threads** and MUST NOT be blocked (android.md). This class extends
 * [ConnectionEventEmitter]: every callback resolves the peer's [DeviceId] and calls
 * [ConnectionEventEmitter.emit], which marshals delivery onto the injected
 * [CallbackDispatcher]. No work is done inline on the callback thread beyond id
 * resolution + the (non-blocking) hand-off; no `GlobalScope`, no hardcoded `Dispatchers`.
 *
 * ## Address ↔ DeviceId resolution
 *
 * GATT callbacks carry a `BluetoothDevice` (raw MAC address). Each callback resolves the
 * address to a [DeviceId] via the injected [DeviceAddressResolver] **before** emitting.
 * An unresolvable address is dropped (logged in production) rather than emitted against a
 * guessed id.
 *
 * ## Platform binding
 *
 * The real `connectGatt` / `readRemoteRssi` calls and the `BluetoothGattCallback`
 * subclass live in [AndroidBleTransport] (compiled, exercised on-device only). This
 * class exposes the **callback entry points** ([onGattConnected], [onGattDisconnected],
 * [onRssiRead]) as plain methods taking a raw address, so:
 *
 * - the on-device `BluetoothGattCallback` forwards each callback straight into them; and
 * - JVM tests invoke them directly (from a worker thread) to assert the emitted events
 *   and the off-thread marshalling, with no Android runtime.
 *
 * Required runtime permission (declared/requested in T10): `BLUETOOTH_CONNECT`.
 */
class GattConnectionManager(
    private val resolver: DeviceAddressResolver,
    dispatcher: CallbackDispatcher,
) : ConnectionEventEmitter(dispatcher) {

    /**
     * Callback entry point: GATT reported [address] connected, optionally with an
     * initial [rssi]. Resolves the id and emits [ConnectionEvent.Connected].
     *
     * Forwarded from `onConnectionStateChange(STATE_CONNECTED)` on a binder thread;
     * returns immediately (delivery is marshalled off-thread by the emitter).
     */
    fun onGattConnected(address: String, rssi: Int? = null) {
        val deviceId = resolver.resolve(address) ?: return
        emit(ConnectionEvent.Connected(deviceId, rssi))
    }

    /**
     * Callback entry point: GATT reported [address] disconnected. Resolves the id and
     * emits [ConnectionEvent.Disconnected] (drives [com.rajmaharjan.connection.ReconnectScheduler]).
     *
     * A disconnect never clears the bond — a known peer returns without re-pairing (AC-3).
     */
    fun onGattDisconnected(address: String) {
        val deviceId = resolver.resolve(address) ?: return
        emit(ConnectionEvent.Disconnected(deviceId))
    }

    /**
     * Callback entry point: GATT reported a fresh [rssi] for [address]. Resolves the id
     * and emits [ConnectionEvent.RssiReading] (AC-4, feeds routing cost).
     *
     * Forwarded from `onReadRemoteRssi` on a binder thread.
     */
    fun onRssiRead(address: String, rssi: Int) {
        val deviceId = resolver.resolve(address) ?: return
        emit(ConnectionEvent.RssiReading(deviceId, rssi))
    }
}
