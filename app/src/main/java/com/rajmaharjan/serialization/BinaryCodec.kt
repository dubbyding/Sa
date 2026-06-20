package com.rajmaharjan.serialization

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Big-endian, length-prefixed binary codec for the four BLE mesh wire messages
 * (AC-23..27). Pure Kotlin / JVM only — no Android imports — so it is fully
 * unit-testable off-device. Encoding is deterministic: equal inputs (by the T1
 * content equality) always produce identical bytes.
 *
 * ## Frame shape
 *
 * Every encoded message is `[1-byte type tag][type-specific body]`. A receiver
 * reads the tag first ([decode]) and dispatches to the matching decoder.
 *
 * ## Endianness & scalar widths (PLAN §10, T1 warning 4 — pinned)
 *
 * All multi-byte scalars are **big-endian**.
 *
 * | Field                | Type   | Wire width        |
 * |----------------------|--------|-------------------|
 * | `DeviceId`           | Long   | 8 bytes BE        |
 * | `ChannelId`          | Int    | 4 bytes BE        |
 * | `PacketId`           | Long   | 8 bytes BE        |
 * | `sequenceNumber`     | Int    | 4 bytes BE        |
 * | `cost`               | Int    | 4 bytes BE        |
 * | `ttl`                | Int    | 1 byte, unsigned 0..255 |
 * | `AckStatus`          | enum   | 1 byte (explicit) |
 * | message type tag     | —      | 1 byte (explicit) |
 *
 * **ttl is a single unsigned byte (0..255).** TTL hop counts are tiny, so one
 * byte is ample and keeps audio frames compact. Out-of-range ttl (`< 0` or
 * `> 255`) throws [SerializationException] on both encode and decode.
 *
 * ## Variable-length fields
 *
 * Byte blobs (`payload`, `signature`, `publicKey`) and the neighbour list each
 * carry an explicit **2-byte unsigned big-endian length/count prefix** (0..65535).
 * On decode the prefix is validated against the bytes actually remaining in the
 * buffer (and, for neighbours, against [MAX_NEIGHBOURS]) before any allocation —
 * a truncated, negative, or over-long prefix throws [SerializationException]
 * rather than allocating attacker-controlled memory (AC-27, T1 DoS guard).
 *
 * ## Message type tags (pinned — encoded explicitly, never by `.ordinal`)
 *
 * `ROUTING = 1`, `AUDIO = 2`, `ACK = 3`, `PAIRING = 4`.
 *
 * ## Per-type body layout
 *
 * - **ROUTING** (`RoutingAnnouncement`): `senderId(8) | sequenceNumber(4) |
 *   neighbourCount(2) | count × { neighbourId(8) | cost(4) }`.
 * - **AUDIO** (`AudioPacket`): `sourceId(8) | destinationId(8) | channelId(4) |
 *   packetId(8) | ttl(1) | payloadLen(2) | payload | signatureLen(2) | signature`.
 * - **ACK** (`AckPacket`): `senderId(8) | packetId(8) | status(1)`.
 * - **PAIRING** (`PairingPacket`): `deviceId(8) | publicKeyLen(2) | publicKey`.
 *
 * ## Canonical signed bytes (T1 warning 2, PLAN §10 — binding)
 *
 * [canonicalBytes] for an [AudioPacket] is the signed region **excluding** the
 * `signature` field **and** the mutable `ttl`: `sourceId(8) | destinationId(8) |
 * channelId(4) | packetId(8) | payloadLen(2) | payload`. This is what T3 signs/verifies;
 * ttl is decremented per relay hop, so signing it would break relay signature
 * pass-through (AC-19). It carries no message-type tag — it is an input to
 * signing, not a transmittable frame.
 */
object BinaryCodec {

    // --- Message type tags (pinned wire constants) ---------------------------

    /** `RoutingAnnouncement` wire tag. Pinned — do not change. */
    const val TAG_ROUTING: Byte = 1

    /** `AudioPacket` wire tag. Pinned — do not change. */
    const val TAG_AUDIO: Byte = 2

    /** `AckPacket` wire tag. Pinned — do not change. */
    const val TAG_ACK: Byte = 3

    /** `PairingPacket` wire tag. Pinned — do not change. */
    const val TAG_PAIRING: Byte = 4

    // --- AckStatus wire bytes (pinned; encoded/decoded explicitly) -----------

    private const val ACK_STATUS_ACCEPTED: Byte = 0
    private const val ACK_STATUS_REJECTED: Byte = 1

    // --- Defensive caps ------------------------------------------------------

    /** Max neighbours in one announcement (2-byte prefix range; DoS guard). */
    const val MAX_NEIGHBOURS: Int = 0xFFFF

    /** Max length of any single variable byte blob (2-byte prefix range). */
    const val MAX_BLOB_LENGTH: Int = 0xFFFF

    /** Inclusive ttl range encodable in a single unsigned byte. */
    private const val TTL_MIN: Int = 0
    private const val TTL_MAX: Int = 0xFF

    private const val LENGTH_PREFIX_WIDTH: Int = 2

    // =========================================================================
    // ENCODE
    // =========================================================================

    /** Encodes a [RoutingAnnouncement] into a tagged, self-describing frame. */
    fun encode(msg: RoutingAnnouncement): ByteArray {
        if (msg.neighbours.size > MAX_NEIGHBOURS) {
            throw SerializationException(
                "neighbour count ${msg.neighbours.size} exceeds max $MAX_NEIGHBOURS",
            )
        }
        // Compute in Long to catch theoretical overflow before allocating (defence-in-depth;
        // MAX_NEIGHBOURS guard above keeps the Int path safe in practice, but this makes
        // the invariant explicit and survives any future change to that guard).
        val sizeLong = 1L + 8L + 4L + LENGTH_PREFIX_WIDTH.toLong() + msg.neighbours.size.toLong() * (8L + 4L)
        if (sizeLong > Int.MAX_VALUE) {
            throw SerializationException("encoded RoutingAnnouncement size $sizeLong overflows Int")
        }
        val size = sizeLong.toInt()
        val buf = newBuffer(size)
        buf.put(TAG_ROUTING)
        buf.putLong(msg.senderId)
        buf.putInt(msg.sequenceNumber)
        putUnsignedShort(buf, msg.neighbours.size)
        for (n in msg.neighbours) {
            buf.putLong(n.neighbourId)
            buf.putInt(n.cost)
        }
        return buf.array()
    }

    /** Encodes an [AudioPacket] into a tagged, self-describing frame. */
    fun encode(msg: AudioPacket): ByteArray {
        requireTtlInRange(msg.ttl)
        requireBlobLength(msg.payload.size, "payload")
        requireBlobLength(msg.signature.size, "signature")
        val size = 1 + 8 + 8 + 4 + 8 + 1 +
            LENGTH_PREFIX_WIDTH + msg.payload.size +
            LENGTH_PREFIX_WIDTH + msg.signature.size
        val buf = newBuffer(size)
        buf.put(TAG_AUDIO)
        buf.putLong(msg.sourceId)
        buf.putLong(msg.destinationId)
        buf.putInt(msg.channelId)
        buf.putLong(msg.packetId)
        buf.put(msg.ttl.toByte())
        putBlob(buf, msg.payload)
        putBlob(buf, msg.signature)
        return buf.array()
    }

    /** Encodes an [AckPacket] into a tagged, self-describing frame. */
    fun encode(msg: AckPacket): ByteArray {
        val buf = newBuffer(1 + 8 + 8 + 1)
        buf.put(TAG_ACK)
        buf.putLong(msg.senderId)
        buf.putLong(msg.packetId)
        buf.put(ackStatusToByte(msg.status))
        return buf.array()
    }

    /** Encodes a [PairingPacket] into a tagged, self-describing frame. */
    fun encode(msg: PairingPacket): ByteArray {
        requireBlobLength(msg.publicKey.size, "publicKey")
        val buf = newBuffer(1 + 8 + LENGTH_PREFIX_WIDTH + msg.publicKey.size)
        buf.put(TAG_PAIRING)
        buf.putLong(msg.deviceId)
        putBlob(buf, msg.publicKey)
        return buf.array()
    }

    // =========================================================================
    // CANONICAL BYTES (signed region — excludes signature AND ttl)
    // =========================================================================

    /**
     * The canonical byte sequence T3 signs/verifies for an [AudioPacket].
     *
     * Layout: `sourceId(8) | destinationId(8) | channelId(4) | packetId(8) |
     * payloadLen(2) | payload`. Deliberately **excludes** `signature` and the
     * mutable `ttl` (T1 warning 2 / PLAN §10): relays decrement ttl and pass the
     * signature through unchanged, so neither may be inside the signed region
     * (AC-19). `packetId` is included so it is authentication-bound and cannot be
     * altered by a relay without invalidating the signature.
     *
     * Reads [AudioPacket.payload] without mutating it (read-only ByteArray
     * contract).
     */
    fun canonicalBytes(audio: AudioPacket): ByteArray {
        requireBlobLength(audio.payload.size, "payload")
        val size = 8 + 8 + 4 + 8 + LENGTH_PREFIX_WIDTH + audio.payload.size
        val buf = newBuffer(size)
        buf.putLong(audio.sourceId)
        buf.putLong(audio.destinationId)
        buf.putInt(audio.channelId)
        buf.putLong(audio.packetId)
        putBlob(buf, audio.payload)
        return buf.array()
    }

    // =========================================================================
    // DECODE
    // =========================================================================

    /**
     * Decodes a single tagged frame, dispatching on the leading type tag.
     *
     * Returns one of the four wire model types ([RoutingAnnouncement],
     * [AudioPacket], [AckPacket], [PairingPacket]). Any malformation — bad tag,
     * truncated body, bad length prefix, unknown status/ttl — throws
     * [SerializationException]; no raw runtime exception escapes.
     */
    fun decode(bytes: ByteArray): Any {
        val buf = readBuffer(bytes)
        val tag = getByteOrThrow(buf, "message type tag")
        val msg: Any = when (tag) {
            TAG_ROUTING -> decodeRouting(buf)
            TAG_AUDIO -> decodeAudio(buf)
            TAG_ACK -> decodeAck(buf)
            TAG_PAIRING -> decodePairing(buf)
            else -> throw SerializationException("unknown message type tag: $tag")
        }
        if (buf.hasRemaining()) {
            throw SerializationException(
                "trailing ${buf.remaining()} byte(s) after message of tag $tag",
            )
        }
        return msg
    }

    private fun decodeRouting(buf: ByteBuffer): RoutingAnnouncement = wrap {
        val senderId = buf.long
        val sequenceNumber = buf.int
        val count = getUnsignedShort(buf)
        if (count > MAX_NEIGHBOURS) {
            throw SerializationException("neighbour count $count exceeds max $MAX_NEIGHBOURS")
        }
        // Validate the declared count against bytes actually present before
        // allocating, so a forged count can't drive a huge allocation (AC-27).
        val needed = count.toLong() * (8 + 4)
        if (buf.remaining() < needed) {
            throw SerializationException(
                "declared $count neighbours need $needed bytes, only ${buf.remaining()} remain",
            )
        }
        // Cap initial capacity by the byte budget so a forged count field cannot
        // drive a 65535-entry allocation when only a few bytes remain (AC-27).
        // Each Neighbour is 12 bytes on the wire (neighbourId:8 + cost:4).
        val neighbours = ArrayList<Neighbour>(minOf(count, buf.remaining() / (8 + 4)))
        repeat(count) {
            val neighbourId = buf.long
            val cost = buf.int
            neighbours.add(Neighbour(neighbourId, cost))
        }
        RoutingAnnouncement.of(senderId, sequenceNumber, neighbours)
    }

    private fun decodeAudio(buf: ByteBuffer): AudioPacket = wrap {
        val sourceId = buf.long
        val destinationId = buf.long
        val channelId = buf.int
        val packetId = buf.long
        val ttl = buf.get().toInt() and 0xFF
        val payload = getBlob(buf, "payload")
        val signature = getBlob(buf, "signature")
        AudioPacket(sourceId, destinationId, channelId, packetId, payload, signature, ttl)
    }

    private fun decodeAck(buf: ByteBuffer): AckPacket = wrap {
        val senderId = buf.long
        val packetId = buf.long
        val status = ackStatusFromByte(buf.get())
        AckPacket(senderId, packetId, status)
    }

    private fun decodePairing(buf: ByteBuffer): PairingPacket = wrap {
        val deviceId = buf.long
        val publicKey = getBlob(buf, "publicKey")
        PairingPacket(deviceId, publicKey)
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun newBuffer(size: Int): ByteBuffer =
        ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)

    private fun readBuffer(bytes: ByteArray): ByteBuffer =
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

    /**
     * Runs a decode block, converting any low-level buffer/index failure into a
     * typed [SerializationException] so the codec never leaks raw runtime
     * exceptions to callers (T1 warning, GUARDS).
     */
    private inline fun <T> wrap(block: () -> T): T =
        try {
            block()
        } catch (e: SerializationException) {
            throw e
        } catch (e: BufferUnderflowException) {
            throw SerializationException("truncated message: buffer underflow", e)
        } catch (e: IndexOutOfBoundsException) {
            throw SerializationException("truncated message: index out of bounds", e)
        }

    private fun getByteOrThrow(buf: ByteBuffer, what: String): Byte {
        if (!buf.hasRemaining()) {
            throw SerializationException("truncated message: missing $what")
        }
        return buf.get()
    }

    private fun putUnsignedShort(buf: ByteBuffer, value: Int) {
        // Callers validate range before this point; assert defensively.
        if (value < 0 || value > 0xFFFF) {
            throw SerializationException("length/count $value out of unsigned-short range")
        }
        buf.putShort(value.toShort())
    }

    private fun getUnsignedShort(buf: ByteBuffer): Int {
        if (buf.remaining() < LENGTH_PREFIX_WIDTH) {
            throw SerializationException("truncated message: missing 2-byte length prefix")
        }
        return buf.short.toInt() and 0xFFFF
    }

    private fun putBlob(buf: ByteBuffer, blob: ByteArray) {
        putUnsignedShort(buf, blob.size)
        buf.put(blob)
    }

    /** Reads a 2-byte-prefixed blob, validating the prefix against remaining bytes. */
    private fun getBlob(buf: ByteBuffer, what: String): ByteArray {
        val len = getUnsignedShort(buf)
        // Comparison direction is intentionally '>': rejects when declared length
        // exceeds available bytes. getUnsignedShort uses '<' for the 2-byte prefix
        // itself. Both directions are correct and consistent for their respective checks.
        if (len > buf.remaining()) {
            throw SerializationException(
                "$what length $len exceeds ${buf.remaining()} remaining byte(s)",
            )
        }
        val out = ByteArray(len)
        buf.get(out)
        return out
    }

    private fun requireTtlInRange(ttl: Int) {
        if (ttl < TTL_MIN || ttl > TTL_MAX) {
            throw SerializationException("ttl $ttl out of range [$TTL_MIN, $TTL_MAX]")
        }
    }

    private fun requireBlobLength(size: Int, what: String) {
        if (size > MAX_BLOB_LENGTH) {
            throw SerializationException("$what length $size exceeds max $MAX_BLOB_LENGTH")
        }
    }

    private fun ackStatusToByte(status: AckStatus): Byte =
        when (status) {
            AckStatus.ACCEPTED -> ACK_STATUS_ACCEPTED
            AckStatus.REJECTED -> ACK_STATUS_REJECTED
        }

    private fun ackStatusFromByte(value: Byte): AckStatus =
        when (value) {
            ACK_STATUS_ACCEPTED -> AckStatus.ACCEPTED
            ACK_STATUS_REJECTED -> AckStatus.REJECTED
            else -> throw SerializationException("unknown AckStatus byte: $value")
        }
}
