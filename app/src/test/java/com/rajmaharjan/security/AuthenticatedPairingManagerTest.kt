package com.rajmaharjan.security

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.BinaryCodec
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PairingPacket
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [AuthenticatedPairingManager] (T11, AC-28/AC-29/AC-30) — the trust gate that
 * closes the impersonation finding.
 *
 * Uses a fake [BondStatusProvider] plus a real [PeerKeyStore] and real
 * [KeyManager]/[PacketSigner], to prove the gate end-to-end: a bonded pairing installs a key
 * that then verifies real signatures, while an unbonded (impersonation) pairing never lets a
 * forged packet verify. Curve enforcement (AC-30) and the re-pair/rotation rule (AC-29) are
 * surfaced through the manager's typed [PairingResult].
 */
class AuthenticatedPairingManagerTest {

    private companion object {
        const val VICTIM: DeviceId = 0x0102_0304_0506_0708L
        const val DEST: DeviceId = 0x1112_1314_1516_1718L

        /** A mutable fake bond provider: bond/unbond device ids per test. */
        class FakeBondStatusProvider(
            private val bonded: MutableSet<DeviceId> = mutableSetOf(),
        ) : BondStatusProvider {
            override fun isBonded(deviceId: DeviceId): Boolean = deviceId in bonded

            fun bond(deviceId: DeviceId) {
                bonded += deviceId
            }

            fun unbond(deviceId: DeviceId) {
                bonded -= deviceId
            }
        }

        /** Generates an X.509-encoded EC public key on the given named curve (for AC-30). */
        fun encodedEcPublicKey(curveName: String): ByteArray {
            val gen = KeyPairGenerator.getInstance("EC")
            gen.initialize(ECGenParameterSpec(curveName))
            return gen.generateKeyPair().public.encoded
        }

        /** Canonical bytes of a sample audio packet purporting to originate from [sourceId]. */
        fun sampleCanonicalBytes(sourceId: DeviceId): ByteArray =
            BinaryCodec.canonicalBytes(
                AudioPacket(
                    sourceId = sourceId,
                    destinationId = DEST,
                    channelId = 42,
                    packetId = 0L,
                    payload = byteArrayOf(1, 2, 3),
                    signature = ByteArray(0),
                    ttl = 8,
                ),
            )
    }

    // --- AC-28: install only under a current bond -----------------------------------------

    @Test
    fun handlePairing_bonded_installsKeyAndPeerSignaturesVerify() {
        val bonds = FakeBondStatusProvider().apply { bond(VICTIM) }
        val store = PeerKeyStore()
        val manager = AuthenticatedPairingManager(store, bonds)
        val peerKeys = KeyManager.generate()

        val result = manager.handlePairing(PairingPacket(VICTIM, peerKeys.publicKeyEncoded))

        assertEquals(PairingResult.Installed(VICTIM), result)
        assertTrue("the key must be retrievable after a bonded pairing", store.contains(VICTIM))
        assertTrue(peerKeys.publicKey == store.publicKeyFor(VICTIM))

        // End-to-end: a packet really signed by that peer verifies against the installed key.
        val canonical = sampleCanonicalBytes(VICTIM)
        val peerSigner = PacketSigner(peerKeys, PeerKeyStore())
        val signature = peerSigner.sign(canonical)
        val verifier = PacketSigner(KeyManager.generate(), store)
        assertTrue("a genuine peer's signature must verify", verifier.verify(VICTIM, canonical, signature))
    }

    /**
     * AC-28 impersonation regression at the manager level: an attacker offers their own key
     * under the victim's device id while NOT bonded. The manager must reject it, leave the
     * store empty, and a packet forged-as-victim must NOT verify.
     */
    @Test
    fun handlePairing_unbonded_rejectsAndForgedVictimPacketDoesNotVerify() {
        val bonds = FakeBondStatusProvider() // nobody bonded
        val store = PeerKeyStore()
        val manager = AuthenticatedPairingManager(store, bonds)
        val attackerKeys = KeyManager.generate()

        val result = manager.handlePairing(PairingPacket(VICTIM, attackerKeys.publicKeyEncoded))

        assertEquals(PairingResult.RejectedNotBonded(VICTIM), result)
        assertFalse("an unbonded pairing must not install", store.contains(VICTIM))
        assertNull(store.publicKeyFor(VICTIM))

        // Attacker signs a packet claiming to originate from the victim.
        val canonical = sampleCanonicalBytes(VICTIM)
        val forgedSignature = PacketSigner(attackerKeys, PeerKeyStore()).sign(canonical)
        val verifier = PacketSigner(KeyManager.generate(), store)
        assertFalse(
            "impersonation must be blocked: no key installed for the victim id",
            verifier.verify(VICTIM, canonical, forgedSignature),
        )
    }

    // --- AC-29: re-pair / rotation requires a current bond --------------------------------

    @Test
    fun handlePairing_rePairWhileBonded_overwritesWithNewKey() {
        val bonds = FakeBondStatusProvider().apply { bond(VICTIM) }
        val store = PeerKeyStore()
        val manager = AuthenticatedPairingManager(store, bonds)
        val firstKeys = KeyManager.generate()
        val secondKeys = KeyManager.generate()

        assertEquals(
            PairingResult.Installed(VICTIM),
            manager.handlePairing(PairingPacket(VICTIM, firstKeys.publicKeyEncoded)),
        )
        assertEquals(
            PairingResult.Installed(VICTIM),
            manager.handlePairing(PairingPacket(VICTIM, secondKeys.publicKeyEncoded)),
        )

        assertTrue("a bonded re-pair must rotate to the new key", secondKeys.publicKey == store.publicKeyFor(VICTIM))
        assertFalse("the old key must be gone", firstKeys.publicKey == store.publicKeyFor(VICTIM))
    }

    @Test
    fun handlePairing_rePairWhileUnbonded_rejectedAndOriginalKeySurvives() {
        val bonds = FakeBondStatusProvider().apply { bond(VICTIM) }
        val store = PeerKeyStore()
        val manager = AuthenticatedPairingManager(store, bonds)
        val goodKeys = KeyManager.generate()
        val attackerKeys = KeyManager.generate()

        // Legitimate bonded pairing installs the real key.
        assertEquals(
            PairingResult.Installed(VICTIM),
            manager.handlePairing(PairingPacket(VICTIM, goodKeys.publicKeyEncoded)),
        )

        // Bond drops; an attacker attempts a rotation while unbonded.
        bonds.unbond(VICTIM)
        assertEquals(
            PairingResult.RejectedNotBonded(VICTIM),
            manager.handlePairing(PairingPacket(VICTIM, attackerKeys.publicKeyEncoded)),
        )

        assertTrue(store.contains(VICTIM))
        assertTrue(
            "the original key must survive an unbonded rotation attempt (AC-29)",
            goodKeys.publicKey == store.publicKeyFor(VICTIM),
        )
    }

    // --- AC-30: bonded but wrong curve → RejectedInvalidKey, nothing stored ----------------

    @Test
    fun handlePairing_bondedNonP256Key_rejectedAsInvalidKeyAndStoresNothing() {
        val bonds = FakeBondStatusProvider().apply { bond(VICTIM) }
        val store = PeerKeyStore()
        val manager = AuthenticatedPairingManager(store, bonds)
        val wrongCurve = encodedEcPublicKey("secp384r1")

        val result = manager.handlePairing(PairingPacket(VICTIM, wrongCurve))

        assertEquals(
            "a bonded but non-P-256 key must surface as RejectedInvalidKey (AC-30)",
            PairingResult.RejectedInvalidKey(VICTIM),
            result,
        )
        assertFalse(store.contains(VICTIM))
        assertNull(store.publicKeyFor(VICTIM))
    }
}
