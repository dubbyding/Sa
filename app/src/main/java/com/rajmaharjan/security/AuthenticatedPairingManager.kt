package com.rajmaharjan.security

import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PairingPacket

/**
 * Owns the **authenticated-pairing state machine** that closes the impersonation finding
 * (T11, AC-28/AC-29). It is the single trust gate between an inbound [PairingPacket] and a
 * write into [PeerKeyStore].
 *
 * A [PairingPacket] is unauthenticated by itself — anyone can broadcast any `deviceId` with
 * any public key. This manager refuses to bind a key to a device id unless an injected
 * [BondStatusProvider] confirms that device is the genuine, currently-bonded peer. It hands
 * the bond check to [PeerKeyStore.install] as a **callback** that the store evaluates inside
 * its atomic per-key critical section — it **never** bypasses the store's own gate, and the
 * bond is now sampled at the exact moment of the write (no check-then-write TOCTOU window).
 *
 * ## Decoupling (PLAN D1/D2)
 *
 * The BLE bond signal is threaded in as a plain boolean via [BondStatusProvider], so this
 * class — and the whole `security` layer — stays platform-free and JVM-unit-testable. The
 * Android binding (a `connection`-backed provider) is injected by wiring (T9).
 *
 * ## Observable rejection (GUARDS Observability)
 *
 * A failed pairing is never silently swallowed: [handlePairing] returns a typed
 * [PairingResult] distinguishing the install from each rejection reason, so callers (and
 * tests) can observe *why* a pairing was refused:
 * - unbonded device → [PairingResult.RejectedNotBonded] (no install, no overwrite);
 * - bonded but the key cannot be installed (bad / empty / non-EC / non-P-256 bytes) →
 *   [PairingResult.RejectedInvalidKey] (AC-30 surfaced through the manager).
 *
 * Because the store evaluates the bond callback inside the per-key critical section before it
 * mutates the map, the re-pair/rotation rule (AC-29) follows automatically: an
 * already-installed key is replaced only when the device is currently bonded at write time.
 * This contract is made explicit here.
 *
 * ## Security
 *
 * No method logs or echoes key material. Rejection is reported only as a typed result over
 * the non-secret [DeviceId]; the carried public-key bytes are never logged.
 */
class AuthenticatedPairingManager(
    private val peerKeyStore: PeerKeyStore,
    private val bondStatusProvider: BondStatusProvider,
) {

    /**
     * Runs the authenticated-pairing state machine for [packet].
     *
     * 1. Calls [PeerKeyStore.install] with a callback that consults
     *    [BondStatusProvider.isBonded] for `packet.deviceId`. The store invokes that callback
     *    **inside** its atomic critical section — the only path to a store write; the store
     *    gate is never bypassed and the bond is sampled at write time (no TOCTOU).
     * 2. Maps the [InstallOutcome] to a typed [PairingResult]:
     *    - [InstallOutcome.INSTALLED] → [PairingResult.Installed] (fresh pair or AC-29 rotation);
     *    - [InstallOutcome.NOT_AUTHENTICATED] → [PairingResult.RejectedNotBonded] (no install, no overwrite);
     *    - [InstallOutcome.INVALID_KEY] → [PairingResult.RejectedInvalidKey] (bad/non-P-256 key).
     *
     * Never throws: the store swallows malformed input, and the bond check is a pure boolean.
     */
    fun handlePairing(packet: PairingPacket): PairingResult {
        val deviceId = packet.deviceId
        val outcome = peerKeyStore.install(packet) { bondStatusProvider.isBonded(deviceId) }
        return when (outcome) {
            InstallOutcome.INSTALLED -> PairingResult.Installed(deviceId)
            InstallOutcome.NOT_AUTHENTICATED -> PairingResult.RejectedNotBonded(deviceId)
            InstallOutcome.INVALID_KEY -> PairingResult.RejectedInvalidKey(deviceId)
        }
    }
}

/**
 * Typed outcome of [AuthenticatedPairingManager.handlePairing] (GUARDS Observability).
 *
 * Each variant carries the non-secret [deviceId] only — never key material — so a rejection
 * is observable without leaking the offered key.
 */
sealed class PairingResult {
    /** The [DeviceId] this result pertains to. */
    abstract val deviceId: DeviceId

    /** The key was authenticated, decoded as P-256, and stored (new pairing or AC-29 rotation). */
    data class Installed(override val deviceId: DeviceId) : PairingResult()

    /** Rejected: the announcing device is not currently bonded — no install, no overwrite (AC-28/AC-29). */
    data class RejectedNotBonded(override val deviceId: DeviceId) : PairingResult()

    /** Rejected: bonded, but the offered key was malformed / non-EC / not on P-256 (AC-30). Store unchanged. */
    data class RejectedInvalidKey(override val deviceId: DeviceId) : PairingResult()
}
