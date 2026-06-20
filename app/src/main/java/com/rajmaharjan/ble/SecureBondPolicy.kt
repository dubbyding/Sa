package com.rajmaharjan.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice

/**
 * **LE Secure Connections / authentication signal** for the bond gate (AC-33).
 *
 * The bond is the authenticated-identity trust anchor that gates key install
 * ([com.rajmaharjan.connection.PeerRegistry] → `PeerKeyStore.install`). A `BOND_BONDED`
 * transition may produce a [com.rajmaharjan.connection.ConnectionEvent.Bonded] fact
 * **only** when the OS established the bond via LE Secure Connections — an authenticated,
 * MITM-protected pairing. A legacy / unauthenticated bond re-opens the impersonation hole
 * and MUST be dropped.
 *
 * ## Why this is a seam (and why it FAILS CLOSED)
 *
 * Android exposes **no clean public per-bond "Secure Connections" boolean**. Rather than
 * fake the signal (e.g. equating `bondState == BOND_BONDED` with LE-SC — which is always
 * true at the gate and therefore fails *open*), this seam makes the authentication signal
 * an **honest, injected, fail-closed input**:
 *
 * - the production impl ([authenticatedLink]) derives authentication from an **observable**
 *   platform signal — confirming the GATT link to the peer is authenticated + encrypted +
 *   MITM-protected before treating the bond as Secure-Connections-backed; and
 * - when no reliable signal is available for the target API levels, the impl returns
 *   `false`, so the BONDED transition is **dropped (fail closed)** rather than forwarded.
 *
 * The pure-Kotlin decision ([BleBondManager.isBondForwardable]) stays the unit-checkable
 * policy point; this seam supplies the *real* boolean it consumes. Making it injectable
 * lets JVM tests drive `true` / `false` / unknown without an Android runtime.
 *
 * The function MUST NEVER return a constant `true`.
 */
fun interface SecureBondPolicy {

    /**
     * @return `true` **only** when [device]'s established bond is confirmed to be an
     *   authenticated LE Secure Connections (MITM-protected) bond. Returns `false` when the
     *   bond is legacy / unauthenticated **or when the LE-SC status cannot be confirmed**
     *   on this platform (fail closed — the BONDED transition is then dropped, never
     *   forwarded).
     */
    fun isAuthenticatedSecureBond(device: BluetoothDevice): Boolean

    companion object {
        /**
         * Production [SecureBondPolicy].
         *
         * **Device-gated limitation (documented per AC-33):** Android has no public API that
         * reports, for an arbitrary `BluetoothDevice`, whether its stored bond was negotiated
         * with LE Secure Connections. The only documented, *observable* path is to require an
         * **authenticated + encrypted + MITM-protected GATT link** to the peer before trusting
         * the bond as Secure-Connections-backed. The caller supplies that link-authentication
         * probe via [linkIsAuthenticatedSecure]; when no such confirmed link exists (or the
         * probe is unavailable for the running API level), this returns `false` and the bond
         * is **dropped (fail closed)** — it never mints a `Bonded` trust fact.
         *
         * This deliberately errs toward dropping a genuine bond rather than forwarding an
         * unauthenticated one: a missed `Bonded` only delays trust establishment, whereas a
         * forwarded legacy bond re-opens the impersonation hole at the platform boundary.
         *
         * @param linkIsAuthenticatedSecure observable probe — `true` iff there is a current
         *   GATT link to the peer confirmed authenticated + encrypted + MITM-protected. The
         *   default (`{ false }`) is the safest: with no confirmed link, every bond is dropped
         *   until on-device wiring supplies a real probe. NEVER pass `{ true }`.
         */
        // `device.bondState` requires BLUETOOTH_CONNECT; the grant is the caller's contract
        // (checked by T10's PermissionGate before any transport call), mirroring the
        // class-level suppression on AndroidBleTransport. Not silently skipped — documented.
        @SuppressLint("MissingPermission")
        fun authenticatedLink(
            linkIsAuthenticatedSecure: (BluetoothDevice) -> Boolean = { false },
        ): SecureBondPolicy = SecureBondPolicy { device ->
            // Fail closed: a bond is Secure-Connections-backed only if the OS reports the
            // device bonded AND we can observe an authenticated, MITM-protected link to it.
            // Either condition unknown/unconfirmable → false → BONDED dropped.
            device.bondState == BluetoothDevice.BOND_BONDED &&
                linkIsAuthenticatedSecure(device)
        }
    }
}
