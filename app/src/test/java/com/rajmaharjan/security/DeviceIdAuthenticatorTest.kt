package com.rajmaharjan.security

import com.rajmaharjan.serialization.PairingPacket
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [DeviceIdAuthenticator] (T12, AC-31) — the `deviceId == H(publicKey)` binding that
 * closes the advertised-DeviceId impersonation vector.
 *
 * Coverage:
 * - `deviceIdFor` is deterministic and pinned to a known SHA-256 vector (so T9 / identity creation
 *   compute the *same* id from the same key bytes);
 * - `matches` is true for a self-consistent packet built from a real [KeyManager] key;
 * - the adversarial case: a victim's advertised `deviceId` carried with an attacker's real key does
 *   NOT match (the core impersonation test);
 * - malformed / empty key bytes fail closed (false, no throw);
 * - the fail-closed validity gate: a self-consistent non-key (empty / garbage) or a self-consistent
 *   wrong-curve EC key (secp384r1) is rejected here regardless of the id match (no fail-open).
 */
class DeviceIdAuthenticatorTest {

    private val authenticator = DeviceIdAuthenticator()

    @Test
    fun `deviceIdFor is deterministic`() {
        val key = "any-public-key-bytes".toByteArray()
        assertEquals(authenticator.deviceIdFor(key), authenticator.deviceIdFor(key))
    }

    @Test
    fun `deviceIdFor matches a known SHA-256 vector`() {
        // KNOWN VECTOR (pins the exact derivation: first 8 bytes of the digest, big-endian → Long).
        // SHA-256("T12-known-vector")
        //   = 58ccd903a495bb96f8f819732e28237c080810a421f6a36316eef76dd5459467
        // First 8 bytes, big-endian: 0x58ccd903a495bb96 = 6398727780256037782.
        val input = "T12-known-vector".toByteArray()
        val expected = 0x58ccd903a495bb96L

        // Sanity: confirm the hardcoded expectation against an independent JCA computation, so the
        // vector itself cannot silently drift from real SHA-256.
        val digest = MessageDigest.getInstance("SHA-256").digest(input)
        var independent = 0L
        for (i in 0 until 8) {
            independent = (independent shl 8) or (digest[i].toLong() and 0xFF)
        }
        assertEquals(expected, independent)

        assertEquals(expected, authenticator.deviceIdFor(input))
    }

    @Test
    fun `matches is true for a self-consistent packet`() {
        // Build a packet whose deviceId is the canonical id of its own key — the honest case.
        val keyManager = KeyManager.generate()
        val publicKey = keyManager.publicKeyEncoded
        val honestId = authenticator.deviceIdFor(publicKey)
        val packet = PairingPacket(deviceId = honestId, publicKey = publicKey)

        assertTrue(authenticator.matches(packet))
    }

    @Test
    fun `matches is false for an attacker packet carrying a victim id with the attacker key`() {
        // ADVERSARIAL — the core test. Victim and attacker each have their own real P-256 key.
        val victim = KeyManager.generate()
        val attacker = KeyManager.generate()

        val victimId = authenticator.deviceIdFor(victim.publicKeyEncoded)
        val attackerId = authenticator.deviceIdFor(attacker.publicKeyEncoded)
        // Distinct identities (overwhelmingly true for two independent keys).
        assertFalse("victim and attacker ids must differ", victimId == attackerId)

        // Attacker advertises the victim's DeviceId but ships its own key.
        val forged = PairingPacket(deviceId = victimId, publicKey = attacker.publicKeyEncoded)

        // The derived id from the attacker key != the advertised victim id → no match, no install.
        assertFalse(authenticator.matches(forged))
    }

    @Test
    fun `matches is false for empty key bytes and does not throw`() {
        // Empty key bytes are not a decodable P-256 key, so the fail-closed validity gate rejects
        // them outright. Verifies totality (no throw).
        val packet = PairingPacket(deviceId = 0L, publicKey = ByteArray(0))
        assertFalse(authenticator.matches(packet))
    }

    @Test
    fun `matches is false for malformed key bytes and does not throw`() {
        // Garbage (non-DER) key bytes: matches() must return false rather than throw. The validity
        // gate rejects bytes that do not decode to a P-256 ECPublicKey, mirroring PeerKeyStore's
        // fail-closed decode (AC-30).
        val malformed = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04)
        val packet = PairingPacket(deviceId = 123456789L, publicKey = malformed)
        assertFalse(authenticator.matches(packet))
    }

    @Test
    fun `matches is false for the codex self-consistent empty-key case (no fail-open)`() {
        // CODEX FAIL-OPEN REGRESSION. Previously this passed because deviceId == H(empty) and
        // matches() only compared the binding. The fail-closed validity gate now rejects the empty
        // (non-decodable) key BEFORE the id comparison, so it can never install.
        val emptyKey = ByteArray(0)
        val packet = PairingPacket(
            deviceId = authenticator.deviceIdFor(emptyKey),
            publicKey = emptyKey,
        )
        assertFalse(authenticator.matches(packet))
    }

    @Test
    fun `matches is false for a self-consistent garbage key (no fail-open)`() {
        // A self-consistent non-key: deviceId == H(garbage) paired with those same garbage bytes.
        // The id<->key binding is internally consistent, but the bytes are not a valid P-256 key,
        // so the validity gate fails it closed regardless of the matching id.
        val garbage = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x50, 0x60, 0x70, 0x42.toByte())
        val packet = PairingPacket(
            deviceId = authenticator.deviceIdFor(garbage),
            publicKey = garbage,
        )
        assertFalse(authenticator.matches(packet))
    }

    @Test
    fun `matches is false for a self-consistent non-P-256 EC key (wrong curve rejected here)`() {
        // A REAL EC public key, but on secp384r1 — not P-256. Even though its deviceId is the
        // canonical hash of its own encoded bytes (self-consistent binding), the authenticator must
        // reject the wrong curve itself (AC-30), not lean on PeerKeyStore's downstream check.
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp384r1"))
        val p384Encoded = generator.generateKeyPair().public.encoded

        val selfConsistentId = authenticator.deviceIdFor(p384Encoded)
        val packet = PairingPacket(deviceId = selfConsistentId, publicKey = p384Encoded)

        assertFalse(authenticator.matches(packet))
    }
}
