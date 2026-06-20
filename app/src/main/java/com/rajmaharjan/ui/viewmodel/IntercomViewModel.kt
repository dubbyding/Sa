package com.rajmaharjan.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.ui.bridge.MeshStateBus
import com.rajmaharjan.ui.bridge.MeshStatePublisher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted

/**
 * The single `androidx.lifecycle.ViewModel` (T3) backing the intercom UI. It is a **pure
 * reader** of [MeshStateBus] (it never subscribes to backend sinks directly — R7: no leak in
 * [onCleared]) and the **sole caller** of the channel subscribe/unsubscribe action (AC-UI-16).
 *
 * It exposes:
 * - [uiState] — the combined [IntercomUiState] as a `StateFlow` (`combine` + `stateIn` on
 *   [viewModelScope]); screens collect a slice of it.
 * - [pairingEvents] — the one-shot pairing `SharedFlow` (replay=0; the host collects once).
 * - [actions] — the lambda surface the screens invoke ([IntercomActions]).
 *
 * Android side-effects (sending start/stop/PTT `Intent`s, requesting permissions, opening
 * settings) are delegated to injected seams ([ServiceCommander], [PermissionsView]) so the
 * ViewModel's own logic — combine/map/sole-subscribe — stays JVM-unit-testable (T10).
 *
 * @param publisher the state bus (default the process singleton [MeshStateBus]).
 * @param commander sends explicit `Intent`s to the foreground service (start/stop/PTT) — the
 *   started-not-bound bridge (PLAN §4). Default no-op for tests.
 * @param permissions the permission view: reads the gate's verdict + drives the OS request /
 *   settings deep-link, and supplies the per-permission row labels. Default no-op for tests.
 */
class IntercomViewModel(
    private val publisher: MeshStatePublisher = MeshStateBus,
    private val commander: ServiceCommander = ServiceCommander.NoOp,
    private val permissions: PermissionsView = PermissionsView.NoOp,
) : ViewModel() {

    /** Local transmit flag — flipped on PTT down/up so the PTT chip reflects intent immediately. */
    private val transmitting = MutableStateFlow(false)

    /** Latest permission snapshot, pushed by the host on launch / on request result. */
    private val permissionSnapshot =
        MutableStateFlow(
            StateMappers.PermissionSnapshot(missing = emptyList(), allGranted = false),
        )

    /**
     * The combined, screen-facing UI state. Built by `combine`-ing the bus flows + the local
     * transmit/permission flows, mapped through the pure [StateMappers], and shared on
     * [viewModelScope] with the last value retained for new collectors.
     */
    val uiState: StateFlow<IntercomUiState> =
        combine(
            publisher.serviceState,
            publisher.peers,
            publisher.channels,
            transmitting,
            permissionSnapshot,
        ) { service, peers, channels, isTransmitting, perms ->
            val onboarding = StateMappers.toOnboardingState(perms, permissions::label)
            val ptt = StateMappers.pttState(
                service = service,
                audioGranted = permissions.isAudioGranted(),
                transmitting = isTransmitting,
            )
            val selectedId: ChannelId? = channels.firstOrNull { it.selected }?.id
            IntercomUiState(
                onboarding = onboarding,
                main = MainUiState(
                    service = service,
                    ptt = ptt,
                    activeChannelLabel = channels.firstOrNull { it.selected }?.label,
                    connectedPeerCount = peers.connectedCount,
                ),
                channels = ChannelPickerUiState(
                    channels = channels,
                    selectedChannelId = selectedId,
                    atCapacity = channels.size >= MAX_CHANNELS,
                    enabled = service is ServiceUiState.Running,
                ),
                peers = peers,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = IntercomUiState.INITIAL,
        )

    /** One-shot pairing/bonding events — collected once by the host (no redelivery — AC-UI-24). */
    val pairingEvents: SharedFlow<PairingUiEvent> = publisher.pairingEvents

    /** The lambda surface the screens invoke. Stable instance (constructed once). */
    val actions: IntercomActions = IntercomActions(
        onGrant = ::onGrant,
        onRetry = ::onRetry,
        onOpenSettings = ::onOpenSettings,
        onStart = ::onStart,
        onStop = ::onStop,
        onPttDown = ::onPttDown,
        onPttUp = ::onPttUp,
        onSelectChannel = ::onSelectChannel,
    )

    /**
     * Re-read the permission gate and update [OnboardingUiState]. The host calls this on launch
     * and on returning from the OS request / settings (fail-closed re-check — AC-UI-03): the
     * onboarding verdict is driven ONLY by the gate's `hasAllRequiredPermissions()`, never a
     * request-result map.
     */
    fun refreshPermissions(snapshot: StateMappers.PermissionSnapshot) {
        permissionSnapshot.value = snapshot
    }

    // ---- Actions ----------------------------------------------------------------------------

    private fun onGrant() = permissions.requestMissing()

    private fun onRetry() = permissions.requestMissing()

    private fun onOpenSettings() = permissions.openAppSettings()

    private fun onStart() = commander.start()

    private fun onStop() {
        commander.stop()
        transmitting.value = false
    }

    private fun onPttDown() {
        transmitting.value = true
        commander.pttDown()
    }

    private fun onPttUp() {
        transmitting.value = false
        commander.pttUp()
    }

    /**
     * Channel selection (AC-UI-16): the ViewModel is the SOLE caller of the backend's
     * subscribe/unsubscribe action — the screens only pass the chosen id here.
     */
    private fun onSelectChannel(channelId: ChannelId) {
        publisher.requestSubscribe(channelId)
    }

    /**
     * Sends the explicit start/stop/PTT `Intent`s to the started (not bound) foreground service.
     * Implemented in the Android host (T9) over a `Context`; a no-op default keeps the ViewModel
     * JVM-testable.
     */
    interface ServiceCommander {
        /** Start the mesh foreground service. */
        fun start()

        /** Send the stop `Intent` to the running service. */
        fun stop()

        /** Send the PTT-down `Intent` (begin transmit). Non-blocking. */
        fun pttDown()

        /** Send the PTT-up `Intent` (end transmit). Non-blocking. */
        fun pttUp()

        companion object {
            /** No-op default (tests / pre-wire). */
            val NoOp: ServiceCommander = object : ServiceCommander {
                override fun start() {}
                override fun stop() {}
                override fun pttDown() {}
                override fun pttUp() {}
            }
        }
    }

    /**
     * The Android permission view: reads the live grant state, drives the OS request / settings
     * deep-link, and labels permission rows. Implemented in the host over `PermissionGate` +
     * `Context`; a no-op default keeps the ViewModel JVM-testable.
     */
    interface PermissionsView {
        /** `true` iff `RECORD_AUDIO` is currently granted (PTT enablement). */
        fun isAudioGranted(): Boolean

        /** Launch the OS request for the currently-missing required permissions. */
        fun requestMissing()

        /** Open the app's settings screen (permanently-denied recovery). */
        fun openAppSettings()

        /** Map a raw permission string to its display row (label + rationale + a11y). */
        fun label(permission: String): PermissionRowUiState

        companion object {
            /** No-op default (tests / pre-wire). */
            val NoOp: PermissionsView = object : PermissionsView {
                override fun isAudioGranted(): Boolean = false
                override fun requestMissing() {}
                override fun openAppSettings() {}
                override fun label(permission: String): PermissionRowUiState =
                    PermissionRowUiState(permission, permission, "", permission)
            }
        }
    }

    private companion object {
        /** Mirrors `ChannelRegistry.MAX_CHANNELS` for the capacity flag (kept Android-free). */
        const val MAX_CHANNELS = 256

        /** Keep the combined state alive briefly past the last collector (config changes). */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
