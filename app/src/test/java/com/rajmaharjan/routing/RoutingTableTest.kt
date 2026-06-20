package com.rajmaharjan.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [RoutingTable] (T4) — install/update, next-hop lookup, idempotency,
 * and clock-driven expiry. Pure JVM, deterministic via the injected [MutableClock].
 *
 * Covers AC-6 (install with next-hop+cost), AC-9 (expiry on stale), and the
 * idempotency invariant (GUARDS Idempotency — routing retransmission).
 */
class RoutingTableTest {

    /** Hand-advanced fake [Clock] so expiry is fully deterministic in tests. */
    private class MutableClock(var t: Long = 0L) : Clock {
        override fun nowMillis(): Long = t
    }

    // ---- AC-6: install with next-hop + cost ----

    @Test
    fun ac6_installsRouteWithNextHopAndCost() {
        val table = RoutingTable(MutableClock(), expiryWindowMillis = 1_000L)

        assertTrue(table.upsert(destination = 3L, nextHop = 2L, cost = 7))

        val route = table.route(3L)
        assertEquals(3L, route?.destination)
        assertEquals(2L, route?.nextHop)
        assertEquals(7, route?.cost)
        assertEquals(2L, table.nextHop(3L))
    }

    @Test
    fun nextHop_unknownDestination_isNull() {
        val table = RoutingTable(MutableClock())
        assertNull(table.nextHop(99L))
        assertNull(table.route(99L))
    }

    @Test
    fun upsert_cheaperRoute_replaces_worseRoute_isIgnored() {
        val clock = MutableClock()
        val table = RoutingTable(clock)

        assertTrue(table.upsert(destination = 5L, nextHop = 2L, cost = 10))
        // Cheaper via a different hop -> accepted.
        assertTrue(table.upsert(destination = 5L, nextHop = 3L, cost = 4))
        assertEquals(3L, table.nextHop(5L))
        assertEquals(4, table.route(5L)?.cost)
        // Strictly worse via yet another hop -> ignored (keep the better one).
        assertFalse(table.upsert(destination = 5L, nextHop = 7L, cost = 100))
        assertEquals(3L, table.nextHop(5L))
        assertEquals(4, table.route(5L)?.cost)
    }

    @Test
    fun upsert_sameNextHop_refreshesEvenIfCostChanges() {
        val table = RoutingTable(MutableClock())
        table.upsert(destination = 5L, nextHop = 2L, cost = 4)
        // Same upstream re-advertises a higher cost -> still accepted (authoritative).
        assertTrue(table.upsert(destination = 5L, nextHop = 2L, cost = 9))
        assertEquals(9, table.route(5L)?.cost)
    }

    // ---- Idempotency: applying the same route twice leaves the table unchanged ----

    @Test
    fun idempotency_duplicateUpsert_onlyRefreshesTimestamp_noDuplication() {
        val clock = MutableClock(t = 100L)
        val table = RoutingTable(clock)

        table.upsert(destination = 4L, nextHop = 2L, cost = 6)
        val first = table.route(4L)
        assertEquals(1, table.size())

        clock.t = 250L
        table.upsert(destination = 4L, nextHop = 2L, cost = 6) // identical re-application

        val second = table.route(4L)
        assertEquals("still exactly one entry per destination", 1, table.size())
        assertEquals(first?.destination, second?.destination)
        assertEquals(first?.nextHop, second?.nextHop)
        assertEquals(first?.cost, second?.cost)
        // Only the timestamp moves forward on refresh.
        assertEquals(100L, first?.updatedAtMillis)
        assertEquals(250L, second?.updatedAtMillis)
    }

    // ---- AC-9: route expiry on stale ----

    @Test
    fun ac9_staleRouteExpiresAfterWindow() {
        val clock = MutableClock(t = 0L)
        val table = RoutingTable(clock, expiryWindowMillis = 1_000L)

        table.upsert(destination = 3L, nextHop = 2L, cost = 1)
        assertEquals(2L, table.nextHop(3L))

        // Within window: not expired.
        clock.t = 999L
        assertTrue(table.pruneExpired().isEmpty())
        assertEquals(2L, table.nextHop(3L))

        // At/after window with no refresh: expired and removed.
        clock.t = 1_000L
        val expired = table.pruneExpired()
        assertEquals(setOf(3L), expired)
        assertNull(table.nextHop(3L))
        assertEquals(0, table.size())
    }

    @Test
    fun ac9_refreshResetsExpiryWindow() {
        val clock = MutableClock(t = 0L)
        val table = RoutingTable(clock, expiryWindowMillis = 1_000L)

        table.upsert(destination = 3L, nextHop = 2L, cost = 1)
        clock.t = 900L
        table.upsert(destination = 3L, nextHop = 2L, cost = 1) // refresh

        clock.t = 1_500L // 600ms since last refresh -> still fresh
        assertTrue(table.pruneExpired().isEmpty())
        assertEquals(2L, table.nextHop(3L))
    }

    @Test
    fun pruneExpired_onlyRemovesStaleEntries() {
        val clock = MutableClock(t = 0L)
        val table = RoutingTable(clock, expiryWindowMillis = 1_000L)

        table.upsert(destination = 3L, nextHop = 2L, cost = 1) // t=0
        clock.t = 800L
        table.upsert(destination = 4L, nextHop = 2L, cost = 1) // t=800

        clock.t = 1_000L // dest 3 stale (1000ms), dest 4 fresh (200ms)
        assertEquals(setOf(3L), table.pruneExpired())
        assertNull(table.nextHop(3L))
        assertEquals(2L, table.nextHop(4L))
    }

    @Test
    fun constructor_rejectsNonPositiveExpiryWindow() {
        try {
            RoutingTable(MutableClock(), expiryWindowMillis = 0L)
            throw AssertionError("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // ok
        }
    }

    // ---- Hardening: negative cost rejected at the table boundary ----

    @Test
    fun upsert_negativeCost_isRejected() {
        val table = RoutingTable(MutableClock())
        try {
            table.upsert(destination = 3L, nextHop = 2L, cost = -1)
            throw AssertionError("expected IllegalArgumentException for negative cost")
        } catch (expected: IllegalArgumentException) {
            // ok
        }
        assertNull(table.route(3L))
    }

    // ---- Hardening: table cap prevents unbounded growth, still updates existing ----

    @Test
    fun upsert_tableCap_blocksNewDestinations_butStillUpdatesExisting() {
        val table = RoutingTable(MutableClock())

        // Fill the table to MAX_ROUTES distinct destinations.
        for (d in 1..RoutingTable.MAX_ROUTES) {
            assertTrue(table.upsert(destination = d.toLong(), nextHop = 999L, cost = 5))
        }
        assertEquals(RoutingTable.MAX_ROUTES, table.size())
        assertEquals(0L, table.rejectedForCapacityCount())

        // A brand-new destination is refused once full.
        assertFalse(table.upsert(destination = 100_000L, nextHop = 999L, cost = 1))
        assertEquals(RoutingTable.MAX_ROUTES, table.size())
        assertNull(table.route(100_000L))
        assertEquals(1L, table.rejectedForCapacityCount())

        // An existing destination still updates (cheaper route accepted).
        assertTrue(table.upsert(destination = 1L, nextHop = 7L, cost = 2))
        assertEquals(7L, table.nextHop(1L))
        assertEquals(2, table.route(1L)?.cost)
        assertEquals(RoutingTable.MAX_ROUTES, table.size())
    }

    // ---- Hardening: removeRoutesVia purges all routes through a gone next-hop ----

    @Test
    fun removeRoutesVia_purgesAllRoutesThroughGonePeer_leavesOthersIntact() {
        val table = RoutingTable(MutableClock())
        // Three destinations forward via peer 2; one via peer 5.
        table.upsert(destination = 2L, nextHop = 2L, cost = 1) // direct to the gone peer
        table.upsert(destination = 3L, nextHop = 2L, cost = 2)
        table.upsert(destination = 4L, nextHop = 2L, cost = 3)
        table.upsert(destination = 9L, nextHop = 5L, cost = 1) // via a different peer

        val removed = table.removeRoutesVia(2L)

        assertEquals(setOf(2L, 3L, 4L), removed)
        assertNull(table.route(2L))
        assertNull(table.route(3L))
        assertNull(table.route(4L))
        assertEquals(5L, table.nextHop(9L)) // untouched
        assertEquals(1, table.size())
    }

    @Test
    fun removeRoutesVia_unknownPeer_isNoOp() {
        val table = RoutingTable(MutableClock())
        table.upsert(destination = 3L, nextHop = 2L, cost = 1)
        assertTrue(table.removeRoutesVia(99L).isEmpty())
        assertEquals(2L, table.nextHop(3L))
    }

    // ---- Fix 1: ConcurrentHashMap — parallel upsert/prune/read must not throw ----

    @Test
    fun concurrency_parallelUpsertPruneNextHop_noExceptionConsistentResult() {
        val clock = MutableClock(t = 0L)
        val table = RoutingTable(clock, expiryWindowMillis = 500L)
        val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val threads = mutableListOf<Thread>()

        // writer: upsert many destinations concurrently
        repeat(4) { t ->
            threads += Thread {
                try {
                    repeat(200) { i ->
                        table.upsert(destination = (t * 1000L + i), nextHop = 1L, cost = 1)
                    }
                } catch (e: Throwable) { errors.add(e) }
            }
        }
        // pruner: prune while upserts run (clock at 0, so nothing actually expires — just tests safety)
        threads += Thread {
            try { repeat(100) { table.pruneExpired() } }
            catch (e: Throwable) { errors.add(e) }
        }
        // reader: nextHop while upserts run
        threads += Thread {
            try { repeat(200) { table.nextHop(42L) } }
            catch (e: Throwable) { errors.add(e) }
        }

        threads.forEach(Thread::start)
        threads.forEach { it.join(5_000L) }

        assertTrue("no concurrent exceptions: $errors", errors.isEmpty())
        assertTrue(table.size() > 0) // at least some upserts landed
    }
}
