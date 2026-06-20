package com.rajmaharjan.security

import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PairingPacket
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * Binds the mesh [DeviceId] to the peer's public key (T12, AC-31) — the self-authenticating
 * identity check that closes the R2 **advertised-DeviceId impersonation** finding.
 *
 * The R1 bond gate ([AuthenticatedPairingManager] + [PeerKeyStore]) proves a peer is OS-bonded,
 * but a [PairingPacket] still carries a *self-asserted* `deviceId` alongside the key. An attacker
 * can bond on its own MAC (a genuine bond) while advertising a **victim's** `deviceId`, then ship
 * its own key under that id — defeating the bond gate by impersonating the id, not the link.
 *
 * This authenticator removes the free choice of `deviceId`: it must equal a deterministic hash of
 * the key. An honest peer computes its own `DeviceId` the same way at identity-creation time, so a
 * truthful packet always satisfies [matches]; a packet pairing someone else's id with this key
 * never can.
 *
 * ## Derivation (canonical — MUST match identity creation)
 *
 * `deviceIdFor(publicKeyEncoded)` = the **low 64 bits** of `SHA-256(publicKeyEncoded)`, taken as
 * the **first 8 bytes** of the 32-byte digest interpreted **big-endian** into a [Long]:
 *
 * ```
 * digest = SHA-256(publicKeyEncoded)           // 32 bytes
 * deviceId = big-endian Long of digest[0..7]   // first 8 bytes, MSB-first
 * ```
 *
 * `publicKeyEncoded` is exactly the X.509 SubjectPublicKeyInfo DER produced by
 * [KeyManager.publicKeyEncoded] (`PublicKey.encoded`) and carried in [PairingPacket.publicKey].
 * The byte order is **pinned** here because both the honest peer (computing its own id at identity
 * creation) and the verifier (this class) must agree exactly; any disagreement would either reject
 * honest peers or — worse — let a mismatched key install. The full [DeviceId] (`Long`) width is
 * unchanged (FROZEN typealias); only its *value derivation* is constrained.
 *
 * ## Composition (not implemented here)
 *
 * T12 is the **pure authenticator** only. The enforcement is threaded into the install gate by the
 * T9 wiring seam, which composes [matches] with the connection-backed bond predicate so a key is
 * installed only when **bonded AND id-matches** — without editing the FROZEN [PeerKeyStore] /
 * [AuthenticatedPairingManager].
 *
 * ## Fail-closed validity gate (self-contained — does not lean on downstream checks)
 *
 * [matches] does **not** trust the carried key bytes blindly. Before the id↔key comparison it
 * requires [PairingPacket.publicKey] to be a non-empty, X.509-decodable [ECPublicKey] on
 * **secp256r1 / NIST P-256** — the same decode + curve validation [PeerKeyStore] performs (AC-30).
 * A self-consistent *malformed* packet (e.g. `deviceId = deviceIdFor(emptyOrGarbage)` paired with
 * those same bytes) hashes consistently but is **not** a valid key, so it is rejected here
 * regardless of the id match. This closes the fail-OPEN where a self-consistent non-key passed the
 * binding check and only relied on [PeerKeyStore]'s downstream P-256 enforcement to be stopped.
 *
 * ## Platform & security
 *
 * Platform-free: JCA `MessageDigest.getInstance("SHA-256")` only, no Android imports, fully
 * JVM-unit-testable. No method logs or echoes any key material — only the non-secret [DeviceId]
 * binding verdict is computed.
 */
class DeviceIdAuthenticator {

    /**
     * Derives the canonical [DeviceId] for [publicKeyEncoded]: the **first 8 bytes** of
     * `SHA-256(publicKeyEncoded)` read **big-endian** into a [Long] (the low-64-bits-of-the-digest
     * convention pinned by this class). Deterministic; the same bytes always yield the same id.
     *
     * This is the derivation an honest peer uses to compute its own `DeviceId` at identity-creation
     * time, so the verifier and the originator agree by construction.
     *
     * @param publicKeyEncoded X.509 SubjectPublicKeyInfo DER bytes (as from
     *   [KeyManager.publicKeyEncoded]). SHA-256 accepts arbitrary bytes, so this never throws on
     *   malformed/empty input — it simply hashes whatever is given.
     */
    fun deviceIdFor(publicKeyEncoded: ByteArray): DeviceId {
        val digest = MessageDigest.getInstance(HASH_ALGORITHM).digest(publicKeyEncoded)
        // Fold the first 8 digest bytes, MSB-first, into a Long. Each byte is masked to its
        // unsigned 0..255 value before shifting so sign-extension cannot corrupt high bytes.
        var deviceId = 0L
        for (i in 0 until DEVICE_ID_BYTES) {
            deviceId = (deviceId shl 8) or (digest[i].toLong() and 0xFF)
        }
        return deviceId
    }

    /**
     * True iff [packet] carries a **valid P-256 public key** *and* its self-asserted
     * [PairingPacket.deviceId] equals `deviceIdFor(packet.publicKey)` — i.e. the key is genuine and
     * the id is the canonical hash of that key (AC-31).
     *
     * **Fail-closed validity gate (self-contained):** the key bytes are first decoded and validated
     * as a non-empty, X.509 [ECPublicKey] on secp256r1 / P-256 (mirroring [PeerKeyStore]'s decode,
     * AC-30). If they do **not** decode to a valid P-256 key, [matches] returns `false`
     * **before/regardless of** the id comparison — so a self-consistent malformed key
     * (`deviceId == deviceIdFor(badBytes)` with those same `badBytes`) never passes here. Only once
     * the key is proven valid is the id↔key binding compared. Never throws; logs no key material.
     */
    fun matches(packet: PairingPacket): Boolean =
        try {
            // Fail-closed validity gate first: a malformed / empty / non-P-256 key is rejected here,
            // independent of the deviceId, so a self-consistent non-key cannot fail open.
            if (!isValidP256PublicKey(packet.publicKey)) {
                false
            } else {
                packet.deviceId == deviceIdFor(packet.publicKey)
            }
        } catch (_: Exception) {
            // Defensive: keep the binding check total and fail-closed. No key material logged.
            false
        }

    /**
     * True iff [encoded] decodes as a non-empty X.509 SubjectPublicKeyInfo [ECPublicKey] on
     * secp256r1 / NIST P-256 — the same decode + curve validation [PeerKeyStore] applies (AC-30).
     * Returns `false` (never throws) on empty / malformed / non-EC / wrong-curve bytes. Logs no key
     * material. JCA-only (no Android imports).
     */
    private fun isValidP256PublicKey(encoded: ByteArray): Boolean =
        try {
            if (encoded.isEmpty()) {
                false
            } else {
                val key = KeyFactory.getInstance(KEY_ALGORITHM)
                    .generatePublic(X509EncodedKeySpec(encoded))
                key is ECPublicKey && isP256(key.params)
            }
        } catch (_: Exception) {
            // Malformed / non-EC / empty key bytes: reject, do not crash, do not log content.
            false
        }

    /**
     * True iff [params] describe the secp256r1 / NIST P-256 curve. Compares the curve field,
     * generator point, group order, and cofactor against the reference named-curve params — the
     * same comparison [PeerKeyStore.isP256] performs.
     */
    private fun isP256(params: ECParameterSpec): Boolean {
        val ref = P256_PARAMS ?: return false
        return params.curve == ref.curve &&
            params.generator == ref.generator &&
            params.order == ref.order &&
            params.cofactor == ref.cofactor
    }

    private companion object {
        /** JCA digest algorithm for the id derivation. */
        const val HASH_ALGORITHM = "SHA-256"

        /** Number of leading digest bytes folded into the [DeviceId] (low 64 bits). */
        const val DEVICE_ID_BYTES = 8

        /** JCA key-factory algorithm; must match [KeyManager]'s keypair algorithm. */
        const val KEY_ALGORITHM = "EC"

        /** Named curve: NIST P-256 / secp256r1. Must match [KeyManager]'s curve. */
        const val CURVE_NAME = "secp256r1"

        /**
         * Reference secp256r1 / P-256 parameters, derived once from the JCA named curve, used to
         * validate that a carried peer key lives on the expected curve (AC-30) — mirroring
         * [PeerKeyStore]'s reference params. `null` only if the platform lacks the EC provider/curve
         * (not expected on supported targets), in which case curve validation fails closed and no
         * key is ever accepted.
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
