package com.rajmaharjan.routing

import com.rajmaharjan.serialization.DeviceId
import java.util.concurrent.ConcurrentHashMap

/**
 * Monotonic time source (milliseconds) injected into the routing layer so that
 * route freshness / expiry is **deterministically testable** off-device.
 *
 * The routing logic NEVER calls `System.currentTimeMillis()` directly — it reads
 * time exclusively through a [Clock]. Production wiring supplies a real clock; unit
 * tests supply a fake clock they can advance by hand (AC-9).
 *
 * Implementations only need to return a non-decreasing millisecond timestamp; the
 * absolute epoch is irrelevant because the table only compares *differences* against
 * the expiry window.
 */
fun interface Clock {
    /** Current time in milliseconds (any monotonic, non-decreasing reference). */
    fun nowMillis(): Long
}

/**
 * A single installed route: how to reach a [destination] and at what [cost].
 *
 * @property destination the device this route reaches.
 * @property nextHop the directly-reachable neighbour to forward toward [destination].
 * @property cost accumulated distance-vector cost to [destination] (lower is better).
 * @property updatedAtMillis the [Clock] timestamp of the most recent refresh; used for
 *   expiry. Pure value type — auto-generated `data class` equality is correct.
 */
data class Route(
    val destination: DeviceId,
    val nextHop: DeviceId,
    val cost: Int,
    val updatedAtMillis: Long,
)

/**
 * Distance-vector routing table: `destination -> (next-hop, cost)` (AC-6).
 *
 * Responsibilities:
 * - **Install / update** routes from received announcements ([upsert]), keeping the
 *   lower-cost route and refreshing the timestamp on every observation so a route is
 *   only considered stale when *no* refreshing announcement arrives inside the window.
 * - **Next-hop lookup** ([nextHop] / [route]) used by the relay path (AC-7).
 * - **Route expiry** ([pruneExpired]): drop any route whose last refresh is older than
 *   [expiryWindowMillis] relative to the injected [clock] (AC-9).
 *
 * ### Idempotency (GUARDS Idempotency — routing retransmission)
 * Receiving the *same* announcement more than once is safe: an [upsert] of an equal
 * destination/next-hop/cost only refreshes the timestamp (route content unchanged), so
 * applying a duplicate announcement leaves the reachable route set identical. No route
 * is duplicated and no loop is created — there is exactly one entry per destination.
 *
 * ### Thread-safety
 * The backing map is a [ConcurrentHashMap]: individual [upsert], [nextHop], [route],
 * and [remove] calls are each thread-safe. [pruneExpired] and [removeRoutesVia] both
 * snapshot the value set before iterating, so concurrent modifications during a sweep
 * are safe (no [java.util.ConcurrentModificationException]). The owning engine/service
 * may still choose to serialise compound operations (e.g. check-then-upsert) where
 * atomicity across multiple calls is required.
 *
 * ### Monotonic clock requirement
 * [clock] MUST be monotonically non-decreasing. A backward step causes
 * `now - updatedAtMillis` to go negative, so routes never expire until
 * the clock catches up. The production wiring in `MeshAssembly`/`MeshForegroundService`
 * should supply `Clock { SystemClock.elapsedRealtime() }` (monotonic) rather than
 * `System.currentTimeMillis()` (wall-clock, not monotonic). This is tracked as a
 * known issue: the routing clock source should be changed to `elapsedRealtime()`.
 *
 * @param clock injected time source; required so expiry is deterministic in tests.
 * @param expiryWindowMillis a route with no refresh within this many ms is expired.
 */
class RoutingTable(
    private val clock: Clock,
    private val expiryWindowMillis: Long = DEFAULT_EXPIRY_WINDOW_MILLIS,
) {
    init {
        require(expiryWindowMillis > 0) {
            "expiryWindowMillis must be positive, was $expiryWindowMillis"
        }
    }

    /** destination -> best known [Route]. One entry per destination (no loops/dupes). */
    private val routes = ConcurrentHashMap<DeviceId, Route>()

    /**
     * Count of [upsert] calls refused because the table was at [MAX_ROUTES] and the
     * destination was new. Observability only (no Android logging in this pure-Kotlin
     * layer): exposed via [rejectedForCapacityCount] so the owner can surface a metric
     * instead of the cap silently swallowing input.
     */
    private var rejectedForCapacity: Long = 0L

    /**
     * Install or update the route to [destination].
     *
     * The candidate route is accepted when there is no existing route, when it is
     * **cheaper** than the existing one, or when it is the **same next-hop** (a refresh
     * from the same upstream, even if cost changed — the upstream is authoritative for
     * the path it advertises). In every accepting case the timestamp is refreshed from
     * the [clock]; a strictly-worse route via a *different* next-hop is ignored so a
     * higher-cost alternate path can never displace a better one (loop/cost safety).
     *
     * Refreshing an identical route (same next-hop and cost) only updates the timestamp,
     * which is what makes duplicate-announcement application idempotent.
     *
     * ### Hardening (security review — untrusted announcements)
     * Announcements are UNSIGNED in v1, so all inputs are attacker-controlled:
     * - **Negative cost is rejected** (`require`). A negative cost would make a route
     *   "unbeatable" under the lower-is-better rule, letting an attacker install a
     *   blackhole/loop. Callers MUST clamp cost into `[0, Int.MAX_VALUE]` before
     *   calling (the engine does); this guard is the last line of defence.
     * - **Table cap** ([MAX_ROUTES]): once the table holds [MAX_ROUTES] distinct
     *   destinations, a *new* destination is refused so a flood of fake destinations
     *   cannot grow the map without bound (DoS). Updates to *existing* destinations
     *   are always allowed so live routes keep refreshing.
     *
     * @return `true` if the stored route changed or was refreshed, `false` if ignored
     *   (strictly-worse alternate path, or table full and destination is new).
     */
    fun upsert(destination: DeviceId, nextHop: DeviceId, cost: Int): Boolean {
        require(cost >= 0) { "cost must be non-negative, was $cost" }
        val now = clock.nowMillis()
        var accepted = false
        routes.compute(destination) { _, existing ->
            if (existing == null && routes.size >= MAX_ROUTES) {
                // reject new destination past cap (size check inside compute is acceptable)
                rejectedForCapacity++
                null  // returning null removes/prevents insertion
            } else {
                val accept = when {
                    existing == null -> true
                    cost < existing.cost -> true
                    nextHop == existing.nextHop -> true // refresh / re-advertise from same upstream
                    else -> false // strictly worse via a different hop: keep the better one
                }
                if (accept) {
                    accepted = true
                    Route(destination, nextHop, cost, now)
                } else {
                    existing  // return unchanged existing (not accepted)
                }
            }
        }
        return accepted
    }

    /**
     * Look up the full [Route] to [destination], or `null` if none is known.
     * Does not consider expiry — call [pruneExpired] first if freshness matters.
     */
    fun route(destination: DeviceId): Route? = routes[destination]

    /**
     * The next-hop neighbour toward [destination], or `null` if there is no route.
     * Used by the relay path; a `null` result triggers forward-fail discard (AC-10).
     */
    fun nextHop(destination: DeviceId): DeviceId? = routes[destination]?.nextHop

    /** Remove the route to [destination], if present. */
    fun remove(destination: DeviceId): Boolean = routes.remove(destination) != null

    /**
     * Remove **every** route whose [Route.nextHop] equals [nextHop] (stale-next-hop
     * purge). When a neighbour disconnects or its direct route expires, any route that
     * still forwards *through* that gone peer would silently black-hole traffic. Only
     * [remove] of the peer's own destination is not enough — transit routes via that
     * peer survive — so this purges all of them.
     *
     * **Owner contract:** the wiring (connection/service layer) MUST call this on
     * neighbour disconnect/expiry (e.g. for each destination returned by
     * [pruneExpired] that was also acting as a next-hop, and on link teardown).
     *
     * @return the set of destinations whose routes were removed.
     */
    fun removeRoutesVia(nextHop: DeviceId): Set<DeviceId> {
        val viaHop = routes.values
            .filter { it.nextHop == nextHop }
            .map { it.destination }
            .toSet()
        viaHop.forEach(routes::remove)
        return viaHop
    }

    /**
     * Remove every route whose last refresh is older than [expiryWindowMillis]
     * relative to the injected [clock] (AC-9). Deterministic given the clock value.
     *
     * **Clock contract:** [clock] must be monotonically non-decreasing. A backward step
     * makes `now - updatedAtMillis` negative, so routes never expire in that interval.
     *
     * @return the set of destinations whose routes expired.
     */
    fun pruneExpired(): Set<DeviceId> {
        val now = clock.nowMillis()
        val expired = routes.values
            .filter { now - it.updatedAtMillis >= expiryWindowMillis }
            .map { it.destination }
            .toSet()
        expired.forEach(routes::remove)
        return expired
    }

    /** Immutable snapshot of all currently-installed routes (no expiry applied). */
    fun snapshot(): List<Route> = routes.values.toList()

    /** Number of currently-installed routes. */
    fun size(): Int = routes.size

    /**
     * Number of [upsert] calls dropped because the table was full ([MAX_ROUTES]) and
     * the destination was new. Lets the owner observe DoS-cap activity rather than
     * having the cap silently swallow announcements.
     */
    fun rejectedForCapacityCount(): Long = rejectedForCapacity

    companion object {
        /** Default route-expiry window: 30s of silence before a route is dropped. */
        const val DEFAULT_EXPIRY_WINDOW_MILLIS: Long = 30_000L

        /**
         * Maximum number of distinct destinations the table will hold. Chosen for a
         * realistic single-channel rider/walkie mesh (tens of nodes, well under 256);
         * caps memory so an attacker cannot flood the unbounded map with fake
         * destinations (DoS). Existing destinations still update once full.
         */
        const val MAX_ROUTES: Int = 256
    }
}
