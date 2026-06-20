package com.rajmaharjan.ui.viewmodel

import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId

/**
 * **FROZEN UI CONTRACT (T3).** The single screen-facing state surface the W3 screen
 * composables (T4–T8) are written against. Every type here is a pure value object (no
 * Android, no Compose, no backend imports beyond the two FROZEN `serialization` typealiases
 * [DeviceId] = `Long` and [ChannelId] = `Int`) so the contract is stable, JVM-testable
 * (T10), and decoupled from the bridge implementation.
 *
 * The [IntercomViewModel] owns all of this state: it exposes [IntercomUiState] as a
 * `StateFlow` and the one-shot [PairingUiEvent] stream as a `SharedFlow`. Screens are
 * stateless `@Composable`s that take a slice of [IntercomUiState] plus the lambdas the
 * ViewModel exposes (see [IntercomActions]) — they never reach into the bus or the backend.
 *
 * DESIGN.md §4 maps screens 1:1: S1 → [OnboardingUiState], S2 → [MainUiState], S3 →
 * [ChannelPickerUiState], S4 → [PeerListUiState], S5 → [PairingUiEvent].
 */
data class IntercomUiState(
    /** S1 — permission onboarding state (DESIGN.md §4 S1, AC-UI-01..06). */
    val onboarding: OnboardingUiState,
    /** S2 — service running/PTT state (DESIGN.md §4 S2, AC-UI-07..14). */
    val main: MainUiState,
    /** S3 — channel picker state (DESIGN.md §4 S3, AC-UI-15..18). */
    val channels: ChannelPickerUiState,
    /** S4 — peer + signal list state (DESIGN.md §4 S4, AC-UI-19..22). */
    val peers: PeerListUiState,
) {
    companion object {
        /** Initial state before any backend signal arrives: onboarding checking, service stopped. */
        val INITIAL: IntercomUiState = IntercomUiState(
            onboarding = OnboardingUiState.Loading,
            main = MainUiState(),
            channels = ChannelPickerUiState(),
            peers = PeerListUiState(),
        )
    }
}

// =============================================================================
// S1 — Onboarding (DESIGN.md §4 S1, AC-UI-01..06)
// =============================================================================

/**
 * Permission-onboarding state. The whole screen is one of these four cases; only the
 * [Needed]/[Denied]/[PermanentlyDenied] cases carry the per-permission rows the screen
 * renders. Sourced read-only from `PermissionGate` via [StateMappers.toOnboardingState].
 */
sealed interface OnboardingUiState {

    /** Checking grants on entry (centered progress, "Checking permissions…"). */
    data object Loading : OnboardingUiState

    /** All required grants already held — onboarding is complete; the host shows S2. */
    data object Granted : OnboardingUiState

    /**
     * One or more required grants are missing and can still be requested in-app. Shows the
     * per-permission rows + the full-width "Grant permissions" CTA.
     *
     * @property permissions one row per still-missing required permission, in declared order.
     */
    data class Needed(val permissions: List<PermissionRowUiState>) : OnboardingUiState

    /**
     * The user denied at least one required grant this run (rationale path). Shows a warning
     * banner + rationale + "Retry".
     *
     * @property permissions the still-missing required permissions (for the rationale list).
     */
    data class Denied(val permissions: List<PermissionRowUiState>) : OnboardingUiState

    /**
     * At least one required grant is permanently denied ("Don't ask again"). Shows a warning
     * + "Open Settings" deep link.
     *
     * @property permissions the still-missing required permissions.
     */
    data class PermanentlyDenied(val permissions: List<PermissionRowUiState>) : OnboardingUiState
}

/**
 * One required-permission row on S1 (DESIGN.md §4 S1).
 *
 * @property permission the raw Android permission string (a public constant; never secret).
 * @property label short human name, e.g. "Bluetooth scan".
 * @property rationale one-line "why", e.g. "Required to find nearby riders".
 * @property contentDescription the full TalkBack description for the row.
 */
data class PermissionRowUiState(
    val permission: String,
    val label: String,
    val rationale: String,
    val contentDescription: String,
)

// =============================================================================
// S2 — Main / service + PTT (DESIGN.md §4 S2, AC-UI-07..14)
// =============================================================================

/**
 * Top-level state for the main screen: the service-running chip, the PTT control, the
 * active-channel label, and the condensed peer-count summary.
 *
 * @property service current foreground-service lifecycle state (chip + error banner).
 * @property ptt current push-to-talk control state (idle / transmitting / disabled).
 * @property activeChannelLabel display label of the currently-selected channel (tap → S3),
 *   or `null` when none is selected.
 * @property connectedPeerCount number of currently-connected peers (condensed summary; tap → S4).
 */
data class MainUiState(
    val service: ServiceUiState = ServiceUiState.Stopped,
    val ptt: PttUiState = PttUiState.DisabledNoService,
    val activeChannelLabel: String? = null,
    val connectedPeerCount: Int = 0,
)

/**
 * Foreground-service lifecycle state, surfaced via a `StateFlow` (no polling — AC-UI-07).
 * Each case pairs an icon + label in the UI (color is never the sole signal).
 */
sealed interface ServiceUiState {
    /** The service is being promoted / mesh is assembling (transient). */
    data object Starting : ServiceUiState

    /** The mesh is up and running. */
    data object Running : ServiceUiState

    /** The service is stopped (initial + after stop). */
    data object Stopped : ServiceUiState

    /**
     * The service could not run (e.g. BT adapter unavailable, missing grant at promotion).
     * Renders a red banner with [reason].
     *
     * @property reason short non-jargon reason, e.g. "Bluetooth unavailable".
     */
    data class Error(val reason: String) : ServiceUiState
}

/**
 * Push-to-talk control state (DESIGN.md §4 S2). The visual transmit flip is local to the
 * composable (≤100 ms); this models the *enabled/disabled* semantics the screen needs.
 */
sealed interface PttUiState {
    /** Service running + audio granted, not currently transmitting — ready to press. */
    data object Idle : PttUiState

    /** Currently held down / transmitting ("ON AIR"). */
    data object Transmitting : PttUiState

    /** Disabled because the mesh service is not running. */
    data object DisabledNoService : PttUiState

    /** Disabled because `RECORD_AUDIO` is not granted. */
    data object DisabledNoAudio : PttUiState
}

// =============================================================================
// S3 — Channel picker (DESIGN.md §4 S3, AC-UI-15..18)
// =============================================================================

/**
 * Channel-picker state: the declared channels split into Group / Private sections, plus the
 * currently-selected channel and capacity/enablement flags.
 *
 * @property channels all declared channels (Group + Private), each with its selection flag.
 * @property selectedChannelId the channel currently subscribed/active, or `null` if none.
 * @property atCapacity `true` when the channel registry is at `MAX_CHANNELS` (256) — an info
 *   row, not an error.
 * @property enabled `false` when the service is stopped (the picker is non-interactive).
 */
data class ChannelPickerUiState(
    val channels: List<ChannelUiState> = emptyList(),
    val selectedChannelId: ChannelId? = null,
    val atCapacity: Boolean = false,
    val enabled: Boolean = false,
) {
    /** Group channels only (DESIGN.md §4 S3 "Group" section). */
    val groupChannels: List<ChannelUiState> get() = channels.filter { it.kind == ChannelUiKind.GROUP }

    /** Private channels only (DESIGN.md §4 S3 "Private" section). */
    val privateChannels: List<ChannelUiState> get() = channels.filter { it.kind == ChannelUiKind.PRIVATE }

    /** `true` when there are no declared channels (the "No channels yet" empty state). */
    val isEmpty: Boolean get() = channels.isEmpty()
}

/**
 * One channel row in the picker.
 *
 * @property id the channel id (rendered in Fira Code).
 * @property kind group vs private (drives the section + icon).
 * @property label display name (channel id for group; peer id hex for private).
 * @property recipientId for a [ChannelUiKind.PRIVATE] channel, the intended recipient; else `null`.
 * @property selected `true` when this channel is the currently-subscribed/active one.
 * @property contentDescription full TalkBack description for the row.
 */
data class ChannelUiState(
    val id: ChannelId,
    val kind: ChannelUiKind,
    val label: String,
    val recipientId: DeviceId? = null,
    val selected: Boolean = false,
    val contentDescription: String = "",
)

/** UI projection of `channel.ChannelKind` (kept Android/backend-free in the contract). */
enum class ChannelUiKind { GROUP, PRIVATE }

// =============================================================================
// S4 — Peer + signal list (DESIGN.md §4 S4, AC-UI-19..22)
// =============================================================================

/**
 * Peer-list state: the stable, sorted list of known peers plus the empty flag.
 *
 * @property peers the known peers, sorted by id for a stable `LazyColumn` key order.
 */
data class PeerListUiState(
    val peers: List<PeerRowUiState> = emptyList(),
) {
    /** `true` when no peer has been seen yet (the "Searching for riders…" empty state). */
    val isEmpty: Boolean get() = peers.isEmpty()

    /** Number of currently-connected peers (the S2 condensed summary source). */
    val connectedCount: Int get() = peers.count { it.connected }
}

/**
 * One peer row (DESIGN.md §4 S4). The reducer key is [deviceId]; use it as the stable
 * `LazyColumn` key.
 *
 * @property deviceId the peer's stable id (`Long`); rendered as truncated hex in Fira Code.
 * @property idHex the id formatted as hex for display (e.g. "AB:CD").
 * @property connected `true` if currently connected (green dot) vs disconnected (gray, greyed row).
 * @property bonded `true` if a current bond is on record (lock + "Bonded") vs "Unbonded".
 * @property rssiDbm latest RSSI in dBm, or `null` if none observed ("—").
 * @property signal the stepped 0..4 signal bucket derived from [rssiDbm].
 * @property contentDescription full TalkBack description, e.g.
 *   "Peer AB:CD, connected, bonded, signal strong, minus 67 dBm".
 */
data class PeerRowUiState(
    val deviceId: DeviceId,
    val idHex: String,
    val connected: Boolean,
    val bonded: Boolean,
    val rssiDbm: Int?,
    val signal: SignalBucket,
    val contentDescription: String = "",
)

/**
 * RSSI → stepped signal bucket (DESIGN.md §4 S4): ≥-55 = [FOUR], -55..-67 = [THREE],
 * -67..-80 = [TWO], <-80 = [ONE], `null` RSSI = [NONE] (rendered "—").
 *
 * @property bars number of filled bars (0..4).
 */
enum class SignalBucket(val bars: Int) {
    NONE(0),
    ONE(1),
    TWO(2),
    THREE(3),
    FOUR(4),
}

// =============================================================================
// S5 — Pairing one-shot events (DESIGN.md §4 S5, AC-UI-23..25)
// =============================================================================

/**
 * A one-shot pairing/bonding outcome surfaced via a `SharedFlow` (replay=0, no redelivery on
 * recomposition — AC-UI-24). Mapped from `MeshNode.PairingOutcome` and the `BondRemoved`
 * connection event by [StateMappers]. The host collects these and shows a snackbar/banner.
 */
sealed interface PairingUiEvent {
    /** The id this event pertains to (rendered as hex; never key material). */
    val deviceId: DeviceId

    /** The hex form of [deviceId] for display. */
    val idHex: String

    /** Success — a peer's key was installed (green snackbar "Paired with AB:CD"). */
    data class Paired(override val deviceId: DeviceId, override val idHex: String) : PairingUiEvent

    /**
     * Pairing was rejected (red inline banner with a non-jargon [reason]). Covers
     * `RejectedNotBonded`, `RejectedIdMismatch`, and `RejectedInvalidKey`.
     */
    data class Rejected(
        override val deviceId: DeviceId,
        override val idHex: String,
        val reason: String,
    ) : PairingUiEvent

    /** The OS bond was removed (gray "Unpaired" snackbar). */
    data class Unpaired(override val deviceId: DeviceId, override val idHex: String) : PairingUiEvent
}

// =============================================================================
// Actions — the lambda surface the screens invoke (owned by IntercomViewModel)
// =============================================================================

/**
 * The complete set of UI actions the screens call. The W3 screens take exactly these
 * lambdas (individually or as this bundle) and never call the backend directly.
 *
 * - [onGrant]/[onRetry]/[onOpenSettings] — S1 onboarding (request perms / retry / settings).
 * - [onStart]/[onStop] — S2 service control (send start/stop `Intent`).
 * - [onPttDown]/[onPttUp] — S2 push-to-talk (send PTT `Intent`s; non-blocking).
 * - [onSelectChannel] — S3 channel selection (the ViewModel is the SOLE caller of
 *   `ChannelRegistry.subscribe`/`unsubscribe` — AC-UI-16).
 */
data class IntercomActions(
    val onGrant: () -> Unit,
    val onRetry: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onStart: () -> Unit,
    val onStop: () -> Unit,
    val onPttDown: () -> Unit,
    val onPttUp: () -> Unit,
    val onSelectChannel: (ChannelId) -> Unit,
)
