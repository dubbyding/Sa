package com.rajmaharjan.ui.bridge

import com.rajmaharjan.MeshNode
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.ui.viewmodel.ChannelUiState
import com.rajmaharjan.ui.viewmodel.PairingUiEvent
import com.rajmaharjan.ui.viewmodel.PeerListUiState
import com.rajmaharjan.ui.viewmodel.ServiceUiState
import com.rajmaharjan.ui.viewmodel.StateMappers
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * **Process-scoped singleton state bridge (T3)** between the started (not bound) mesh
 * foreground service and the Compose UI. The service + [MeshAssembly] are the **sole writers**
 * (via the [MeshStatePublisher] seam); the `IntercomViewModel` is a **pure reader** of the
 * exposed flows. The UI sends start/stop/PTT to the service via explicit `Intent`s — never a
 * Binder — so this bus carries only read-mostly UI state, the lowest-latency, leak-safe bridge
 * for a same-process FGS (PLAN §4).
 *
 * ## Why a singleton
 *
 * The service and the ViewModel live in the same process but have independent lifecycles; a
 * Binder would couple the ViewModel to the service instance and risk config-change leaks, and
 * broadcasts/`DataStore` cannot model high-rate peer/RSSI churn as a `StateFlow`. A
 * process-global `object` holding `MutableStateFlow`/`MutableSharedFlow` is the standard bridge.
 *
 * ## Thread-safety
 *
 * Backend sinks fire on various threads (BLE binder worker, the mesh `Dispatchers.Default`
 * scope). `MutableStateFlow`/`MutableSharedFlow` are thread-safe, so publishing from any thread
 * is safe. The peer reducer folds onto an [AtomicReference] with a CAS loop so concurrent
 * `publishConnectionEvent` calls cannot lose an update.
 *
 * ## Lifecycle (R7 — no leak)
 *
 * The bus holds no coroutine scope and no subscription itself. The *backend* owns the
 * `ConnectionEvent` subscription lifetime: [MeshAssembly] cancels its event tee in `stop()` and
 * the service calls [reset] on stop/teardown, clearing all state + the subscription action. The
 * ViewModel only collects the exposed flows in `viewModelScope`, so `onCleared` needs no manual
 * teardown of the bus.
 */
object MeshStateBus : MeshStatePublisher {

    // ---- Service lifecycle state (AC-UI-07/08/09) -------------------------------------------

    private val _serviceState = MutableStateFlow<ServiceUiState>(ServiceUiState.Stopped)

    /** Foreground-service lifecycle, observed by the ViewModel (no polling — AC-UI-07). */
    override val serviceState: StateFlow<ServiceUiState> = _serviceState.asStateFlow()

    // ---- Peers (AC-UI-19/20/21) -------------------------------------------------------------

    /** The reducer accumulator map, behind a CAS reference so concurrent tees are lossless. */
    private val peerAccumulators =
        AtomicReference<Map<DeviceId, StateMappers.PeerAccumulator>>(emptyMap())

    private val _peers = MutableStateFlow(PeerListUiState())

    /** The display-ready peer list (sorted, stable keys), observed by the ViewModel. */
    override val peers: StateFlow<PeerListUiState> = _peers.asStateFlow()

    // ---- Channels (AC-UI-15/16/17) ----------------------------------------------------------

    private val _channels = MutableStateFlow<List<ChannelUiState>>(emptyList())

    /** Declared channels (group/private + selection), observed by the ViewModel. */
    override val channels: StateFlow<List<ChannelUiState>> = _channels.asStateFlow()

    /** The backend-registered subscription delegate; `null` when no session is active. */
    private val subscriptionAction = AtomicReference<MeshStatePublisher.SubscriptionAction?>(null)

    // ---- Pairing one-shot events (AC-UI-23/24/25) -------------------------------------------

    /**
     * One-shot pairing events. `replay = 0` so a late collector (recomposition / new ViewModel)
     * does NOT re-receive a past pairing snackbar (AC-UI-24). A small `extraBufferCapacity`
     * keeps `tryEmit` non-blocking from the backend sink threads.
     */
    private val _pairingEvents = MutableSharedFlow<PairingUiEvent>(
        replay = 0,
        extraBufferCapacity = 16,
    )

    /** One-shot pairing/bonding outcomes (collected once by the host — no redelivery). */
    override val pairingEvents: SharedFlow<PairingUiEvent> = _pairingEvents.asSharedFlow()

    // =========================================================================================
    // MeshStatePublisher — the backend-facing write surface (additive observation only)
    // =========================================================================================

    override fun publishServicePhase(phase: StateMappers.ServicePhase) {
        _serviceState.value = StateMappers.reduceService(phase)
    }

    override fun publishConnectionEvent(event: ConnectionEvent) {
        // CAS loop: fold the event into the accumulator map without losing a concurrent update.
        while (true) {
            val prev = peerAccumulators.get()
            val next = StateMappers.reducePeers(prev, event)
            if (peerAccumulators.compareAndSet(prev, next)) {
                _peers.value = StateMappers.toPeerListState(next)
                break
            }
        }
        // A bond removal is also a one-shot "Unpaired" surface (AC-UI-25).
        if (event is ConnectionEvent.BondRemoved) {
            _pairingEvents.tryEmit(StateMappers.bondRemovedEvent(event.deviceId))
        }
    }

    override fun publishPairingOutcome(outcome: MeshNode.PairingOutcome) {
        _pairingEvents.tryEmit(StateMappers.toPairingEvent(outcome))
    }

    override fun publishChannels(snapshots: List<StateMappers.ChannelSnapshot>) {
        _channels.value = StateMappers.toChannelStates(snapshots)
    }

    override fun setSubscriptionAction(action: MeshStatePublisher.SubscriptionAction?) {
        subscriptionAction.set(action)
    }

    override fun requestSubscribe(channelId: ChannelId) {
        subscriptionAction.get()?.subscribe(channelId)
    }

    override fun reset() {
        subscriptionAction.set(null)
        peerAccumulators.set(emptyMap())
        _serviceState.value = ServiceUiState.Stopped
        _peers.value = PeerListUiState()
        _channels.value = emptyList()
        // Pairing events are one-shot (replay=0); there is nothing buffered to clear.
    }
}
