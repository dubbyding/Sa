package com.rajmaharjan.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.AlgorithmParameters
import java.security.spec.ECParameterSpec

/**
 * Unit tests for [KeyManager] key generation (T3, AC-15).
 *
 * Covers:
 * - Generated key is on secp256r1 / NIST P-256.
 * - [KeyManager.publicKeyEncoded] returns a **defensive copy** — mutating the returned array
 *   does not affect subsequent calls.
 * - Two independent [KeyManager] instances produce distinct key material.
 */
class KeyManagerTest {

    /**
     * The generated public key must be an EC key on secp256r1 / NIST P-256. This
     * implicitly verifies that [KeyManager.generate] uses the correct [ECGenParameterSpec].
     */
    @Test
    fun generate_publicKey_isEcP256() {
        val km = KeyManager.generate()
        val pub = km.publicKey
        assertTrue("public key must be an ECPublicKey", pub is ECPublicKey)
        val ecPub = pub as ECPublicKey
        assertTrue("public key curve must be secp256r1 / P-256", isP256(ecPub.params))
    }

    /**
     * [KeyManager.publicKeyEncoded] must return a defensive copy: mutating the returned
     * byte array must not change the bytes returned by a subsequent call.
     */
    @Test
    fun publicKeyEncoded_returnsCopy_mutationDoesNotAffectNextCall() {
        val km = KeyManager.generate()

        val first = km.publicKeyEncoded
        assertNotNull("publicKeyEncoded must not return null", first)

        // Overwrite every byte in the returned array.
        first.fill(0xFF.toByte())

        val second = km.publicKeyEncoded
        // The second call must return the original bytes, not the corrupted ones.
        assertFalse(
            "publicKeyEncoded must not share backing array — mutation of first result must not affect second",
            second.all { it == 0xFF.toByte() },
        )
        // A third call must also equal the second — each is an independent copy of the same key.
        val third = km.publicKeyEncoded
        assertTrue(
            "two successive publicKeyEncoded calls on the same KeyManager must return equal bytes",
            second.contentEquals(third),
        )
    }

    /**
     * Two independently constructed [KeyManager] instances must generate distinct keypairs.
     */
    @Test
    fun twoInstances_produceDifferentKeys() {
        val km1 = KeyManager.generate()
        val km2 = KeyManager.generate()
        assertFalse(
            "two KeyManager instances must produce distinct public keys",
            km1.publicKeyEncoded.contentEquals(km2.publicKeyEncoded),
        )
    }

    // -----------------------------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------------------------

    /**
     * Returns true iff [params] describe secp256r1 / NIST P-256, by comparing against the
     * JCA reference parameters for the named curve (same technique used by [PeerKeyStore]).
     */
    private fun isP256(params: ECParameterSpec): Boolean {
        val ref = p256Ref ?: return false
        return params.curve == ref.curve &&
            params.generator == ref.generator &&
            params.order == ref.order &&
            params.cofactor == ref.cofactor
    }

    private val p256Ref: ECParameterSpec? = try {
        AlgorithmParameters.getInstance("EC").run {
            init(ECGenParameterSpec("secp256r1"))
            getParameterSpec(ECParameterSpec::class.java)
        }
    } catch (_: Exception) {
        null
    }
}
