package com.rajmaharjan.serialization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the shared wire-message models (T1).
 *
 * Covers construction of all four packet types plus [Neighbour], the content-based
 * equality/inequality of the `ByteArray`-bearing types ([AudioPacket],
 * [PairingPacket]) that the T2 round-trip tests (AC-23..27) rely on, and the
 * [RoutingAnnouncement] neighbour-count validation.
 */
class MessagesTest {

    // --- Neighbour ---------------------------------------------------------

    @Test
    fun neighbour_construction_exposesFields() {
        val n = Neighbour(neighbourId = 42L, cost = 7)
        assertEquals(42L, n.neighbourId)
        assertEquals(7, n.cost)
    }

    @Test
    fun neighbour_valueEquality() {
        assertEquals(Neighbour(1L, 3), Neighbour(1L, 3))
        assertNotEquals(Neighbour(1L, 3), Neighbour(1L, 4))
        assertNotEquals(Neighbour(1L, 3), Neighbour(2L, 3))
    }

    // --- RoutingAnnouncement ----------------------------------------------

    @Test
    fun routingAnnouncement_construction_exposesFields() {
        val neighbours = listOf(Neighbour(2L, 1), Neighbour(3L, 5))
        val ra = RoutingAnnouncement(
            senderId = 1L,
            sequenceNumber = 9,
            neighbourCount = 2,
            neighbours = neighbours,
        )
        assertEquals(1L, ra.senderId)
        assertEquals(9, ra.sequenceNumber)
        assertEquals(2, ra.neighbourCount)
        assertEquals(neighbours, ra.neighbours)
    }

    @Test
    fun routingAnnouncement_of_derivesCount() {
        val neighbours = listOf(Neighbour(2L, 1), Neighbour(3L, 5), Neighbour(4L, 2))
        val ra = RoutingAnnouncement.of(senderId = 1L, sequenceNumber = 0, neighbours = neighbours)
        assertEquals(3, ra.neighbourCount)
        assertEquals(neighbours, ra.neighbours)
    }

    @Test
    fun routingAnnouncement_emptyNeighbours_isValid() {
        val ra = RoutingAnnouncement.of(senderId = 1L, sequenceNumber = 0, neighbours = emptyList())
        assertEquals(0, ra.neighbourCount)
        assertTrue(ra.neighbours.isEmpty())
    }

    @Test
    fun routingAnnouncement_mismatchedCount_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            RoutingAnnouncement(
                senderId = 1L,
                sequenceNumber = 0,
                neighbourCount = 5,
                neighbours = listOf(Neighbour(2L, 1)),
            )
        }
    }

    @Test
    fun routingAnnouncement_valueEquality() {
        val a = RoutingAnnouncement.of(1L, 7, listOf(Neighbour(2L, 1)))
        val b = RoutingAnnouncement.of(1L, 7, listOf(Neighbour(2L, 1)))
        val c = RoutingAnnouncement.of(1L, 8, listOf(Neighbour(2L, 1)))
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    // --- AudioPacket -------------------------------------------------------

    @Test
    fun audioPacket_construction_exposesFields() {
        val payload = byteArrayOf(1, 2, 3)
        val signature = byteArrayOf(9, 8, 7)
        val p = AudioPacket(
            sourceId = 10L,
            destinationId = 20L,
            channelId = 5,
            packetId = 42L,
            payload = payload,
            signature = signature,
            ttl = 4,
        )
        assertEquals(10L, p.sourceId)
        assertEquals(20L, p.destinationId)
        assertEquals(5, p.channelId)
        assertEquals(42L, p.packetId)
        assertTrue(payload.contentEquals(p.payload))
        assertTrue(signature.contentEquals(p.signature))
        assertEquals(4, p.ttl)
    }

    @Test
    fun audioPacket_contentEquality_distinctByteArrayInstances() {
        val a = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 8)
        val b = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 8)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun audioPacket_inequality_onPayloadContent() {
        val a = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 8)
        val b = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 9), byteArrayOf(4, 5), ttl = 8)
        assertNotEquals(a, b)
    }

    @Test
    fun audioPacket_inequality_onSignatureContent() {
        val a = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 8)
        val b = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 3), byteArrayOf(4, 6), ttl = 8)
        assertNotEquals(a, b)
    }

    @Test
    fun audioPacket_inequality_onTtl() {
        val a = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 8)
        val b = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 7)
        assertNotEquals(a, b)
    }

    @Test
    fun audioPacket_inequality_onScalarFields() {
        val base = AudioPacket(1L, 2L, 3, 10L, byteArrayOf(1), byteArrayOf(2), ttl = 8)
        assertNotEquals(base, base.copy(sourceId = 99L))
        assertNotEquals(base, base.copy(destinationId = 99L))
        assertNotEquals(base, base.copy(channelId = 99))
        assertNotEquals(base, base.copy(packetId = 99L))
    }

    @Test
    fun audioPacket_emptyByteArrays_areEqual() {
        val a = AudioPacket(1L, 2L, 3, 10L, ByteArray(0), ByteArray(0), ttl = 1)
        val b = AudioPacket(1L, 2L, 3, 10L, ByteArray(0), ByteArray(0), ttl = 1)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    // --- AckPacket ---------------------------------------------------------

    @Test
    fun ackPacket_construction_exposesFields() {
        val ack = AckPacket(senderId = 11L, packetId = 555L, status = AckStatus.ACCEPTED)
        assertEquals(11L, ack.senderId)
        assertEquals(555L, ack.packetId)
        assertEquals(AckStatus.ACCEPTED, ack.status)
    }

    @Test
    fun ackPacket_valueEquality() {
        val a = AckPacket(11L, 555L, AckStatus.ACCEPTED)
        val b = AckPacket(11L, 555L, AckStatus.ACCEPTED)
        val c = AckPacket(11L, 555L, AckStatus.REJECTED)
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    // --- PairingPacket -----------------------------------------------------

    @Test
    fun pairingPacket_construction_exposesFields() {
        val key = byteArrayOf(7, 7, 7, 7)
        val p = PairingPacket(deviceId = 33L, publicKey = key)
        assertEquals(33L, p.deviceId)
        assertTrue(key.contentEquals(p.publicKey))
    }

    @Test
    fun pairingPacket_contentEquality_distinctByteArrayInstances() {
        val a = PairingPacket(33L, byteArrayOf(7, 7, 7))
        val b = PairingPacket(33L, byteArrayOf(7, 7, 7))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun pairingPacket_inequality_onPublicKeyContent() {
        val a = PairingPacket(33L, byteArrayOf(7, 7, 7))
        val b = PairingPacket(33L, byteArrayOf(7, 7, 8))
        assertNotEquals(a, b)
    }

    @Test
    fun pairingPacket_inequality_onDeviceId() {
        val a = PairingPacket(33L, byteArrayOf(7, 7, 7))
        val b = PairingPacket(34L, byteArrayOf(7, 7, 7))
        assertNotEquals(a, b)
    }

    // --- AckStatus wire-ordinal contract ----------------------------------

    /**
     * Pins the wire ordinals of [AckStatus]. T2 encodes this enum as a single byte;
     * reordering or inserting a value would be a silent wire-incompatibility. If this
     * test fails, the wire contract changed — do not "fix" by updating the expected
     * values without a coordinated protocol-version bump.
     */
    @Test
    fun ackStatus_ordinals_arePinned() {
        assertEquals(0, AckStatus.ACCEPTED.ordinal)
        assertEquals(1, AckStatus.REJECTED.ordinal)
        assertEquals(2, AckStatus.entries.size)
    }

    /**
     * Documents the accepted read-only `ByteArray` contract: `copy(ttl = ...)` shares
     * the same payload/signature array references by design (relay TTL path). Consumers
     * must treat those arrays as immutable. This test codifies the intended sharing so
     * it is a deliberate contract, not an accidental footgun.
     */
    @Test
    fun audioPacket_copyTtl_sharesPayloadAndSignatureReferences() {
        val payload = byteArrayOf(1, 2, 3)
        val signature = byteArrayOf(9, 8)
        val original = AudioPacket(1L, 2L, 3, 10L, payload, signature, ttl = 8)
        val relayed = original.copy(ttl = original.ttl - 1)
        assertEquals(7, relayed.ttl)
        assertTrue(original.payload === relayed.payload)
        assertTrue(original.signature === relayed.signature)
    }
}
