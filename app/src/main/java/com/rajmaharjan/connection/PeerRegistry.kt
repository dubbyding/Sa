package com.rajmaharjan.connection

import com.rajmaharjan.routing.RssiCostSource
import com.rajmaharjan.security.BondStatusProvider
import com.rajmaharjan.serialization.DeviceId
import java.util.concurrent.ConcurrentHashMap

/**
 * Authoritative registry of connected/known peers, their live **RSSI**, and the
 * **authenticated-identity (bond)** signal for the BLE mesh (T7). Pure-Kotlin — no
 * Android imports — so it is JVM-unit-testable; the real events arrive from T8 via
 * [ConnectionEventSource].
 *
 * It plays three roles:
 *
 * 1. **Peer/RSSI tracking** — records per-peer connection state and the latest RSSI
 *    reading (AC-4).
 * 2. **RSSI → routing cost** ([RssiCostSource]) — maps RSSI (dBm) to a finite, non-
 *    negative link cost (lower = stronger) consumed by `routing` (T4). A peer with no
 *    current reading reports a finite worst-case cost rather than throwing.
 * 3. **Single owner of the bond signal** ([BondStatusProvider]) — the *only* place
 *    `isBonded(deviceId)` is decided. `security`/wiring gate `PeerKeyStore.install` on
 *    it (AC-28/AC-29). It is **fail-closed**: any peer without an explicit current
 *    [ConnectionEvent.Bonded] reports `false`.
 *
 * ## Thread-safety (R1, HIGH risk)
 *
 * The bond signal is read by the security gate possibly from a different coroutine /
 * thread than the one feeding BLE events. All mutable state therefore lives in
 * [ConcurrentHashMap]s and bond reads/writes are single-key atomic operations. A read
 * of `isBonded` and a write from a bond event can never observe a torn value: each is
 * an atomic per-key map operation. There is no compound check-then-act on the bond
 * signal, so no external lock is required for correctness of the trust verdict.
 *
 * ## Bond ↔ deviceId mapping
 *
 * The bond is tracked **against the `deviceId`** the emitter (T8) resolved the bonded
 * address to. This registry keys purely on [DeviceId]; the address↔id resolution is
 * the transport's responsibility (it owns the raw BLE address). [bondedPeers] exposes
 * exactly the set of currently-bonded ids for diagnostics/wiring.
 */
class PeerRegistry : RssiCostSource, BondStatusProvider {

    /** Per-peer mutable view: latest connection + RSSI state. Concurrent for safe reads. */
    private val peers = ConcurrentHashMap<DeviceId, PeerState>()

    /**
     * Currently-bonded ids. A key is present **iff** the peer is bonded; presence is the
     * truth. We use a concurrent set (backed by a map) so the security gate's
     * [isBonded] read is an atomic single-key lookup, independent of [peers] mutation.
     */
    private val bonded = ConcurrentHashMap.newKeySet<DeviceId>()

    /** Immutable snapshot of one peer's tracked connection state. */
    data class PeerState(
        val deviceId: DeviceId,
        val connected: Boolean,
        /** Latest RSSI in dBm, or `null` if none observed yet. */
        val rssi: Int?,
    )

    /**
     * Apply one [ConnectionEvent] to the registry. The single mutation entry-point; the
     * owning wiring subscribes this to a [ConnectionEventSource].
     *
     * - [ConnectionEvent.Connected] marks the peer connected and stores any RSSI.
     * - [ConnectionEvent.Disconnected] marks it disconnected but **keeps** RSSI and
     *   **never** clears the bond (a known peer returns without re-pairing — AC-3).
     * - [ConnectionEvent.RssiReading] updates the latest RSSI (AC-4).
     * - [ConnectionEvent.Bonded] flips [isBonded] to `true` (AC-28).
     * - [ConnectionEvent.BondRemoved] flips [isBonded] to `false` (AC-29, fail-closed).
     */
    fun onEvent(event: ConnectionEvent) {
        when (event) {
            is ConnectionEvent.Connected ->
                peers.compute(event.deviceId) { id, prev ->
                    PeerState(id, connected = true, rssi = event.rssi ?: prev?.rssi)
                }

            is ConnectionEvent.Disconnected ->
                peers.compute(event.deviceId) { id, prev ->
                    PeerState(id, connected = false, rssi = prev?.rssi)
                }

            is ConnectionEvent.RssiReading ->
                peers.compute(event.deviceId) { id, prev ->
                    PeerState(id, connected = prev?.connected ?: false, rssi = event.rssi)
                }

            is ConnectionEvent.Bonded -> bonded.add(event.deviceId)

            is ConnectionEvent.BondRemoved -> bonded.remove(event.deviceId)
        }
    }

    /** @return immutable snapshot of [deviceId]'s tracked state, or `null` if unknown. */
    fun peer(deviceId: DeviceId): PeerState? = peers[deviceId]

    /** @return latest RSSI (dBm) for [deviceId], or `null` if none observed. */
    fun rssi(deviceId: DeviceId): Int? = peers[deviceId]?.rssi

    /** @return snapshot of ids currently considered connected. */
    fun connectedPeers(): Set<DeviceId> =
        peers.values.asSequence().filter { it.connected }.map { it.deviceId }.toSet()

    /** @return snapshot of currently-bonded ids (the bonded address↔id set). */
    fun bondedPeers(): Set<DeviceId> = bonded.toSet()

    /**
     * Authenticated-identity verdict (AC-28/AC-29). **Fail-closed**: returns `true`
     * only when an explicit, not-yet-removed [ConnectionEvent.Bonded] is on record for
     * [deviceId]; any unknown, unbonded, or bond-removed peer returns `false`.
     *
     * Single-key atomic read — safe for concurrent calls from the security gate.
     */
    override fun isBonded(deviceId: DeviceId): Boolean = bonded.contains(deviceId)

    /**
     * RSSI-derived link cost for routing (AC-4, [RssiCostSource]). Lower cost = stronger
     * link.
     *
     * Mapping: RSSI in dBm is clamped to `[`[RSSI_FLOOR_DBM]`, `[RSSI_CEILING_DBM]`]`
     * (typical BLE range ≈ −100…−30 dBm) and shifted so a stronger (closer-to-0) signal
     * yields a smaller cost. `cost = ceiling − clamped`, giving `0` at the ceiling
     * (strongest) up to [MISSING_RSSI_COST]−1 at the floor (weakest). A peer with **no**
     * current reading returns [MISSING_RSSI_COST] (a finite worst-case — link present but
     * unknown), never a throw and never negative, satisfying the [RssiCostSource]
     * contract.
     */
    override fun cost(neighbourId: DeviceId): Int {
        val rssi = peers[neighbourId]?.rssi ?: return MISSING_RSSI_COST
        val clamped = rssi.coerceIn(RSSI_FLOOR_DBM, RSSI_CEILING_DBM)
        // ceiling - clamped: 0 at ceiling (strongest) .. (ceiling-floor) at floor (weakest).
        return RSSI_CEILING_DBM - clamped
    }

    companion object {
        /** Strongest RSSI we map (dBm). At/above this the link cost is `0` (best). */
        const val RSSI_CEILING_DBM: Int = -30

        /** Weakest RSSI we map (dBm). At/below this the link cost is the max finite cost. */
        const val RSSI_FLOOR_DBM: Int = -100

        /**
         * Cost reported for a peer with no current RSSI reading: one worse than the
         * weakest mappable signal, so an unknown link is always costed above any known
         * one yet stays finite and non-negative (link present but weak/unknown).
         */
        const val MISSING_RSSI_COST: Int = RSSI_CEILING_DBM - RSSI_FLOOR_DBM + 1
    }
}
