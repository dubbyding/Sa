package com.rajmaharjan.security

import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PairingPacket

/**
 * The **single sanctioned entry point** for an inbound [PairingPacket] (T16, AC-38) — the full
 * install gate lifted **into the `security` crypto authority** instead of the wiring layer.
 *
 * This authority composes the two trust checks that, together, close the impersonation vector:
 *
 * 1. **Identity binding (T12, AC-31):** [DeviceIdAuthenticator.matches] — the packet's
 *    self-asserted [PairingPacket.deviceId] must equal `deviceIdFor(packet.publicKey)`, and the
 *    key must be a valid P-256 [java.security.interfaces.ECPublicKey]. This is run **first and
 *    unconditionally**; a mismatch / non-P-256 / malformed key is rejected here and the
 *    [AuthenticatedPairingManager] is **never** consulted (install nothing).
 * 2. **Bond-gated atomic install (T11/T3, AC-28/AC-29):** only once the id binding holds is the
 *    packet delegated to [AuthenticatedPairingManager.handlePairing], whose connection-backed
 *    [BondStatusProvider] gates the actual `PeerKeyStore.install` inside the store's atomic
 *    per-key critical section (no TOCTOU).
 *
 * Running the id check **before** the bond check is load-bearing: an attacker can bond on its own
 * MAC (a genuine bond) while advertising a **victim's** `deviceId` and shipping its own key under
 * that id. The bond check alone would pass; the id check does not, and because it runs first the
 * id-mismatched key never reaches the install call **even when the device is bonded**. This is the
 * defence-in-depth property — the gate lives in the authority, not in any caller's wiring.
 *
 * ## Guard note — this is the ONLY sanctioned install path (cross-reference)
 *
 * [AuthenticatedPairingManager.handlePairing] and, transitively, [PeerKeyStore.install] MUST be
 * reached **only** via this authority for the `deviceId == H(publicKey)` binding to hold. Calling
 * the manager (or the store) directly bypasses the [DeviceIdAuthenticator.matches] pre-gate and
 * re-opens the advertised-DeviceId impersonation vector: a bonded-but-id-mismatched key would
 * install. Wiring (T9/T14) constructs this authority and routes every inbound [PairingPacket]
 * through [handlePairing]; no other code path may call the manager/store install surface.
 *
 * ## DeviceId derivation (wording-consistency, R3 D12)
 *
 * The identity binding rests on the canonical [DeviceId] derivation in [DeviceIdAuthenticator]:
 * the **first 8 bytes of `SHA-256(publicKeyEncoded)`, big-endian**, folded into the 64-bit
 * `DeviceId`. The honest peer computes its own id the same way at identity creation, so a truthful
 * packet always matches.
 *
 * ## Platform & security
 *
 * Platform-free: no Android imports; the bond signal arrives as a plain boolean via the manager's
 * injected [BondStatusProvider], keeping the whole authority JVM-unit-testable off-device. Every
 * rejection is **observable** via the typed [Result] (GUARDS Observability) — no silent swallow.
 * No method logs or echoes key material; results carry only the non-secret [DeviceId].
 *
 * @constructor wraps the (FROZEN) [deviceIdAuthenticator] and [authenticatedPairingManager]; the
 *   manager itself already holds the [PeerKeyStore] + [BondStatusProvider]. This authority edits
 *   neither — it only composes them.
 */
class IdentityBoundPairingAuthority(
    private val deviceIdAuthenticator: DeviceIdAuthenticator,
    private val authenticatedPairingManager: AuthenticatedPairingManager,
) {

    /**
     * Runs the full install gate for [packet] and returns a typed [Result] (never throws).
     *
     * 1. [DeviceIdAuthenticator.matches] is evaluated **first and unconditionally**. If it is
     *    `false` (id mismatch, non-P-256, or malformed key) → [Result.RejectedIdMismatch] and the
     *    [AuthenticatedPairingManager] is not called — nothing is installed.
     * 2. Only on a match is [AuthenticatedPairingManager.handlePairing] invoked (bond-gated atomic
     *    install), and its [PairingResult] mapped 1:1 to this authority's [Result]:
     *    - [PairingResult.Installed] → [Result.Installed];
     *    - [PairingResult.RejectedNotBonded] → [Result.RejectedNotBonded];
     *    - [PairingResult.RejectedInvalidKey] → [Result.RejectedInvalidKey].
     */
    fun handlePairing(packet: PairingPacket): Result {
        // (1) Identity-binding pre-gate (AC-31/AC-38): run FIRST and UNCONDITIONALLY. A victim-id +
        //     attacker-key packet — or a non-P-256 / malformed key — is rejected here and the
        //     manager is never reached, so an id-mismatched key cannot install even when bonded.
        if (!deviceIdAuthenticator.matches(packet)) {
            return Result.RejectedIdMismatch(packet.deviceId)
        }
        // (2) Bond-gated atomic install (AC-28/AC-29): id binding holds; the manager's
        //     connection-backed bond provider gates PeerKeyStore.install at write time.
        return when (val result = authenticatedPairingManager.handlePairing(packet)) {
            is PairingResult.Installed -> Result.Installed(result.deviceId)
            is PairingResult.RejectedNotBonded -> Result.RejectedNotBonded(result.deviceId)
            is PairingResult.RejectedInvalidKey -> Result.RejectedInvalidKey(result.deviceId)
        }
    }

    /**
     * Typed outcome of [handlePairing] (GUARDS Observability) — distinguishes each rejection from
     * an install so callers and tests can observe *why* a pairing was refused. Each variant carries
     * only the non-secret [deviceId]; **never** key material.
     */
    sealed interface Result {
        /** The [DeviceId] this result pertains to. */
        val deviceId: DeviceId

        /** Bonded **and** `deviceId == H(publicKey)` **and** P-256 — the key was installed. */
        data class Installed(override val deviceId: DeviceId) : Result

        /**
         * Rejected at the identity-binding pre-gate (AC-31/AC-38): `deviceId != H(publicKey)`, or
         * the key was non-P-256 / malformed. Nothing was installed; the manager was never called.
         */
        data class RejectedIdMismatch(override val deviceId: DeviceId) : Result

        /** Rejected: id binding held, but the device is not currently bonded (AC-28/AC-29). */
        data class RejectedNotBonded(override val deviceId: DeviceId) : Result

        /**
         * Rejected: id binding and bond held, but the manager/store could not install the key
         * (e.g. it failed the store's own decode/curve check). Store unchanged.
         */
        data class RejectedInvalidKey(override val deviceId: DeviceId) : Result
    }
}
