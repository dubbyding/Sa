package com.rajmaharjan.connection

import com.rajmaharjan.serialization.DeviceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [ReconnectScheduler] (T7) — disconnect→scheduled reconnect (AC-2),
 * resume without re-pair (AC-3), exponential backoff, dedupe of flapping peers, and
 * the retry-limit / give-up failure outcome (GUARDS). Pure JVM with a hand-advanced
 * fake clock — no real timers or threads.
 */
class ReconnectSchedulerTest {

    private val peerA: DeviceId = 0xAAAAL
    private val peerB: DeviceId = 0xBBBBL

    private class FakeClock(var t: Long = 0L) : MonotonicClock {
        override fun nowMillis(): Long = t
    }

    /** Records every reconnect attempt; asserts pairing is never re-run (it just reconnects). */
    private class RecordingAction : ReconnectAction {
        val attempts = mutableListOf<DeviceId>()
        override fun attemptReconnect(deviceId: DeviceId) {
            attempts.add(deviceId)
        }
    }

    private fun scheduler(
        clock: MonotonicClock,
        action: ReconnectAction,
        base: Long = 1_000L,
        max: Long = 30_000L,
        attempts: Int = 5,
    ) = ReconnectScheduler(clock, action, base, max, attempts)

    // ---- AC-2: disconnect -> schedules reconnect (no user action) ----

    @Test
    fun `AC2 disconnect schedules a reconnect attempt`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L)

        s.onDisconnected(peerA)
        assertNotNull(s.state(peerA))
        // not yet due
        assertTrue(s.pump().isEmpty())
        assertTrue(action.attempts.isEmpty())

        // advance past base delay -> attempt fires
        clock.t = 1_000L
        val fired = s.pump()
        assertTrue(fired.contains(peerA))
        assertEquals(listOf(peerA), action.attempts)
    }

    // ---- AC-3: return without re-pair (only attemptReconnect, never re-bond) ----

    @Test
    fun `AC3 reconnect attempt reconnects without re-pairing and connect clears state`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action)

        s.onDisconnected(peerA)
        clock.t = 1_000L
        s.pump()
        // the action is a plain reconnect (no pairing/bond API anywhere in the seam)
        assertEquals(listOf(peerA), action.attempts)

        // peer returns -> episode cleared; no further attempts
        s.onConnected(peerA)
        assertNull(s.state(peerA))
        clock.t = 100_000L
        assertTrue(s.pump().isEmpty())
    }

    // ---- Backoff: exponential growth, capped ----

    @Test
    fun `backoff grows exponentially between attempts`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, max = 30_000L, attempts = 5)

        s.onDisconnected(peerA)

        // attempt 1 due at base = 1000
        clock.t = 1_000L
        assertEquals(setOf(peerA), s.pump())
        // next due = now + base*2 = 3000
        assertEquals(3_000L, s.state(peerA)!!.nextDueMillis)

        // not due yet at 2999
        clock.t = 2_999L
        assertTrue(s.pump().isEmpty())

        // attempt 2 at 3000; next due = 3000 + base*4 = 7000
        clock.t = 3_000L
        assertEquals(setOf(peerA), s.pump())
        assertEquals(7_000L, s.state(peerA)!!.nextDueMillis)
    }

    @Test
    fun `backoff saturates at max delay`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, max = 4_000L, attempts = 10)

        s.onDisconnected(peerA)
        // fire several attempts; the inter-attempt gap must never exceed max (4000)
        repeat(6) {
            val now = s.state(peerA)!!.nextDueMillis
            clock.t = now
            s.pump()
            val st = s.state(peerA)
            if (st != null && !st.gaveUp) {
                assertTrue(
                    "gap <= max",
                    st.nextDueMillis - now <= 4_000L,
                )
            }
        }
    }

    // ---- Dedupe of flapping peers ----

    @Test
    fun `dedupe duplicate disconnect does not reset timer or add attempts`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L)

        s.onDisconnected(peerA)
        val firstDue = s.state(peerA)!!.nextDueMillis

        // a flap: more disconnect events while reconnect is pending
        clock.t = 500L
        s.onDisconnected(peerA)
        s.onDisconnected(peerA)

        // due time unchanged (not reset by the flapping disconnects)
        assertEquals(firstDue, s.state(peerA)!!.nextDueMillis)

        // exactly one attempt when it finally comes due
        clock.t = 1_000L
        s.pump()
        assertEquals(listOf(peerA), action.attempts)
    }

    @Test
    fun `flapping peer cannot cause a reconnect storm`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L)

        // hammer disconnects before anything is due
        repeat(50) { s.onDisconnected(peerA) }
        assertTrue(s.pump().isEmpty()) // nothing due -> no storm

        clock.t = 1_000L
        s.pump()
        assertEquals(1, action.attempts.size) // a single attempt, not 50
    }

    // ---- Limit / failure outcome ----

    @Test
    fun `reconnect respects limit and gives up as failure outcome`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, max = 30_000L, attempts = 3)

        s.onDisconnected(peerA)
        // drive until give-up
        repeat(10) {
            val st = s.state(peerA) ?: return@repeat
            if (st.gaveUp) return@repeat
            clock.t = st.nextDueMillis
            s.pump()
        }

        assertEquals(3, action.attempts.size)
        assertTrue(s.state(peerA)!!.gaveUp)

        // no further attempts after give-up, even far in the future
        clock.t = 10_000_000L
        assertTrue(s.pump().isEmpty())
        assertEquals(3, action.attempts.size)
    }

    @Test
    fun `give-up then real reconnect then new disconnect restarts a fresh episode`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, attempts = 2)

        s.onDisconnected(peerA)
        repeat(6) {
            val st = s.state(peerA) ?: return@repeat
            if (st.gaveUp) return@repeat
            clock.t = st.nextDueMillis
            s.pump()
        }
        assertTrue(s.state(peerA)!!.gaveUp)
        val attemptsAfterGiveUp = action.attempts.size

        // only a *real* reconnect clears the terminal give-up
        s.onConnected(peerA)
        assertNull(s.state(peerA))

        // a brand-new disconnect episode then resets the count
        s.onDisconnected(peerA)
        assertFalse(s.state(peerA)!!.gaveUp)
        assertEquals(0, s.state(peerA)!!.attemptsMade)
        clock.t = s.state(peerA)!!.nextDueMillis
        s.pump()
        assertEquals(attemptsAfterGiveUp + 1, action.attempts.size)
    }

    @Test
    fun `GAVE_UP is terminal - repeated disconnects without reconnect do not restart`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, attempts = 2)

        // drive peer to give-up
        s.onDisconnected(peerA)
        repeat(6) {
            val st = s.state(peerA) ?: return@repeat
            if (st.gaveUp) return@repeat
            clock.t = st.nextDueMillis
            s.pump()
        }
        assertTrue(s.state(peerA)!!.gaveUp)
        val attemptsAfterGiveUp = action.attempts.size

        // a gone peer keeps emitting Disconnected (common with BLE): must be absorbed
        repeat(50) { s.onDisconnected(peerA) }
        assertTrue(s.state(peerA)!!.gaveUp) // still terminal, no fresh episode

        // pumping far in the future fires nothing more — the cap is not evaded
        clock.t = 100_000_000L
        assertTrue(s.pump().isEmpty())
        assertEquals(attemptsAfterGiveUp, action.attempts.size)

        // only a real reconnect clears it; a later disconnect then starts a new episode
        s.onConnected(peerA)
        s.onDisconnected(peerA)
        assertFalse(s.state(peerA)!!.gaveUp)
        clock.t = s.state(peerA)!!.nextDueMillis
        s.pump()
        assertEquals(attemptsAfterGiveUp + 1, action.attempts.size)
    }

    // ---- Overflow / saturated due-time ----

    @Test
    fun `saturated initial due time does not overflow negative near Long MAX`() {
        val clock = FakeClock(Long.MAX_VALUE - 10L)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L)

        s.onDisconnected(peerA)
        val due = s.state(peerA)!!.nextDueMillis
        assertTrue("due must not be negative", due >= 0)
        assertEquals(Long.MAX_VALUE, due)

        // not wrongly immediately-due: pumping at this clock fires nothing
        assertTrue(s.pump().isEmpty())
        assertTrue(action.attempts.isEmpty())
    }

    @Test
    fun `saturated pump due time does not overflow negative near Long MAX`() {
        // Make the first attempt due at a near-MAX clock; the *next* due time
        // (now + backoff) would overflow to negative without saturation, which would
        // wrongly mark the peer immediately-due forever.
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, max = 30_000L, attempts = 5)

        s.onDisconnected(peerA)
        // jump the clock to near-MAX so the attempt is due and the next due overflows
        clock.t = Long.MAX_VALUE - 100L
        assertEquals(setOf(peerA), s.pump())

        val st = s.state(peerA)!!
        assertEquals(1, st.attemptsMade)
        assertFalse(st.gaveUp)
        // next due saturates instead of wrapping negative
        assertTrue("next due must not be negative", st.nextDueMillis >= 0)
        assertEquals(Long.MAX_VALUE, st.nextDueMillis)

        // exactly one attempt fired; the saturated due time is genuinely in the future
        // (now < Long.MAX_VALUE) so no spurious re-fire at the same clock
        assertEquals(1, action.attempts.size)
        assertTrue(s.pump().isEmpty())
        assertEquals(1, action.attempts.size)
    }

    @Test
    fun `negative clock value schedules due time at correct sum not saturated`() {
        // MonotonicClock allows any monotonic reference, including a negative/relative
        // epoch. A negative `now` with a non-negative base delay must NOT be mistaken for
        // overflow: the due time must be the exact sum (now + base), so the attempt becomes
        // due at the expected time rather than being deferred to Long.MAX_VALUE forever.
        val clock = FakeClock(-5L)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L)

        s.onDisconnected(peerA)
        val due = s.state(peerA)!!.nextDueMillis
        // exact sum, NOT Long.MAX_VALUE / not wrongly deferred
        assertEquals(995L, due)
        assertFalse("due must not be wrongly saturated", due == Long.MAX_VALUE)

        // not yet due at the negative start time
        assertTrue(s.pump().isEmpty())
        assertTrue(action.attempts.isEmpty())

        // advancing to the computed due time fires the attempt as expected
        clock.t = 995L
        assertEquals(setOf(peerA), s.pump())
        assertEquals(listOf(peerA), action.attempts)
    }

    // ---- Independent per-peer scope ----

    @Test
    fun `peers are scheduled independently`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L)

        s.onDisconnected(peerA)
        clock.t = 500L
        s.onDisconnected(peerB)

        clock.t = 1_000L
        assertEquals(setOf(peerA), s.pump()) // only A due

        clock.t = 1_500L
        assertEquals(setOf(peerB), s.pump()) // now B due
    }

    @Test
    fun `constructor rejects invalid config`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        assertThrows { scheduler(clock, action, base = 0L) }
        assertThrows { scheduler(clock, action, base = 10L, max = 5L) }
        assertThrows { scheduler(clock, action, attempts = 0) }
    }

    // ---- Fix 2: pump() many simultaneously-due peers — no ConcurrentModificationException ----

    @Test
    fun `pump with many simultaneously due peers fires all and does not throw`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, max = 30_000L, attempts = 5)

        // Schedule 50 peers all due at t=1000
        val peerIds = (1L..50L).toList()
        peerIds.forEach { id -> s.onDisconnected(id) }

        clock.t = 1_000L
        val fired = s.pump() // would throw ConcurrentModificationException before fix

        assertEquals("all 50 peers must fire", 50, fired.size)
        assertEquals("all 50 peers must have attempted", 50, action.attempts.size)
        // all peers scheduled for next backoff attempt
        peerIds.forEach { id ->
            assertFalse("peer $id must not have given up", s.state(id)!!.gaveUp)
            assertEquals("peer $id made 1 attempt", 1, s.state(id)!!.attemptsMade)
        }
    }

    // ---- Fix 4: jitter parameter shifts due time ----

    @Test
    fun `jitter shifts due time into expected band`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        var jitterValue = 0L // controlled externally for determinism
        val s = ReconnectScheduler(
            clock = clock,
            action = action,
            baseDelayMillis = 1_000L,
            maxDelayMillis = 30_000L,
            maxAttempts = 5,
            jitter = { jitterValue },
        )

        s.onDisconnected(peerA)
        clock.t = 1_000L
        jitterValue = 300L
        s.pump()

        // nextDueMillis = now(1000) + backoffFor(1)=2000 + jitter(300) = 3300
        val nextDue = s.state(peerA)!!.nextDueMillis
        assertTrue("due time must be >= base+jitter", nextDue >= 3_300L)
        assertTrue("due time must be = base+jitter with fixed jitter", nextDue <= 3_300L)
    }

    @Test
    fun `jitter default zero keeps existing test behavior unchanged`() {
        // A scheduler with no jitter param should use { 0L } default — same as existing tests.
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = scheduler(clock, action, base = 1_000L, max = 30_000L, attempts = 5)

        s.onDisconnected(peerA)
        clock.t = 1_000L
        s.pump()
        // first backoff after attempt 1: base*2=2000, jitter=0, now=1000 => nextDue=3000
        assertEquals(3_000L, s.state(peerA)!!.nextDueMillis)
    }

    // ---- Fix Minor: jitter negative value throws IllegalArgument ----

    @Test
    fun `jitter_negativeValue_throwsIllegalArgument`() {
        val clock = FakeClock(0)
        val action = RecordingAction()
        val s = ReconnectScheduler(
            clock = clock,
            action = action,
            baseDelayMillis = 1_000L,
            maxDelayMillis = 30_000L,
            maxAttempts = 5,
            jitter = { -1L },
        )

        s.onDisconnected(peerA)
        // Advance clock so the first attempt is due
        clock.t = 1_000L
        // pump() should fire the attempt and then hit jitter validation on computing next due time
        assertThrows { s.pump() }
    }

    // --- tiny local helpers (avoid extra imports) ---

    private fun assertNotNull(value: Any?) = assertTrue(value != null)

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
            assertTrue("expected an exception", false)
        } catch (expected: IllegalArgumentException) {
            // ok
        }
    }
}
