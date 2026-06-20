package com.rajmaharjan.security

import com.rajmaharjan.serialization.DeviceId
import java.security.Signature

/**
 * Signs and verifies the canonical bytes of audio packets (T3, AC-17/AC-18/AC-19).
 *
 * - [sign] uses this device's private key (held by [KeyManager]) to produce an ECDSA
 *   signature over the **T2 canonical bytes**
 *   ([com.rajmaharjan.serialization.BinaryCodec.canonicalBytes]), which already exclude
 *   the mutable `ttl` and the signature field. This signer never re-derives its own
 *   canonical form — the caller passes the exact bytes to sign.
 * - [verify] looks up the **originator's** public key by `sourceId` in [PeerKeyStore] and
 *   verifies the signature over the supplied canonical bytes. Relays decrement `ttl` and
 *   pass the signature through unmodified, so verification of a relayed packet still
 *   succeeds against the originator's key over the (ttl-free) canonical bytes (AC-19).
 *
 * ## verify never throws
 *
 * [verify] returns `false` — never an exception — for every failure mode:
 * - signature does not match the bytes (tampered payload, wrong key),
 * - no public key is installed for `sourceId` (unknown peer),
 * - empty / malformed / garbage signature bytes,
 * - any underlying JCA failure.
 *
 * This lets the inbound pipeline simply *drop* a packet on `false` (AC-18) without
 * exception handling at the call site.
 *
 * ## Algorithm
 *
 * `SHA256withECDSA`, matching the EC (secp256r1) keys from [KeyManager].
 *
 * ## Security
 *
 * No method logs or echoes key material, signatures, or canonical bytes. The private key
 * is reached only through the package-internal [KeyManager.signingKey].
 */
class PacketSigner(
    private val keyManager: KeyManager,
    private val peerKeyStore: PeerKeyStore,
) {

    /**
     * Signs [canonicalBytes] (the T2 canonical bytes of an audio packet) with this
     * device's private key and returns the ECDSA signature.
     *
     * @throws java.security.GeneralSecurityException only on a genuine provider failure;
     *   normal signing of valid bytes does not throw. (Signing uses our own key, so unlike
     *   [verify] there is no untrusted-input failure mode to swallow.)
     */
    fun sign(canonicalBytes: ByteArray): ByteArray {
        val signer = Signature.getInstance(SIGNATURE_ALGORITHM)
        signer.initSign(keyManager.signingKey)
        signer.update(canonicalBytes)
        return signer.sign()
    }

    /**
     * Verifies [signature] over [canonicalBytes] using the public key stored for
     * [sourceId] (the packet originator). Returns `false` — never throws — on a bad/missing
     * signature, an unknown peer, or malformed signature bytes.
     */
    fun verify(sourceId: DeviceId, canonicalBytes: ByteArray, signature: ByteArray): Boolean {
        if (signature.isEmpty()) return false
        val publicKey = peerKeyStore.publicKeyFor(sourceId) ?: return false
        return try {
            val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
            verifier.initVerify(publicKey)
            verifier.update(canonicalBytes)
            verifier.verify(signature)
        } catch (_: Exception) {
            // Malformed signature encoding or any JCA failure → reject, never throw.
            false
        }
    }

    private companion object {
        /** ECDSA over SHA-256; matches [KeyManager]'s EC (secp256r1) keys. */
        const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
    }
}
