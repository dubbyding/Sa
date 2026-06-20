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
 * Unit tests for [IdentityBoundPairingAuthority] (T16, AC-38) — the install gate lifted into the
 * security crypto authority.
 *
 * These tests wire the **real** collaborators end-to-end: a real [DeviceIdAuthenticator], a real
 * [AuthenticatedPairingManager] over a real [PeerKeyStore], real [KeyManager]/[PacketSigner] keys,
 * and only the BLE bond signal faked (a [BondStatusProvider]). This proves the gate as a whole —
 * not just in isolation — and, critically, that a **direct caller of the authority** cannot install
 * an id-mismatched key even when the bond provider claims the (victim) id is bonded.
 */
class IdentityBoundPairingAuthorityTest {

    private companion object {
        const val DEST: DeviceId = 0x1112_1314_1516_1718L

        /** A mutable fake bond provider: bond/unbond device ids per test. */
        class FakeBondStatusProvider(
            private val bonded: MutableSet<DeviceId> = mutableSetOf(),
        ) : BondStatusProvider {
            override fun isBonded(deviceId: DeviceId): Boolean = deviceId in bonded

            fun bond(deviceId: DeviceId) {
                bonded += deviceId
            }
        }

        /** Generates an X.509-encoded EC public key on the given named curve. */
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

        /** Assembles the authority over real collaborators with the given bond provider. */
        fun authorityOver(
            store: PeerKeyStore,
            bonds: BondStatusProvider,
        ): IdentityBoundPairingAuthority =
            IdentityBoundPairingAuthority(
                DeviceIdAuthenticator(),
                AuthenticatedPairingManager(store, bonds),
            )
    }

    // --- Happy path: id-matched + bonded → Installed ----------------------------------------

    @Test
    fun handlePairing_idMatchedAndBonded_installsAndKeyIsRetrievable() {
        val authenticator = DeviceIdAuthenticator()
        val peerKeys = KeyManager.generate()
        // Honest peer: its DeviceId IS the canonical hash of its own key.
        val honestId = authenticator.deviceIdFor(peerKeys.publicKeyEncoded)

        val store = PeerKeyStore()
        val bonds = FakeBondStatusProvider().apply { bond(honestId) }
        val authority = authorityOver(store, bonds)

        val result = authority.handlePairing(PairingPacket(honestId, peerKeys.publicKeyEncoded))

        assertEquals(IdentityBoundPairingAuthority.Result.Installed(honestId), result)
        assertTrue("the key must be retrievable after a sanctioned pairing", store.contains(honestId))
        assertTrue(peerKeys.publicKey == store.publicKeyFor(honestId))

        // End-to-end: a packet really signed by that peer verifies against the installed key.
        val canonical = sampleCanonicalBytes(honestId)
        val signature = PacketSigner(peerKeys, PeerKeyStore()).sign(canonical)
        val verifier = PacketSigner(KeyManager.generate(), store)
        assertTrue("a genuine peer's signature must verify", verifier.verify(honestId, canonical, signature))
    }

    // --- THE CORE DEFENCE-IN-DEPTH TEST -----------------------------------------------------

    /**
     * Victim-id + attacker-key, with the bond provider FAKED to report `bonded(victimId) == true`.
     *
     * This is the impersonation vector: an attacker bonds on its own MAC (a genuine bond) while
     * advertising the **victim's** advertised `DeviceId`, shipping its own key under that id. The
     * bond check alone would pass — the provider says the victim id is bonded. The authority must
     * still reject because the id-binding pre-gate runs FIRST and unconditionally: the packet's
     * `deviceId` (the victim's) does not equal `H(attackerKey)`. Nothing is installed, and a forged
     * AudioPacket under the victim id does NOT verify. Proves the gate is in the AUTHORITY, not the
     * wiring — a direct authority caller cannot install an id-mismatched key even when bonded.
     */
    @Test
    fun handlePairing_victimIdAttackerKey_bondedVictim_rejectedAndNothingInstalled() {
        val authenticator = DeviceIdAuthenticator()
        val victimKeys = KeyManager.generate()
        val attackerKeys = KeyManager.generate()

        // The victim's REAL advertised DeviceId is the hash of the VICTIM's key.
        val victimId = authenticator.deviceIdFor(victimKeys.publicKeyEncoded)

        val store = PeerKeyStore()
        // Bond provider lies: it says the victim id IS bonded (attacker bonded on its own MAC).
        val bonds = FakeBondStatusProvider().apply { bond(victimId) }
        val authority = authorityOver(store, bonds)

        // Forged packet: victim's id, attacker's key.
        val forged = PairingPacket(victimId, attackerKeys.publicKeyEncoded)
        val result = authority.handlePairing(forged)

        assertEquals(IdentityBoundPairingAuthority.Result.RejectedIdMismatch(victimId), result)
        assertFalse("an id-mismatched key must NOT install even when bonded", store.contains(victimId))
        assertNull("nothing may be stored under the victim id", store.publicKeyFor(victimId))

        // A forged AudioPacket claiming to be the victim must NOT verify (no key installed).
        val canonical = sampleCanonicalBytes(victimId)
        val attackerSignature = PacketSigner(attackerKeys, PeerKeyStore()).sign(canonical)
        val verifier = PacketSigner(KeyManager.generate(), store)
        assertFalse(
            "a forged packet under the victim id must not verify",
            verifier.verify(victimId, canonical, attackerSignature),
        )
    }

    // --- id-matched but unbonded → RejectedNotBonded ----------------------------------------

    @Test
    fun handlePairing_idMatchedButUnbonded_rejectedNotBonded() {
        val authenticator = DeviceIdAuthenticator()
        val peerKeys = KeyManager.generate()
        val honestId = authenticator.deviceIdFor(peerKeys.publicKeyEncoded)

        val store = PeerKeyStore()
        // No bond for honestId.
        val authority = authorityOver(store, FakeBondStatusProvider())

        val result = authority.handlePairing(PairingPacket(honestId, peerKeys.publicKeyEncoded))

        assertEquals(IdentityBoundPairingAuthority.Result.RejectedNotBonded(honestId), result)
        assertFalse("an unbonded pairing must not install", store.contains(honestId))
    }

    // --- bonded + id-matched but non-P-256 → rejected (id pre-gate enforces P-256 first) -----

    @Test
    fun handlePairing_bondedSelfConsistentButNonP256Key_rejectedIdMismatchAndNothingInstalled() {
        val authenticator = DeviceIdAuthenticator()
        // A real EC key on the WRONG curve (secp384r1). It is self-consistent: deviceId is the hash
        // of these very bytes, so the id "matches" the bytes — but the bytes are not a P-256 key, so
        // matches() rejects it (P-256 enforced first), surfaced as RejectedIdMismatch.
        val p384Encoded = encodedEcPublicKey("secp384r1")
        val selfConsistentId = authenticator.deviceIdFor(p384Encoded)

        val store = PeerKeyStore()
        // Bond it anyway — defence in depth: the bond does not rescue a non-P-256 key.
        val bonds = FakeBondStatusProvider().apply { bond(selfConsistentId) }
        val authority = authorityOver(store, bonds)

        val result = authority.handlePairing(PairingPacket(selfConsistentId, p384Encoded))

        assertEquals(
            IdentityBoundPairingAuthority.Result.RejectedIdMismatch(selfConsistentId),
            result,
        )
        assertFalse("a non-P-256 key must not install even when bonded", store.contains(selfConsistentId))
        assertNull(store.publicKeyFor(selfConsistentId))
    }
}
