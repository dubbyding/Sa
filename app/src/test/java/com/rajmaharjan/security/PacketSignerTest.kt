package com.rajmaharjan.security

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.BinaryCodec
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PairingPacket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.util.concurrent.ConcurrentHashMap

/**
 * Unit tests for [PacketSigner] (T3, AC-17/AC-18/AC-19).
 *
 * Exercises a realistic two-device scenario: device A owns a [KeyManager], signs an audio
 * packet's canonical bytes, and publishes its public key via a [PairingPacket]; device B
 * installs A's key in its [PeerKeyStore] and verifies. Covers the round trip, end-to-end
 * public-key encoding round-trip, tamper rejection, wrong-key rejection, unknown-peer
 * rejection, empty/garbage-signature rejection (no throw), and the relay (ttl-decrement)
 * pass-through case.
 *
 * Also covers the [PacketSigner.onUnexpected] observability hook: when [Signature.initVerify]
 * rejects a key with an [java.security.InvalidKeyException] (neither [java.security.SignatureException]
 * nor [IllegalArgumentException]), [verify] must return false AND invoke the hook exactly once.
 */
class PacketSignerTest {

    // -----------------------------------------------------------------------------------------
    // Test doubles / helpers
    // -----------------------------------------------------------------------------------------

    /**
     * Inserts [key] into [store]'s internal `keysByDevice` map under [deviceId] via
     * reflection, bypassing the P-256 validation gate. This allows injecting a mismatched
     * key type (e.g. RSA) that will cause [java.security.InvalidKeyException] in
     * `Signature.initVerify` — a non-signature, non-argument exception — to exercise the
     * [PacketSigner.onUnexpected] hook path.
     *
     * Note: [PeerKeyStore] is `final` (no `open` modifier) and its install path enforces
     * P-256, so reflection is the only non-invasive way to inject a bad key from a test.
     * This is test-only; production code never bypasses the P-256 gate.
     */
    @Suppress("UNCHECKED_CAST")
    private fun injectKeyBypassingGate(store: PeerKeyStore, deviceId: DeviceId, key: PublicKey) {
        val field = PeerKeyStore::class.java.getDeclaredField("keysByDevice")
        field.isAccessible = true
        val map = field.get(store) as ConcurrentHashMap<DeviceId, PublicKey>
        map[deviceId] = key
    }

    private companion object {
        const val DEVICE_A: Long = 0x1111_2222_3333_4444L
        const val DEVICE_B: Long = 0x5555_6666_7777_7888L
    }

    /** Builds an audio packet originated by [sourceId] with the given payload and ttl. */
    private fun audioPacket(sourceId: Long, payload: ByteArray, ttl: Int): AudioPacket =
        AudioPacket(
            sourceId = sourceId,
            destinationId = DEVICE_B,
            channelId = 42,
            packetId = 0L,
            payload = payload,
            signature = ByteArray(0),
            ttl = ttl,
        )

    /**
     * The realistic end-to-end happy path: A signs, A's public key is exported via a
     * PairingPacket, B installs it and verifies. This also proves the public-key wire
     * encoding round-trips (KeyManager export → PairingPacket → PeerKeyStore → verify).
     */
    @Test
    fun signThenVerify_acrossTwoDevicesViaPairingPacket_succeeds() {
        val aKeys = KeyManager.generate()
        val aSigner = PacketSigner(aKeys, PeerKeyStore())

        val packet = audioPacket(DEVICE_A, byteArrayOf(1, 2, 3, 4, 5), ttl = 8)
        val canonical = BinaryCodec.canonicalBytes(packet)
        val signature = aSigner.sign(canonical)

        // Device B receives A's public key over the wire and installs it.
        val bStore = PeerKeyStore()
        val pairing = PairingPacket(deviceId = DEVICE_A, publicKey = aKeys.publicKeyEncoded)
        assertEquals("pairing key must decode and install", InstallOutcome.INSTALLED, bStore.install(pairing) { true })

        val bSigner = PacketSigner(KeyManager.generate(), bStore)
        assertTrue(
            "B must verify A's signature over A's canonical bytes",
            bSigner.verify(DEVICE_A, canonical, signature),
        )
    }

    @Test
    fun verify_tamperedPayload_returnsFalse() {
        val aKeys = KeyManager.generate()
        val aSigner = PacketSigner(aKeys, PeerKeyStore())
        val packet = audioPacket(DEVICE_A, byteArrayOf(10, 20, 30), ttl = 5)
        val signature = aSigner.sign(BinaryCodec.canonicalBytes(packet))

        val bStore = PeerKeyStore()
        bStore.install(PairingPacket(DEVICE_A, aKeys.publicKeyEncoded)) { true }
        val bSigner = PacketSigner(KeyManager.generate(), bStore)

        // Flip one payload byte → different canonical bytes → signature must not verify.
        val tampered = packet.copy(payload = byteArrayOf(10, 99, 30))
        val tamperedCanonical = BinaryCodec.canonicalBytes(tampered)
        assertFalse(bSigner.verify(DEVICE_A, tamperedCanonical, signature))
    }

    @Test
    fun verify_wrongKey_returnsFalse() {
        val aKeys = KeyManager.generate()
        val otherKeys = KeyManager.generate()
        val aSigner = PacketSigner(aKeys, PeerKeyStore())
        val packet = audioPacket(DEVICE_A, byteArrayOf(7, 7, 7), ttl = 3)
        val canonical = BinaryCodec.canonicalBytes(packet)
        val signature = aSigner.sign(canonical)

        // B stores the WRONG key for device A (a different keypair's public key).
        val bStore = PeerKeyStore()
        bStore.install(PairingPacket(DEVICE_A, otherKeys.publicKeyEncoded)) { true }
        val bSigner = PacketSigner(KeyManager.generate(), bStore)

        assertFalse(bSigner.verify(DEVICE_A, canonical, signature))
    }

    @Test
    fun verify_unknownPeer_noKeyInstalled_returnsFalse() {
        val aKeys = KeyManager.generate()
        val aSigner = PacketSigner(aKeys, PeerKeyStore())
        val packet = audioPacket(DEVICE_A, byteArrayOf(1), ttl = 2)
        val canonical = BinaryCodec.canonicalBytes(packet)
        val signature = aSigner.sign(canonical)

        // Empty store — no key for DEVICE_A.
        val bSigner = PacketSigner(KeyManager.generate(), PeerKeyStore())
        assertFalse(bSigner.verify(DEVICE_A, canonical, signature))
    }

    @Test
    fun verify_emptySignature_returnsFalseWithoutThrowing() {
        val aKeys = KeyManager.generate()
        val bStore = PeerKeyStore()
        bStore.install(PairingPacket(DEVICE_A, aKeys.publicKeyEncoded)) { true }
        val bSigner = PacketSigner(KeyManager.generate(), bStore)
        val canonical = BinaryCodec.canonicalBytes(audioPacket(DEVICE_A, byteArrayOf(9), 1))

        assertFalse(bSigner.verify(DEVICE_A, canonical, ByteArray(0)))
    }

    @Test
    fun verify_garbageSignatureBytes_returnsFalseWithoutThrowing() {
        val aKeys = KeyManager.generate()
        val bStore = PeerKeyStore()
        bStore.install(PairingPacket(DEVICE_A, aKeys.publicKeyEncoded)) { true }
        val bSigner = PacketSigner(KeyManager.generate(), bStore)
        val canonical = BinaryCodec.canonicalBytes(audioPacket(DEVICE_A, byteArrayOf(9), 1))

        // Not a valid DER ECDSA signature — must be rejected, not thrown.
        val garbage = ByteArray(40) { 0xFF.toByte() }
        assertFalse(bSigner.verify(DEVICE_A, canonical, garbage))
    }

    /**
     * When [PeerKeyStore.publicKeyFor] returns a key that causes a JCA exception that is
     * neither [java.security.SignatureException] nor [IllegalArgumentException] (here:
     * [java.security.InvalidKeyException] from `Signature.initVerify` receiving an RSA key
     * where ECDSA is expected), [PacketSigner.verify] must:
     * - return `false` (never propagate the exception), AND
     * - invoke the injected [PacketSigner.onUnexpected] hook exactly once with the throwable.
     *
     * Injection strategy: [PeerKeyStore] is `final` with P-256 enforcement on install, so we
     * bypass the gate via reflection to insert the RSA key directly into the internal map.
     * This is test-only; no production path bypasses the gate.
     */
    @Test
    fun verify_unexpectedJcaException_returnsFalseAndFiresHook() {
        // Generate an RSA public key — wrong algorithm for SHA256withECDSA → InvalidKeyException.
        val rsaKey: PublicKey = KeyPairGenerator.getInstance("RSA").run {
            initialize(2048)
            generateKeyPair().public
        }

        val storeWithBadKey = PeerKeyStore()
        injectKeyBypassingGate(storeWithBadKey, DEVICE_A, rsaKey)

        var hookCallCount = 0
        var capturedThrowable: Throwable? = null

        val signer = PacketSigner(
            keyManager = KeyManager.generate(),
            peerKeyStore = storeWithBadKey,
            onUnexpected = { t ->
                hookCallCount++
                capturedThrowable = t
            },
        )

        val canonical = BinaryCodec.canonicalBytes(audioPacket(DEVICE_A, byteArrayOf(1, 2, 3), 5))
        // Non-empty signature bytes — must reach the Signature.initVerify call.
        val result = signer.verify(DEVICE_A, canonical, byteArrayOf(1, 2, 3, 4))

        assertFalse("verify must return false on unexpected JCA exception", result)
        assertEquals("onUnexpected hook must be called exactly once", 1, hookCallCount)
        assertNotNull("onUnexpected must receive the throwable", capturedThrowable)
    }

    /**
     * Relay scenario (AC-19): a relay decrements ttl and forwards the packet with the
     * ORIGINATOR's signature unchanged. Because canonical bytes exclude ttl, the
     * ttl-decremented packet still produces the same canonical bytes and the originator's
     * signature still verifies. The relay never re-signs.
     */
    @Test
    fun verify_relayedPacketWithDecrementedTtl_stillVerifies() {
        val aKeys = KeyManager.generate()
        val aSigner = PacketSigner(aKeys, PeerKeyStore())

        val original = audioPacket(DEVICE_A, byteArrayOf(4, 8, 15, 16, 23, 42), ttl = 8)
        val signature = aSigner.sign(BinaryCodec.canonicalBytes(original))

        // Relay B installs A's key, decrements ttl, forwards with the SAME signature.
        val bStore = PeerKeyStore()
        bStore.install(PairingPacket(DEVICE_A, aKeys.publicKeyEncoded)) { true }
        val relayVerifier = PacketSigner(KeyManager.generate(), bStore)

        val relayed = original.copy(ttl = original.ttl - 1)
        // sourceId stays DEVICE_A — verification uses the originator's key, not the relay's.
        assertTrue(
            relayVerifier.verify(
                relayed.sourceId,
                BinaryCodec.canonicalBytes(relayed),
                signature,
            ),
        )
        // Sanity: the ttl-decremented relay produces identical canonical bytes.
        assertTrue(
            BinaryCodec.canonicalBytes(original)
                .contentEquals(BinaryCodec.canonicalBytes(relayed)),
        )
    }

    /**
     * Fail-closed guarantee: when [PacketSigner.onUnexpected] hook itself throws an exception,
     * [verify] must still return `false` and NOT propagate the hook's exception. This validates
     * the documented "verify never throws" invariant even when observability infra fails.
     */
    @Test
    fun verify_unexpectedHookThrows_stillReturnsFalse() {
        // Generate an RSA public key — wrong algorithm for SHA256withECDSA → InvalidKeyException.
        val rsaKey: PublicKey = KeyPairGenerator.getInstance("RSA").run {
            initialize(2048)
            generateKeyPair().public
        }

        val storeWithBadKey = PeerKeyStore()
        injectKeyBypassingGate(storeWithBadKey, DEVICE_A, rsaKey)

        val signer = PacketSigner(
            keyManager = KeyManager.generate(),
            peerKeyStore = storeWithBadKey,
            onUnexpected = { throw RuntimeException("observability hook failure") },
        )

        val canonical = BinaryCodec.canonicalBytes(audioPacket(DEVICE_A, byteArrayOf(1, 2, 3), 5))
        // Non-empty signature bytes — must reach the Signature.initVerify call.
        // Must NOT throw even though onUnexpected throws.
        val result = signer.verify(DEVICE_A, canonical, byteArrayOf(1, 2, 3, 4))

        assertFalse("verify must return false even when onUnexpected hook throws", result)
    }
}
