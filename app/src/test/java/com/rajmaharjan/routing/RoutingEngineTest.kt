package com.rajmaharjan.routing

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.Neighbour
import com.rajmaharjan.serialization.RoutingAnnouncement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [RoutingEngine] (T4) — announcement build/apply, three-node
 * forwarding, TTL decrement/drop, and forward-fail discard. Pure JVM.
 *
 * Covers AC-5 (announcement build + neighbour update), AC-6 (route install),
 * AC-7 (3-node A->B->C forward), AC-8 (TTL decrement + drop at 0),
 * AC-10 (forward-fail discard, no loop), and idempotency of apply.
 */
class RoutingEngineTest {

    private class MutableClock(var t: Long = 0L) : Clock {
        override fun nowMillis(): Long = t
    }

    /** In-memory [RssiCostSource]: fixed per-neighbour cost, default 1 for any link. */
    private class FakeCostSource(
        private val costs: Map<DeviceId, Int> = emptyMap(),
        private val default: Int = 1,
    ) : RssiCostSource {
        override fun cost(neighbourId: DeviceId): Int = costs[neighbourId] ?: default
    }

    private fun engine(
        selfId: DeviceId,
        costSource: RssiCostSource = FakeCostSource(),
        clock: Clock = MutableClock(),
        expiry: Long = 30_000L,
    ): RoutingEngine = RoutingEngine(selfId, RoutingTable(clock, expiry), costSource)

    private fun audio(dest: DeviceId, ttl: Int, source: DeviceId = 1L): AudioPacket =
        AudioPacket(
            sourceId = source,
            destinationId = dest,
            channelId = 0,
            packetId = 0L,
            payload = byteArrayOf(1, 2, 3),
            signature = byteArrayOf(9),
            ttl = ttl,
        )

    // ---- AC-5: periodic announcement build + neighbour update ----

    @Test
    fun ac5_buildsAnnouncementFromNeighboursWithCosts() {
        val eng = engine(
            selfId = 1L,
            costSource = FakeCostSource(mapOf(2L to 5, 3L to 8)),
        )

        val ann = eng.buildAnnouncement(listOf(2L, 3L))

        assertEquals(1L, ann.senderId)
        assertEquals(2, ann.neighbourCount)
        assertTrue(ann.neighbours.contains(Neighbour(2L, 5)))
        assertTrue(ann.neighbours.contains(Neighbour(3L, 8)))
    }

    @Test
    fun ac5_announcementExcludesSelf_andSequenceIncrements() {
        val eng = engine(selfId = 1L)

        val first = eng.buildAnnouncement(listOf(1L, 2L)) // self filtered out
        val second = eng.buildAnnouncement(listOf(2L))

        assertEquals(listOf(Neighbour(2L, 1)), first.neighbours)
        assertTrue("sequence must advance", second.sequenceNumber > first.sequenceNumber)
    }

    // ---- AC-6: apply announcement installs routes with next-hop + cost ----

    @Test
    fun ac6_applyAnnouncementInstallsRoutesViaSender() {
        // B (self=2) hears C (sender=3) advertise neighbour D(4) at cost 1.
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        val ann = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 0, neighbours = listOf(Neighbour(4L, 1)))
        val touched = eng.applyAnnouncement(ann)

        // Direct route to the sender C, plus a route to D via C.
        assertTrue(touched.containsAll(setOf(3L, 4L)))
        assertEquals(3L, table.nextHop(3L)) // C reachable directly
        assertEquals(3L, table.nextHop(4L)) // D reachable via C
        assertEquals(1, table.route(3L)?.cost)
        assertEquals(2, table.route(4L)?.cost) // costToSender(1) + advertised(1)
    }

    @Test
    fun applyAnnouncement_fromSelf_isNoOp() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource())
        val ann = RoutingAnnouncement.of(senderId = 2L, sequenceNumber = 0, neighbours = listOf(Neighbour(4L, 1)))
        assertTrue(eng.applyAnnouncement(ann).isEmpty())
        assertEquals(0, table.size())
    }

    // ---- Idempotency: applying the same announcement twice leaves table unchanged ----

    @Test
    fun idempotency_applySameAnnouncementTwice_tableUnchanged() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))
        val ann = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 0, neighbours = listOf(Neighbour(4L, 1)))

        eng.applyAnnouncement(ann)
        val before = table.snapshot().sortedBy { it.destination }
            .map { Triple(it.destination, it.nextHop, it.cost) }

        eng.applyAnnouncement(ann) // duplicate retransmission
        val after = table.snapshot().sortedBy { it.destination }
            .map { Triple(it.destination, it.nextHop, it.cost) }

        assertEquals("route set must be identical after duplicate apply", before, after)
        assertEquals(2, table.size())
    }

    // ---- AC-7: three-node A -> B -> C forwarding via next-hop lookup ----

    @Test
    fun ac7_threeNodeForwarding_A_via_B_to_C() {
        // Self is B(2). C(3) advertises itself; A->C packet should forward to next-hop C.
        // Build the more general A(1) -> B(2) -> C(3) chain:
        //  - B is self.
        //  - B hears C announce (C directly reachable).
        val table = RoutingTable(MutableClock(), 30_000L)
        val bEngine = RoutingEngine(selfId = 2L, table, FakeCostSource(default = 1))
        bEngine.applyAnnouncement(
            RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 0, neighbours = emptyList()),
        )

        // A packet originating at A(1) destined for C(3) arrives at B with ttl=5.
        val pkt = audio(dest = 3L, ttl = 5, source = 1L)
        val decision = bEngine.relay(pkt)

        assertTrue(decision is RelayDecision.Forward)
        decision as RelayDecision.Forward
        assertEquals("next hop toward C is C (direct neighbour of B)", 3L, decision.nextHop)
        assertEquals("ttl decremented exactly once", 4, decision.packet.ttl)
        assertEquals(1L, decision.packet.sourceId)
        assertEquals(3L, decision.packet.destinationId)
    }

    // ---- AC-8: TTL decrement + drop at 0 ----

    @Test
    fun ac8_ttlDecrementsOnRelay() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 3L, cost = 1)

        val decision = eng.relay(audio(dest = 3L, ttl = 3))
        assertTrue(decision is RelayDecision.Forward)
        assertEquals(2, (decision as RelayDecision.Forward).packet.ttl)
    }

    @Test
    fun ac8_ttlOne_dropsAndNeverForwards() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 3L, cost = 1) // route DOES exist

        // ttl=1 cannot survive another hop -> dropped, never forwarded (no negative ttl).
        val decision = eng.relay(audio(dest = 3L, ttl = 1))
        assertEquals(RelayDecision.Drop(DropReason.TTL_EXPIRED), decision)
    }

    @Test
    fun ac8_ttlZeroOrNegative_dropped() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 3L, cost = 1)

        assertEquals(RelayDecision.Drop(DropReason.TTL_EXPIRED), eng.relay(audio(dest = 3L, ttl = 0)))
        assertEquals(RelayDecision.Drop(DropReason.TTL_EXPIRED), eng.relay(audio(dest = 3L, ttl = -4)))
    }

    @Test
    fun ac8_ttlChecked_beforeRoute_whenBothFail() {
        // No route AND ttl exhausted: TTL guard wins, but either way it is a Drop.
        val eng = engine(selfId = 2L)
        val decision = eng.relay(audio(dest = 999L, ttl = 1))
        assertEquals(RelayDecision.Drop(DropReason.TTL_EXPIRED), decision)
    }

    // ---- AC-10: forward-fail discard, no loop ----

    @Test
    fun ac10_noRoute_dropsSilently_noRequeue() {
        val eng = engine(selfId = 2L) // empty table
        val decision = eng.relay(audio(dest = 42L, ttl = 5))
        assertEquals(RelayDecision.Drop(DropReason.NO_ROUTE), decision)
    }

    @Test
    fun ac10_nextHopGoneAfterExpiry_forwardFailDiscard() {
        val clock = MutableClock(t = 0L)
        val table = RoutingTable(clock, expiryWindowMillis = 1_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 3L, cost = 1)

        // Next hop ages out.
        clock.t = 2_000L
        eng.pruneExpiredRoutes()

        val decision = eng.relay(audio(dest = 3L, ttl = 5))
        assertEquals(RelayDecision.Drop(DropReason.NO_ROUTE), decision)
    }

    @Test
    fun ac10_relayIsPure_repeatedCallsDoNotMutateOrLoop() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 3L, cost = 1)

        val pkt = audio(dest = 3L, ttl = 4)
        val d1 = eng.relay(pkt)
        val d2 = eng.relay(pkt)
        // Same input -> same decision; original packet ttl untouched (no re-queue/loop state).
        assertEquals(d1, d2)
        assertEquals(4, pkt.ttl)
    }

    // ---- Hardening: negative advertised cost dropped ----

    @Test
    fun hardening_negativeAdvertisedCost_isDropped_noUnbeatableRoute() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        val ann = RoutingAnnouncement.of(
            senderId = 3L,
            sequenceNumber = 0,
            neighbours = listOf(Neighbour(4L, -1_000_000)),
        )
        val touched = eng.applyAnnouncement(ann)

        // Sender installed directly; the negative-cost destination 4 is NOT installed.
        assertTrue(touched.contains(3L))
        assertFalse(touched.contains(4L))
        assertNull(table.route(4L))
    }

    // ---- Hardening: negative link cost (to sender) drops the whole announcement ----

    @Test
    fun hardening_negativeLinkCostToSender_dropsWholeAnnouncement() {
        val table = RoutingTable(MutableClock(), 30_000L)
        // Direct link cost to sender 3 is negative.
        val eng = RoutingEngine(2L, table, FakeCostSource(mapOf(3L to -5), default = 1))

        val ann = RoutingAnnouncement.of(
            senderId = 3L,
            sequenceNumber = 0,
            neighbours = listOf(Neighbour(4L, 1)),
        )
        assertTrue(eng.applyAnnouncement(ann).isEmpty())
        assertEquals(0, table.size())
    }

    // ---- Hardening: positive overflow clamps to Int.MAX_VALUE, never negative ----

    @Test
    fun hardening_positiveOverflow_clampsToMaxValue_neverNegative() {
        val table = RoutingTable(MutableClock(), 30_000L)
        // Huge link cost to sender; advertised cost also large -> sum overflows Int.
        val eng = RoutingEngine(2L, table, FakeCostSource(mapOf(3L to Int.MAX_VALUE), default = 1))

        val ann = RoutingAnnouncement.of(
            senderId = 3L,
            sequenceNumber = 0,
            neighbours = listOf(Neighbour(4L, Int.MAX_VALUE)),
        )
        eng.applyAnnouncement(ann)

        val cost = table.route(4L)?.cost
        assertEquals(Int.MAX_VALUE, cost)
        assertTrue("cost must never be negative", (cost ?: -1) >= 0)
    }

    // ---- Hardening: over-limit announcement dropped wholesale ----

    @Test
    fun hardening_overSizeAnnouncement_isDropped() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        // One more than the cap, all distinct destinations.
        val tooMany = (1..(RoutingEngine.MAX_NEIGHBOURS_PER_ANNOUNCEMENT + 1))
            .map { Neighbour(it.toLong() + 1000L, 1) }
        val ann = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 0, neighbours = tooMany)

        assertTrue(eng.applyAnnouncement(ann).isEmpty())
        assertEquals(0, table.size())
        assertEquals(1L, eng.droppedOversizeAnnouncementCount())
    }

    @Test
    fun hardening_atLimitAnnouncement_isAccepted() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        val atLimit = (1..RoutingEngine.MAX_NEIGHBOURS_PER_ANNOUNCEMENT)
            .map { Neighbour(it.toLong() + 1000L, 1) }
        val ann = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 0, neighbours = atLimit)

        assertTrue(eng.applyAnnouncement(ann).isNotEmpty())
        assertEquals(0L, eng.droppedOversizeAnnouncementCount())
    }

    // ---- Hardening: duplicate destinations keep the MINIMUM cost regardless of order ----

    @Test
    fun hardening_duplicateDest_keepsMinimumCost_minThenMax() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        val ann = RoutingAnnouncement.of(
            senderId = 3L,
            sequenceNumber = 0,
            neighbours = listOf(Neighbour(4L, 1), Neighbour(4L, 999)),
        )
        eng.applyAnnouncement(ann)
        // costToSender(1) + min advertised(1) == 2.
        assertEquals(2, table.route(4L)?.cost)
    }

    @Test
    fun hardening_duplicateDest_keepsMinimumCost_maxThenMin() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        // Reverse order: worse cost first, then the cheap one. Result must be identical.
        val ann = RoutingAnnouncement.of(
            senderId = 3L,
            sequenceNumber = 0,
            neighbours = listOf(Neighbour(4L, 999), Neighbour(4L, 1)),
        )
        eng.applyAnnouncement(ann)
        assertEquals(2, table.route(4L)?.cost)
    }

    // ---- Hardening: engine delegates stale-next-hop purge ----

    @Test
    fun hardening_removeRoutesVia_purgesThroughGonePeer() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))
        // Sender 3 advertises 4 and 5 -> both via next-hop 3.
        eng.applyAnnouncement(
            RoutingAnnouncement.of(
                senderId = 3L,
                sequenceNumber = 0,
                neighbours = listOf(Neighbour(4L, 1), Neighbour(5L, 1)),
            ),
        )
        assertEquals(3, table.size())

        val removed = eng.removeRoutesVia(3L)
        assertEquals(setOf(3L, 4L, 5L), removed)
        assertEquals(0, table.size())
    }

    // ---- Fix 3: split-horizon — own-sourced and loop-back drops ----

    @Test
    fun splitHorizon_ownSourcedPacket_isDropped() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(selfId = 2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 3L, cost = 1)
        // packet.sourceId == selfId (2L) — should be dropped even with valid route and TTL
        val packet = audio(dest = 3L, ttl = 5, source = 2L)
        assertEquals(RelayDecision.Drop(DropReason.SPLIT_HORIZON), eng.relay(packet))
    }

    @Test
    fun splitHorizon_nextHopEqualsArrivalLink_isDropped() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(selfId = 2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 5L, cost = 1)
        val packet = audio(dest = 3L, ttl = 5, source = 1L)
        // arrivalLink == nextHop (5L) — would loop back on same link
        assertEquals(RelayDecision.Drop(DropReason.SPLIT_HORIZON), eng.relay(packet, arrivalLink = 5L))
    }

    @Test
    fun splitHorizon_differentArrivalLink_isForwarded() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(selfId = 2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 5L, cost = 1)
        val packet = audio(dest = 3L, ttl = 5, source = 1L)
        // arrivalLink != nextHop — forward normally
        val decision = eng.relay(packet, arrivalLink = 4L)
        assertTrue(decision is RelayDecision.Forward)
        assertEquals(5L, (decision as RelayDecision.Forward).nextHop)
    }

    @Test
    fun splitHorizon_noArrivalLink_forwardsNormally() {
        // backward compat: null arrivalLink (default) should not trigger split-horizon
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(selfId = 2L, table, FakeCostSource())
        table.upsert(destination = 3L, nextHop = 3L, cost = 1)
        val packet = audio(dest = 3L, ttl = 5, source = 1L)
        assertTrue(eng.relay(packet) is RelayDecision.Forward)
    }

    // ---- Fix 5: sequence number staleness rejection ----

    @Test
    fun seqNum_staleAnnouncementRejected() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        // seq=5 is accepted
        val ann1 = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 5, neighbours = listOf(Neighbour(4L, 1)))
        assertTrue(eng.applyAnnouncement(ann1).isNotEmpty())

        // seq=4 (older) is rejected
        val ann2 = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 4, neighbours = listOf(Neighbour(4L, 1)))
        assertTrue("stale seq must be rejected", eng.applyAnnouncement(ann2).isEmpty())
    }

    @Test
    fun seqNum_sameSeqRejected() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        val ann = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 7, neighbours = listOf(Neighbour(4L, 1)))
        eng.applyAnnouncement(ann)
        // same seq replay rejected
        assertTrue("same seq replay must be rejected", eng.applyAnnouncement(ann).isEmpty())
    }

    @Test
    fun seqNum_newerSeqAccepted() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        val ann1 = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 1, neighbours = listOf(Neighbour(4L, 1)))
        eng.applyAnnouncement(ann1)

        val ann2 = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 2, neighbours = listOf(Neighbour(4L, 1)))
        assertTrue("newer seq must be accepted", eng.applyAnnouncement(ann2).isNotEmpty())
    }

    @Test
    fun seqNum_wrapAroundAccepted() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        // last seen = Int.MAX_VALUE, new seq wraps to 0 — should be accepted
        val ann1 = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = Int.MAX_VALUE, neighbours = listOf(Neighbour(4L, 1)))
        eng.applyAnnouncement(ann1)

        val ann2 = RoutingAnnouncement.of(senderId = 3L, sequenceNumber = 0, neighbours = listOf(Neighbour(4L, 1)))
        assertTrue("seq wrap from MAX_VALUE to 0 must be accepted", eng.applyAnnouncement(ann2).isNotEmpty())
    }

    @Test
    fun seqNum_firstAnnouncementFromNewSender_alwaysAccepted() {
        val table = RoutingTable(MutableClock(), 30_000L)
        val eng = RoutingEngine(2L, table, FakeCostSource(default = 1))

        // Any seq from a new sender (no history) is always accepted
        val ann = RoutingAnnouncement.of(senderId = 9L, sequenceNumber = 999, neighbours = listOf(Neighbour(4L, 1)))
        assertTrue("first announcement from new sender must be accepted", eng.applyAnnouncement(ann).isNotEmpty())
    }
}
