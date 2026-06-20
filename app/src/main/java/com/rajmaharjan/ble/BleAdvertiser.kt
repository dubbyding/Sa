package com.rajmaharjan.ble

/**
 * BLE advertisement for the local mesh node (T8), behind the [BleTransport] seam.
 *
 * Advertising is how a node announces its presence so peers' scanners can discover it and
 * later open a GATT connection (AC-1). The local node's [DeviceId][com.rajmaharjan.serialization.DeviceId]
 * is carried in the advertised payload so a scanning peer can pair the discovered MAC
 * address to a stable id (feeding [DeviceAddressResolver]).
 *
 * ## What it owns
 *
 * Start/stop of `BluetoothLeAdvertiser.startAdvertising(...)`. It is **idempotent**:
 * [start] while already advertising and [stop] while already stopped are no-ops, so the
 * owning foreground service can call them on any lifecycle edge without tracking state.
 *
 * ## Platform binding & threading
 *
 * The real `BluetoothLeAdvertiser` + `AdvertiseCallback` live in [AndroidBleTransport]
 * (compiled, exercised on-device only). This class is the platform-free policy/state seam
 * so the *advertising lifecycle* (idempotent start/stop, active flag) stays
 * JVM-unit-testable. `AdvertiseCallback` results arrive on a binder thread; the on-device
 * impl marshals any reaction off it via the injected [CallbackDispatcher] (advertising
 * itself produces no [com.rajmaharjan.connection.ConnectionEvent] — discovery results
 * flow through scanning/GATT).
 *
 * Required runtime permission (declared/requested in T10): `BLUETOOTH_ADVERTISE`.
 */
class BleAdvertiser {

    private var advertising = false

    /** `true` while advertising is active. */
    val isAdvertising: Boolean
        get() = advertising

    /**
     * Begin advertising the local node. Idempotent: a second [start] without an
     * intervening [stop] is a no-op.
     *
     * @return `true` if this call transitioned from stopped→advertising (the on-device
     *   impl issued `startAdvertising`); `false` if already advertising.
     */
    fun start(): Boolean {
        if (advertising) return false
        advertising = true
        return true
    }

    /**
     * Stop advertising. Idempotent: a [stop] while not advertising is a no-op.
     *
     * @return `true` if this call transitioned from advertising→stopped; `false` if
     *   already stopped.
     */
    fun stop(): Boolean {
        if (!advertising) return false
        advertising = false
        return true
    }
}
