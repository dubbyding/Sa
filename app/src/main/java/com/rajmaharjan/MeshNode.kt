package com.rajmaharjan

import com.rajmaharjan.audio.AudioPipeline
import com.rajmaharjan.channel.PlayRelayDecider
import com.rajmaharjan.channel.PlayRelayDecision
import com.rajmaharjan.routing.RelayDecision
import com.rajmaharjan.routing.RoutingEngine
import com.rajmaharjan.routing.RoutingTable
import com.rajmaharjan.security.IdentityBoundPairingAuthority
import com.rajmaharjan.security.PacketSigner
import com.rajmaharjan.serialization.AckPacket
import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.BinaryCodec
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PacketId
import com.rajmaharjan.serialization.PairingPacket
import com.rajmaharjan.serialization.RoutingAnnouncement
import com.rajmaharjan.serialization.SerializationException
import java.util.concurrent.atomic.AtomicLong

/**
 * The mesh orchestrator (T9) — the **integration seam** that composes the frozen
 * `serialization`, `security`, `connection`, `routing`, `channel`, and `audio`
 * contracts into the two end-to-end packet paths plus the authenticated-pairing path.
 *
 * This class holds **no new layer logic**: every correctness decision (signature
 * verify, TTL decrement, forward-fail discard, channel play/relay, the bonded +
 * `deviceId == H(publicKey)` install gate) is delegated to the layer that owns it.
 * MeshNode only wires them in the right order — most importantly preserving
 * **verify-before-side-effect** (inbound audio) and **authenticate-before-install**
 * (inbound pairing), the orderings whose violation would re-open the impersonation hole.
 *
 * ## Inbound path
 *
 * `bytes → BinaryCodec.decode → dispatch by type`. The dispatch is **exhaustive over
 * all four wire types** — no inbound type is silently swallowed (GUARDS Observability):
 * - [AudioPacket]: **verify** the signature ([PacketSigner.verify] over
 *   [BinaryCodec.canonicalBytes]) and **drop on invalid** *before any side effect*
 *   (AC-17/AC-18). Then ask [PlayRelayDecider] whether this node plays and/or relays
 *   (AC-11..14); a play hands the decoded payload to [AudioPipeline]; a relay goes
 *   through [RoutingEngine.relay], which **decrements the TTL** and performs
 *   **forward-fail discard** (AC-8/AC-10). A relayed packet is re-serialised and sent
 *   to the resolved next-hop — its signature is passed through unchanged (relays never
 *   re-sign; canonical bytes exclude `ttl`, AC-19).
 * - [RoutingAnnouncement]: applied through [RoutingEngine.applyAnnouncement] (AC-5/AC-6,
 *   AC-36), installing/refreshing routes via the **real packet path**. The announcement
 *   is **UNSIGNED, untrusted input** — all trust hardening (negative-cost / over-size /
 *   duplicate-dest drops) lives in [RoutingEngine] and is **not** weakened or bypassed
 *   here. Periodic *emission* of this node's own announcement (plus expiry /
 *   `removeRoutesVia`) is the owning service's job, driven via [onAnnounce]; only the
 *   *application* of a received announcement lives here.
 * - [AckPacket]: routed to an **observable drop** ([DropReason.UNSUPPORTED_ACK] via
 *   [onDrop]) — emitting acks is out of v1 scope, but an inbound ack is never silently
 *   swallowed (AC-39).
 * - [PairingPacket]: routed through the authenticated-pairing gate (below).
 *
 * ## Outbound path
 *
 * `AudioPipeline.captureAndEncode → build AudioPacket → sign over canonicalBytes →
 * BinaryCodec.encode → RoutingEngine next-hop → link.send` (AC-17). The packet is
 * signed with this node's own key; the produced frame's signature verifies against this
 * node's public key on any honest receiver.
 *
 * ## Authenticated-pairing path (the impersonation-critical seam — AC-28/29/31/38)
 *
 * An inbound [PairingPacket] is **self-asserted**: anyone can broadcast any `deviceId`
 * with any key. The full install gate — the effective predicate **`bonded AND
 * deviceId == H(publicKey) AND P-256`** — is owned by the `security` crypto authority,
 * [IdentityBoundPairingAuthority] (T16, AC-38), **not** composed inline here. MeshNode
 * simply routes every inbound [PairingPacket] through
 * [IdentityBoundPairingAuthority.handlePairing] and maps the authority's typed result to
 * its own [PairingOutcome] sink. The authority runs the id-binding check **first and
 * unconditionally** (so a bonded-but-id-mismatched key cannot install), then delegates
 * the bond-gated atomic install — moving gate ownership out of the wiring.
 *
 * Net effect (unchanged in strength): an inbound [PairingPacket] that is unbonded,
 * **or** whose `deviceId != H(publicKey)`, **or** whose key is not P-256, installs
 * **nothing**. Every rejection is **observable** ([PairingOutcome] / [onPairingResult])
 * — a failed pairing is never silently swallowed (GUARDS Observability).
 *
 * ## Threading / lifecycle
 *
 * MeshNode owns no threads, timers, or coroutines: the owning [MeshForegroundService]
 * supplies the lifecycle-scoped coroutine scope and drives the periodic ticks. MeshNode
 * is the pure composition; it is therefore JVM-unit-testable with fakes for the link and
 * audio seams. Like the layers it composes, it is **not** internally thread-safe — the
 * service serialises calls onto its single mesh dispatcher.
 *
 * @param selfId this node's stable [DeviceId].
 * @param packetSigner signs outbound / verifies inbound audio (over canonical bytes).
 * @param routingEngine inbound relay: TTL decrement + next-hop + forward-fail (AC-8/10).
 * @param routingTable outbound next-hop lookup toward a destination (the same table the
 *   [routingEngine] wraps; exposed read-only here for the send path).
 * @param playRelayDecider channel play/relay decision.
 * @param audioPipeline capture/encode out, decode/play in (via its play gate).
 * @param pairingAuthority the `security`-owned full install gate (T16) — bonded **and**
 *   `deviceId == H(publicKey)` **and** P-256, composed inside the crypto authority. The
 *   single sanctioned entry for an inbound [PairingPacket]; MeshNode only maps its result.
 * @param link the wiring-level byte send/receive seam (real impl is BLE GATT writes /
 *   notifications, supplied by the service; a fake in tests). Defined at the wiring seam
 *   because the FROZEN `BleTransport` carries only connection-lifecycle + bonding, not
 *   data frames. The T13 GATT data plane bridges inbound frames into [onInbound].
 * @param onPairingResult observability sink for every pairing verdict (default no-op).
 * @param onDrop observability sink for dropped inbound packets (default no-op).
 */
class MeshNode(
    private val selfId: DeviceId,
    private val packetSigner: PacketSigner,
    private val routingEngine: RoutingEngine,
    private val routingTable: RoutingTable,
    private val playRelayDecider: PlayRelayDecider,
    private val audioPipeline: AudioPipeline,
    private val pairingAuthority: IdentityBoundPairingAuthority,
    private val link: PacketLink,
    private val onPairingResult: (PairingOutcome) -> Unit = {},
    private val onDrop: (DropEvent) -> Unit = {},
    private val nextPacketId: () -> PacketId = AtomicLong(1L).let { counter -> { counter.getAndIncrement() } },
    private val seenWindow: Int = DEFAULT_SEEN_WINDOW,
) {

    /**
     * Wiring-level byte transport seam: send an encoded frame to a directly-reachable
     * neighbour, and receive inbound frames. Defined here (not in `ble`) because the
     * FROZEN [com.rajmaharjan.ble.BleTransport] is a connection-lifecycle + bonding
     * source only — it carries no data-packet bytes. The real implementation performs a
     * GATT characteristic write / notification; tests supply a recording fake.
     */
    fun interface PacketLink {
        /** Send [frame] to the directly-connected [nextHop]. Must not block the caller. */
        fun send(nextHop: DeviceId, frame: ByteArray)
    }

    /** Observable outcome of an inbound [PairingPacket] at the integration seam (AC-28/29/31). */
    sealed interface PairingOutcome {
        /** The [DeviceId] this verdict pertains to (never any key material). */
        val deviceId: DeviceId

        /** Authenticated (bonded) and id-bound (`deviceId == H(publicKey)`): key installed. */
        data class Installed(override val deviceId: DeviceId) : PairingOutcome

        /** Rejected before the manager: `deviceId != H(publicKey)` or the key is not valid P-256 (AC-31). */
        data class RejectedIdMismatch(override val deviceId: DeviceId) : PairingOutcome

        /** Rejected by the manager: the announcing device is not currently bonded (AC-28/29). */
        data class RejectedNotBonded(override val deviceId: DeviceId) : PairingOutcome

        /** Rejected by the store: bonded + id-bound but the key bytes are malformed / non-P-256. */
        data class RejectedInvalidKey(override val deviceId: DeviceId) : PairingOutcome
    }

    /** Why an inbound packet was dropped (observability — never silently swallowed). */
    enum class DropReason {
        /** The inbound bytes did not decode to a known wire message (AC-27). */
        MALFORMED,

        /** An [AudioPacket] whose signature did not verify against the stored source key (AC-18). */
        BAD_SIGNATURE,

        /** Channel decision said neither play nor relay (e.g. unknown channel / no remaining hop). */
        CHANNEL_DROP,

        /** Relay computed a drop: TTL exhausted (AC-8) or no next-hop / forward-fail (AC-10). */
        RELAY_DROP,

        /**
         * An inbound [AckPacket] was received. Emitting/consuming acks is out of v1 scope,
         * so it is dropped — but **observably**, never silently swallowed (AC-39).
         */
        UNSUPPORTED_ACK,

        /**
         * An [AudioPacket] whose (sourceId, packetId) was already seen within the replay window:
         * a replay of a captured frame OR a topological loop-back. Dropped after verify, before
         * any play/relay side effect (CRIT replay/loop fix).
         */
        REPLAY,
    }

    /** One observable inbound-drop event. Carries no key material. */
    data class DropEvent(val reason: DropReason, val detail: String)

    // =========================================================================
    // REPLAY / LOOP GUARD (post-verify, pre-side-effect)
    // =========================================================================

    /**
     * Bounded replay/loop guard: the set of recently-seen (sourceId, packetId) keys, both
     * inside the SIGNED canonical region (Task 1) so an attacker cannot mutate the id to evade
     * it. Eldest key evicted past [seenWindow]. Checked only AFTER signature verify, so
     * unsigned junk can never pollute it.
     */
    private val seenAudio = LinkedHashSet<Long>()

    /** Folds the two 64-bit ids into one stable key; collisions are astronomically unlikely. */
    private fun firstSeenAudio(sourceId: DeviceId, packetId: PacketId): Boolean {
        val key = sourceId * 31L + packetId
        if (!seenAudio.add(key)) return false
        if (seenAudio.size > seenWindow) {
            val eldest = seenAudio.iterator()
            eldest.next(); eldest.remove()
        }
        return true
    }

    // =========================================================================
    // INBOUND
    // =========================================================================

    /**
     * Handle one inbound frame received from the link.
     *
     * Decodes ([BinaryCodec.decode]) and dispatches by wire type. A malformed frame is
     * dropped observably and never throws past this boundary (AC-27, GUARDS Observability).
     */
    fun onInbound(frame: ByteArray) {
        val message =
            try {
                BinaryCodec.decode(frame)
            } catch (e: SerializationException) {
                onDrop(DropEvent(DropReason.MALFORMED, e.message ?: "decode failed"))
                return
            }
        // Exhaustive dispatch over the four wire types — every type is handled (audio verify,
        // announcement apply, ack observable-drop, pairing gate); none is silently swallowed
        // (GUARDS Observability). The trailing `else` exists only because the FROZEN
        // [BinaryCodec.decode] is typed `Any` (no sealed supertype) — a successful decode is
        // always one of the four; the branch is defensively reported, never silent.
        when (message) {
            is AudioPacket -> onInboundAudio(message)
            is RoutingAnnouncement -> onInboundAnnouncement(message)
            is AckPacket -> onInboundAck(message)
            is PairingPacket -> onInboundPairing(message)
            else -> onDrop(DropEvent(DropReason.MALFORMED, "unknown decoded type: ${message::class.simpleName}"))
        }
    }

    /**
     * Inbound routing announcement (AC-5/AC-6, AC-36): apply it through the **real packet
     * path** so received announcements install/refresh routes ([RoutingEngine.applyAnnouncement]),
     * not just the engine exercised in isolation.
     *
     * The announcement is **UNSIGNED, fully untrusted input** in v1. MeshNode adds **no**
     * bypass and does **not** weaken any check: every trust decision (negative-cost /
     * over-size / duplicate-dest drops, loop safety) lives in [RoutingEngine] and is relied
     * on as-is. Periodic *emission* of this node's own announcement, plus expiry /
     * `removeRoutesVia`, is the owning service's responsibility (driven via [onAnnounce]).
     */
    private fun onInboundAnnouncement(announcement: RoutingAnnouncement) {
        routingEngine.applyAnnouncement(announcement)
    }

    /**
     * Inbound ack (AC-39): emitting/consuming acks is out of v1 scope, so an inbound
     * [AckPacket] is dropped — **observably** ([DropReason.UNSUPPORTED_ACK] via [onDrop]),
     * never silently swallowed.
     */
    private fun onInboundAck(packet: AckPacket) {
        onDrop(DropEvent(DropReason.UNSUPPORTED_ACK, "ackFrom=${packet.senderId} packetId=${packet.packetId}"))
    }

    /**
     * Inbound audio: **verify the signature before any side effect** (AC-17/AC-18), then
     * apply the channel decision (AC-11..14) — play locally and/or relay one hop with TTL
     * decrement + forward-fail discard (AC-8/AC-10).
     */
    private fun onInboundAudio(packet: AudioPacket) {
        // (1) VERIFY-BEFORE-SIDE-EFFECT. Originator key is looked up by sourceId; relays
        //     never re-sign, so a relayed packet still verifies (canonical bytes omit ttl).
        val canonical = BinaryCodec.canonicalBytes(packet)
        if (!packetSigner.verify(packet.sourceId, canonical, packet.signature)) {
            onDrop(DropEvent(DropReason.BAD_SIGNATURE, "sourceId=${packet.sourceId}"))
            return
        }

        // (2) REPLAY / LOOP GUARD. The id is inside the signed region, so this is authenticated.
        //     A replayed capture or a packet that looped back is dropped before play/relay.
        if (!firstSeenAudio(packet.sourceId, packet.packetId)) {
            onDrop(DropEvent(DropReason.REPLAY, "sourceId=${packet.sourceId} packetId=${packet.packetId}"))
            return
        }

        // (3) Channel decision (privacy-critical): who plays, who relays.
        when (playRelayDecider.decide(packet, selfId)) {
            PlayRelayDecision.Play -> play(packet)
            PlayRelayDecision.Relay -> relay(packet)
            PlayRelayDecision.PlayAndRelay -> {
                play(packet)
                relay(packet)
            }
            PlayRelayDecision.Drop ->
                onDrop(DropEvent(DropReason.CHANNEL_DROP, "channelId=${packet.channelId}"))
        }
    }

    /** Decode + play one audio frame through the pipeline's play gate (already approved). */
    private fun play(packet: AudioPacket) {
        // The channel decision already approved playback; the pipeline gate passes through.
        audioPipeline.receiveAndPlay(packet.payload, decision = true)
    }

    /**
     * Relay one hop: [RoutingEngine.relay] decrements TTL (drop at exhaustion) and resolves
     * the next-hop (forward-fail discard if none). On [RelayDecision.Forward] the
     * TTL-decremented packet is re-encoded and sent; the signature passes through unchanged.
     *
     * Note: [arrivalLink] is passed as `null` explicitly here because MeshNode's inbound path
     * does not track which link the frame arrived on (the wiring seam is frame-only). The
     * [RoutingEngine] default (`null`) means no split-horizon suppression is applied.
     */
    private fun relay(packet: AudioPacket) {
        when (val decision = routingEngine.relay(packet, arrivalLink = null)) {
            is RelayDecision.Forward ->
                link.send(decision.nextHop, BinaryCodec.encode(decision.packet))
            is RelayDecision.Drop ->
                onDrop(DropEvent(DropReason.RELAY_DROP, decision.reason.name))
        }
    }

    /**
     * Inbound pairing — the impersonation-critical install gate (AC-28/29/31/38).
     *
     * The full gate (**bonded AND `deviceId == H(publicKey)` AND P-256**) is owned by the
     * `security` authority [IdentityBoundPairingAuthority]; MeshNode no longer composes the
     * `DeviceIdAuthenticator` + `AuthenticatedPairingManager` predicate inline. It routes the
     * packet through [IdentityBoundPairingAuthority.handlePairing] — which runs the id-binding
     * check **first and unconditionally**, then the bond-gated atomic install — and maps the
     * authority's typed [IdentityBoundPairingAuthority.Result] 1:1 onto its own [PairingOutcome].
     *
     * Authenticate-before-install ordering is preserved end to end (it lives inside the
     * authority); every verdict is surfaced via [onPairingResult] (no swallowed pairing).
     */
    private fun onInboundPairing(packet: PairingPacket) {
        val outcome =
            when (val result = pairingAuthority.handlePairing(packet)) {
                is IdentityBoundPairingAuthority.Result.Installed ->
                    PairingOutcome.Installed(result.deviceId)
                is IdentityBoundPairingAuthority.Result.RejectedIdMismatch ->
                    PairingOutcome.RejectedIdMismatch(result.deviceId)
                is IdentityBoundPairingAuthority.Result.RejectedNotBonded ->
                    PairingOutcome.RejectedNotBonded(result.deviceId)
                is IdentityBoundPairingAuthority.Result.RejectedInvalidKey ->
                    PairingOutcome.RejectedInvalidKey(result.deviceId)
            }
        emitPairing(outcome)
    }

    private fun emitPairing(outcome: PairingOutcome) = onPairingResult(outcome)

    // =========================================================================
    // OUTBOUND
    // =========================================================================

    /**
     * Capture one audio frame and emit a signed, routed [AudioPacket] (AC-17).
     *
     * `capture → codec encode → build AudioPacket → sign over canonicalBytes → encode →
     * route next-hop → link.send`. Returns `false` (no send) when capture yields no frame
     * (a dropout during reconnect — AC-22; the pipeline returns `null`, non-fatal).
     *
     * When [destinationId] is [BROADCAST_DEVICE_ID] the packet is flooded to every peer in
     * [connectedPeers] (excluding [selfId]) — the packet is encoded once and sent to each
     * peer directly. When [destinationId] is any other value, the existing unicast next-hop
     * routing path is used ([routingTable.nextHop]; forward-fail discard if none).
     *
     * @param destinationId the intended recipient (private), the channel's address, or
     *   [BROADCAST_DEVICE_ID] for a group flood.
     * @param channelId the channel to send on.
     * @param ttl initial hop budget for the packet.
     * @param connectedPeers the currently-connected neighbours to flood to when
     *   [destinationId] is [BROADCAST_DEVICE_ID]. Ignored for unicast destinations.
     * @return `true` iff a frame was captured, signed, and handed to the link for at
     *   least one recipient; `false` on capture dropout or no recipients/next-hop.
     */
    fun captureAndSend(
        destinationId: DeviceId,
        channelId: ChannelId,
        ttl: Int,
        connectedPeers: Collection<DeviceId> = emptyList(),
    ): Boolean {
        val payload = audioPipeline.captureAndEncode() ?: return false // dropout: no frame this tick

        // Build the packet with a placeholder signature, sign over its canonical bytes
        // (which exclude the signature and the mutable ttl), then attach the signature.
        // The packetId is generated by [nextPacketId] so it is covered by the signature
        // and authenticated by receivers' replay guard (CRIT #1/#3 fix).
        val unsigned = AudioPacket(
            sourceId = selfId,
            destinationId = destinationId,
            channelId = channelId,
            packetId = nextPacketId(),
            payload = payload,
            signature = EMPTY_SIGNATURE,
            ttl = ttl,
        )
        val signature = packetSigner.sign(BinaryCodec.canonicalBytes(unsigned))
        val signed = unsigned.copy(signature = signature)

        return if (destinationId == BROADCAST_DEVICE_ID) {
            // Broadcast flood: encode once, send to every connected peer except self.
            val frame = BinaryCodec.encode(signed)
            var sent = false
            for (peer in connectedPeers) {
                if (peer == selfId) continue
                link.send(peer, frame)
                sent = true
            }
            sent
        } else {
            // Unicast: route to the next hop toward the destination; forward-fail discard if none.
            val nextHop = routingTable.nextHop(destinationId) ?: return false
            link.send(nextHop, BinaryCodec.encode(signed))
            true
        }
    }

    /**
     * Periodic-announcement emission hook (AC-5, AC-36) — driven by the owning service (T14)
     * on its lifecycle-scoped tick; MeshNode owns no timer itself.
     *
     * Builds this node's current [RoutingAnnouncement] from the supplied directly-connected
     * [connectedPeers] ([RoutingEngine.buildAnnouncement]) and sends the encoded frame to
     * each of those neighbours via [link]. This is the *emission* counterpart to the inbound
     * *apply* in [onInboundAnnouncement]; together they populate routes over the real packet
     * path. Expiry / `removeRoutesVia`-on-disconnect remain the service's responsibility (they
     * mutate routing state directly, not via the link); this hook only emits.
     *
     * @param connectedPeers the directly-connected neighbours to announce to (and over).
     */
    fun announce(connectedPeers: Collection<DeviceId>) {
        val announcement = routingEngine.buildAnnouncement(connectedPeers)
        val frame = BinaryCodec.encode(announcement)
        for (peer in connectedPeers) {
            if (peer == selfId) continue
            link.send(peer, frame)
        }
    }

    companion object {
        /** Placeholder signature used while computing canonical bytes (canonical excludes it). */
        val EMPTY_SIGNATURE = ByteArray(0)

        /** Default number of (sourceId, packetId) keys retained by the replay/loop guard. */
        const val DEFAULT_SEEN_WINDOW = 2048

        /**
         * Sentinel [DeviceId] for a broadcast capture: when [captureAndSend] is called with
         * this destination, the signed packet is flooded to every currently-connected peer
         * (excluding [selfId]) instead of being routed to a single next-hop. The sentinel is
         * placed in the packet's `destinationId` field so receivers can identify it as a
         * channel-addressed group packet.
         *
         * Collision probability: a real DeviceId (= first 8 bytes of SHA-256(publicKey)) could
         * equal this sentinel with probability ~2^-64. This is non-exploitable — an attacker
         * grinding their own key to match Long.MIN_VALUE would only self-broadcast their own
         * traffic; no additional privilege is gained.
         */
        const val BROADCAST_DEVICE_ID: DeviceId = Long.MIN_VALUE
    }
}
