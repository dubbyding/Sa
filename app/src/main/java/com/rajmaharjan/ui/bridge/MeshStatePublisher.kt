package com.rajmaharjan.ui.bridge

import com.rajmaharjan.MeshNode
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.ui.viewmodel.ChannelUiState
import com.rajmaharjan.ui.viewmodel.PairingUiEvent
import com.rajmaharjan.ui.viewmodel.PeerListUiState
import com.rajmaharjan.ui.viewmodel.ServiceUiState
import com.rajmaharjan.ui.viewmodel.StateMappers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The **publisher seam (T3)** the backend (the foreground service + [MeshAssembly]) writes UI
 * state into, keeping the backend decoupled from the concrete bus implementation. Only the
 * `ui.bridge` layer implements it ([MeshStateBus]); the backend depends on this interface so it
 * cannot reach into the bus's flows directly.
 *
 * ## Contract
 *
 * All methods are **additive observation hooks** — they publish/observe, they never feed back
 * into the protocol, security, or ordering of the mesh. They are safe to call from any thread
 * (the implementation uses thread-safe `MutableStateFlow`/`MutableSharedFlow`). The backend
 * sinks fire on various threads (BLE binder threads marshalled to a worker, the mesh
 * `Dispatchers.Default` scope); none is blocked here.
 *
 * The service is the **sole writer**; the ViewModel is a pure reader of the bus. Lifecycle:
 * [reset] is called on service stop/teardown so no stale state survives across sessions and the
 * bus does not "remember" peers from a previous mesh.
 */
interface MeshStatePublisher {

    /** Publish the current service lifecycle phase (AC-UI-07/08/09). Mapped to `ServiceUiState`. */
    fun publishServicePhase(phase: StateMappers.ServicePhase)

    /**
     * Tee a raw [ConnectionEvent] into the peer reducer (AC-UI-19/20/21). The bus folds it into
     * its peer map exactly as the FROZEN `PeerRegistry` would; the UI never mutates `PeerRegistry`.
     * A `BondRemoved` event additionally surfaces an "Unpaired" one-shot pairing event (AC-UI-25).
     */
    fun publishConnectionEvent(event: ConnectionEvent)

    /** Surface a pairing verdict as a one-shot UI event (AC-UI-23/24). No redelivery. */
    fun publishPairingOutcome(outcome: MeshNode.PairingOutcome)

    /**
     * Publish the declared channels (kind + subscription) for the picker (AC-UI-15/17). Called
     * after the assembly declares its channels and on each subscribe/unsubscribe change.
     */
    fun publishChannels(snapshots: List<StateMappers.ChannelSnapshot>)

    /**
     * Register the action the ViewModel invokes to change channel subscription — the backend
     * supplies a delegate that calls `ChannelRegistry.subscribe/unsubscribe` (the ViewModel is the
     * sole caller — AC-UI-16) and re-publishes channels. Cleared on [reset]. `null` arg unregisters.
     */
    fun setSubscriptionAction(action: SubscriptionAction?)

    /**
     * Invoke the registered subscription action for [channelId], if any. No-op when the service is
     * stopped (no action registered) — the picker is disabled in that case anyway.
     */
    fun requestSubscribe(channelId: ChannelId)

    /**
     * Reset all UI state to the stopped/empty baseline and drop the subscription action. Called on
     * service stop / teardown so the next session starts clean and nothing leaks across sessions.
     */
    fun reset()

    // ---- Read accessors (T10 — testability) -------------------------------------------------
    // Additive read surface so the ViewModel can read through the injected publisher instead of
    // the process singleton directly, enabling clean JVM test isolation.

    /** The foreground-service lifecycle state flow (read-only). */
    val serviceState: StateFlow<ServiceUiState>

    /** The display-ready peer list state flow (read-only). */
    val peers: StateFlow<PeerListUiState>

    /** The declared channels state flow (read-only). */
    val channels: StateFlow<List<ChannelUiState>>

    /** The one-shot pairing/bonding event flow (replay=0 — AC-UI-24). */
    val pairingEvents: SharedFlow<PairingUiEvent>

    /** The delegate the backend registers so the ViewModel can drive channel subscription. */
    fun interface SubscriptionAction {
        /** Subscribe to [channelId] (and unsubscribe the previously-active one) on the registry. */
        fun subscribe(channelId: ChannelId)
    }
}
