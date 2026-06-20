package com.rajmaharjan.serialization

/**
 * Shared wire-message models — the canonical in-memory representation of the four
 * BLE mesh message types (see `AGENTS.md` "Wire Contracts" and USER_STORY §Message
 * formats / AC-23..27). These data classes are the single source of truth that the
 * binary codec (T2) and every producer/consumer layer import.
 *
 * This file is **pure data only**: no codec logic (encode/decode lives in T2) and no
 * Android framework imports. Keep it framework-free so the wire models stay
 * JVM-unit-testable off-device.
 *
 * ## Identifier types
 *
 * The wire format uses fixed-width integers for identifiers (PLAN §10). The chosen
 * underlying types are:
 *
 * - [DeviceId] = `Long` (64-bit): device / node identifiers (`senderId`, `sourceId`,
 *   `destinationId`, `neighbourId`, `deviceId`). A 64-bit space keeps device ids wide
 *   and collision-resistant across an ad-hoc, server-less mesh.
 * - [ChannelId] = `Int` (32-bit): channel identifiers. 32 bits is ample for the
 *   number of distinct channels in a rider group.
 * - [PacketId] = `Long` (64-bit): packet correlation id used by acknowledgements,
 *   matching the wide id space so it can double as a dedupe / correlation key.
 *
 * These are deliberately stable choices; changing them is a wire-contract change and
 * must be coordinated across `serialization`, `security`, `routing`, and `channel`.
 */

/** 64-bit device / node identifier. Stable wire-contract type. */
typealias DeviceId = Long

/** 32-bit channel identifier. Stable wire-contract type. */
typealias ChannelId = Int

/** 64-bit packet correlation identifier (used by [AckPacket]). Stable wire-contract type. */
typealias PacketId = Long

/**
 * A single neighbour entry inside a [RoutingAnnouncement]: the directly reachable
 * [neighbourId] and the [cost] (e.g. RSSI-derived metric) to reach it.
 *
 * Auto-generated `data class` equality is correct here — all fields are value types.
 */
data class Neighbour(
    val neighbourId: DeviceId,
    val cost: Int,
)

/**
 * Distance-vector routing announcement (AC-5, AC-23).
 *
 * A device periodically emits its current neighbour list with costs so that
 * receivers can update their routing tables. The [neighbourCount] is kept as an
 * explicit field because it mirrors the length prefix in the binary wire format
 * (PLAN §10); the constructor validates that it agrees with `neighbours.size` so the
 * in-memory model can never disagree with the count it serialises.
 *
 * All fields are value types, so the auto-generated `data class` equality is correct.
 *
 * @throws IllegalArgumentException if [neighbourCount] does not equal `neighbours.size`.
 */
data class RoutingAnnouncement(
    val senderId: DeviceId,
    val sequenceNumber: Int,
    val neighbourCount: Int,
    val neighbours: List<Neighbour>,
) {
    init {
        require(neighbourCount == neighbours.size) {
            "neighbourCount ($neighbourCount) must equal neighbours.size (${neighbours.size})"
        }
    }

    companion object {
        /**
         * Builds a [RoutingAnnouncement] deriving [neighbourCount] from the supplied
         * [neighbours] list, so callers cannot pass a mismatched count.
         */
        fun of(
            senderId: DeviceId,
            sequenceNumber: Int,
            neighbours: List<Neighbour>,
        ): RoutingAnnouncement =
            RoutingAnnouncement(senderId, sequenceNumber, neighbours.size, neighbours)
    }
}

/**
 * Audio packet (AC-17, AC-18, AC-24).
 *
 * Carries a compressed audio [payload] from [sourceId] toward [destinationId] on
 * [channelId], with a per-device [signature] over the packet's canonical bytes and a
 * [ttl] decremented at every relay hop.
 *
 * **Signing note (PLAN §10, binding):** the canonical bytes that are *signed* exclude
 * both the [signature] field and the mutable [ttl] — relays decrement `ttl` and pass
 * the signature through unchanged (AC-19). That canonical-byte selection is the
 * codec/security concern (T2/T3); for the in-memory model, value equality includes
 * **all** fields (ttl included) because the round-trip test (AC-24) must reproduce
 * `ttl` exactly.
 *
 * [packetId] is a per-packet unique identifier included in the **signed canonical
 * region** (alongside `sourceId`, `destinationId`, `channelId`, and `payload`). It
 * enables replay and loop suppression: a receiver can detect and drop a packet whose
 * `(sourceId, packetId)` pair it has already processed. Because `packetId` is inside
 * the signed region, an attacker cannot alter it without invalidating the signature
 * (AC-19).
 *
 * Because [payload] and [signature] are `ByteArray`, the default `data class`
 * reference equality is wrong for a value/wire model. [equals]/[hashCode] are
 * overridden to be **content-based** so T2 round-trip tests can assert value equality.
 *
 * **Read-only `ByteArray` contract (accepted T1 finding — binding on all consumers):**
 * Kotlin `data class` cannot defensively copy a primary-constructor `val`, and the
 * relay path intentionally relies on `copy(ttl = ttl - 1)` sharing the *same*
 * [payload]/[signature] arrays (TTL changes per hop; the audio bytes and signature do
 * not). Therefore these arrays are treated as **immutable by contract**: once an
 * [AudioPacket] is constructed, no layer may mutate [payload] or [signature] in place.
 * T2 (canonical bytes), T3 (signing), T4/T9 (relay) MUST honour this — mutating a
 * shared array would silently invalidate already-computed canonical bytes / signatures.
 */
data class AudioPacket(
    val sourceId: DeviceId,
    val destinationId: DeviceId,
    val channelId: ChannelId,
    val packetId: PacketId,
    val payload: ByteArray,
    val signature: ByteArray,
    val ttl: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioPacket) return false
        return sourceId == other.sourceId &&
            destinationId == other.destinationId &&
            channelId == other.channelId &&
            packetId == other.packetId &&
            payload.contentEquals(other.payload) &&
            signature.contentEquals(other.signature) &&
            ttl == other.ttl
    }

    override fun hashCode(): Int {
        var result = sourceId.hashCode()
        result = 31 * result + destinationId.hashCode()
        result = 31 * result + channelId
        result = 31 * result + packetId.hashCode()
        result = 31 * result + payload.contentHashCode()
        result = 31 * result + signature.contentHashCode()
        result = 31 * result + ttl
        return result
    }
}

/**
 * Status of an [AckPacket].
 *
 * Modelled as an enum (one wire byte per PLAN §10) for `when`-exhaustive handling.
 * New statuses must be **appended** to preserve the wire ordinal contract.
 */
enum class AckStatus {
    /** The referenced packet was received and accepted. Wire ordinal 0 — pinned, do not reorder. */
    ACCEPTED,

    /** The referenced packet was rejected (e.g. signature verification failed). Wire ordinal 1 — pinned, do not reorder. */
    REJECTED,
}

/**
 * Acknowledgement for a critical control message (AC-25).
 *
 * [senderId] is the device emitting the ack, [packetId] correlates it to the original
 * packet, and [status] is the outcome. All fields are value types, so the
 * auto-generated `data class` equality is correct.
 */
data class AckPacket(
    val senderId: DeviceId,
    val packetId: PacketId,
    val status: AckStatus,
)

/**
 * Pairing handshake packet (AC-16, AC-26).
 *
 * Carries the announcing device's [deviceId] and its EC [publicKey] so a peer can
 * store the key indexed by device id for later signature verification.
 *
 * Because [publicKey] is a `ByteArray`, [equals]/[hashCode] are overridden to be
 * **content-based** so the round-trip test (AC-26) can assert value equality.
 *
 * **Read-only `ByteArray` contract:** [publicKey] is immutable by contract — consumers
 * (T3 peer-key store) must not mutate it in place after construction.
 */
data class PairingPacket(
    val deviceId: DeviceId,
    val publicKey: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PairingPacket) return false
        return deviceId == other.deviceId && publicKey.contentEquals(other.publicKey)
    }

    override fun hashCode(): Int {
        var result = deviceId.hashCode()
        result = 31 * result + publicKey.contentHashCode()
        return result
    }
}
