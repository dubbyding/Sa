package com.rajmaharjan.security

import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PairingPacket
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.PublicKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory store of peer public keys, keyed by [DeviceId] (T3, AC-28/AC-29/AC-30).
 *
 * When a [PairingPacket] arrives, [install] decodes the carried public-key bytes and — only
 * if the caller proves the announcing device is authenticated — stores the resulting
 * [PublicKey] under that device's id. [PacketSigner.verify] later looks the key up by the
 * **originator's** `sourceId` to verify audio-packet signatures — including for relayed
 * packets, where the relay never re-signs (AC-19).
 *
 * ## Authentication gate (AC-28/AC-29 — impersonation defence; TOCTOU-closed)
 *
 * A [PairingPacket] is unauthenticated by itself: anyone can broadcast any `deviceId` with
 * any public key, so installing on receipt would let an attacker bind their own key to a
 * victim's device id and impersonate them. [install] therefore takes an `authenticate`
 * **callback** — the BLE bond check threaded in by the `connection`/wiring layer (PLAN
 * D1/D2). Crucially, that callback is invoked **inside** the per-key [ConcurrentHashMap.compute]
 * critical section, so the authentication decision and the map mutation are one atomic
 * operation: a bond revoked in the gap between "check" and "write" can no longer slip a key
 * in. When the callback returns `false`, [install] stores **nothing**, never overwrites an
 * existing key, and reports [InstallOutcome.NOT_AUTHENTICATED]. Overwriting/rotating an
 * already-installed key likewise requires the callback to return `true` (AC-29). The signal
 * is a plain boolean callback so the `security` layer stays platform-free and JVM-testable —
 * it never reads an Android API.
 *
 * ## Curve enforcement (AC-30)
 *
 * Only an [ECPublicKey] on **secp256r1 / NIST P-256** is accepted. After decoding, the key's
 * curve parameters are compared against the reference P-256 parameters (curve, generator,
 * order, cofactor); any other curve — even when authenticated — is rejected
 * ([InstallOutcome.INVALID_KEY], nothing stored). This matches the curve [KeyManager]
 * generates and [PacketSigner] verifies with.
 *
 * ## Public-key wire encoding (binding contract with [KeyManager])
 *
 * [PairingPacket.publicKey] carries the JCA-standard **X.509 SubjectPublicKeyInfo DER**
 * produced by [KeyManager.publicKeyEncoded] (`PublicKey.encoded`). [install] decodes it
 * with `KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))`, so a
 * peer's exported key round-trips end to end.
 *
 * ## Failure handling
 *
 * Malformed / non-EC / non-P-256 / empty public-key bytes do **not** crash the store:
 * [install] returns [InstallOutcome.INVALID_KEY] and stores nothing, leaving any previously
 * installed key untouched. A well-formed, authenticated re-pair (same device id, new P-256
 * key) overwrites the prior entry.
 *
 * ## Thread-safety
 *
 * Backed by a [ConcurrentHashMap]; pairing events and verification may run on different
 * coroutines/threads, so reads and writes are individually safe without external locking.
 * [install] additionally performs the auth check, decode, and write as a single atomic
 * per-key [ConcurrentHashMap.compute], closing the check-then-write TOCTOU window.
 *
 * ## Security
 *
 * Stores only **public** material. No method logs or echoes key bytes; the
 * [InstallOutcome] result of [install] reveals only the success/failure category, never any
 * key content.
 */
class PeerKeyStore {

    private val keysByDevice = ConcurrentHashMap<DeviceId, PublicKey>()

    /**
     * Decodes and stores the public key carried by [packet], keyed by its device id, **only
     * when [authenticate] returns true and the key is a valid P-256 public key** — with the
     * auth check and the store write performed as one atomic per-key operation (no TOCTOU).
     *
     * The [authenticate] callback is invoked **inside** a [ConcurrentHashMap.compute] for
     * [PairingPacket.deviceId], so the bond verdict is sampled at the exact moment of the
     * write under the per-key lock. A bond revoked between an earlier check and this call can
     * therefore no longer let a key slip in: each branch decides the outcome and returns the
     * map value (existing, unchanged, on any rejection) atomically.
     *
     * @param authenticate the caller's bond check (BLE bond state, threaded in from wiring),
     *   evaluated at write time inside the critical section. When it returns `false`, nothing
     *   is installed and no existing key is overwritten (AC-28/AC-29).
     * @return [InstallOutcome.INSTALLED] if authenticated, decoded as a P-256 [ECPublicKey],
     *   and stored (overwriting any prior key for the same device);
     *   [InstallOutcome.NOT_AUTHENTICATED] if [authenticate] returned false;
     *   [InstallOutcome.INVALID_KEY] if the bytes were malformed/empty/non-EC/non-P-256 — in
     *   the latter two cases the store is left unchanged. Never throws on bad input and never
     *   logs key material.
     */
    fun install(packet: PairingPacket, authenticate: () -> Boolean): InstallOutcome {
        // Assigned in EVERY branch below so a CAS retry of the compute lambda cannot leave a
        // stale value; initialised to a safe, fail-closed default.
        var outcome = InstallOutcome.NOT_AUTHENTICATED
        keysByDevice.compute(packet.deviceId) { _, existing ->
            when {
                !authenticate() -> {
                    outcome = InstallOutcome.NOT_AUTHENTICATED
                    existing // no change, no overwrite
                }
                else -> {
                    val decoded = decodeP256PublicKey(packet.publicKey)
                    if (decoded == null) {
                        outcome = InstallOutcome.INVALID_KEY
                        existing // bad/empty/non-P-256: no eviction
                    } else {
                        outcome = InstallOutcome.INSTALLED
                        decoded
                    }
                }
            }
        }
        return outcome
    }

    /** Returns the stored public key for [deviceId], or `null` if none is installed. */
    fun publicKeyFor(deviceId: DeviceId): PublicKey? = keysByDevice[deviceId]

    /** True if a public key is installed for [deviceId]. */
    fun contains(deviceId: DeviceId): Boolean = keysByDevice.containsKey(deviceId)

    /**
     * Decodes X.509 SubjectPublicKeyInfo DER EC key bytes into a P-256 [ECPublicKey],
     * returning `null` (never throwing) on any malformation **or** on any non-P-256 curve.
     * The catch is intentionally broad: the JCA may surface bad input as several unrelated
     * exception types and a runtime [IllegalArgumentException] for an empty/garbage spec.
     */
    private fun decodeP256PublicKey(encoded: ByteArray): PublicKey? =
        try {
            if (encoded.isEmpty()) {
                null
            } else {
                val key = KeyFactory.getInstance(KEY_ALGORITHM)
                    .generatePublic(X509EncodedKeySpec(encoded))
                if (key is ECPublicKey && isP256(key.params)) key else null
            }
        } catch (_: Exception) {
            // Malformed/non-EC/empty key bytes: do not crash, do not log content.
            null
        }

    /**
     * True iff [params] describe the secp256r1 / NIST P-256 curve. Compares the curve field,
     * generator point, group order, and cofactor against the reference named-curve params.
     */
    private fun isP256(params: ECParameterSpec): Boolean {
        val ref = P256_PARAMS ?: return false
        return params.curve == ref.curve &&
            params.generator == ref.generator &&
            params.order == ref.order &&
            params.cofactor == ref.cofactor
    }

    private companion object {
        /** JCA key-factory algorithm; must match [KeyManager]'s keypair algorithm. */
        const val KEY_ALGORITHM = "EC"

        /** Named curve: NIST P-256 / secp256r1. Must match [KeyManager]'s curve. */
        const val CURVE_NAME = "secp256r1"

        /**
         * Reference secp256r1 / P-256 parameters, derived once from the JCA named curve, used
         * to validate that decoded peer keys live on the expected curve (AC-30). `null` only
         * if the platform lacks the EC provider/curve (not expected on supported targets), in
         * which case curve validation fails closed and no key is ever accepted.
         */
        val P256_PARAMS: ECParameterSpec? = try {
            AlgorithmParameters.getInstance(KEY_ALGORITHM).run {
                init(ECGenParameterSpec(CURVE_NAME))
                getParameterSpec(ECParameterSpec::class.java)
            }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Atomic result of [PeerKeyStore.install] (AC-28/AC-29/AC-30, TOCTOU-closed).
 *
 * Reported instead of a bare boolean so the auth-rejection and key-rejection cases are
 * distinguishable by callers (e.g. [AuthenticatedPairingManager] maps each to a typed
 * [PairingResult]). Carries no key material.
 */
enum class InstallOutcome {
    /** Authenticated, decoded as a P-256 [ECPublicKey], and stored (fresh pair or AC-29 rotation). */
    INSTALLED,

    /** The auth callback returned false at write time — nothing installed, no overwrite (AC-28/AC-29). */
    NOT_AUTHENTICATED,

    /** Authenticated, but the offered key was malformed / empty / non-EC / non-P-256 (AC-30). Store unchanged. */
    INVALID_KEY,
}
