package com.rajmaharjan.connection

import com.rajmaharjan.serialization.DeviceId

/**
 * Monotonic millisecond time source injected into the reconnect logic so backoff and
 * dedupe are **deterministically testable** off-device. Mirrors `routing`'s clock
 * pattern — production wiring supplies a real clock; unit tests advance a fake by hand.
 *
 * Implementations only need a non-decreasing millisecond timestamp; the absolute epoch
 * is irrelevant because the scheduler compares *differences* against backoff windows.
 */
fun interface MonotonicClock {
    /** Current time in milliseconds (any monotonic, non-decreasing reference). */
    fun nowMillis(): Long
}

/**
 * Abstraction over "actually start a reconnect attempt to a peer". The scheduler
 * decides *when/whether* to reconnect (policy, GUARDS); this performs the attempt
 * (transport — supplied by T8 / wiring). Kept as a seam so the scheduler runs with **no
 * real timers or threads** in its logic and is fully unit-testable.
 */
fun interface ReconnectAction {
    /** Begin a reconnect attempt to [deviceId]. Must not re-run pairing (AC-3). */
    fun attemptReconnect(deviceId: DeviceId)
}

/**
 * Disconnect-driven auto-reconnect scheduler with **exponential backoff**, a **retry
 * limit**, and **dedupe of flapping peers** (T7; GUARDS Retries/Timeouts; AC-2/AC-3).
 *
 * It is **time-driven, not thread-driven**: it owns no timers and spawns no threads.
 * The owning wiring drives it by (a) calling [onDisconnected] when a peer drops and
 * (b) calling [pump] on a cadence (or on a [MonotonicClock] tick) to fire any attempts
 * that have come due. All time comes from the injected [MonotonicClock] and every
 * reconnect attempt is delegated to the injected [ReconnectAction]. This is what keeps
 * the policy JVM-unit-testable with a hand-advanced fake clock.
 *
 * ## GUARDS — Retries / Timeouts (documented policy)
 *
 * - **Scope:** per [DeviceId]. Each peer has its own independent backoff state.
 * - **Trigger:** a [ConnectionEvent.Disconnected] (via [onDisconnected]) schedules a
 *   reconnect; a [ConnectionEvent.Connected] (via [onConnected]) clears that peer's
 *   state so a future disconnect restarts backoff from the base delay.
 * - **Backoff:** exponential — attempt `n` (0-based) is due `baseDelayMillis * 2^n`
 *   after the previous trigger, capped at [maxDelayMillis] (saturating; never overflows
 *   or goes negative).
 * - **Limit:** at most [maxAttempts] attempts per disconnect episode. After the last
 *   attempt the peer enters a terminal **GAVE_UP** outcome and is **no longer pumped**
 *   until it either reconnects or a *new* disconnect episode begins.
 * - **Dedupe (flapping):** scheduling is **idempotent** — a duplicate [onDisconnected]
 *   while a reconnect is already pending/in-flight for that peer does **not** reset the
 *   timer, add a second pending attempt, or restart the count. A peer that flaps
 *   (connect→disconnect→connect…) therefore cannot trigger a reconnect storm: only a
 *   *real* connect ([onConnected]) clears state; redundant disconnects are absorbed.
 * - **No re-pairing:** [attemptReconnect] reconnects a *known* peer; pairing/bonding is
 *   never re-run on reconnect (AC-3) — the bond is owned by [PeerRegistry] and survives
 *   disconnect.
 * - **Failure outcome:** exhausting [maxAttempts] without a connect leaves the peer in
 *   [ReconnectState.gaveUp] = `true`; the wiring may surface this (e.g. "peer lost").
 *   No further automatic attempts are made for that episode.
 *
 * Not thread-safe by itself (matches `routing`): the owning wiring serialises calls.
 *
 * @param clock monotonic time source for due/backoff computation.
 * @param action performs the actual reconnect attempt.
 * @param baseDelayMillis delay before the first reconnect attempt (and backoff base).
 * @param maxDelayMillis upper bound the exponential backoff saturates to.
 * @param maxAttempts max reconnect attempts per disconnect episode (> 0).
 */
class ReconnectScheduler(
    private val clock: MonotonicClock,
    private val action: ReconnectAction,
    private val baseDelayMillis: Long = DEFAULT_BASE_DELAY_MILLIS,
    private val maxDelayMillis: Long = DEFAULT_MAX_DELAY_MILLIS,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    /**
     * Optional random jitter added to each computed backoff delay (non-negative millis).
     * Defaults to `{ 0L }` so existing callers are unaffected. Supply a lambda that
     * returns a random value in some range (e.g. `{ Random.nextLong(0, 500) }`) to
     * spread reconnect storms when many peers drop simultaneously.
     *
     * **Precondition:** the returned value must be `>= 0`. A negative jitter would
     * violate [saturatedAdd]'s precondition and is rejected at call time.
     */
    private val jitter: () -> Long = { 0L },
) {
    init {
        require(baseDelayMillis > 0) { "baseDelayMillis must be > 0 (was $baseDelayMillis)" }
        require(maxDelayMillis >= baseDelayMillis) {
            "maxDelayMillis ($maxDelayMillis) must be >= baseDelayMillis ($baseDelayMillis)"
        }
        require(maxAttempts > 0) { "maxAttempts must be > 0 (was $maxAttempts)" }
    }

    /**
     * Per-peer reconnect bookkeeping for the current disconnect episode.
     *
     * @property attemptsMade attempts already fired this episode.
     * @property nextDueMillis [clock] time the next attempt becomes due.
     * @property gaveUp `true` once [maxAttempts] is exhausted (terminal until reconnect).
     */
    data class ReconnectState(
        val attemptsMade: Int,
        val nextDueMillis: Long,
        val gaveUp: Boolean,
    )

    private val states = HashMap<DeviceId, ReconnectState>()

    /**
     * Record that [deviceId] disconnected and schedule its first reconnect attempt
     * (AC-2). **Idempotent / dedupe:** if a reconnect is already pending or in-flight
     * for this peer (state exists and has not given up), this is a **no-op** — the timer
     * is not reset and the attempt count is not restarted, so a flapping peer cannot
     * spawn a reconnect storm.
     *
     * **GAVE_UP is terminal:** once a peer has exhausted [maxAttempts] it stays given up
     * and further [onDisconnected] events are **ignored** (no new episode). Only a *real*
     * reconnect ([onConnected]) clears the give-up; a subsequent disconnect then starts a
     * fresh episode normally. This prevents a gone peer that emits repeated Disconnected
     * events (common with BLE) from evading the attempt cap and causing a reconnect storm.
     */
    fun onDisconnected(deviceId: DeviceId) {
        if (states[deviceId] != null) return // dedupe active episode; GAVE_UP stays terminal
        states[deviceId] = ReconnectState(
            attemptsMade = 0,
            nextDueMillis = saturatedAdd(clock.nowMillis(), baseDelayMillis),
            gaveUp = false,
        )
    }

    /**
     * Record that [deviceId] (re)connected: clears its episode so a future disconnect
     * starts backoff afresh. The actual session/bond is owned elsewhere — this only
     * resets reconnect bookkeeping.
     */
    fun onConnected(deviceId: DeviceId) {
        states.remove(deviceId)
    }

    /**
     * Fire every reconnect attempt that has become **due** at the current [clock] time.
     * Drives the policy without timers: call on a cadence / clock tick.
     *
     * For each peer whose `nextDueMillis <= now` and which has not given up: invoke
     * [ReconnectAction.attemptReconnect], increment the attempt count, and either
     * schedule the next attempt with exponential backoff or mark the peer
     * [ReconnectState.gaveUp] once [maxAttempts] is reached (failure outcome). Peers
     * that have given up are skipped.
     *
     * @return the ids for which an attempt was fired this pump (for diagnostics/tests).
     */
    fun pump(): Set<DeviceId> {
        val now = clock.nowMillis()
        val fired = LinkedHashSet<DeviceId>()
        val updates = LinkedHashMap<DeviceId, ReconnectState>()
        for ((deviceId, state) in states.entries.toList()) {  // snapshot to avoid CME
            if (state.gaveUp) continue
            if (state.nextDueMillis > now) continue

            action.attemptReconnect(deviceId)
            fired.add(deviceId)

            val attemptsMade = state.attemptsMade + 1
            updates[deviceId] = if (attemptsMade >= maxAttempts) {
                state.copy(attemptsMade = attemptsMade, gaveUp = true)
            } else {
                val j = jitter().also { require(it >= 0) { "jitter must be non-negative, was $it" } }
                val delay = (backoffFor(attemptsMade) + j).coerceAtMost(maxDelayMillis)
                state.copy(
                    attemptsMade = attemptsMade,
                    nextDueMillis = saturatedAdd(now, delay),
                )
            }
        }
        states.putAll(updates)  // apply mutations after iteration
        return fired
    }

    /** @return current reconnect bookkeeping for [deviceId], or `null` if none. */
    fun state(deviceId: DeviceId): ReconnectState? = states[deviceId]

    /**
     * Exponential backoff delay before the attempt with index [attemptsMade]
     * (0-based: `baseDelayMillis * 2^attemptsMade`), saturating at [maxDelayMillis].
     * Computed in `Long` with an early cap so it can never overflow or go negative.
     */
    private fun backoffFor(attemptsMade: Int): Long {
        var delay = baseDelayMillis
        repeat(attemptsMade) {
            if (delay >= maxDelayMillis) return maxDelayMillis
            delay *= 2
            if (delay >= maxDelayMillis || delay < 0) return maxDelayMillis
        }
        return delay.coerceAtMost(maxDelayMillis)
    }

    /**
     * Add a clock time [a] and a non-negative delay [b], **saturating at [Long.MAX_VALUE]**
     * instead of wrapping to a negative value on positive overflow. Used for every due-time
     * computation so a clock near [Long.MAX_VALUE] can never produce a `nextDueMillis` that
     * goes negative and is therefore wrongly treated as immediately due.
     *
     * [a] may be **negative**: [MonotonicClock] allows any monotonic, non-decreasing
     * reference (including a relative/negative epoch). Saturation must therefore key off a
     * *true* positive overflow (`a + b > Long.MAX_VALUE`), never the sign of the sum — a
     * negative `a` with a non-negative `b` is a perfectly valid, non-overflowing result.
     */
    private fun saturatedAdd(a: Long, b: Long): Long {
        require(b >= 0) { "saturatedAdd: b must be >= 0 (was $b)" }
        return if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b
    }

    companion object {
        /** Default first-attempt / base backoff delay: 1s. */
        const val DEFAULT_BASE_DELAY_MILLIS: Long = 1_000L

        /** Default backoff ceiling: 30s — bounds the worst-case flapping retry rate. */
        const val DEFAULT_MAX_DELAY_MILLIS: Long = 30_000L

        /** Default attempts per disconnect episode before giving up. */
        const val DEFAULT_MAX_ATTEMPTS: Int = 5
    }
}
