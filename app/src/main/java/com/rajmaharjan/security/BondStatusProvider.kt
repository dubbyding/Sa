package com.rajmaharjan.security

import com.rajmaharjan.serialization.DeviceId

/**
 * Authentication signal for the authenticated-pairing state machine (T11, AC-28/AC-29).
 *
 * Decouples the BLE bond fact from key installation: [AuthenticatedPairingManager] consults
 * an implementation of this interface to decide whether a received `PairingPacket` may be
 * trusted to bind its carried public key to its `deviceId`. A `true` result means the
 * announcing device is the genuine, currently-bonded peer; a `false` result means the
 * pairing is unauthenticated and must be rejected (no install, no overwrite).
 *
 * ## Platform-free by contract
 *
 * This interface is a plain boolean abstraction — **no Android imports**. At runtime the
 * `connection` layer (T7) supplies an implementation backed by the real BLE bond state
 * (wired in by T9); unit tests supply a fake. Keeping the `security` layer behind this
 * boolean is what lets the trust gate stay JVM-unit-testable off-device.
 *
 * ## Security
 *
 * Returns only a boolean trust verdict for a [DeviceId]; it carries no key material.
 */
fun interface BondStatusProvider {
    /**
     * @return `true` iff [deviceId] is the genuine, currently-bonded peer — i.e. a pairing
     *   announcing this id may be trusted to install/rotate its public key. `false` for any
     *   unbonded or unknown device.
     */
    fun isBonded(deviceId: DeviceId): Boolean
}
