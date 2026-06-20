package com.rajmaharjan.routing

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.Neighbour
import com.rajmaharjan.serialization.RoutingAnnouncement

/**
 * Source of per-link cost for a directly-reachable neighbour, derived from RSSI.
 *
 * Implemented by the `connection` layer in T7 (it owns live RSSI state). The routing
 * layer only depends on this **interface** so it stays pure-Kotlin and unit-testable —
 * tests supply a trivial in-memory implementation.
 *
 * Lower cost means a better link. A neighbour with no current RSSI reading should
 * report some finite high cost rather than throw (link present but weak/unknown).
 */
fun interface RssiCostSource {
    /** Cost to reach the directly-connected [neighbourId] (lower is better). */
    fun cost(neighbourId: DeviceId): Int
}

/**
 * Outcome of attempting to relay an [AudioPacket] one hop ([RoutingEngine.relay]).
 *
 * Sealed so callers must handle every case via an exhaustive `when` (kotlin.md:
 * sealed result types). The relay path is intentionally **side-effect free** here:
 * the engine decides *what* to do; the caller (wiring) performs the actual send.
 */
sealed interface RelayDecision {
    /**
     * Forward [packet] (already TTL-decremented) to [nextHop].
     * @property packet the packet to send, with `ttl` reduced by one.
     * @property nextHop the directly-reachable neighbour to send it to.
     */
    data class Forward(val packet: AudioPacket, val nextHop: DeviceId) : RelayDecision

    /**
     * Do not forward — drop the packet. [reason] explains why (TTL exhausted or no
     * route). Dropping is terminal: the packet is **never re-queued and never looped**
     * (AC-8, AC-10, GUARDS Idempotency).
     */
    data class Drop(val reason: DropReason) : RelayDecision
}

/** Why a packet was dropped during relay. */
enum class DropReason {
    /** TTL reached 0 — the packet has travelled its maximum number of hops (AC-8). */
    TTL_EXPIRED,

    /** No route / next-hop to the destination — forward-fail discard (AC-10). */
    NO_ROUTE,

    /** Split-horizon drop: own-sourced packet or next-hop equals arrival link. */
    SPLIT_HORIZON,
}

/**
 * Distance-vector routing engine (T4): announcement build/apply, next-hop relay with
 * TTL handling, and forward-fail discard. Pure-Kotlin — no Android imports.
 *
 * It owns a [RoutingTable] and an injected [RssiCostSource]. All correctness-critical
 * routing invariants live here:
 *
 * - **TTL** is decremented on every relay hop and a packet whose ttl reaches `0` is
 *   **dropped, never forwarded** (AC-8). ttl never goes negative — a packet that
 *   arrives already at `ttl <= 0` is dropped outright.
 * - **No routing loops / idempotent apply**: announcements are applied through the
 *   table's single-entry-per-destination [RoutingTable.upsert]; re-applying the same
 *   announcement is a no-op on the route set (only refreshes timestamps).
 * - **Forward-fail discard**: if no next-hop exists for the destination, the packet is
 *   dropped silently — never re-queued, never re-broadcast (AC-10).
 * - **Expiry** is delegated to the injected-[Clock] [RoutingTable] (AC-9).
 *
 * ### Hardening (security review — UNSIGNED announcements are fully untrusted in v1)
 * - **Negative-cost drop**: a neighbour advertising a negative cost, or a negative link
 *   cost from the [costSource], is rejected before relaxation — a negative cost would
 *   beat every honest route (lower-is-better) and install a blackhole/loop. Total cost
 *   is held in `[0, Int.MAX_VALUE]`; positive overflow saturates to `Int.MAX_VALUE`
 *   and the result is never negative.
 * - **Over-size drop**: an announcement carrying more than
 *   [MAX_NEIGHBOURS_PER_ANNOUNCEMENT] neighbours is rejected wholesale (DoS — the wire
 *   codec allows up to 65535). The table also caps total destinations
 *   ([RoutingTable.MAX_ROUTES]).
 * - **Duplicate-dest canonicalisation**: duplicate entries for one destination in a
 *   single announcement are collapsed to their MINIMUM valid cost before upsert, so an
 *   attacker cannot use entry ordering to overwrite a cheaper same-hop route.
 *
 * ### Thread-safety
 * This class is **not** thread-safe by itself (matching [RoutingTable]); the owning
 * service/wiring must serialise all calls. In particular [sequenceNumber] is mutable
 * shared state mutated by [buildAnnouncement], and the underlying [RoutingTable] is
 * mutated by [applyAnnouncement] / [pruneExpiredRoutes] — none of these are guarded.
 *
 * @param selfId this device's id; excluded from its own announcements / route installs.
 * @param table the routing table (carries the injected clock + expiry window).
 * @param costSource RSSI-derived link cost for directly-connected neighbours.
 */
class RoutingEngine(
    private val selfId: DeviceId,
    private val table: RoutingTable,
    private val costSource: RssiCostSource,
) {
    /** Mutable shared state — see the class-level thread-safety contract. */
    private var sequenceNumber: Int = 0

    /** Announcements dropped wholesale for exceeding [MAX_NEIGHBOURS_PER_ANNOUNCEMENT]. */
    private var droppedOversizeAnnouncements: Long = 0L

    /**
     * Last-seen sequence number per sender. Used to reject stale/replayed announcements.
     * A sender's first announcement is always accepted (no prior history). Subsequent
     * announcements must carry a strictly-newer sequence number (wrap-aware comparison
     * via [isSeqNewer]).
     */
    private val lastSeenSeq = HashMap<DeviceId, Int>()

    /**
     * Build this device's periodic [RoutingAnnouncement] from its current directly-
     * connected [neighbours] (AC-5), pricing each link via the injected [costSource].
     *
     * A fresh monotonically-increasing [sequenceNumber] is assigned per call so
     * receivers can order/refresh announcements. `selfId` is filtered out (a device
     * never advertises a route to itself).
     */
    fun buildAnnouncement(neighbours: Collection<DeviceId>): RoutingAnnouncement {
        val entries = neighbours
            .asSequence()
            .filter { it != selfId }
            .distinct()
            .map { Neighbour(neighbourId = it, cost = costSource.cost(it)) }
            .toList()
        return RoutingAnnouncement.of(
            senderId = selfId,
            sequenceNumber = nextSequence(),
            neighbours = entries,
        )
    }

    /**
     * Apply a received [RoutingAnnouncement] to install/update routes (AC-6).
     *
     * For each advertised neighbour `n`, the sender becomes the **next-hop** toward
     * `n` and the cost is the link cost to the sender plus the advertised cost to `n`
     * (standard distance-vector relaxation). The sender itself is installed as a
     * directly-reachable destination via the link cost to the sender.
     *
     * Self and the sender-as-self are skipped. Because installs go through
     * [RoutingTable.upsert] (one entry per destination, keep-better/refresh-same-hop),
     * **applying the same announcement twice is idempotent** on the route set.
     *
     * Hardening (UNSIGNED v1 — fully untrusted input):
     * - dropped wholesale if it carries more than [MAX_NEIGHBOURS_PER_ANNOUNCEMENT];
     * - dropped if the **link cost to the sender** is negative (a bad direct link can
     *   never be trusted to relax any route);
     * - each advertised neighbour with a **negative cost** is skipped;
     * - duplicate destinations are collapsed to their MINIMUM cost before upsert;
     * - total cost saturates into `[0, Int.MAX_VALUE]` (never negative).
     *
     * @return the destinations whose routes were installed/refreshed by this call;
     *   empty when the announcement is dropped.
     */
    fun applyAnnouncement(announcement: RoutingAnnouncement): Set<DeviceId> {
        val sender = announcement.senderId
        if (sender == selfId) return emptySet()

        // Sequence number: reject stale-or-replayed announcements (lower or equal seq from same sender).
        // Handle wrap: Int.MAX_VALUE -> 0 is a valid wrap; isSeqNewer uses half-window comparison.
        val lastSeq = lastSeenSeq[sender]
        if (lastSeq != null && !isSeqNewer(lastSeq, announcement.sequenceNumber)) {
            return emptySet()
        }
        lastSeenSeq[sender] = announcement.sequenceNumber

        // DoS guard: refuse an over-size announcement outright (codec allows 65535).
        if (announcement.neighbours.size > MAX_NEIGHBOURS_PER_ANNOUNCEMENT) {
            droppedOversizeAnnouncements++
            return emptySet()
        }

        // A negative direct-link cost is untrusted noise — drop the whole announcement
        // rather than install a sub-zero, "unbeatable" route to the sender.
        val costToSender = costSource.cost(sender)
        if (costToSender < 0) return emptySet()

        val touched = LinkedHashSet<DeviceId>()

        // The sender is itself a directly-reachable destination via the direct link.
        if (table.upsert(destination = sender, nextHop = sender, cost = costToSender)) {
            touched.add(sender)
        }

        // Canonicalise: collapse duplicate destinations to the MINIMUM valid advertised
        // cost so attacker-controlled entry ordering cannot overwrite a cheaper route.
        // Negative advertised costs are dropped here, before any relaxation.
        val minCostByDest = LinkedHashMap<DeviceId, Int>()
        for (neighbour in announcement.neighbours) {
            val dest = neighbour.neighbourId
            // Never install a route to ourselves or back to the sender (loop safety).
            if (dest == selfId || dest == sender) continue
            if (neighbour.cost < 0) continue // reject negative advertised cost
            val current = minCostByDest[dest]
            if (current == null || neighbour.cost < current) {
                minCostByDest[dest] = neighbour.cost
            }
        }

        for ((dest, advertisedCost) in minCostByDest) {
            val totalCost = saturatingAdd(costToSender, advertisedCost)
            if (table.upsert(destination = dest, nextHop = sender, cost = totalCost)) {
                touched.add(dest)
            }
        }
        return touched
    }

    /**
     * Decide how to relay [packet] one hop toward its `destinationId` (AC-7, AC-8, AC-10).
     *
     * Order of checks (all terminal, no re-queue):
     * 0. **Split-horizon (own-source)** — if `packet.sourceId == selfId` the packet
     *    originated here; we are not a relay target for our own traffic.
     *    [RelayDecision.Drop] with [DropReason.SPLIT_HORIZON].
     * 1. **TTL guard** — if `ttl <= 1`, forwarding would produce `ttl <= 0`, so the
     *    packet is at the end of its life: [RelayDecision.Drop] with [DropReason.TTL_EXPIRED].
     *    (A packet arriving with `ttl <= 0` is likewise dropped.) ttl never goes negative.
     * 2. **Route guard** — look up the next-hop; if none exists, **forward-fail discard**
     *    via [DropReason.NO_ROUTE]. Never re-queued, never looped.
     * 3. **Split-horizon (loop-back)** — if [arrivalLink] is non-null and equals the
     *    resolved next-hop, forwarding would send the packet back on the link it arrived
     *    from: [RelayDecision.Drop] with [DropReason.SPLIT_HORIZON].
     * 4. Otherwise return [RelayDecision.Forward] with a `copy(ttl = ttl - 1)` packet
     *    (shares payload/signature arrays per the FROZEN read-only ByteArray contract)
     *    addressed to the resolved next-hop.
     *
     * This method has no side effects: it only computes the decision.
     *
     * @param arrivalLink the [DeviceId] of the link the packet was received on, or `null`
     *   if the caller has no arrival-link information (default). When non-null, a resolved
     *   next-hop equal to [arrivalLink] triggers a split-horizon drop.
     */
    fun relay(packet: AudioPacket, arrivalLink: DeviceId? = null): RelayDecision {
        // (0) Split-horizon: drop own-sourced packets (we are the source, not a relay target).
        if (packet.sourceId == selfId) {
            return RelayDecision.Drop(DropReason.SPLIT_HORIZON)
        }
        // (1) TTL: a packet with ttl <= 1 cannot survive another hop -> drop, never forward.
        if (packet.ttl <= 1) {
            return RelayDecision.Drop(DropReason.TTL_EXPIRED)
        }
        // (2) Next-hop lookup; missing -> forward-fail discard.
        val nextHop = table.nextHop(packet.destinationId)
            ?: return RelayDecision.Drop(DropReason.NO_ROUTE)
        // (3) Split-horizon: drop if next-hop == arrival link (would loop back).
        if (arrivalLink != null && nextHop == arrivalLink) {
            return RelayDecision.Drop(DropReason.SPLIT_HORIZON)
        }
        // (4) Decrement TTL exactly once and forward.
        return RelayDecision.Forward(packet.copy(ttl = packet.ttl - 1), nextHop)
    }

    /** Expose the table's expiry sweep (AC-9). @return destinations that expired. */
    fun pruneExpiredRoutes(): Set<DeviceId> = table.pruneExpired()

    /**
     * Purge every route whose next-hop is the now-gone [peer] (delegates to
     * [RoutingTable.removeRoutesVia]). The wiring MUST call this on neighbour
     * disconnect/expiry so traffic never forwards into a black hole via a dead peer.
     *
     * @return the destinations whose routes were removed.
     */
    fun removeRoutesVia(peer: DeviceId): Set<DeviceId> = table.removeRoutesVia(peer)

    /** Count of announcements dropped for exceeding [MAX_NEIGHBOURS_PER_ANNOUNCEMENT]. */
    fun droppedOversizeAnnouncementCount(): Long = droppedOversizeAnnouncements

    private fun nextSequence(): Int {
        val current = sequenceNumber
        sequenceNumber = if (sequenceNumber == Int.MAX_VALUE) 0 else sequenceNumber + 1
        return current
    }

    /**
     * Returns true if [newSeq] is strictly newer than [lastSeq], handling wrap-around.
     *
     * The sequence space is `[0, Int.MAX_VALUE]` (2^31 values); [nextSequence] wraps
     * `Int.MAX_VALUE → 0`. Forward distance is computed modulo 2^31: if the modular
     * distance from [lastSeq] to [newSeq] (going forward) is in `(0, 2^30)`, [newSeq]
     * is newer. A distance of 0 means equal (same seq); a distance >= 2^30 is treated
     * as backward (stale/replayed).
     */
    private fun isSeqNewer(lastSeq: Int, newSeq: Int): Boolean {
        if (newSeq == lastSeq) return false
        val space = Int.MAX_VALUE.toLong() + 1L  // 2^31: size of our sequence space
        // Forward distance from lastSeq to newSeq in [0, Int.MAX_VALUE] modular space.
        val forwardDist = (newSeq.toLong() - lastSeq.toLong() + space) % space
        // newSeq is newer iff forward distance is positive but less than half the space.
        return forwardDist in 1L until (space / 2)
    }

    /**
     * Add two **non-negative** costs, saturating positive overflow to [Int.MAX_VALUE].
     * Both operands are guaranteed `>= 0` by the negative-cost drops in
     * [applyAnnouncement], so the result stays in `[0, Int.MAX_VALUE]` and can never be
     * negative (no [Int.MIN_VALUE] wrap-around path exists).
     */
    private fun saturatingAdd(a: Int, b: Int): Int {
        val sum = a.toLong() + b.toLong()
        return if (sum > Int.MAX_VALUE) Int.MAX_VALUE else sum.toInt()
    }

    companion object {
        /**
         * Maximum neighbours accepted in a single received announcement. The binary
         * codec permits up to 65535; a real single-hop rider/walkie mesh has at most a
         * few dozen direct neighbours, so 64 is a generous mesh-realistic cap that
         * still blocks a flood of fake destinations (DoS). Over-size announcements are
         * dropped wholesale.
         */
        const val MAX_NEIGHBOURS_PER_ANNOUNCEMENT: Int = 64
    }
}
