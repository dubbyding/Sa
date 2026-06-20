package com.rajmaharjan.security

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.ECGenParameterSpec

/**
 * Session-scoped EC keypair owner for this device (T3, AC-15).
 *
 * Generates a fresh elliptic-curve keypair on construction and holds it **in memory
 * only**. There is intentionally no cross-session persistence and no Android Keystore
 * integration in v1 (PLAN §11 — "Cross-session key persistence (deferred)"): restarting
 * the app produces a new identity and peers must re-pair. That accepted limitation keeps
 * the v1 surface small and free of key-at-rest concerns.
 *
 * ## Curve & algorithms
 *
 * - Curve: **secp256r1 (NIST P-256)** via [ECGenParameterSpec] — a widely interoperable
 *   256-bit curve, ample for origin-authentication of audio packets.
 * - Keypair: `KeyPairGenerator.getInstance("EC")`.
 * - Signatures: `Signature.getInstance("SHA256withECDSA")` (performed by [PacketSigner]).
 *
 * ## Public-key wire encoding (binding contract with [PeerKeyStore])
 *
 * [publicKeyEncoded] returns the JCA-standard **X.509 SubjectPublicKeyInfo DER**
 * (`PublicKey.encoded`). This is exactly what [PeerKeyStore.install] decodes with
 * `X509EncodedKeySpec`, so a device's exported public key round-trips:
 * `KeyManager.publicKeyEncoded` → `PairingPacket.publicKey` → peer's [PeerKeyStore] →
 * successful [PacketSigner.verify] of that device's signatures.
 *
 * ## Security
 *
 * The private key is exposed **only** internally (same package, [signingKey]) for
 * [PacketSigner] to sign with. It is never returned to outside callers, never logged,
 * and never serialised. No method here logs or echoes any key material.
 */
class KeyManager private constructor(private val keyPair: KeyPair) {

    /**
     * This device's public key encoded as X.509 SubjectPublicKeyInfo DER — the bytes to
     * place in an outbound [com.rajmaharjan.serialization.PairingPacket]. A defensive copy
     * is returned so callers cannot mutate the backing array (read-only-bytes contract).
     */
    val publicKeyEncoded: ByteArray
        get() = keyPair.public.encoded.copyOf()

    /** This device's public key object. Public material; safe to expose. */
    val publicKey: PublicKey
        get() = keyPair.public

    /**
     * This device's private signing key. **Package-internal only** — used solely by
     * [PacketSigner] to produce signatures. Never expose, log, or serialise this.
     */
    internal val signingKey: PrivateKey
        get() = keyPair.private

    companion object {
        /** JCA key-pair algorithm. */
        private const val KEY_ALGORITHM = "EC"

        /** Named curve: NIST P-256 / secp256r1. */
        private const val CURVE_NAME = "secp256r1"

        /**
         * Generates a fresh in-memory EC ([CURVE_NAME]) keypair for this session.
         *
         * @throws java.security.GeneralSecurityException if the platform lacks the EC
         *   provider or the named curve (not expected on supported Android/JVM targets).
         */
        fun generate(): KeyManager {
            val generator = KeyPairGenerator.getInstance(KEY_ALGORITHM)
            generator.initialize(ECGenParameterSpec(CURVE_NAME))
            return KeyManager(generator.generateKeyPair())
        }
    }
}
