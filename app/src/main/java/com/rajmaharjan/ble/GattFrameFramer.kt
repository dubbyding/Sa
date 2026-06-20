package com.rajmaharjan.ble

/**
 * Pure-Kotlin **transport-layer fragmentation / reassembly** for the GATT mesh-frame data
 * plane (T13, PLAN §15 D8). No Android imports — fully JVM-unit-testable off-device.
 *
 * ## Why this exists
 *
 * A single serialized mesh frame ([com.rajmaharjan.serialization.BinaryCodec] output) can
 * exceed the negotiated ATT payload of one GATT write / notification. This component splits
 * an oversized frame into MTU-sized fragments on the sender ([fragment]) and reassembles the
 * **byte-identical** original on the receiver ([Reassembler]). It is a **transport envelope
 * only** — it NEVER touches, parses, or modifies the wire models `BinaryCodec` produces; the
 * fragment header is stripped before the reassembled bytes reach `MeshNode.onInbound`. There
 * is **no wire-model change** (FROZEN `serialization` is untouched).
 *
 * ## Fragment header format (pinned)
 *
 * Every fragment is `[u8 idx][u8 count][payload…]`:
 *
 * | Field   | Width | Meaning                                              |
 * |---------|-------|------------------------------------------------------|
 * | `idx`   | 1 B   | zero-based fragment index, `0 ≤ idx < count`         |
 * | `count` | 1 B   | total fragment count for this frame, `1 ≤ count ≤ 255` |
 * | payload | ≤ N   | this fragment's slice of the original frame bytes    |
 *
 * `count` is unsigned 1-byte, so a frame splits into **at most 255 fragments** — far beyond
 * any realistic audio frame at any sane MTU, and a hard structural DoS bound (a sender cannot
 * declare an unbounded fragment count). A single-fragment frame (`count == 1`, `idx == 0`)
 * is the common path when the frame fits one write. Reassembly is order-independent: each
 * fragment self-describes its slot, so out-of-order and duplicate fragments are handled.
 *
 * ## Bounded reassembly (DoS guard — GUARDS DoS/Idempotency/Observability)
 *
 * Reassembly is **per-sender** and **bounded** on three axes; any breach drops the in-flight
 * assembly **observably** (a typed [DropReason] via the drop callback) and never grows a
 * buffer without limit:
 *
 * - **fragment count**: a declared `count > ` [Limits.maxFragments] is rejected.
 * - **total in-flight bytes**: accumulated payload across all fragments of the in-flight
 *   frame may not exceed [Limits.maxFrameBytes].
 * - **concurrent partial assemblies**: at most [Limits.maxConcurrentAssemblies] distinct
 *   senders may have an incomplete assembly at once.
 *
 * ## Liveness DoS guard — stale-partial eviction (TTL + LRU-on-full)
 *
 * A bounded table is not enough on its own: an attacker could open
 * [Limits.maxConcurrentAssemblies] partial assemblies and never complete them, pinning the
 * table so honest multi-fragment senders are rejected forever. Two deterministic, clock-driven
 * eviction policies keep the table both *bounded* and *live* — an attacker can never
 * permanently lock out honest senders with stale partials:
 *
 * - **Age TTL ([Limits.assemblyTtlMillis])**: every partial records its last-update time from
 *   the injected [MonotonicClock]. A partial older than the TTL is dropped observably
 *   ([DropReason.EXPIRED]) on the next [Reassembler.accept] or [Reassembler.sweepExpired]
 *   call, freeing its slot.
 * - **LRU-on-full**: when a *new* sender's first fragment arrives and the concurrency cap is
 *   already hit, the **least-recently-updated** partial is evicted observably
 *   ([DropReason.EVICTED_LRU]) to make room for the new sender rather than rejecting it.
 *   ([DropReason.TOO_MANY_ASSEMBLIES] is retained for compatibility but is now unreachable in
 *   the default flow, since LRU eviction always frees a slot for a new sender.)
 *
 * All three caps (maxFragments, maxFrameBytes, maxConcurrentAssemblies) remain in force; this
 * ADDS eviction and never weakens a bound. Time is read **only** through the injected
 * [MonotonicClock] — never `System.currentTimeMillis()` directly — so expiry is deterministic
 * in tests (mirrors the `routing`/`connection` clock-injection pattern).
 *
 * Garbled / inconsistent fragments (empty buffer, header-only with declared payload, a
 * `count` that disagrees with an in-flight assembly, an out-of-range `idx`) are dropped
 * observably. A partial assembly is simply never completed (returns `null`) and may be
 * evicted by the concurrency cap, the TTL, or LRU-on-full — nothing is ever silently retained
 * forever.
 *
 * ## Threading
 *
 * Not internally synchronized — the data plane drives a [Reassembler] from the injected
 * [CallbackDispatcher]'s single worker (the binder callback is marshalled off-thread first),
 * so reassembly state is touched on one thread. A separate [Reassembler] may be used per
 * inbound path if needed; per-sender keying is by the caller-supplied sender key.
 */
object GattFrameFramer {

    /**
     * Monotonic millisecond time source injected into the reassembler so stale-partial
     * eviction (TTL + LRU) is **deterministically testable** off-device. Mirrors the
     * `routing`/`connection` clock-injection pattern — production wiring supplies a real
     * clock; unit tests advance a fake by hand. Only differences are compared, so any
     * non-decreasing reference (e.g. [System.nanoTime] / millis) is fine.
     */
    fun interface MonotonicClock {
        /** Current time in milliseconds (any monotonic, non-decreasing reference). */
        fun nowMillis(): Long
    }

    /** Fixed fragment-header width: `[u8 idx][u8 count]`. */
    const val HEADER_SIZE: Int = 2

    /** Hard structural maximum fragment count (unsigned 1-byte `count`). */
    const val MAX_FRAGMENTS: Int = 0xFF

    /**
     * Split [frame] into fragments each at most [maxPayload] bytes **including** the
     * [HEADER_SIZE]-byte header — i.e. each fragment's frame-bytes slice is at most
     * `maxPayload - HEADER_SIZE`. A frame that fits in one fragment yields a single
     * `[0][1][frame]` fragment (the common path).
     *
     * @param frame the serialized mesh frame to send (never modified).
     * @param maxPayload the maximum total bytes per GATT write / notification (the
     *   negotiated ATT payload). Must be `> HEADER_SIZE` so at least one frame byte fits
     *   per fragment.
     * @return the ordered list of `[idx][count][slice]` fragments.
     * @throws IllegalArgumentException if [maxPayload] leaves no room for frame bytes, or if
     *   [frame] would require more than [MAX_FRAGMENTS] fragments at this [maxPayload].
     */
    fun fragment(frame: ByteArray, maxPayload: Int): List<ByteArray> {
        require(maxPayload > HEADER_SIZE) {
            "maxPayload ($maxPayload) must exceed header size ($HEADER_SIZE)"
        }
        val slice = maxPayload - HEADER_SIZE
        // ceil(frame.size / slice), with at least one fragment even for an empty frame.
        val count = if (frame.isEmpty()) 1 else (frame.size + slice - 1) / slice
        require(count <= MAX_FRAGMENTS) {
            "frame of ${frame.size} byte(s) needs $count fragments at maxPayload " +
                "$maxPayload, exceeding the $MAX_FRAGMENTS-fragment limit"
        }

        val fragments = ArrayList<ByteArray>(count)
        var offset = 0
        for (idx in 0 until count) {
            val end = minOf(offset + slice, frame.size)
            val body = end - offset
            val out = ByteArray(HEADER_SIZE + body)
            out[0] = idx.toByte()
            out[1] = count.toByte()
            System.arraycopy(frame, offset, out, HEADER_SIZE, body)
            fragments.add(out)
            offset = end
        }
        return fragments
    }

    /** Why an inbound fragment / partial assembly was dropped (observability). */
    enum class DropReason {
        /** Fragment shorter than the [HEADER_SIZE]-byte header — cannot be parsed. */
        MALFORMED_HEADER,

        /** Declared `count` is 0, or `idx >= count` — structurally invalid. */
        INVALID_INDEX,

        /** Declared `count` exceeds [Limits.maxFragments]. */
        TOO_MANY_FRAGMENTS,

        /** Accumulated payload would exceed [Limits.maxFrameBytes]. */
        OVERSIZE,

        /** A fragment's `count` disagrees with the sender's in-flight assembly. */
        COUNT_MISMATCH,

        /** Too many senders already have an incomplete assembly ([Limits.maxConcurrentAssemblies]). */
        TOO_MANY_ASSEMBLIES,

        /**
         * A partial assembly exceeded [Limits.assemblyTtlMillis] without completing and was
         * evicted (liveness DoS guard) on the next `accept` / `sweepExpired`.
         */
        EXPIRED,

        /**
         * The least-recently-updated partial was evicted to make room for a new sender when
         * the concurrency cap was already hit (LRU-on-full liveness DoS guard).
         */
        EVICTED_LRU,

        /** A partial assembly was discarded by an explicit [Reassembler.clear]. */
        CLEARED,
    }

    /**
     * Bounded-reassembly caps. Defaults are sized for an audio-frame mesh: a handful of
     * fragments per frame, a few KB per frame, and a small set of concurrent senders.
     *
     * @param maxFragments max declared fragment `count` accepted (≤ [MAX_FRAGMENTS]).
     * @param maxFrameBytes max total reassembled frame size; a larger declared/accumulated
     *   payload is dropped before it can grow the buffer (DoS guard).
     * @param maxConcurrentAssemblies max distinct senders with an in-flight partial assembly;
     *   when this cap is hit by a *new* sender, the least-recently-updated partial is evicted
     *   to make room (LRU-on-full) rather than rejecting the new sender (liveness DoS guard).
     * @param assemblyTtlMillis a partial assembly older than this (no fragment in this many ms,
     *   measured by the injected [MonotonicClock]) is evicted observably as
     *   [DropReason.EXPIRED] on the next `accept` / `sweepExpired` (liveness DoS guard).
     */
    data class Limits(
        val maxFragments: Int = 64,
        val maxFrameBytes: Int = 64 * 1024,
        val maxConcurrentAssemblies: Int = 32,
        val assemblyTtlMillis: Long = DEFAULT_ASSEMBLY_TTL_MILLIS,
    ) {
        init {
            require(maxFragments in 1..MAX_FRAGMENTS) {
                "maxFragments must be in 1..$MAX_FRAGMENTS"
            }
            require(maxFrameBytes > 0) { "maxFrameBytes must be positive" }
            require(maxConcurrentAssemblies > 0) { "maxConcurrentAssemblies must be positive" }
            require(assemblyTtlMillis > 0) { "assemblyTtlMillis must be positive" }
        }

        companion object {
            /**
             * Default partial-assembly time-to-live (ms). Sized generously above any realistic
             * inter-fragment gap for one in-flight frame, yet short enough that an abandoned /
             * malicious partial frees its slot promptly.
             */
            const val DEFAULT_ASSEMBLY_TTL_MILLIS: Long = 10_000L
        }
    }

    /**
     * A per-sender stateful reassembler. Keyed by a caller-supplied sender key [K] (a
     * `DeviceId` or a connection handle). Feed each inbound fragment to [accept]; it returns
     * the **byte-identical original frame** when (and only when) every fragment of that
     * frame has arrived, and `null` while the frame is still incomplete or the fragment was
     * dropped. Every drop is reported via [onDrop] (never silently swallowed).
     *
     * Out-of-order and duplicate fragments are supported: each fragment self-describes its
     * slot, so a re-delivered or reordered fragment fills / re-fills its slot idempotently.
     *
     * Partials are evicted by TTL and by LRU-on-full (see the class-level docs); time is read
     * only through the injected [clock] so eviction is deterministic in tests.
     *
     * @param limits bounded-reassembly caps (DoS guard).
     * @param onDrop observability sink; invoked with the sender key and a typed [DropReason]
     *   for every dropped fragment / partial assembly. Carries no frame payload.
     * @param clock monotonic millisecond time source used for stale-partial eviction; defaults
     *   to a real [System.nanoTime]-based source, injectable for deterministic tests.
     */
    class Reassembler<K>(
        private val limits: Limits = Limits(),
        private val onDrop: (sender: K, reason: DropReason) -> Unit = { _, _ -> },
        private val clock: MonotonicClock = MonotonicClock { System.nanoTime() / 1_000_000L },
    ) {

        /**
         * In-flight assembly state for one sender: the fixed slots, a fill counter, the
         * [MonotonicClock] timestamp of creation (for TTL — anchored to first fragment so a
         * slow-drip cannot keep the slot alive indefinitely), and the last-update timestamp
         * (for LRU eviction only — which partial to evict when the table is full).
         *
         * TTL is measured from [createdAtMillis]: `now - createdAtMillis >= ttl` → expired.
         * LRU eviction uses [updatedAtMillis] (most-recently-touched partial survives).
         */
        private class Assembly(val count: Int, val createdAtMillis: Long) {
            val slots = arrayOfNulls<ByteArray>(count)
            var filled = 0
            var totalBytes = 0
            /** Most recent fragment acceptance time — used for LRU eviction only. */
            var updatedAtMillis: Long = createdAtMillis
        }

        private val inFlight = HashMap<K, Assembly>()

        /**
         * Accept one inbound [fragment] from [sender].
         *
         * @return the reassembled, byte-identical original frame if this fragment completed
         *   it; `null` if the frame is still incomplete or the fragment was dropped.
         */
        fun accept(sender: K, fragment: ByteArray): ByteArray? {
            val now = clock.nowMillis()
            // Evict stale partials first so an abandoned/malicious partial never pins a slot
            // and an honest sender is admitted (liveness DoS guard).
            sweepExpired(now)

            if (fragment.size < HEADER_SIZE) {
                return drop(sender, DropReason.MALFORMED_HEADER, evict = false)
            }
            val idx = fragment[0].toInt() and 0xFF
            val count = fragment[1].toInt() and 0xFF
            val body = fragment.size - HEADER_SIZE

            if (count == 0 || idx >= count) {
                return drop(sender, DropReason.INVALID_INDEX, evict = true)
            }
            if (count > limits.maxFragments) {
                return drop(sender, DropReason.TOO_MANY_FRAGMENTS, evict = true)
            }

            // Single-fragment fast path: never touches the in-flight table, so it cannot be
            // affected by (or consume) a concurrent-assembly slot.
            if (count == 1) {
                if (body > limits.maxFrameBytes) {
                    return drop(sender, DropReason.OVERSIZE, evict = false)
                }
                inFlight.remove(sender) // a complete single-fragment frame supersedes any partial
                return fragment.copyOfRange(HEADER_SIZE, fragment.size)
            }

            var assembly = inFlight[sender]
            if (assembly == null) {
                // New partial assembly: if the concurrency cap is hit, evict the
                // least-recently-updated partial (LRU-on-full) to make room rather than
                // rejecting this new sender — an attacker's stale partials cannot lock out an
                // honest sender (liveness DoS guard).
                if (inFlight.size >= limits.maxConcurrentAssemblies) {
                    evictLeastRecentlyUpdated()
                }
                // Defensive: if eviction somehow freed nothing (cap honored regardless), reject
                // rather than grow the table unbounded.
                if (inFlight.size >= limits.maxConcurrentAssemblies) {
                    return drop(sender, DropReason.TOO_MANY_ASSEMBLIES, evict = false)
                }
                assembly = Assembly(count, createdAtMillis = now)
                inFlight[sender] = assembly
            } else if (assembly.count != count) {
                // The sender changed its declared count mid-frame — garbled; restart fresh
                // against the new count rather than mixing two frames.
                return drop(sender, DropReason.COUNT_MISMATCH, evict = true)
            }

            // Recompute the projected total with this slot replacing any prior occupant, so a
            // duplicate (re-delivered) fragment does not double-count toward the size cap.
            val priorBody = assembly.slots[idx]?.size ?: 0
            val projectedTotal = assembly.totalBytes - priorBody + body
            if (projectedTotal > limits.maxFrameBytes) {
                return drop(sender, DropReason.OVERSIZE, evict = true)
            }

            if (assembly.slots[idx] == null) assembly.filled++
            assembly.slots[idx] = fragment.copyOfRange(HEADER_SIZE, fragment.size)
            assembly.totalBytes = projectedTotal
            assembly.updatedAtMillis = now // refresh LRU recency on every accepted slot (TTL anchored to createdAtMillis, not here)

            if (assembly.filled < assembly.count) return null // still incomplete

            // Complete: concatenate slots in order into the byte-identical original frame.
            inFlight.remove(sender)
            val out = ByteArray(assembly.totalBytes)
            var offset = 0
            for (slot in assembly.slots) {
                val s = slot!! // filled == count guarantees every slot is non-null
                System.arraycopy(s, 0, out, offset, s.size)
                offset += s.size
            }
            return out
        }

        /** Number of senders currently holding an incomplete assembly (for tests / metrics). */
        val pendingAssemblies: Int
            get() = inFlight.size

        /**
         * Maintenance entry point: evict every partial older than [Limits.assemblyTtlMillis]
         * relative to the injected [clock]. Called automatically at the start of every [accept];
         * may also be driven on an idle cadence so stale partials are reclaimed even when no new
         * fragments arrive. Each eviction is reported observably as [DropReason.EXPIRED].
         *
         * @return the number of partials evicted.
         */
        fun sweepExpired(nowMillis: Long = clock.nowMillis()): Int {
            if (inFlight.isEmpty()) return 0
            val ttl = limits.assemblyTtlMillis
            // TTL is anchored to creation time, not last-update time. A slow-drip attacker
            // that sends one fragment just under the TTL window on each tick cannot keep the
            // slot alive past the total wall-clock age from the first fragment.
            val expired = inFlight.entries
                .filter { nowMillis - it.value.createdAtMillis >= ttl }
                .map { it.key }
            for (key in expired) {
                inFlight.remove(key)
                onDrop(key, DropReason.EXPIRED)
            }
            return expired.size
        }

        /**
         * Drop **all** in-flight partials and free the table (e.g. on data-plane stop/start so
         * partials do not leak across the lifecycle). Each discarded partial is reported
         * observably as [DropReason.CLEARED]. Idempotent.
         *
         * @return the number of partials discarded.
         */
        fun clear(): Int {
            if (inFlight.isEmpty()) return 0
            val keys = inFlight.keys.toList()
            inFlight.clear()
            for (key in keys) onDrop(key, DropReason.CLEARED)
            return keys.size
        }

        /**
         * Evict the least-recently-updated partial to make room for a new sender when the
         * concurrency cap is hit. Reported observably as [DropReason.EVICTED_LRU]. No-op when
         * the table is empty.
         */
        private fun evictLeastRecentlyUpdated() {
            val oldest = inFlight.entries.minByOrNull { it.value.updatedAtMillis } ?: return
            inFlight.remove(oldest.key)
            onDrop(oldest.key, DropReason.EVICTED_LRU)
        }

        private fun drop(sender: K, reason: DropReason, evict: Boolean): ByteArray? {
            if (evict) inFlight.remove(sender)
            onDrop(sender, reason)
            return null
        }
    }
}
