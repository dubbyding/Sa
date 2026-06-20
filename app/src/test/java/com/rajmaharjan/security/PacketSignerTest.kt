package com.rajmaharjan.security

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.BinaryCodec
import com.rajmaharjan.serialization.PairingPacket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [PacketSigner] (T3, AC-17/AC-18/AC-19).
 *
 * Exercises a realistic two-device scenario: device A owns a [KeyManager], signs an audio
 * packet's canonical bytes, and publishes its public key via a [PairingPacket]; device B
 * installs A's key in its [PeerKeyStore] and verifies. Covers the round trip, end-to-end
 * public-key encoding round-trip, tamper rejection, wrong-key rejection, unknown-peer
 * rejection, empty/garbage-signature rejection (no throw), and the relay (ttl-decrement)
 * pass-through case.
 */
class PacketSignerTest {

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
}
