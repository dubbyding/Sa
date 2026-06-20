package com.rajmaharjan.serialization

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the big-endian, length-prefixed [BinaryCodec] (T2).
 *
 * Covers:
 * - round-trip identity for all four wire types (AC-23..26),
 * - malformed / truncated input → typed [SerializationException], no raw crash (AC-27),
 * - the canonical-bytes contract: the signed region excludes `signature` AND the mutable
 *   `ttl` (enables AC-17/AC-18/AC-19 — relay TTL decrement must not invalidate signatures),
 * - edge cases: empty payload, max scalar/blob values, multi-neighbour announcements.
 */
class BinaryCodecTest {

    // =====================================================================
    // Round-trip identity (AC-23..26)
    // =====================================================================

    @Test
    fun routingAnnouncement_roundTrip() {
        val msg = RoutingAnnouncement.of(
            senderId = 0x1122_3344_5566_7788L,
            sequenceNumber = 987_654,
            neighbours = listOf(
                Neighbour(neighbourId = 2L, cost = 1),
                Neighbour(neighbourId = 3L, cost = -5),
                Neighbour(neighbourId = -9L, cost = Int.MAX_VALUE),
            ),
        )
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg))
        assertEquals(msg, decoded)
    }

    @Test
    fun audioPacket_roundTrip() {
        val msg = AudioPacket(
            sourceId = 10L,
            destinationId = 20L,
            channelId = 5,
            packetId = 1001L,
            payload = byteArrayOf(1, 2, 3, 4, 5),
            signature = byteArrayOf(9, 8, 7),
            ttl = 4,
        )
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg)) as AudioPacket
        assertEquals(msg, decoded)
        // ttl is preserved exactly through the round trip.
        assertEquals(4, decoded.ttl)
    }

    @Test
    fun ackPacket_roundTrip_bothStatuses() {
        for (status in AckStatus.entries) {
            val msg = AckPacket(senderId = 11L, packetId = 555L, status = status)
            val decoded = BinaryCodec.decode(BinaryCodec.encode(msg))
            assertEquals(msg, decoded)
        }
    }

    @Test
    fun pairingPacket_roundTrip() {
        val msg = PairingPacket(deviceId = 33L, publicKey = byteArrayOf(7, 7, 7, 7, 1, 2))
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg))
        assertEquals(msg, decoded)
    }

    @Test
    fun encode_isDeterministic_forEqualInputs() {
        val a = AudioPacket(1L, 2L, 3, 100L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 8)
        val b = AudioPacket(1L, 2L, 3, 100L, byteArrayOf(1, 2, 3), byteArrayOf(4, 5), ttl = 8)
        assertArrayEquals(BinaryCodec.encode(a), BinaryCodec.encode(b))
    }

    @Test
    fun decode_dispatchesOnTypeTag() {
        assertTrue(BinaryCodec.decode(BinaryCodec.encode(RoutingAnnouncement.of(1L, 0, emptyList()))) is RoutingAnnouncement)
        assertTrue(BinaryCodec.decode(BinaryCodec.encode(AudioPacket(1L, 2L, 3, 200L, ByteArray(0), ByteArray(0), 1))) is AudioPacket)
        assertTrue(BinaryCodec.decode(BinaryCodec.encode(AckPacket(1L, 2L, AckStatus.ACCEPTED))) is AckPacket)
        assertTrue(BinaryCodec.decode(BinaryCodec.encode(PairingPacket(1L, ByteArray(0)))) is PairingPacket)
    }

    // =====================================================================
    // Canonical bytes — excludes signature AND ttl (AC-17/18/19)
    // =====================================================================

    /**
     * Two AudioPackets differing only in `ttl` (the relay-decremented field) must
     * produce identical canonical bytes, so a relay's `copy(ttl = ttl - 1)` never
     * invalidates the source's signature (AC-19).
     */
    @Test
    fun canonicalBytes_independentOfTtl() {
        val payload = byteArrayOf(1, 2, 3)
        val sig = byteArrayOf(9, 8)
        val original = AudioPacket(10L, 20L, 5, 300L, payload, sig, ttl = 8)
        val relayed = original.copy(ttl = original.ttl - 1)
        assertArrayEquals(
            BinaryCodec.canonicalBytes(original),
            BinaryCodec.canonicalBytes(relayed),
        )
    }

    /**
     * Two AudioPackets differing only in `signature` must produce identical canonical
     * bytes — the signature field is not part of what is signed.
     */
    @Test
    fun canonicalBytes_independentOfSignature() {
        val payload = byteArrayOf(1, 2, 3)
        val a = AudioPacket(10L, 20L, 5, 400L, payload, byteArrayOf(9, 8), ttl = 8)
        val b = AudioPacket(10L, 20L, 5, 400L, payload, byteArrayOf(0, 0, 0, 0), ttl = 8)
        assertArrayEquals(
            BinaryCodec.canonicalBytes(a),
            BinaryCodec.canonicalBytes(b),
        )
    }

    /**
     * Canonical bytes DO change when a signed field changes (sourceId / destinationId /
     * channelId / payload) — otherwise the signature would not bind the packet at all.
     */
    @Test
    fun canonicalBytes_dependOnSignedFields() {
        val base = AudioPacket(10L, 20L, 5, 500L, byteArrayOf(1, 2, 3), byteArrayOf(9), ttl = 8)
        val baseBytes = BinaryCodec.canonicalBytes(base)
        assertFalse(baseBytes.contentEquals(BinaryCodec.canonicalBytes(base.copy(sourceId = 99L))))
        assertFalse(baseBytes.contentEquals(BinaryCodec.canonicalBytes(base.copy(destinationId = 99L))))
        assertFalse(baseBytes.contentEquals(BinaryCodec.canonicalBytes(base.copy(channelId = 99))))
        assertFalse(baseBytes.contentEquals(BinaryCodec.canonicalBytes(base.copy(payload = byteArrayOf(1, 2, 4)))))
    }

    /**
     * Canonical bytes are a strict prefix-style subset, never the full frame. They carry
     * no message-type tag and exclude ttl + signature, so they must be shorter than the
     * encoded frame for any non-trivial packet.
     */
    @Test
    fun canonicalBytes_layout_matchesSpec() {
        val payload = byteArrayOf(11, 22, 33)
        val packet = AudioPacket(10L, 20L, 5, 600L, payload, byteArrayOf(1, 2, 3, 4), ttl = 7)
        // sourceId(8) + destinationId(8) + channelId(4) + packetId(8) + payloadLen(2) + payload(3)
        val expectedSize = 8 + 8 + 4 + 8 + 2 + payload.size
        assertEquals(expectedSize, BinaryCodec.canonicalBytes(packet).size)
    }

    // =====================================================================
    // Malformed / truncated input → typed SerializationException (AC-27)
    // =====================================================================

    @Test
    fun decode_emptyBuffer_throwsTyped() {
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(ByteArray(0))
        }
    }

    @Test
    fun decode_unknownTypeTag_throwsTyped() {
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(byteArrayOf(99))
        }
    }

    @Test
    fun decode_truncatedAudioBody_throwsTyped() {
        val full = BinaryCodec.encode(
            AudioPacket(10L, 20L, 5, 700L, byteArrayOf(1, 2, 3), byteArrayOf(9, 8), ttl = 4),
        )
        // Drop the last few bytes of the body.
        val truncated = full.copyOf(full.size - 3)
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(truncated)
        }
    }

    @Test
    fun decode_truncatedRouting_throwsTyped() {
        val full = BinaryCodec.encode(
            RoutingAnnouncement.of(1L, 2, listOf(Neighbour(2L, 1), Neighbour(3L, 2))),
        )
        val truncated = full.copyOf(full.size - 4)
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(truncated)
        }
    }

    @Test
    fun decode_routingLengthPrefixLies_throwsTyped() {
        // tag(1) + senderId(8) + seq(4) + count=0xFFFF but no neighbour bytes follow.
        val bytes = byteArrayOf(
            BinaryCodec.TAG_ROUTING,
            0, 0, 0, 0, 0, 0, 0, 1, // senderId
            0, 0, 0, 0, // sequenceNumber
            0xFF.toByte(), 0xFF.toByte(), // declared 65535 neighbours
        )
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(bytes)
        }
    }

    @Test
    fun decode_blobLengthPrefixLies_throwsTyped() {
        // PAIRING tag + deviceId(8) + publicKeyLen=10 but no key bytes follow.
        val bytes = byteArrayOf(
            BinaryCodec.TAG_PAIRING,
            0, 0, 0, 0, 0, 0, 0, 1, // deviceId
            0, 10, // declared 10-byte key
        )
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(bytes)
        }
    }

    @Test
    fun decode_unknownAckStatusByte_throwsTyped() {
        // ACK tag + senderId(8) + packetId(8) + bogus status byte 7.
        val bytes = byteArrayOf(
            BinaryCodec.TAG_ACK,
            0, 0, 0, 0, 0, 0, 0, 1,
            0, 0, 0, 0, 0, 0, 0, 2,
            7,
        )
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(bytes)
        }
    }

    @Test
    fun decode_trailingBytes_throwsTyped() {
        val full = BinaryCodec.encode(AckPacket(1L, 2L, AckStatus.ACCEPTED))
        val withTrailer = full + byteArrayOf(0)
        assertThrows(SerializationException::class.java) {
            BinaryCodec.decode(withTrailer)
        }
    }

    @Test
    fun encode_ttlOutOfRange_throwsTyped() {
        assertThrows(SerializationException::class.java) {
            BinaryCodec.encode(AudioPacket(1L, 2L, 3, 800L, ByteArray(0), ByteArray(0), ttl = 256))
        }
        assertThrows(SerializationException::class.java) {
            BinaryCodec.encode(AudioPacket(1L, 2L, 3, 801L, ByteArray(0), ByteArray(0), ttl = -1))
        }
    }

    // =====================================================================
    // Edge cases
    // =====================================================================

    @Test
    fun audioPacket_emptyPayloadAndSignature_roundTrip() {
        val msg = AudioPacket(1L, 2L, 3, 900L, ByteArray(0), ByteArray(0), ttl = 0)
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg))
        assertEquals(msg, decoded)
    }

    @Test
    fun audioPacket_ttlBoundaries_roundTrip() {
        for (ttl in intArrayOf(0, 1, 254, 255)) {
            val msg = AudioPacket(1L, 2L, 3, 1000L + ttl, byteArrayOf(1), byteArrayOf(2), ttl = ttl)
            val decoded = BinaryCodec.decode(BinaryCodec.encode(msg)) as AudioPacket
            assertEquals(ttl, decoded.ttl)
        }
    }

    @Test
    fun audioPacket_ttl255_decodesAsUnsigned_not_negative() {
        val msg = AudioPacket(1L, 2L, 3, 1100L, byteArrayOf(1), byteArrayOf(2), ttl = 255)
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg)) as AudioPacket
        assertEquals(255, decoded.ttl)
        assertNotEquals(-1, decoded.ttl)
    }

    @Test
    fun maxScalarValues_roundTrip() {
        val msg = AudioPacket(
            sourceId = Long.MAX_VALUE,
            destinationId = Long.MIN_VALUE,
            channelId = Int.MAX_VALUE,
            packetId = Long.MAX_VALUE,
            payload = byteArrayOf(-1, -128, 127),
            signature = byteArrayOf(-1),
            ttl = 255,
        )
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg)) as AudioPacket
        assertEquals(msg, decoded)
        assertEquals(Long.MAX_VALUE, decoded.sourceId)
        assertEquals(Long.MIN_VALUE, decoded.destinationId)
        assertEquals(Int.MAX_VALUE, decoded.channelId)
        assertEquals(Long.MAX_VALUE, decoded.packetId)
    }

    @Test
    fun routingAnnouncement_emptyNeighbours_roundTrip() {
        val msg = RoutingAnnouncement.of(senderId = 1L, sequenceNumber = 0, neighbours = emptyList())
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg)) as RoutingAnnouncement
        assertEquals(msg, decoded)
        assertEquals(0, decoded.neighbourCount)
    }

    @Test
    fun routingAnnouncement_manyNeighbours_roundTrip() {
        val neighbours = (0 until 1000).map { Neighbour(neighbourId = it.toLong(), cost = it) }
        val msg = RoutingAnnouncement.of(senderId = 42L, sequenceNumber = 1, neighbours = neighbours)
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg)) as RoutingAnnouncement
        assertEquals(msg, decoded)
        assertEquals(1000, decoded.neighbours.size)
    }

    @Test
    fun pairingPacket_largePublicKey_roundTrip() {
        val key = ByteArray(256) { (it and 0xFF).toByte() }
        val msg = PairingPacket(deviceId = 7L, publicKey = key)
        val decoded = BinaryCodec.decode(BinaryCodec.encode(msg)) as PairingPacket
        assertEquals(msg, decoded)
        assertArrayEquals(key, decoded.publicKey)
    }

    // =====================================================================
    // packetId — authenticated field in the signed canonical region (Task 1)
    // =====================================================================

    @Test
    fun `audio round-trips with packetId`() {
        val packet = AudioPacket(
            sourceId = 1L, destinationId = 2L, channelId = 7,
            packetId = 0x1122334455667788L,
            payload = byteArrayOf(1, 2, 3), signature = byteArrayOf(9, 8), ttl = 5,
        )
        val decoded = BinaryCodec.decode(BinaryCodec.encode(packet)) as AudioPacket
        assertEquals(packet, decoded)
        assertEquals(0x1122334455667788L, decoded.packetId)
    }

    @Test
    fun `canonicalBytes includes packetId`() {
        val base = AudioPacket(1L, 2L, 7, 100L, byteArrayOf(1, 2, 3), byteArrayOf(), 5)
        val baseBytes = BinaryCodec.canonicalBytes(base)
        assertFalse(baseBytes.contentEquals(BinaryCodec.canonicalBytes(base.copy(packetId = 999L))))
        // packetId is in the signed region; size grew by 8 vs the pre-packetId layout
        assertEquals(8 + 8 + 4 + 8 + 2 + 3, baseBytes.size)
    }
}
