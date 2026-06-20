package com.rajmaharjan.connection

import com.rajmaharjan.serialization.DeviceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

/**
 * Unit tests for [PeerRegistry] (T7) — RSSI tracking + RSSI→routing-cost mapping
 * (AC-4) and the fail-closed, thread-safe bond / authenticated-identity signal
 * (AC-28/AC-29). Pure JVM, no Android.
 */
class PeerRegistryTest {

    private val peerA: DeviceId = 0xAAAAL
    private val peerB: DeviceId = 0xBBBBL

    // ---- AC-4: RSSI tracked per peer + exposed as routing cost ----

    @Test
    fun `AC4 connect with rssi tracks rssi per peer`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Connected(peerA, rssi = -50))

        assertEquals(-50, registry.rssi(peerA))
        assertTrue(registry.connectedPeers().contains(peerA))
    }

    @Test
    fun `AC4 rssi reading updates latest rssi`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Connected(peerA, rssi = -50))
        registry.onEvent(ConnectionEvent.RssiReading(peerA, rssi = -70))

        assertEquals(-70, registry.rssi(peerA))
    }

    @Test
    fun `AC4 stronger rssi yields lower routing cost than weaker`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Connected(peerA, rssi = -40)) // strong
        registry.onEvent(ConnectionEvent.Connected(peerB, rssi = -90)) // weak

        val costStrong = registry.cost(peerA)
        val costWeak = registry.cost(peerB)

        assertTrue("stronger link must cost less", costStrong < costWeak)
        assertTrue("cost is non-negative", costStrong >= 0)
    }

    @Test
    fun `AC4 missing rssi reports finite worst-case cost not a throw`() {
        val registry = PeerRegistry()
        // unknown peer -> missing reading -> finite worst-case cost
        val cost = registry.cost(peerA)
        assertEquals(PeerRegistry.MISSING_RSSI_COST, cost)
        assertTrue(cost >= 0)
    }

    @Test
    fun `AC4 missing rssi cost is worse than weakest known link`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Connected(peerB, rssi = -120)) // below floor, clamps
        val weakestKnown = registry.cost(peerB)
        val missing = registry.cost(peerA)
        assertTrue("unknown link costs more than any known link", missing > weakestKnown)
    }

    @Test
    fun `AC4 rssi clamps to floor and ceiling`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Connected(peerA, rssi = 0))    // above ceiling
        registry.onEvent(ConnectionEvent.Connected(peerB, rssi = -200)) // below floor

        assertEquals(0, registry.cost(peerA)) // ceiling -> best, cost 0
        assertEquals(
            PeerRegistry.RSSI_CEILING_DBM - PeerRegistry.RSSI_FLOOR_DBM,
            registry.cost(peerB),
        )
    }

    @Test
    fun `disconnect keeps last known rssi`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Connected(peerA, rssi = -60))
        registry.onEvent(ConnectionEvent.Disconnected(peerA))

        assertEquals(-60, registry.rssi(peerA))
        assertFalse(registry.connectedPeers().contains(peerA))
    }

    // ---- AC-28/AC-29: bond / authenticated-identity signal ----

    @Test
    fun `AC28 bond event marks peer bonded isBonded flips true`() {
        val registry = PeerRegistry()
        assertFalse(registry.isBonded(peerA))

        registry.onEvent(ConnectionEvent.Bonded(peerA))

        assertTrue(registry.isBonded(peerA))
        assertTrue(registry.bondedPeers().contains(peerA))
    }

    @Test
    fun `AC29 bond removed flips isBonded false`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Bonded(peerA))
        assertTrue(registry.isBonded(peerA))

        registry.onEvent(ConnectionEvent.BondRemoved(peerA))

        assertFalse(registry.isBonded(peerA))
        assertFalse(registry.bondedPeers().contains(peerA))
    }

    @Test
    fun `fail-closed unknown peer reports isBonded false`() {
        val registry = PeerRegistry()
        assertFalse("unknown peer must be unbonded (fail-closed)", registry.isBonded(peerA))
    }

    @Test
    fun `fail-closed connected-but-unbonded peer reports isBonded false`() {
        val registry = PeerRegistry()
        // a mere connect (no bond event) is NOT authenticated identity
        registry.onEvent(ConnectionEvent.Connected(peerA, rssi = -50))
        assertFalse(registry.isBonded(peerA))
    }

    @Test
    fun `disconnect does not clear bond - known peer stays bonded for resume`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Bonded(peerA))
        registry.onEvent(ConnectionEvent.Disconnected(peerA))

        // AC-3 underpinning: bond survives a disconnect so reconnect needs no re-pair.
        assertTrue(registry.isBonded(peerA))
    }

    @Test
    fun `re-bond after removal restores isBonded`() {
        val registry = PeerRegistry()
        registry.onEvent(ConnectionEvent.Bonded(peerA))
        registry.onEvent(ConnectionEvent.BondRemoved(peerA))
        registry.onEvent(ConnectionEvent.Bonded(peerA))
        assertTrue(registry.isBonded(peerA))
    }

    @Test
    fun `usable as BondStatusProvider`() {
        val registry = PeerRegistry()
        val provider: com.rajmaharjan.security.BondStatusProvider = registry
        assertFalse(provider.isBonded(peerA))
        registry.onEvent(ConnectionEvent.Bonded(peerA))
        assertTrue(provider.isBonded(peerA))
    }

    @Test
    fun `usable as RssiCostSource`() {
        val registry = PeerRegistry()
        val source: com.rajmaharjan.routing.RssiCostSource = registry
        registry.onEvent(ConnectionEvent.Connected(peerA, rssi = -50))
        assertTrue(source.cost(peerA) >= 0)
    }

    // ---- Thread-safety: concurrent bond writes + reads of the trust signal ----

    @Test
    fun `concurrent bond events and reads stay consistent`() {
        val registry = PeerRegistry()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val ids: List<DeviceId> = (1L..200L).toList()
        try {
            val tasks = ids.map { id ->
                Runnable {
                    start.await()
                    registry.onEvent(ConnectionEvent.Bonded(id))
                    // interleave a read of a (possibly) other peer's signal
                    registry.isBonded(id)
                }
            }
            tasks.forEach { pool.submit(it) }
            start.countDown()
            pool.shutdown()
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }
        // every id we bonded must read back as bonded; no lost updates
        ids.forEach { assertTrue("id $it should be bonded", registry.isBonded(it)) }
        assertEquals(ids.size, registry.bondedPeers().size)
    }

    @Test
    fun `peer returns null for unknown id`() {
        val registry = PeerRegistry()
        assertNull(registry.peer(peerA))
    }
}
