package com.rajmaharjan.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests (T13) for the pure-Kotlin [GattFrameFramer] — fragment→reassemble round-trip
 * (single + multi-fragment, byte-identical), out-of-order / duplicate handling, and the
 * bounded-buffer DoS drops (oversize, too-many-fragments, too-many-assemblies, garbled).
 *
 * No Android runtime — this is the off-device proof that the framing/reassembly envelope is
 * correct and bounded; the real GATT write/notify path is device-gated
 * ([MeshGattDataPlaneInstrumentedTest]).
 */
class GattFrameFramerTest {

    private val senderA: Long = 0xA1
    private val senderB: Long = 0xB2

    private fun frameOf(size: Int, seed: Int = 7): ByteArray =
        ByteArray(size) { ((it * 31 + seed) and 0xFF).toByte() }

    /** Hand-advanced fake clock mirroring the routing/connection deterministic-time pattern. */
    private class FakeClock(var nowMillis: Long = 0L) : GattFrameFramer.MonotonicClock {
        override fun nowMillis(): Long = nowMillis
        fun advance(deltaMillis: Long) {
            nowMillis += deltaMillis
        }
    }

    // ---- Round-trip: single fragment --------------------------------------------------

    @Test
    fun singleFragment_roundTripsByteIdentical() {
        val frame = frameOf(12)
        val fragments = GattFrameFramer.fragment(frame, maxPayload = 64)

        assertEquals("frame fits one fragment", 1, fragments.size)
        // header [idx=0][count=1]
        assertEquals(0, fragments[0][0].toInt())
        assertEquals(1, fragments[0][1].toInt())

        val r = GattFrameFramer.Reassembler<Long>()
        val out = r.accept(senderA, fragments[0])
        assertArrayEquals("single-fragment reassembly is byte-identical", frame, out)
        assertEquals("no partial assembly left", 0, r.pendingAssemblies)
    }

    @Test
    fun emptyFrame_roundTrips() {
        val frame = ByteArray(0)
        val fragments = GattFrameFramer.fragment(frame, maxPayload = 8)
        assertEquals(1, fragments.size)
        val out = GattFrameFramer.Reassembler<Long>().accept(senderA, fragments[0])
        assertArrayEquals(frame, out)
    }

    // ---- Round-trip: larger than one MTU (multi-fragment) -----------------------------

    @Test
    fun multiFragment_largerThanOneMtu_roundTripsByteIdentical() {
        val frame = frameOf(500) // far larger than the 20-byte default ATT payload
        val maxPayload = 23 // tiny MTU → many fragments
        val fragments = GattFrameFramer.fragment(frame, maxPayload)

        assertTrue("frame must split into many fragments", fragments.size > 1)
        // Every fragment is within the payload budget and carries a consistent count.
        fragments.forEachIndexed { i, frag ->
            assertTrue("fragment $i within payload budget", frag.size <= maxPayload)
            assertEquals("idx", i, frag[0].toInt() and 0xFF)
            assertEquals("count", fragments.size, frag[1].toInt() and 0xFF)
        }

        val r = GattFrameFramer.Reassembler<Long>()
        var out: ByteArray? = null
        for (frag in fragments) out = r.accept(senderA, frag)
        assertArrayEquals(">1-MTU frame reassembles byte-identical", frame, out)
        assertEquals(0, r.pendingAssemblies)
    }

    @Test
    fun multiFragment_incompleteReturnsNullUntilComplete() {
        val frame = frameOf(200)
        val fragments = GattFrameFramer.fragment(frame, maxPayload = 23)
        val r = GattFrameFramer.Reassembler<Long>()

        for (i in 0 until fragments.size - 1) {
            assertNull("still incomplete after fragment $i", r.accept(senderA, fragments[i]))
        }
        assertEquals("one partial assembly in flight", 1, r.pendingAssemblies)
        val out = r.accept(senderA, fragments.last())
        assertArrayEquals(frame, out)
    }

    // ---- Out-of-order + duplicate -----------------------------------------------------

    @Test
    fun outOfOrderFragments_reassembleByteIdentical() {
        val frame = frameOf(300)
        val fragments = GattFrameFramer.fragment(frame, maxPayload = 23)
        val r = GattFrameFramer.Reassembler<Long>()

        var out: ByteArray? = null
        for (frag in fragments.shuffled(java.util.Random(42))) {
            out = r.accept(senderA, frag) ?: out
        }
        assertArrayEquals("out-of-order reassembly is byte-identical", frame, out)
    }

    @Test
    fun duplicateFragments_doNotCorruptOrDoubleCount() {
        val frame = frameOf(120)
        val fragments = GattFrameFramer.fragment(frame, maxPayload = 23)
        val r = GattFrameFramer.Reassembler<Long>()

        var out: ByteArray? = null
        for (frag in fragments) {
            // Deliver each fragment twice; the second is an idempotent re-fill.
            out = r.accept(senderA, frag) ?: out
            out = r.accept(senderA, frag) ?: out
        }
        assertArrayEquals("duplicates do not corrupt the reassembled frame", frame, out)
    }

    @Test
    fun concurrentSenders_areKeyedIndependently() {
        val frameA = frameOf(100, seed = 1)
        val frameB = frameOf(100, seed = 9)
        val fragsA = GattFrameFramer.fragment(frameA, maxPayload = 23)
        val fragsB = GattFrameFramer.fragment(frameB, maxPayload = 23)
        val r = GattFrameFramer.Reassembler<Long>()

        var outA: ByteArray? = null
        var outB: ByteArray? = null
        // Interleave the two senders' fragments.
        val max = maxOf(fragsA.size, fragsB.size)
        for (i in 0 until max) {
            fragsA.getOrNull(i)?.let { outA = r.accept(senderA, it) ?: outA }
            fragsB.getOrNull(i)?.let { outB = r.accept(senderB, it) ?: outB }
        }
        assertArrayEquals(frameA, outA)
        assertArrayEquals(frameB, outB)
    }

    // ---- Bounded-buffer drops (DoS guard) ---------------------------------------------

    @Test
    fun oversizeFrame_isDroppedObservably_noUnboundedGrowth() {
        val limits = GattFrameFramer.Limits(maxFragments = 64, maxFrameBytes = 50)
        val drops = mutableListOf<Pair<Long, GattFrameFramer.DropReason>>()
        val r = GattFrameFramer.Reassembler<Long>(limits, onDrop = { s, reason -> drops.add(s to reason) })

        // A 200-byte frame at 23-byte payload → many fragments whose total (200) > 50.
        val frame = frameOf(200)
        val fragments = GattFrameFramer.fragment(frame, maxPayload = 23)
        var out: ByteArray? = null
        for (frag in fragments) out = r.accept(senderA, frag) ?: out

        assertNull("oversize frame never completes", out)
        assertTrue(
            "oversize drop is observable",
            drops.any { it.second == GattFrameFramer.DropReason.OVERSIZE },
        )
        // The oversize frame is dropped before completing; any leftover partial assembly stays
        // bounded by the concurrency cap (no unbounded growth) — never exceeds 1 sender here.
        assertTrue("no unbounded growth — bounded by concurrency cap", r.pendingAssemblies <= 1)
    }

    @Test
    fun oversizeSingleFragment_isDropped() {
        val limits = GattFrameFramer.Limits(maxFrameBytes = 10)
        val drops = mutableListOf<GattFrameFramer.DropReason>()
        val r = GattFrameFramer.Reassembler<Long>(limits, onDrop = { _, reason -> drops.add(reason) })

        // A lone fragment (count=1) whose body exceeds the cap.
        val frag = ByteArray(2 + 50)
        frag[0] = 0 // idx
        frag[1] = 1 // count
        assertNull(r.accept(senderA, frag))
        assertTrue(drops.contains(GattFrameFramer.DropReason.OVERSIZE))
    }

    @Test
    fun tooManyDeclaredFragments_isDropped() {
        val limits = GattFrameFramer.Limits(maxFragments = 4)
        val drops = mutableListOf<GattFrameFramer.DropReason>()
        val r = GattFrameFramer.Reassembler<Long>(limits, onDrop = { _, reason -> drops.add(reason) })

        // Declares count=10 (> maxFragments 4).
        val frag = byteArrayOf(0, 10, 0xAA.toByte())
        assertNull(r.accept(senderA, frag))
        assertTrue(drops.contains(GattFrameFramer.DropReason.TOO_MANY_FRAGMENTS))
        assertEquals(0, r.pendingAssemblies)
    }

    @Test
    fun concurrentAssemblies_tableStaysBoundedAtCap() {
        val limits = GattFrameFramer.Limits(maxConcurrentAssemblies = 2)
        val drops = mutableListOf<Pair<Long, GattFrameFramer.DropReason>>()
        val r = GattFrameFramer.Reassembler<Long>(limits, onDrop = { s, reason -> drops.add(s to reason) })

        // Open three distinct partial assemblies (each count=2, only first fragment given). With
        // LRU-on-full, the third sender does NOT lock out — it evicts the oldest partial and is
        // admitted, but the table never exceeds the cap.
        fun firstFragOf(): ByteArray = byteArrayOf(0, 2, 0x01)
        assertNull(r.accept(1L, firstFragOf()))
        assertNull(r.accept(2L, firstFragOf()))
        assertNull(r.accept(3L, firstFragOf()))

        assertEquals("table bounded at the cap", 2, r.pendingAssemblies)
        assertTrue(
            "oldest partial evicted via LRU to admit the new sender",
            drops.any { it.second == GattFrameFramer.DropReason.EVICTED_LRU },
        )
    }

    // ---- Liveness DoS guard: TTL expiry + LRU-on-full eviction + clear() ---------------

    @Test
    fun partialAssembly_expiresByTtl_freesSlot_andNewSenderAccepted() {
        val clock = FakeClock()
        val limits = GattFrameFramer.Limits(
            maxConcurrentAssemblies = 1,
            assemblyTtlMillis = 1_000L,
        )
        val drops = mutableListOf<Pair<Long, GattFrameFramer.DropReason>>()
        val r = GattFrameFramer.Reassembler<Long>(limits, { s, reason -> drops.add(s to reason) }, clock)

        // Attacker opens a partial that never completes (count=3, only first fragment).
        assertNull(r.accept(senderA, byteArrayOf(0, 3, 0x01)))
        assertEquals(1, r.pendingAssemblies)

        // Before TTL: an honest second sender is still locked out by the cap (no room yet).
        // (We don't assert lockout here — we instead prove the stale partial is reclaimed.)
        clock.advance(1_000L) // advance to exactly the TTL → stale partial is expired

        // Honest sender's first fragment now triggers the sweep, freeing the stale slot.
        val frame = frameOf(60)
        val frags = GattFrameFramer.fragment(frame, maxPayload = 23)
        var out: ByteArray? = null
        for (f in frags) {
            out = r.accept(senderB, f) ?: out
            clock.advance(1) // keep the honest assembly fresh between its own fragments
        }

        assertTrue(
            "stale partial expired observably",
            drops.any { it == senderA to GattFrameFramer.DropReason.EXPIRED },
        )
        assertArrayEquals("honest sender reassembles after stale slot reclaimed", frame, out)
        assertEquals("only the completed honest frame left no partial", 0, r.pendingAssemblies)
    }

    @Test
    fun sweepExpired_dropsStalePartialsObservably() {
        val clock = FakeClock()
        val limits = GattFrameFramer.Limits(assemblyTtlMillis = 500L)
        val drops = mutableListOf<Pair<Long, GattFrameFramer.DropReason>>()
        val r = GattFrameFramer.Reassembler<Long>(limits, { s, reason -> drops.add(s to reason) }, clock)

        assertNull(r.accept(senderA, byteArrayOf(0, 2, 0x01)))
        assertEquals(1, r.pendingAssemblies)

        // Not yet stale.
        clock.advance(499L)
        assertEquals("not yet expired", 0, r.sweepExpired())
        assertEquals(1, r.pendingAssemblies)

        // Crosses the TTL boundary.
        clock.advance(1L)
        assertEquals("one partial expired", 1, r.sweepExpired())
        assertEquals(0, r.pendingAssemblies)
        assertTrue(drops.contains(senderA to GattFrameFramer.DropReason.EXPIRED))
    }

    @Test
    fun lruOnFull_evictsOldestPartial_admitsNewSender_notLockedOut() {
        val clock = FakeClock()
        // TTL large so eviction here is purely LRU-on-full, not TTL.
        val limits = GattFrameFramer.Limits(
            maxConcurrentAssemblies = 2,
            assemblyTtlMillis = 1_000_000L,
        )
        val drops = mutableListOf<Pair<Long, GattFrameFramer.DropReason>>()
        val r = GattFrameFramer.Reassembler<Long>(limits, { s, reason -> drops.add(s to reason) }, clock)

        // Fill the cap with two attacker partials; sender 1 is the oldest (least-recent).
        assertNull(r.accept(1L, byteArrayOf(0, 2, 0x01)))
        clock.advance(10)
        assertNull(r.accept(2L, byteArrayOf(0, 2, 0x02)))
        clock.advance(10)

        // Honest sender 3's first fragment evicts the OLDEST (sender 1) and is admitted.
        assertNull(r.accept(3L, byteArrayOf(0, 2, 0x03)))

        assertTrue(
            "least-recently-updated partial (sender 1) evicted via LRU",
            drops.contains(1L to GattFrameFramer.DropReason.EVICTED_LRU),
        )
        assertEquals("table still bounded at the cap", 2, r.pendingAssemblies)

        // Honest sender 3 can complete — not locked out.
        clock.advance(10)
        val out = r.accept(3L, byteArrayOf(1, 2, 0x04))
        assertArrayEquals(byteArrayOf(0x03, 0x04), out)
    }

    @Test
    fun clear_dropsAllPartials_andFreesTable() {
        val clock = FakeClock()
        val drops = mutableListOf<Pair<Long, GattFrameFramer.DropReason>>()
        val r = GattFrameFramer.Reassembler<Long>(
            GattFrameFramer.Limits(),
            { s, reason -> drops.add(s to reason) },
            clock,
        )

        assertNull(r.accept(senderA, byteArrayOf(0, 2, 0x01)))
        assertNull(r.accept(senderB, byteArrayOf(0, 3, 0x02)))
        assertEquals(2, r.pendingAssemblies)

        assertEquals("two partials discarded", 2, r.clear())
        assertEquals("table freed", 0, r.pendingAssemblies)
        assertTrue(drops.contains(senderA to GattFrameFramer.DropReason.CLEARED))
        assertTrue(drops.contains(senderB to GattFrameFramer.DropReason.CLEARED))

        // clear() is idempotent — a second call is a no-op.
        assertEquals(0, r.clear())
    }

    // ---- Garbled / partial ------------------------------------------------------------

    @Test
    fun garbledHeaderTooShort_isDroppedObservably() {
        val drops = mutableListOf<GattFrameFramer.DropReason>()
        val r = GattFrameFramer.Reassembler<Long>(onDrop = { _, reason -> drops.add(reason) })

        assertNull("1-byte buffer is below the 2-byte header", r.accept(senderA, byteArrayOf(0)))
        assertTrue(drops.contains(GattFrameFramer.DropReason.MALFORMED_HEADER))
    }

    @Test
    fun invalidIndex_isDroppedObservably() {
        val drops = mutableListOf<GattFrameFramer.DropReason>()
        val r = GattFrameFramer.Reassembler<Long>(onDrop = { _, reason -> drops.add(reason) })

        // count=0 is structurally invalid.
        assertNull(r.accept(senderA, byteArrayOf(0, 0)))
        // idx >= count.
        assertNull(r.accept(senderA, byteArrayOf(3, 2, 0x09)))
        assertTrue(drops.contains(GattFrameFramer.DropReason.INVALID_INDEX))
    }

    @Test
    fun countMismatchMidFrame_isDroppedObservably() {
        val drops = mutableListOf<GattFrameFramer.DropReason>()
        val r = GattFrameFramer.Reassembler<Long>(onDrop = { _, reason -> drops.add(reason) })

        assertNull(r.accept(senderA, byteArrayOf(0, 3, 0x01))) // declares count=3
        assertNull(r.accept(senderA, byteArrayOf(1, 4, 0x02))) // contradicts with count=4
        assertTrue(drops.contains(GattFrameFramer.DropReason.COUNT_MISMATCH))
        assertEquals("garbled partial evicted", 0, r.pendingAssemblies)
    }

    // ---- Fix 5 (TDD): slow-drip attack must NOT keep a partial alive forever -------------
    //
    // The slow-drip attack: an attacker sends one fragment just under the TTL window, then
    // another just under it, etc. — each fragment refreshes `updatedAtMillis` (the bug), so
    // the partial lives forever. The fix anchors TTL to creation time (`createdAtMillis`);
    // a partial that started more than TTL ago is expired even if it received a fragment
    // one millisecond ago.

    @Test
    fun slowDrip_fragmentsArrivingJustUnderTtl_doNotKeepSlotAliveForever() {
        val clock = FakeClock()
        val ttl = 1_000L
        val limits = GattFrameFramer.Limits(
            maxConcurrentAssemblies = 1,
            assemblyTtlMillis = ttl,
        )
        val drops = mutableListOf<Pair<Long, GattFrameFramer.DropReason>>()
        val r = GattFrameFramer.Reassembler<Long>(limits, { s, reason -> drops.add(s to reason) }, clock)

        // Attacker starts a 3-fragment assembly at t=0.
        assertNull(r.accept(senderA, byteArrayOf(0, 3, 0x01)))
        assertEquals(1, r.pendingAssemblies)

        // Fragment arrives at t=999 (1 ms under TTL) — still alive so far.
        clock.advance(999L)
        assertNull(r.accept(senderA, byteArrayOf(1, 3, 0x02)))

        // At t=1001 (1 ms past creation + TTL), the partial is stale by wall-clock even though
        // the last fragment was only 2 ms ago. With the buggy recency-refresh, this would NOT
        // expire. With the fix (creation-anchored TTL), it MUST expire.
        clock.advance(2L) // clock is now at 1001 ms, past the creation TTL

        // A new sender's fragment triggers the sweep. The attacker's slot must be gone.
        assertNull(r.accept(senderB, byteArrayOf(0, 2, 0x03)))

        assertTrue(
            "slow-drip partial must be expired by creation-anchored TTL",
            drops.any { it == senderA to GattFrameFramer.DropReason.EXPIRED },
        )
        assertEquals("attacker's partial slot must be freed", 1, r.pendingAssemblies)
    }

    @Test
    fun fragment_rejectsPayloadTooSmallForHeader() {
        assertThrows(IllegalArgumentException::class.java) {
            GattFrameFramer.fragment(frameOf(10), maxPayload = GattFrameFramer.HEADER_SIZE)
        }
    }

    @Test
    fun fragment_rejectsFrameNeedingMoreThanMaxFragments() {
        // At payload 3 (1 frame byte/fragment), a 300-byte frame needs 300 fragments > 255.
        assertThrows(IllegalArgumentException::class.java) {
            GattFrameFramer.fragment(frameOf(300), maxPayload = GattFrameFramer.HEADER_SIZE + 1)
        }
    }

    // ---- Inbound lifecycle gate (MeshGattDataPlane stop()/start() race, security MED) ---
    //
    // MeshGattDataPlane itself needs Android (Context/BluetoothManager, openGattServer) to
    // construct, so it is not JVM-constructible here. Its inbound lifecycle guard is factored
    // into the pure-Kotlin [MeshGattDataPlane.InboundLifecycleGate]; these tests exercise that
    // gate directly AND replay the exact deliverInbound post→stop→run sequence (deferring fake
    // dispatcher + real Reassembler + recording sink) to prove a fragment queued before stop()
    // and run after stop() neither creates a partial nor reaches the sink.

    /** Deferring dispatcher: captures posted work so the test controls when it runs. */
    private class DeferringDispatcher : CallbackDispatcher {
        val queued = ArrayDeque<() -> Unit>()
        override fun dispatch(block: () -> Unit) {
            queued.add(block)
        }
        fun drain() {
            while (queued.isNotEmpty()) queued.removeFirst().invoke()
        }
    }

    /**
     * Replays MeshGattDataPlane.deliverInbound's marshalling against a real gate + reassembler,
     * so the guard under test is byte-for-byte the production decision (capture generation at
     * post, re-check isRunnable at run).
     */
    private fun postInbound(
        gate: MeshGattDataPlane.InboundLifecycleGate,
        dispatcher: DeferringDispatcher,
        reassembler: GattFrameFramer.Reassembler<Long>,
        sink: (ByteArray) -> Unit,
        sender: Long,
        fragment: ByteArray,
    ) {
        val owned = fragment.copyOf()
        val postedGeneration = gate.currentGeneration()
        dispatcher.dispatch {
            if (!gate.isRunnable(postedGeneration)) return@dispatch
            val frame = reassembler.accept(sender, owned) ?: return@dispatch
            sink(frame)
        }
    }

    @Test
    fun gate_isRunnable_onlyWhenOpenAndSameGeneration() {
        val gate = MeshGattDataPlane.InboundLifecycleGate()
        gate.open()
        val gen = gate.currentGeneration()
        assertTrue("open + same generation is runnable", gate.isRunnable(gen))

        gate.close()
        assertTrue("closed gate is never runnable", !gate.isRunnable(gen))

        // A stop→start cycle advances the generation twice; stale work stays non-runnable even
        // though the gate is open again.
        gate.open()
        assertTrue("gate is open again after restart", gate.isOpen)
        assertTrue("stale generation after stop→start is not runnable", !gate.isRunnable(gen))
        assertTrue("fresh generation after restart is runnable", gate.isRunnable(gate.currentGeneration()))
    }

    @Test
    fun inboundPostedBeforeStop_runAfterStop_doesNotReachSinkOrCreatePartial_singleFragment() {
        val gate = MeshGattDataPlane.InboundLifecycleGate()
        val dispatcher = DeferringDispatcher()
        val reassembler = GattFrameFramer.Reassembler<Long>()
        val delivered = mutableListOf<ByteArray>()

        gate.open() // start()
        // A complete single-fragment frame is posted while started, but not yet run.
        val frame = frameOf(12)
        val frag = GattFrameFramer.fragment(frame, maxPayload = 64).single()
        postInbound(gate, dispatcher, reassembler, { delivered.add(it) }, senderA, frag)

        gate.close() // stop() happens BEFORE the queued work runs
        dispatcher.drain() // the pre-stop callback finally executes after stop()

        assertTrue("inboundSink must NOT be called for work that ran after stop()", delivered.isEmpty())
        assertEquals("no partial may be created after stop()", 0, reassembler.pendingAssemblies)
    }

    @Test
    fun inboundFirstFragmentBeforeStop_runAfterStop_createsNoPartial_multiFragment() {
        val gate = MeshGattDataPlane.InboundLifecycleGate()
        val dispatcher = DeferringDispatcher()
        val reassembler = GattFrameFramer.Reassembler<Long>()
        val delivered = mutableListOf<ByteArray>()

        gate.open()
        // Only the FIRST fragment of a multi-fragment frame is posted before stop(); if it ran
        // it would open a partial assembly — the exact "recreate a cleared partial" hazard.
        val frags = GattFrameFramer.fragment(frameOf(200), maxPayload = 23)
        assertTrue(frags.size > 1)
        postInbound(gate, dispatcher, reassembler, { delivered.add(it) }, senderA, frags.first())

        gate.close()
        dispatcher.drain()

        assertEquals("the dropped pre-stop fragment must not open a partial", 0, reassembler.pendingAssemblies)
        assertTrue("inboundSink must not be called", delivered.isEmpty())
    }

    @Test
    fun inboundPostedBeforeStop_runAfterRestart_isDropped_notMisattributedToNewLifecycle() {
        val gate = MeshGattDataPlane.InboundLifecycleGate()
        val dispatcher = DeferringDispatcher()
        val reassembler = GattFrameFramer.Reassembler<Long>()
        val delivered = mutableListOf<ByteArray>()

        gate.open()
        val frame = frameOf(12)
        val frag = GattFrameFramer.fragment(frame, maxPayload = 64).single()
        postInbound(gate, dispatcher, reassembler, { delivered.add(it) }, senderA, frag) // gen captured

        gate.close() // stop()
        gate.open()  // start() again (new lifecycle) BEFORE the stale callback runs
        dispatcher.drain()

        assertTrue("stale pre-stop work must not bleed into the new lifecycle's sink", delivered.isEmpty())
        assertEquals("stale work must not seed a partial in the new lifecycle", 0, reassembler.pendingAssemblies)
    }

    @Test
    fun inboundPostedAndRunWhileStarted_stillDelivers_guardDoesNotOverDrop() {
        // Sanity: the guard must not break the happy path — work posted and run within the same
        // open lifecycle still reassembles and reaches the sink.
        val gate = MeshGattDataPlane.InboundLifecycleGate()
        val dispatcher = DeferringDispatcher()
        val reassembler = GattFrameFramer.Reassembler<Long>()
        val delivered = mutableListOf<ByteArray>()

        gate.open()
        val frame = frameOf(12)
        val frag = GattFrameFramer.fragment(frame, maxPayload = 64).single()
        postInbound(gate, dispatcher, reassembler, { delivered.add(it) }, senderA, frag)
        dispatcher.drain() // runs while still open, same generation

        assertEquals("happy path delivers exactly one frame", 1, delivered.size)
        assertArrayEquals("delivered frame is byte-identical", frame, delivered.single())
        assertEquals(0, reassembler.pendingAssemblies)
    }
}
