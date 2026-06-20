package com.rajmaharjan.ui.viewmodel

import com.rajmaharjan.MeshNode
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.ui.bridge.MeshStatePublisher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * JVM unit tests for [IntercomViewModel] (T10).
 *
 * Uses a [FakePublisher] driven by the test to avoid any singleton dependency. The
 * [MeshStatePublisher] read-accessor extension (T10 additive change) allows clean injection:
 * the ViewModel reads its flows through the injected publisher, not the process singleton.
 *
 * Dispatcher strategy: Dispatchers.setMain(StandardTestDispatcher()) so viewModelScope
 * (which runs on Main) is fully controllable via advanceUntilIdle() inside runTest.
 *
 * IMPORTANT: uiState uses SharingStarted.WhileSubscribed — the combine only runs when there is
 * at least one active collector. Each test that reads uiState must launch a collecting job first,
 * then advance until idle. Helper [collectingUiState] handles this pattern.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IntercomViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // =========================================================================
    // Fake publisher — drives all bus flows from the test
    // =========================================================================

    /**
     * In-process fake of [MeshStatePublisher]. Exposes mutable backing flows the test
     * drives directly. requestSubscribe calls are recorded for verification.
     */
    private class FakePublisher : MeshStatePublisher {

        private val _serviceState = MutableStateFlow<ServiceUiState>(ServiceUiState.Stopped)
        override val serviceState: StateFlow<ServiceUiState> = _serviceState.asStateFlow()

        private val _peers = MutableStateFlow(PeerListUiState())
        override val peers: StateFlow<PeerListUiState> = _peers.asStateFlow()

        private val _channels = MutableStateFlow<List<ChannelUiState>>(emptyList())
        override val channels: StateFlow<List<ChannelUiState>> = _channels.asStateFlow()

        private val _pairingEvents = MutableSharedFlow<PairingUiEvent>(replay = 0, extraBufferCapacity = 16)
        override val pairingEvents: SharedFlow<PairingUiEvent> = _pairingEvents.asSharedFlow()

        val subscribedChannels = mutableListOf<ChannelId>()

        // ---- test helpers ---------------------------------------------------------------

        fun emitService(state: ServiceUiState) { _serviceState.value = state }
        fun emitPeers(state: PeerListUiState) { _peers.value = state }
        fun emitChannels(state: List<ChannelUiState>) { _channels.value = state }
        fun emitPairingEvent(event: PairingUiEvent) { _pairingEvents.tryEmit(event) }

        // ---- MeshStatePublisher write methods (unused in VM tests; no-op) ----------------

        override fun publishServicePhase(phase: StateMappers.ServicePhase) {}
        override fun publishConnectionEvent(event: ConnectionEvent) {}
        override fun publishPairingOutcome(outcome: MeshNode.PairingOutcome) {}
        override fun publishChannels(snapshots: List<StateMappers.ChannelSnapshot>) {}
        override fun setSubscriptionAction(action: MeshStatePublisher.SubscriptionAction?) {}
        override fun requestSubscribe(channelId: ChannelId) { subscribedChannels += channelId }
        override fun reset() {
            _serviceState.value = ServiceUiState.Stopped
            _peers.value = PeerListUiState()
            _channels.value = emptyList()
        }
    }

    /**
     * No-op [IntercomViewModel.PermissionsView]. Audio always denied by default (safe baseline).
     */
    private class FakePermissionsView(private val audioGranted: Boolean = false) :
        IntercomViewModel.PermissionsView {
        override fun isAudioGranted(): Boolean = audioGranted
        override fun requestMissing() {}
        override fun openAppSettings() {}
        override fun label(permission: String): PermissionRowUiState =
            PermissionRowUiState(permission, permission, "", permission)
    }

    private fun makeVm(
        publisher: FakePublisher = FakePublisher(),
        permissions: IntercomViewModel.PermissionsView = FakePermissionsView(),
    ) = IntercomViewModel(
        publisher = publisher,
        commander = IntercomViewModel.ServiceCommander.NoOp,
        permissions = permissions,
    )

    /**
     * Launch a background collection of [IntercomViewModel.uiState] so that
     * [SharingStarted.WhileSubscribed] activates the upstream combine. Must be called before
     * driving [FakePublisher] and [advanceUntilIdle]. Cancel the returned job after assertions.
     */
    private fun TestScope.collectingUiState(vm: IntercomViewModel): Job =
        launch { vm.uiState.collect { } }

    // =========================================================================
    // uiState — combines bus flows into IntercomUiState
    // =========================================================================

    @Test
    fun `uiState initial value is INITIAL before any collector`() = runTest {
        val vm = makeVm()
        // The initial value must be the INITIAL constant even before any emission.
        assertEquals(IntercomUiState.INITIAL, vm.uiState.value)
    }

    @Test
    fun `uiState reflects service state changes`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()

        assertEquals(ServiceUiState.Running, vm.uiState.value.main.service)
        collector.cancel()
    }

    @Test
    fun `uiState reflects multiple service state transitions`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        publisher.emitService(ServiceUiState.Starting)
        advanceUntilIdle()
        assertEquals(ServiceUiState.Starting, vm.uiState.value.main.service)

        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()
        assertEquals(ServiceUiState.Running, vm.uiState.value.main.service)

        publisher.emitService(ServiceUiState.Stopped)
        advanceUntilIdle()
        assertEquals(ServiceUiState.Stopped, vm.uiState.value.main.service)

        collector.cancel()
    }

    @Test
    fun `uiState connectedPeerCount updates when peers change`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        val connectedPeer = PeerRowUiState(
            deviceId = 1L,
            idHex = "AA:BB",
            connected = true,
            bonded = false,
            rssiDbm = -60,
            signal = SignalBucket.THREE,
        )
        publisher.emitPeers(PeerListUiState(peers = listOf(connectedPeer)))
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.main.connectedPeerCount)
        collector.cancel()
    }

    @Test
    fun `uiState peer list propagates correctly`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        val peer = PeerRowUiState(
            deviceId = 42L,
            idHex = "00:2A",
            connected = false,
            bonded = true,
            rssiDbm = null,
            signal = SignalBucket.NONE,
        )
        publisher.emitPeers(PeerListUiState(peers = listOf(peer)))
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.peers.peers.size)
        assertEquals(42L, vm.uiState.value.peers.peers[0].deviceId)
        collector.cancel()
    }

    @Test
    fun `uiState channels propagate correctly`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        val ch = ChannelUiState(id = 1, kind = ChannelUiKind.GROUP, label = "Group 1", selected = true)
        publisher.emitChannels(listOf(ch))
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.channels.channels.size)
        assertEquals(1, vm.uiState.value.channels.selectedChannelId)
        collector.cancel()
    }

    @Test
    fun `uiState channel picker is enabled only when service is Running`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        publisher.emitService(ServiceUiState.Stopped)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.channels.enabled)

        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.channels.enabled)

        collector.cancel()
    }

    // =========================================================================
    // PTT state transitions
    // =========================================================================

    @Test
    fun `PTT is DisabledNoService when service is not Running`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher, permissions = FakePermissionsView(audioGranted = true))

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        publisher.emitService(ServiceUiState.Stopped)
        advanceUntilIdle()

        assertEquals(PttUiState.DisabledNoService, vm.uiState.value.main.ptt)
        collector.cancel()
    }

    @Test
    fun `PTT is DisabledNoAudio when service Running but no audio grant`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher, permissions = FakePermissionsView(audioGranted = false))

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()

        assertEquals(PttUiState.DisabledNoAudio, vm.uiState.value.main.ptt)
        collector.cancel()
    }

    @Test
    fun `PTT transitions idle to transmitting on pttDown then back on pttUp`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher, permissions = FakePermissionsView(audioGranted = true))

        val collector = collectingUiState(vm)
        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()
        assertEquals(PttUiState.Idle, vm.uiState.value.main.ptt)

        vm.actions.onPttDown()
        advanceUntilIdle()
        assertEquals(PttUiState.Transmitting, vm.uiState.value.main.ptt)

        vm.actions.onPttUp()
        advanceUntilIdle()
        assertEquals(PttUiState.Idle, vm.uiState.value.main.ptt)

        collector.cancel()
    }

    @Test
    fun `PTT state returns to DisabledNoService when service stops`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher, permissions = FakePermissionsView(audioGranted = true))

        val collector = collectingUiState(vm)
        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()

        vm.actions.onPttDown()
        advanceUntilIdle()
        assertEquals(PttUiState.Transmitting, vm.uiState.value.main.ptt)

        // Stopping the service resets the transmit flag; service will also go Stopped.
        vm.actions.onStop()
        publisher.emitService(ServiceUiState.Stopped)
        advanceUntilIdle()

        // After stop, PTT is DisabledNoService (service stopped) and transmit flag is false.
        assertEquals(PttUiState.DisabledNoService, vm.uiState.value.main.ptt)
        collector.cancel()
    }

    @Test
    fun `PTT transmit flag resets on service restart without onPttDown call`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher, permissions = FakePermissionsView(audioGranted = true))

        val collector = collectingUiState(vm)
        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()

        // User presses PTT, entering Transmitting state.
        vm.actions.onPttDown()
        advanceUntilIdle()
        assertEquals(PttUiState.Transmitting, vm.uiState.value.main.ptt)

        // Service stops and the transmit flag is cleared.
        vm.actions.onStop()
        publisher.emitService(ServiceUiState.Stopped)
        advanceUntilIdle()
        assertEquals(PttUiState.DisabledNoService, vm.uiState.value.main.ptt)

        // Service restarts WITHOUT calling onPttDown again—transmit flag must be false.
        publisher.emitService(ServiceUiState.Running)
        advanceUntilIdle()
        assertEquals(
            "Transmit flag must be reset (Idle, not Transmitting)",
            PttUiState.Idle,
            vm.uiState.value.main.ptt,
        )
        collector.cancel()
    }

    // =========================================================================
    // pairingEvents — one-shot SharedFlow (replay=0) — AC-UI-24
    // =========================================================================

    @Test
    fun `pairingEvents replay is 0 — event emitted before collection is NOT redelivered`() =
        runTest {
            val publisher = FakePublisher()
            val vm = makeVm(publisher = publisher)

            // Emit before any collector is attached.
            val earlyEvent = PairingUiEvent.Paired(deviceId = 1L, idHex = "00:01")
            publisher.emitPairingEvent(earlyEvent)
            advanceUntilIdle()

            // A late collector should NOT receive the already-emitted event.
            var receivedCount = 0
            val job = launch {
                vm.pairingEvents.collect { receivedCount++ }
            }
            advanceUntilIdle()

            assertEquals(
                "A late collector must not receive events emitted before it subscribed (AC-UI-24)",
                0,
                receivedCount,
            )
            job.cancel()
        }

    @Test
    fun `pairingEvents delivers Paired event to active collector`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val received = mutableListOf<PairingUiEvent>()
        val job = launch { vm.pairingEvents.collect { received += it } }
        advanceUntilIdle()

        val event = PairingUiEvent.Paired(deviceId = 99L, idHex = "00:63")
        publisher.emitPairingEvent(event)
        advanceUntilIdle()

        assertEquals(1, received.size)
        assertEquals(event, received[0])
        job.cancel()
    }

    @Test
    fun `pairingEvents delivers Rejected event to active collector`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val received = mutableListOf<PairingUiEvent>()
        val job = launch { vm.pairingEvents.collect { received += it } }
        advanceUntilIdle()

        val event = PairingUiEvent.Rejected(deviceId = 7L, idHex = "00:07", reason = "not bonded")
        publisher.emitPairingEvent(event)
        advanceUntilIdle()

        assertEquals(1, received.size)
        assertEquals(event, received[0])
        job.cancel()
    }

    @Test
    fun `pairingEvents second collector does not receive events emitted before its subscription`() =
        runTest {
            val publisher = FakePublisher()
            val vm = makeVm(publisher = publisher)

            // First collector subscribes.
            val firstReceived = mutableListOf<PairingUiEvent>()
            val firstJob = launch { vm.pairingEvents.collect { firstReceived += it } }
            advanceUntilIdle()

            // Emit an event while only the first collector is active.
            publisher.emitPairingEvent(PairingUiEvent.Unpaired(deviceId = 2L, idHex = "00:02"))
            advanceUntilIdle()
            firstJob.cancel()

            // Second collector subscribes after the event was already delivered (simulates recomposition).
            val secondReceived = mutableListOf<PairingUiEvent>()
            val secondJob = launch { vm.pairingEvents.collect { secondReceived += it } }
            advanceUntilIdle()

            assertEquals("First collector should have received the event", 1, firstReceived.size)
            assertEquals("Late second collector must NOT see the prior event (replay=0)", 0, secondReceived.size)
            secondJob.cancel()
        }

    // =========================================================================
    // onSelectChannel — sole caller of publisher.requestSubscribe (AC-UI-16)
    // =========================================================================

    @Test
    fun `onSelectChannel routes to publisher requestSubscribe`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        vm.actions.onSelectChannel(42)
        advanceUntilIdle()

        assertEquals(listOf(42), publisher.subscribedChannels)
    }

    @Test
    fun `onSelectChannel routes only through publisher — multiple calls arrive in order`() =
        runTest {
            // Verifies the VM is the sole chokepoint: each selection goes through publisher once.
            val publisher = FakePublisher()
            val vm = makeVm(publisher = publisher)

            vm.actions.onSelectChannel(1)
            vm.actions.onSelectChannel(5)
            vm.actions.onSelectChannel(3)
            advanceUntilIdle()

            assertEquals(listOf(1, 5, 3), publisher.subscribedChannels)
        }

    // =========================================================================
    // refreshPermissions — onboarding state updates
    // =========================================================================

    @Test
    fun `refreshPermissions with allGranted updates onboarding to Granted`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        vm.refreshPermissions(
            StateMappers.PermissionSnapshot(missing = emptyList(), allGranted = true),
        )
        advanceUntilIdle()

        assertEquals(OnboardingUiState.Granted, vm.uiState.value.onboarding)
        collector.cancel()
    }

    @Test
    fun `refreshPermissions with missing perms updates onboarding to Needed`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        vm.refreshPermissions(
            StateMappers.PermissionSnapshot(
                missing = listOf("android.permission.BLUETOOTH_SCAN"),
                allGranted = false,
            ),
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value.onboarding is OnboardingUiState.Needed)
        collector.cancel()
    }

    @Test
    fun `refreshPermissions transitions from Needed to Granted when all granted`() = runTest {
        val publisher = FakePublisher()
        val vm = makeVm(publisher = publisher)

        val collector = collectingUiState(vm)
        advanceUntilIdle()

        vm.refreshPermissions(
            StateMappers.PermissionSnapshot(
                missing = listOf("android.permission.RECORD_AUDIO"),
                allGranted = false,
            ),
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.onboarding is OnboardingUiState.Needed)

        vm.refreshPermissions(
            StateMappers.PermissionSnapshot(missing = emptyList(), allGranted = true),
        )
        advanceUntilIdle()
        assertEquals(OnboardingUiState.Granted, vm.uiState.value.onboarding)
        collector.cancel()
    }

    @Test
    fun `refreshPermissions with permanentlyDenied yields PermanentlyDenied onboarding`() =
        runTest {
            val publisher = FakePublisher()
            val vm = makeVm(publisher = publisher)

            val collector = collectingUiState(vm)
            advanceUntilIdle()

            vm.refreshPermissions(
                StateMappers.PermissionSnapshot(
                    missing = listOf("android.permission.BLUETOOTH_CONNECT"),
                    allGranted = false,
                    permanentlyDenied = true,
                ),
            )
            advanceUntilIdle()

            assertTrue(vm.uiState.value.onboarding is OnboardingUiState.PermanentlyDenied)
            collector.cancel()
        }
}
