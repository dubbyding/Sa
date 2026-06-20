package com.rajmaharjan.ui.viewmodel

import com.rajmaharjan.MeshNode
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.DeviceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for the pure [StateMappers] (T10).
 *
 * These tests are the enforced quality gate for the UI build. Every mapper is tested
 * exhaustively against its DESIGN.md §4 spec. No Android deps; no coroutines needed.
 */
class StateMappersTest {

    // =========================================================================
    // signalBucket — RSSI → SignalBucket (DESIGN.md §4 S4)
    // =========================================================================
    //
    // Spec: ≥ -55 = FOUR, -55..-67 = THREE, -67..-80 = TWO, < -80 = ONE, null = NONE.
    // Boundary convention: "stronger (higher) bucket owns the shared endpoint".
    //   -55 belongs to FOUR (not THREE), -67 belongs to THREE (not TWO), -80 belongs to TWO (not ONE).
    //
    // Implementation: rssiDbm >= -55 → FOUR; >= -67 → THREE; >= -80 → TWO; else → ONE.
    // This matches DESIGN.md: -55 → FOUR (FOUR owns the -55 boundary), -67 → THREE (THREE owns
    // the -67 boundary), -80 → TWO (TWO owns the -80 boundary). NO DEVIATION FOUND.

    @Test fun `null rssi maps to NONE`() {
        assertEquals(SignalBucket.NONE, StateMappers.signalBucket(null))
    }

    // FOUR bucket: >= -55
    @Test fun `minus 55 maps to FOUR — FOUR owns the shared endpoint`() {
        assertEquals(SignalBucket.FOUR, StateMappers.signalBucket(-55))
    }

    @Test fun `minus 54 maps to FOUR — above the shared endpoint`() {
        assertEquals(SignalBucket.FOUR, StateMappers.signalBucket(-54))
    }

    @Test fun `0 dBm maps to FOUR`() {
        assertEquals(SignalBucket.FOUR, StateMappers.signalBucket(0))
    }

    @Test fun `1 dBm maps to FOUR`() {
        assertEquals(SignalBucket.FOUR, StateMappers.signalBucket(1))
    }

    // THREE bucket: -56..-67 (FOUR owns -55, THREE owns -67)
    @Test fun `minus 56 maps to THREE — first step below FOUR`() {
        assertEquals(SignalBucket.THREE, StateMappers.signalBucket(-56))
    }

    @Test fun `minus 67 maps to THREE — THREE owns the shared endpoint with TWO`() {
        assertEquals(SignalBucket.THREE, StateMappers.signalBucket(-67))
    }

    @Test fun `minus 66 maps to THREE — within the THREE range`() {
        assertEquals(SignalBucket.THREE, StateMappers.signalBucket(-66))
    }

    // TWO bucket: -68..-80 (THREE owns -67, TWO owns -80)
    @Test fun `minus 68 maps to TWO — first step below THREE`() {
        assertEquals(SignalBucket.TWO, StateMappers.signalBucket(-68))
    }

    @Test fun `minus 80 maps to TWO — TWO owns the shared endpoint with ONE`() {
        assertEquals(SignalBucket.TWO, StateMappers.signalBucket(-80))
    }

    @Test fun `minus 79 maps to TWO — within the TWO range`() {
        assertEquals(SignalBucket.TWO, StateMappers.signalBucket(-79))
    }

    // ONE bucket: < -80
    @Test fun `minus 81 maps to ONE — first step below TWO`() {
        assertEquals(SignalBucket.ONE, StateMappers.signalBucket(-81))
    }

    @Test fun `minus 100 maps to ONE — deep weak signal`() {
        assertEquals(SignalBucket.ONE, StateMappers.signalBucket(-100))
    }

    @Test fun `Int MIN_VALUE maps to ONE`() {
        assertEquals(SignalBucket.ONE, StateMappers.signalBucket(Int.MIN_VALUE))
    }

    // Boundary sanity: confirm neighbors of shared endpoints differ
    @Test fun `boundary minus 55 and minus 56 are in different buckets`() {
        assertNotEquals(StateMappers.signalBucket(-55), StateMappers.signalBucket(-56))
    }

    @Test fun `boundary minus 67 and minus 68 are in different buckets`() {
        assertNotEquals(StateMappers.signalBucket(-67), StateMappers.signalBucket(-68))
    }

    @Test fun `boundary minus 80 and minus 81 are in different buckets`() {
        assertNotEquals(StateMappers.signalBucket(-80), StateMappers.signalBucket(-81))
    }

    // =========================================================================
    // reducePeers — ConnectionEvent → peer map (AC-UI-19/20/21)
    // =========================================================================

    private val peerA: DeviceId = 0x1111_0000_0000_1111L
    private val peerB: DeviceId = 0x2222_0000_0000_2222L
    private val emptyMap: Map<DeviceId, StateMappers.PeerAccumulator> = emptyMap()

    @Test fun `Connected adds peer as connected`() {
        val map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        val acc = map[peerA]!!
        assertTrue(acc.connected)
        assertEquals(peerA, acc.deviceId)
    }

    @Test fun `Connected with rssi populates rssi`() {
        val map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA, rssi = -65))
        assertEquals(-65, map[peerA]!!.rssiDbm)
    }

    @Test fun `Connected without rssi leaves rssi null when no prior rssi`() {
        val map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        assertEquals(null, map[peerA]!!.rssiDbm)
    }

    @Test fun `Connected preserves prior rssi when new Connected carries no rssi`() {
        val withRssi = StateMappers.reducePeers(emptyMap, ConnectionEvent.RssiReading(peerA, -70))
        val reconnected = StateMappers.reducePeers(withRssi, ConnectionEvent.Connected(peerA))
        assertEquals(-70, reconnected[peerA]!!.rssiDbm)
    }

    @Test fun `Disconnected marks peer disconnected but retains rssi`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA, rssi = -60))
        map = StateMappers.reducePeers(map, ConnectionEvent.Disconnected(peerA))
        val acc = map[peerA]!!
        assertFalse(acc.connected)
        assertEquals(-60, acc.rssiDbm)
    }

    @Test fun `Disconnected retains bond state`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.Bonded(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.Disconnected(peerA))
        assertTrue(map[peerA]!!.bonded)
    }

    @Test fun `RssiReading updates rssi on existing peer`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.RssiReading(peerA, -72))
        assertEquals(-72, map[peerA]!!.rssiDbm)
    }

    @Test fun `RssiReading updates rssi bucket accordingly`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.RssiReading(peerA, -80))
        val row = StateMappers.toPeerRow(map[peerA]!!)
        assertEquals(SignalBucket.TWO, row.signal)
    }

    @Test fun `Bonded sets bonded flag`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.Bonded(peerA))
        assertTrue(map[peerA]!!.bonded)
    }

    @Test fun `BondRemoved clears bonded flag`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.Bonded(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.BondRemoved(peerA))
        assertFalse(map[peerA]!!.bonded)
    }

    @Test fun `events for distinct peers do not collide`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.Connected(peerB, rssi = -55))
        assertTrue(map[peerA]!!.connected)
        assertTrue(map[peerB]!!.connected)
        assertEquals(-55, map[peerB]!!.rssiDbm)
        assertEquals(null, map[peerA]!!.rssiDbm)
    }

    @Test fun `RssiReading after Connected updates rssi without duplication`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA, rssi = -70))
        map = StateMappers.reducePeers(map, ConnectionEvent.RssiReading(peerA, -55))
        assertEquals(1, map.size)
        assertEquals(-55, map[peerA]!!.rssiDbm)
    }

    @Test fun `Connected twice for same peer deduplicates to size 1`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Connected(peerA, rssi = -70))
        map = StateMappers.reducePeers(map, ConnectionEvent.Connected(peerA, rssi = -65))
        assertEquals(1, map.size)
        assertEquals(-65, map[peerA]!!.rssiDbm)
        assertTrue(map[peerA]!!.connected)
    }

    @Test fun `event order matters — Bonded then BondRemoved leaves unbonded`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.Bonded(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.BondRemoved(peerA))
        assertFalse(map[peerA]!!.bonded)
    }

    @Test fun `event order matters — BondRemoved then Bonded leaves bonded`() {
        var map = StateMappers.reducePeers(emptyMap, ConnectionEvent.BondRemoved(peerA))
        map = StateMappers.reducePeers(map, ConnectionEvent.Bonded(peerA))
        assertTrue(map[peerA]!!.bonded)
    }

    // =========================================================================
    // toOnboardingState — PermissionSnapshot → OnboardingUiState (AC-UI-01..06)
    // =========================================================================

    private fun label(p: String) = PermissionRowUiState(p, p, "", p)

    @Test fun `all-granted returns Granted`() {
        val snap = StateMappers.PermissionSnapshot(
            missing = emptyList(),
            allGranted = true,
        )
        assertEquals(OnboardingUiState.Granted, StateMappers.toOnboardingState(snap, ::label))
    }

    @Test fun `allGranted=true always returns Granted regardless of other flags`() {
        // Fail-closed: even if there are "missing" entries listed, allGranted=true wins.
        val snap = StateMappers.PermissionSnapshot(
            missing = listOf("android.permission.BLUETOOTH_SCAN"),
            allGranted = true,
            userDenied = true,
            permanentlyDenied = true,
        )
        assertEquals(OnboardingUiState.Granted, StateMappers.toOnboardingState(snap, ::label))
    }

    @Test fun `missing perms with no denial flags returns Needed`() {
        val snap = StateMappers.PermissionSnapshot(
            missing = listOf("android.permission.BLUETOOTH_SCAN"),
            allGranted = false,
        )
        val state = StateMappers.toOnboardingState(snap, ::label)
        assertTrue("Expected Needed, got $state", state is OnboardingUiState.Needed)
        assertEquals(1, (state as OnboardingUiState.Needed).permissions.size)
        assertEquals("android.permission.BLUETOOTH_SCAN", state.permissions[0].permission)
    }

    @Test fun `missing perms NEVER maps to Granted when allGranted=false`() {
        val snap = StateMappers.PermissionSnapshot(
            missing = listOf("android.permission.RECORD_AUDIO"),
            allGranted = false,
        )
        val state = StateMappers.toOnboardingState(snap, ::label)
        assertNotEquals(OnboardingUiState.Granted, state)
    }

    @Test fun `userDenied without permanentlyDenied returns Denied`() {
        val snap = StateMappers.PermissionSnapshot(
            missing = listOf("android.permission.BLUETOOTH_CONNECT"),
            allGranted = false,
            userDenied = true,
            permanentlyDenied = false,
        )
        val state = StateMappers.toOnboardingState(snap, ::label)
        assertTrue("Expected Denied, got $state", state is OnboardingUiState.Denied)
        assertEquals(1, (state as OnboardingUiState.Denied).permissions.size)
    }

    @Test fun `permanentlyDenied returns PermanentlyDenied`() {
        val snap = StateMappers.PermissionSnapshot(
            missing = listOf("android.permission.BLUETOOTH_SCAN", "android.permission.RECORD_AUDIO"),
            allGranted = false,
            permanentlyDenied = true,
        )
        val state = StateMappers.toOnboardingState(snap, ::label)
        assertTrue("Expected PermanentlyDenied, got $state", state is OnboardingUiState.PermanentlyDenied)
        assertEquals(2, (state as OnboardingUiState.PermanentlyDenied).permissions.size)
    }

    @Test fun `permanentlyDenied takes priority over userDenied`() {
        val snap = StateMappers.PermissionSnapshot(
            missing = listOf("android.permission.RECORD_AUDIO"),
            allGranted = false,
            userDenied = true,
            permanentlyDenied = true,
        )
        val state = StateMappers.toOnboardingState(snap, ::label)
        assertTrue(
            "PermanentlyDenied must win over Denied; got $state",
            state is OnboardingUiState.PermanentlyDenied,
        )
    }

    @Test fun `rows preserve declared order of missing permissions`() {
        val perms = listOf("perm.A", "perm.B", "perm.C")
        val snap = StateMappers.PermissionSnapshot(missing = perms, allGranted = false)
        val state = StateMappers.toOnboardingState(snap, ::label) as OnboardingUiState.Needed
        assertEquals(perms, state.permissions.map { it.permission })
    }

    // =========================================================================
    // reduceService — ServicePhase → ServiceUiState (AC-UI-09)
    // =========================================================================

    @Test fun `Starting phase maps to Starting state`() {
        assertEquals(
            ServiceUiState.Starting,
            StateMappers.reduceService(StateMappers.ServicePhase.Starting),
        )
    }

    @Test fun `Running phase maps to Running state`() {
        assertEquals(
            ServiceUiState.Running,
            StateMappers.reduceService(StateMappers.ServicePhase.Running),
        )
    }

    @Test fun `Stopped phase maps to Stopped state`() {
        assertEquals(
            ServiceUiState.Stopped,
            StateMappers.reduceService(StateMappers.ServicePhase.Stopped),
        )
    }

    @Test fun `Error phase maps to Error state with reason`() {
        val state = StateMappers.reduceService(StateMappers.ServicePhase.Error("Bluetooth unavailable"))
        assertTrue(state is ServiceUiState.Error)
        assertEquals("Bluetooth unavailable", (state as ServiceUiState.Error).reason)
    }

    @Test fun `Error state carries the exact reason string`() {
        val reason = "Permission revoked at runtime"
        val state = StateMappers.reduceService(StateMappers.ServicePhase.Error(reason))
        assertEquals(reason, (state as ServiceUiState.Error).reason)
    }

    // =========================================================================
    // pttState — service + audio + transmitting → PttUiState (AC-UI-11..14)
    // =========================================================================

    @Test fun `service not running disables PTT with DisabledNoService`() {
        assertEquals(
            PttUiState.DisabledNoService,
            StateMappers.pttState(ServiceUiState.Stopped, audioGranted = true, transmitting = false),
        )
    }

    @Test fun `service starting disables PTT with DisabledNoService`() {
        assertEquals(
            PttUiState.DisabledNoService,
            StateMappers.pttState(ServiceUiState.Starting, audioGranted = true, transmitting = false),
        )
    }

    @Test fun `service error disables PTT with DisabledNoService`() {
        assertEquals(
            PttUiState.DisabledNoService,
            StateMappers.pttState(ServiceUiState.Error("err"), audioGranted = true, transmitting = false),
        )
    }

    @Test fun `audio not granted disables PTT with DisabledNoAudio`() {
        assertEquals(
            PttUiState.DisabledNoAudio,
            StateMappers.pttState(ServiceUiState.Running, audioGranted = false, transmitting = false),
        )
    }

    @Test fun `running + audio + not transmitting gives Idle`() {
        assertEquals(
            PttUiState.Idle,
            StateMappers.pttState(ServiceUiState.Running, audioGranted = true, transmitting = false),
        )
    }

    @Test fun `running + audio + transmitting gives Transmitting`() {
        assertEquals(
            PttUiState.Transmitting,
            StateMappers.pttState(ServiceUiState.Running, audioGranted = true, transmitting = true),
        )
    }

    @Test fun `no-service takes priority over no-audio`() {
        // Service is Stopped AND audio not granted → should be DisabledNoService (service check first)
        assertEquals(
            PttUiState.DisabledNoService,
            StateMappers.pttState(ServiceUiState.Stopped, audioGranted = false, transmitting = false),
        )
    }

    // =========================================================================
    // toPairingEvent — PairingOutcome → PairingUiEvent (AC-UI-24)
    // =========================================================================

    private val deviceId: DeviceId = 0xAABB_0000_0000_CCDDuL.toLong()

    @Test fun `Installed outcome maps to Paired event with correct deviceId`() {
        val outcome = MeshNode.PairingOutcome.Installed(deviceId)
        val event = StateMappers.toPairingEvent(outcome)
        assertTrue(event is PairingUiEvent.Paired)
        assertEquals(deviceId, (event as PairingUiEvent.Paired).deviceId)
    }

    @Test fun `RejectedNotBonded maps to Rejected with not-bonded reason`() {
        val outcome = MeshNode.PairingOutcome.RejectedNotBonded(deviceId)
        val event = StateMappers.toPairingEvent(outcome)
        assertTrue(event is PairingUiEvent.Rejected)
        val rejected = event as PairingUiEvent.Rejected
        assertEquals(deviceId, rejected.deviceId)
        assertTrue(
            "Reason should mention 'not bonded'; got '${rejected.reason}'",
            rejected.reason.contains("not bonded", ignoreCase = true),
        )
    }

    @Test fun `RejectedIdMismatch maps to Rejected with mismatch reason`() {
        val outcome = MeshNode.PairingOutcome.RejectedIdMismatch(deviceId)
        val event = StateMappers.toPairingEvent(outcome)
        assertTrue(event is PairingUiEvent.Rejected)
        val rejected = event as PairingUiEvent.Rejected
        assertEquals(deviceId, rejected.deviceId)
        assertTrue(
            "Reason should mention 'mismatch'; got '${rejected.reason}'",
            rejected.reason.contains("mismatch", ignoreCase = true),
        )
    }

    @Test fun `RejectedInvalidKey maps to Rejected with invalid-key reason`() {
        val outcome = MeshNode.PairingOutcome.RejectedInvalidKey(deviceId)
        val event = StateMappers.toPairingEvent(outcome)
        assertTrue(event is PairingUiEvent.Rejected)
        val rejected = event as PairingUiEvent.Rejected
        assertEquals(deviceId, rejected.deviceId)
        assertTrue(
            "Reason should mention 'key'; got '${rejected.reason}'",
            rejected.reason.contains("key", ignoreCase = true),
        )
    }

    @Test fun `bondRemovedEvent maps deviceId to Unpaired`() {
        val event = StateMappers.bondRemovedEvent(deviceId)
        assertTrue(event is PairingUiEvent.Unpaired)
        assertEquals(deviceId, (event as PairingUiEvent.Unpaired).deviceId)
    }

    @Test fun `idHex is populated on Paired event`() {
        val outcome = MeshNode.PairingOutcome.Installed(deviceId)
        val event = StateMappers.toPairingEvent(outcome) as PairingUiEvent.Paired
        assertTrue("idHex should be non-empty", event.idHex.isNotEmpty())
    }

    @Test fun `idHex is populated on Unpaired event`() {
        val event = StateMappers.bondRemovedEvent(deviceId) as PairingUiEvent.Unpaired
        assertTrue("idHex should be non-empty", event.idHex.isNotEmpty())
    }
}
