package com.rajmaharjan.security

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.BinaryCodec
import com.rajmaharjan.serialization.PairingPacket
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [PeerKeyStore] (T3, AC-28/AC-29/AC-30) and the TOCTOU-closed, atomic install
 * gate.
 *
 * Covers the auth-gated install contract (a key installs only when the caller's `authenticate`
 * callback returns true — evaluated at write time inside the store's atomic critical section),
 * the impersonation regression (an unauthenticated forge-as-victim pairing must never let a
 * forged audio packet verify), overwrite/rotation requiring authentication, P-256 curve
 * enforcement (a secp384r1 key is rejected), graceful handling of malformed/empty public-key
 * bytes (no crash, no eviction), and the TOCTOU guarantee that the bond is consulted exactly
 * at install time so a stale "bonded" verdict cannot slip a key in.
 */
class PeerKeyStoreTest {

    private companion object {
        const val DEVICE_A: Long = 0x0102_0304_0506_0708L
        const val DEVICE_B: Long = 0x1112_1314_1516_1718L

        /** Generates an X.509-encoded EC public key on the given named curve, for negative tests. */
        fun encodedEcPublicKey(curveName: String): ByteArray {
            val gen = KeyPairGenerator.getInstance("EC")
            gen.initialize(ECGenParameterSpec(curveName))
            return gen.generateKeyPair().public.encoded
        }
    }

    // --- AC-28: install only when authenticated -------------------------------------------

    @Test
    fun install_authenticated_thenRetrieveByDeviceId_returnsStoredKey() {
        val store = PeerKeyStore()
        val keys = KeyManager.generate()

        assertEquals(
            InstallOutcome.INSTALLED,
            store.install(PairingPacket(DEVICE_A, keys.publicKeyEncoded)) { true },
        )
        assertTrue(store.contains(DEVICE_A))
        assertNotNull(store.publicKeyFor(DEVICE_A))
        // The decoded key must be the same public key that was exported.
        assertTrue(keys.publicKey == store.publicKeyFor(DEVICE_A))
    }

    @Test
    fun install_unauthenticated_returnsNotAuthenticatedAndStoresNothing() {
        val store = PeerKeyStore()
        val keys = KeyManager.generate()

        assertEquals(
            "an unauthenticated pairing must not install",
            InstallOutcome.NOT_AUTHENTICATED,
            store.install(PairingPacket(DEVICE_A, keys.publicKeyEncoded)) { false },
        )
        assertFalse(store.contains(DEVICE_A))
        assertNull(store.publicKeyFor(DEVICE_A))
    }

    /**
     * AC-28 impersonation regression: an attacker broadcasts a PairingPacket binding THEIR
     * own key to the victim's device id, but is not authenticated (no BLE bond). The store
     * must reject the install, so a packet forged as the victim — signed by the attacker's
     * key over the victim's sourceId — must NOT verify.
     */
    @Test
    fun forgedAsVictim_unauthenticatedInstall_doesNotVerify() {
        val attackerKeys = KeyManager.generate()
        val victimStore = PeerKeyStore()

        // Attacker tries to bind its own key under the victim's device id, unauthenticated.
        assertEquals(
            InstallOutcome.NOT_AUTHENTICATED,
            victimStore.install(PairingPacket(DEVICE_A, attackerKeys.publicKeyEncoded)) { false },
        )
        assertFalse("attacker key must not be installed under the victim id", victimStore.contains(DEVICE_A))

        // Attacker signs a packet claiming to originate from the victim (DEVICE_A).
        val forged = AudioPacket(
            sourceId = DEVICE_A,
            destinationId = DEVICE_B,
            channelId = 42,
            packetId = 0L,
            payload = byteArrayOf(1, 2, 3),
            signature = ByteArray(0),
            ttl = 8,
        )
        val canonical = BinaryCodec.canonicalBytes(forged)
        val attackerSigner = PacketSigner(attackerKeys, PeerKeyStore())
        val forgedSignature = attackerSigner.sign(canonical)

        // The victim's store has no key for DEVICE_A → verify must fail (impersonation blocked).
        val victimVerifier = PacketSigner(KeyManager.generate(), victimStore)
        assertFalse(victimVerifier.verify(DEVICE_A, canonical, forgedSignature))
    }

    // --- TOCTOU: the bond is evaluated at write time, inside the atomic compute ------------

    /**
     * TOCTOU regression: even though a perfectly valid P-256 key is supplied, an
     * `authenticate` callback that returns `false` (the bond was revoked before the write)
     * must yield [InstallOutcome.NOT_AUTHENTICATED] and store nothing. Because the store
     * evaluates the callback **inside** its atomic per-key compute, the auth decision and the
     * (non-)write happen as one critical section — there is no check-then-write window. A
     * counting flag proves the callback is consulted exactly during the install call.
     */
    @Test
    fun install_validKeyButCallbackFalseAtWriteTime_doesNotStore() {
        val store = PeerKeyStore()
        val keys = KeyManager.generate() // a genuinely valid P-256 key
        var authChecks = 0

        val outcome = store.install(PairingPacket(DEVICE_A, keys.publicKeyEncoded)) {
            authChecks++
            false // bond revoked in the gap: refuse at the moment of write
        }

        assertEquals(InstallOutcome.NOT_AUTHENTICATED, outcome)
        assertEquals("the bond must be consulted exactly once, at install time", 1, authChecks)
        assertFalse("a valid key must not land when auth fails at write time", store.contains(DEVICE_A))
        assertNull(store.publicKeyFor(DEVICE_A))
    }

    // --- AC-29: overwrite/rotation requires authentication --------------------------------

    @Test
    fun install_authenticatedRePair_overwritesPreviousKey() {
        val store = PeerKeyStore()
        val firstKeys = KeyManager.generate()
        val secondKeys = KeyManager.generate()

        store.install(PairingPacket(DEVICE_A, firstKeys.publicKeyEncoded)) { true }
        store.install(PairingPacket(DEVICE_A, secondKeys.publicKeyEncoded)) { true }

        val stored = store.publicKeyFor(DEVICE_A)
        assertNotNull(stored)
        assertTrue("re-pair must overwrite with the new key", secondKeys.publicKey == stored)
        assertFalse("old key must no longer be stored", firstKeys.publicKey == stored)
    }

    @Test
    fun install_unauthenticatedRePair_doesNotOverwriteInstalledKey() {
        val store = PeerKeyStore()
        val goodKeys = KeyManager.generate()
        val attackerKeys = KeyManager.generate()

        // A legitimate authenticated pairing installs the real key.
        assertEquals(
            InstallOutcome.INSTALLED,
            store.install(PairingPacket(DEVICE_A, goodKeys.publicKeyEncoded)) { true },
        )

        // An unauthenticated re-pair (rotation attempt) must NOT overwrite it.
        assertEquals(
            InstallOutcome.NOT_AUTHENTICATED,
            store.install(PairingPacket(DEVICE_A, attackerKeys.publicKeyEncoded)) { false },
        )

        assertTrue(store.contains(DEVICE_A))
        assertTrue("the original key must survive the unauthenticated re-pair", goodKeys.publicKey == store.publicKeyFor(DEVICE_A))
    }

    // --- AC-30: P-256 curve enforcement ---------------------------------------------------

    @Test
    fun install_nonP256Curve_returnsInvalidKeyAndStoresNothing() {
        val store = PeerKeyStore()
        // A perfectly valid EC key, but on the wrong curve (secp384r1, not P-256).
        val wrongCurve = encodedEcPublicKey("secp384r1")

        assertEquals(
            "a non-P-256 EC key must be rejected even when authenticated",
            InstallOutcome.INVALID_KEY,
            store.install(PairingPacket(DEVICE_A, wrongCurve)) { true },
        )
        assertFalse(store.contains(DEVICE_A))
        assertNull(store.publicKeyFor(DEVICE_A))
    }

    @Test
    fun install_nonP256Curve_doesNotEvictExistingValidKey() {
        val store = PeerKeyStore()
        val goodKeys = KeyManager.generate()
        store.install(PairingPacket(DEVICE_A, goodKeys.publicKeyEncoded)) { true }

        // A later authenticated re-pair on the wrong curve must not wipe the good P-256 key.
        assertEquals(
            InstallOutcome.INVALID_KEY,
            store.install(PairingPacket(DEVICE_A, encodedEcPublicKey("secp384r1"))) { true },
        )

        assertTrue(store.contains(DEVICE_A))
        assertTrue(goodKeys.publicKey == store.publicKeyFor(DEVICE_A))
    }

    // --- Unknown device + malformed-bytes handling (preserved) ----------------------------

    @Test
    fun publicKeyFor_unknownDevice_returnsNull() {
        val store = PeerKeyStore()
        assertNull(store.publicKeyFor(DEVICE_B))
        assertFalse(store.contains(DEVICE_B))
    }

    @Test
    fun install_garbageKeyBytes_returnsInvalidKeyAndStoresNothing() {
        val store = PeerKeyStore()
        val garbage = ByteArray(32) { 0x7F }

        assertEquals(
            InstallOutcome.INVALID_KEY,
            store.install(PairingPacket(DEVICE_A, garbage)) { true },
        )
        assertFalse(store.contains(DEVICE_A))
        assertNull(store.publicKeyFor(DEVICE_A))
    }

    @Test
    fun install_emptyKeyBytes_returnsInvalidKeyAndStoresNothing() {
        val store = PeerKeyStore()

        assertEquals(
            InstallOutcome.INVALID_KEY,
            store.install(PairingPacket(DEVICE_A, ByteArray(0))) { true },
        )
        assertFalse(store.contains(DEVICE_A))
    }

    @Test
    fun install_garbageDoesNotEvictExistingValidKey() {
        val store = PeerKeyStore()
        val keys = KeyManager.generate()

        store.install(PairingPacket(DEVICE_A, keys.publicKeyEncoded)) { true }
        // A later malformed pairing for the same device must not wipe the good key.
        assertEquals(
            InstallOutcome.INVALID_KEY,
            store.install(PairingPacket(DEVICE_A, ByteArray(8) { 0 })) { true },
        )

        assertTrue(store.contains(DEVICE_A))
        assertTrue(keys.publicKey == store.publicKeyFor(DEVICE_A))
    }
}
