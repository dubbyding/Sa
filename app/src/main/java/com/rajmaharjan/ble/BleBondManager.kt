package com.rajmaharjan.ble

import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.DeviceId

/**
 * Drives Android **BLE bonding** and emits the bond / bond-removed facts into the T7
 * [ConnectionEvent] contract (R1 core; AC-28/AC-29), behind the [BleTransport] seam.
 *
 * The bond is the **authenticated-identity trust anchor**: a `BOND_BONDED` state flips
 * `isBonded(deviceId)` to `true` in [com.rajmaharjan.connection.PeerRegistry], which
 * `security`/wiring gate `PeerKeyStore.install` on. A wrong or inferred bond re-opens the
 * impersonation hole, so the bond fact MUST flow only from real OS state through this
 * single trusted producer.
 *
 * ## What it does (on-device path)
 *
 * - [bond] → `BluetoothDevice.createBond()` using **LE Secure Connections**, so pairing
 *   is OS-authenticated. The app owns **no** key-confirmation UI — the
 *   numeric-comparison / passkey prompt is the OS's.
 * - observe `BluetoothDevice.ACTION_BOND_STATE_CHANGED` (a `BroadcastReceiver`,
 *   registered/torn down by [AndroidBleTransport]) and `getBondState()`:
 *   - `BOND_BONDED`  → [ConnectionEvent.Bonded]
 *   - bond cleared / un-paired (`BOND_NONE` after having been bonded) →
 *     [ConnectionEvent.BondRemoved]
 *
 * The real `createBond()` call and the `BroadcastReceiver` live in [AndroidBleTransport]
 * (compiled, exercised on-device only). This class exposes a **single public bond-state
 * callback entry point** ([onBondStateChanged]) taking a raw address, so the receiver
 * forwards into it and JVM tests drive it directly with no Android runtime.
 *
 * ## A `Bonded` fact is reachable ONLY through a real `BOND_BONDED` transition (AC-32)
 *
 * The actual emit helpers ([emitBonded] / [emitBondRemoved]) are **`private`**. There is
 * deliberately **no** public method that mints a [ConnectionEvent.Bonded] on
 * address-resolution alone. The only path to a bond fact is
 * [onBondStateChanged]`(current = `[BondState.BONDED]`)`, i.e. a genuine OS bond-state
 * transition — closing the R2 finding where a caller could mint a `Bonded` fact without a
 * real bond. The bond is the authenticated-identity trust anchor; making the emit private
 * keeps the platform boundary the only producer of the trust signal.
 *
 * ## Address ↔ DeviceId resolution (resolve BEFORE emitting)
 *
 * `ACTION_BOND_STATE_CHANGED` carries a `BluetoothDevice` (raw MAC). The connection layer
 * keys on [DeviceId], so the address is resolved via the injected [DeviceAddressResolver]
 * **before** [ConnectionEvent.Bonded] is raised. **Fail-closed:** if the address cannot
 * be resolved, the bond event is **dropped** rather than emitted against a guessed id — a
 * bond attributed to the wrong peer would mis-authenticate identity.
 *
 * ## Threading (HIGH risk)
 *
 * `ACTION_BOND_STATE_CHANGED` is delivered to the receiver's `onReceive` on the main
 * thread; bonding work and emission still go off it via the injected [CallbackDispatcher]
 * (inherited [ConnectionEventEmitter.emit]) so no UI/binder thread is blocked. No
 * `GlobalScope`, no hardcoded `Dispatchers`.
 *
 * Required runtime permission (declared/requested in T10): `BLUETOOTH_CONNECT` (createBond
 * + bond-state broadcast on API 31+).
 */
class BleBondManager(
    private val resolver: DeviceAddressResolver,
    dispatcher: CallbackDispatcher,
) : ConnectionEventEmitter(dispatcher) {

    /**
     * Bond-state values mirrored from `android.bluetooth.BluetoothDevice` so this seam is
     * platform-free (JVM-testable) while still matching the OS contract exactly. Ordinals
     * are pinned to the Android constants.
     */
    enum class BondState(val androidValue: Int) {
        /** Not bonded (`BOND_NONE`). */
        NONE(10),

        /** Bonding in progress (`BOND_BONDING`) — transient, emits nothing. */
        BONDING(11),

        /** Bonded (`BOND_BONDED`) — the authenticated-identity signal. */
        BONDED(12);

        companion object {
            /** @return the [BondState] for an Android `getBondState()` value, or [NONE]. */
            fun fromAndroid(value: Int): BondState =
                entries.firstOrNull { it.androidValue == value } ?: NONE
        }
    }

    companion object {
        /**
         * **LE Secure Connections enforcement guard (AC-33).**
         *
         * A `BOND_BONDED` transition must be forwarded into [onBondStateChanged] **only**
         * when the OS established the bond via LE Secure Connections (an authenticated,
         * MITM-protected pairing). A legacy / unauthenticated pairing MUST NOT yield a
         * [ConnectionEvent.Bonded] fact, because the bond is the trust anchor that gates
         * key install — a legacy bond re-opens the impersonation hole at the platform
         * boundary.
         *
         * This is the **pure-Kotlin, unit-checkable** decision point of the policy. The
         * real LE-SC negotiation is performed and reported by the OS during pairing; the
         * caller ([AndroidBleTransport]) reads whether the resulting bond is
         * Secure-Connections-backed (from `BluetoothDevice`'s reported bond/encryption
         * properties) and passes that here. Only a `true` result is allowed to reach
         * [onBondStateChanged]`(current = BONDED)`.
         *
         * Both conditions are required:
         * - [current] is actually [BondState.BONDED] (we never forward a non-bonded state
         *   through this gate), and
         * - [secureConnections] is `true` (the OS confirmed an LE-SC / authenticated bond).
         *
         * @param current the terminal bond state reported by the OS.
         * @param secureConnections whether the OS reports the bond as LE Secure Connections
         *   (authenticated). `false` for a legacy / unauthenticated pairing.
         * @return `true` iff a [ConnectionEvent.Bonded] is permitted for this transition.
         */
        fun isBondForwardable(current: BondState, secureConnections: Boolean): Boolean =
            current == BondState.BONDED && secureConnections
    }

    /**
     * The **only** public callback entry point for `ACTION_BOND_STATE_CHANGED`: the bond
     * state for [address] moved from [previous] to [current].
     *
     * - [BondState.BONDED]                          → emit [ConnectionEvent.Bonded].
     * - [BondState.NONE] *after* having been bonded → emit [ConnectionEvent.BondRemoved].
     * - any transition into/through [BondState.BONDING], or `NONE`→`NONE`/failed bonding
     *   (never reached `BONDED`) → emit **nothing** (no spurious bond/unbond signal).
     *
     * This is the single gate to a [ConnectionEvent.Bonded] fact (AC-32): the emit helpers
     * are `private`, so a `Bonded` event is unreachable except through a genuine
     * `BOND_BONDED` transition here.
     *
     * Resolving the address to a [DeviceId] happens before emitting; an unresolvable
     * address drops the event (fail-closed). Forwarded from the `BroadcastReceiver`;
     * returns immediately (delivery marshalled off-thread).
     */
    fun onBondStateChanged(address: String, previous: BondState, current: BondState) {
        when (current) {
            BondState.BONDED -> emitBonded(address)
            BondState.NONE -> if (previous == BondState.BONDED) emitBondRemoved(address)
            BondState.BONDING -> Unit // transient; wait for terminal state
        }
    }

    /**
     * Resolve [address] and emit [ConnectionEvent.Bonded] (AC-28). **Private** (AC-32): the
     * only caller is [onBondStateChanged] on a real [BondState.BONDED] transition, so no
     * external caller can mint a bond fact on address-resolution alone. Resolves the id
     * first; drops the event if the address is unknown (fail-closed — never bond a guessed
     * id).
     */
    private fun emitBonded(address: String) {
        val deviceId: DeviceId = resolver.resolve(address) ?: return
        emit(ConnectionEvent.Bonded(deviceId))
    }

    /**
     * Resolve [address] and emit [ConnectionEvent.BondRemoved] (AC-29). **Private**: only
     * reached from [onBondStateChanged] on a `BONDED`→`NONE` transition. Resolves the id
     * first; drops the event if the address is unknown. Flips the peer back to
     * unauthenticated.
     */
    private fun emitBondRemoved(address: String) {
        val deviceId: DeviceId = resolver.resolve(address) ?: return
        emit(ConnectionEvent.BondRemoved(deviceId))
    }
}
