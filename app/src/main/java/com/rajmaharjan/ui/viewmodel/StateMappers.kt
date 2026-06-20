package com.rajmaharjan.ui.viewmodel

import com.rajmaharjan.MeshNode
import com.rajmaharjan.channel.ChannelKind
import com.rajmaharjan.connection.ConnectionEvent
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId

/**
 * **Pure** mapping functions (T3) — no Android, no Compose, no coroutine deps — that reduce
 * backend signals into the frozen [IntercomUiState] value types. Kept pure so T10 can
 * unit-test every boundary on the JVM.
 *
 * The functions here own the deterministic projections DESIGN.md pins:
 * - [reducePeers]      — fold a [ConnectionEvent] into the peer map (AC-UI-20/21).
 * - [signalBucket]     — RSSI dBm → stepped [SignalBucket] (DESIGN.md §4 S4 thresholds).
 * - [toOnboardingState]— a [PermissionSnapshot] → [OnboardingUiState] (AC-UI-01..06).
 * - [reduceService]    — [ServicePhase] → [ServiceUiState] (AC-UI-09).
 * - [toPairingEvent]   — `PairingOutcome` / `BondRemoved` → [PairingUiEvent] (AC-UI-24).
 * - [toChannelState]   — declared channel kinds + subscription → [ChannelUiState] list.
 */
object StateMappers {

    // -------------------------------------------------------------------------
    // Peer reduction (S4 — AC-UI-19/20/21)
    // -------------------------------------------------------------------------

    /**
     * The mutable per-peer accumulator the reducer folds [ConnectionEvent]s into. Mirrors
     * the FROZEN `PeerRegistry` semantics (the UI does NOT mutate `PeerRegistry`; it reduces
     * the same event stream independently for display):
     * - `Connected`   → connected, keep prior rssi unless the event carries one;
     * - `Disconnected`→ not connected, KEEP rssi + bond (a known peer returns w/o re-pair);
     * - `RssiReading` → update rssi, keep connection state;
     * - `Bonded`      → bonded = true;
     * - `BondRemoved` → bonded = false (fail-closed).
     */
    data class PeerAccumulator(
        val deviceId: DeviceId,
        val connected: Boolean = false,
        val bonded: Boolean = false,
        val rssiDbm: Int? = null,
    )

    /**
     * Fold one [event] into [current], returning the new accumulator map. Pure; the caller
     * owns the map (the bus holds it in a `MutableStateFlow`).
     */
    fun reducePeers(
        current: Map<DeviceId, PeerAccumulator>,
        event: ConnectionEvent,
    ): Map<DeviceId, PeerAccumulator> {
        val id = event.deviceId
        val prev = current[id] ?: PeerAccumulator(deviceId = id)
        val next = when (event) {
            is ConnectionEvent.Connected ->
                prev.copy(connected = true, rssiDbm = event.rssi ?: prev.rssiDbm)
            is ConnectionEvent.Disconnected ->
                prev.copy(connected = false)
            is ConnectionEvent.RssiReading ->
                prev.copy(rssiDbm = event.rssi)
            is ConnectionEvent.Bonded ->
                prev.copy(bonded = true)
            is ConnectionEvent.BondRemoved ->
                prev.copy(bonded = false)
        }
        return current + (id to next)
    }

    /** Project the accumulator map into the sorted, display-ready [PeerListUiState] (S4). */
    fun toPeerListState(accumulators: Map<DeviceId, PeerAccumulator>): PeerListUiState =
        PeerListUiState(
            peers = accumulators.values
                .sortedBy { it.deviceId }
                .map { toPeerRow(it) },
        )

    /** Project a single accumulator into a display [PeerRowUiState] (icon + label + bucket). */
    fun toPeerRow(acc: PeerAccumulator): PeerRowUiState {
        val hex = idHex(acc.deviceId)
        val bucket = signalBucket(acc.rssiDbm)
        return PeerRowUiState(
            deviceId = acc.deviceId,
            idHex = hex,
            connected = acc.connected,
            bonded = acc.bonded,
            rssiDbm = acc.rssiDbm,
            signal = bucket,
            contentDescription = peerContentDescription(hex, acc.connected, acc.bonded, acc.rssiDbm, bucket),
        )
    }

    /**
     * RSSI dBm → stepped [SignalBucket] (DESIGN.md §4 S4): ≥-55 → FOUR, -55..-67 → THREE,
     * -67..-80 → TWO, <-80 → ONE, `null` → NONE ("—"). Boundary convention: the stronger
     * (higher) bucket owns the shared endpoint (-55 → FOUR, -67 → THREE, -80 → TWO).
     */
    fun signalBucket(rssiDbm: Int?): SignalBucket = when {
        rssiDbm == null -> SignalBucket.NONE
        rssiDbm >= -55 -> SignalBucket.FOUR
        rssiDbm >= -67 -> SignalBucket.THREE
        rssiDbm >= -80 -> SignalBucket.TWO
        else -> SignalBucket.ONE
    }

    /** Human signal word for the content description. */
    private fun signalWord(bucket: SignalBucket): String = when (bucket) {
        SignalBucket.NONE -> "no signal"
        SignalBucket.ONE -> "weak"
        SignalBucket.TWO -> "fair"
        SignalBucket.THREE -> "good"
        SignalBucket.FOUR -> "strong"
    }

    private fun peerContentDescription(
        hex: String,
        connected: Boolean,
        bonded: Boolean,
        rssiDbm: Int?,
        bucket: SignalBucket,
    ): String {
        val conn = if (connected) "connected" else "disconnected"
        val bond = if (bonded) "bonded" else "unbonded"
        val sig = if (rssiDbm == null) {
            "signal unknown"
        } else {
            "signal ${signalWord(bucket)}, ${dbmSpoken(rssiDbm)}"
        }
        return "Peer $hex, $conn, $bond, $sig"
    }

    /** Spoken dBm, e.g. -67 → "minus 67 dBm" (DESIGN.md §4 S4 a11y example). */
    private fun dbmSpoken(rssiDbm: Int): String =
        if (rssiDbm < 0) "minus ${-rssiDbm} dBm" else "$rssiDbm dBm"

    /**
     * A [DeviceId] (`Long`) → truncated colon-grouped uppercase hex for display, e.g.
     * `0xAABBCCDD…` → "AB:CD". Shows the high two bytes (most-significant) of the 8-byte id.
     */
    fun idHex(deviceId: DeviceId): String {
        val high = (deviceId ushr 56) and 0xFF
        val next = (deviceId ushr 48) and 0xFF
        return "%02X:%02X".format(high, next)
    }

    // -------------------------------------------------------------------------
    // Onboarding (S1 — AC-UI-01..06)
    // -------------------------------------------------------------------------

    /**
     * A pure, Android-free snapshot of the permission gate's verdict, captured by the
     * ViewModel from `PermissionGate` and the request result. Keeping the mapper off the
     * `PermissionGate`/`Context` types makes the S1 reduction fully JVM-testable.
     *
     * @property missing the still-missing required permissions, in declared order (rows).
     * @property allGranted `true` iff `hasAllRequiredPermissions()` (fail-closed source).
     * @property userDenied `true` once the user has denied at least one grant this run.
     * @property permanentlyDenied `true` once any required grant is "Don't ask again".
     */
    data class PermissionSnapshot(
        val missing: List<String>,
        val allGranted: Boolean,
        val userDenied: Boolean = false,
        val permanentlyDenied: Boolean = false,
    )

    /**
     * Reduce a [PermissionSnapshot] to [OnboardingUiState] (AC-UI-01..06). Fail-closed:
     * onboarding is [OnboardingUiState.Granted] ONLY when [PermissionSnapshot.allGranted]
     * (the gate's `hasAllRequiredPermissions()`), never inferred from a request result map.
     *
     * @param labeller maps a raw permission string to its [PermissionRowUiState] (the
     *   labels/rationale live in the Android layer; injected so this stays Android-free).
     */
    fun toOnboardingState(
        snapshot: PermissionSnapshot,
        labeller: (String) -> PermissionRowUiState,
    ): OnboardingUiState {
        if (snapshot.allGranted) return OnboardingUiState.Granted
        val rows = snapshot.missing.map(labeller)
        return when {
            snapshot.permanentlyDenied -> OnboardingUiState.PermanentlyDenied(rows)
            snapshot.userDenied -> OnboardingUiState.Denied(rows)
            else -> OnboardingUiState.Needed(rows)
        }
    }

    // -------------------------------------------------------------------------
    // Service state (S2 — AC-UI-07/08/09)
    // -------------------------------------------------------------------------

    /**
     * The discrete service lifecycle phase the service publishes. Mapped 1:1 to
     * [ServiceUiState]; modelled separately so the publisher stays decoupled from the UI type.
     */
    sealed interface ServicePhase {
        data object Starting : ServicePhase
        data object Running : ServicePhase
        data object Stopped : ServicePhase
        data class Error(val reason: String) : ServicePhase
    }

    /** [ServicePhase] → [ServiceUiState] (AC-UI-09). */
    fun reduceService(phase: ServicePhase): ServiceUiState = when (phase) {
        ServicePhase.Starting -> ServiceUiState.Starting
        ServicePhase.Running -> ServiceUiState.Running
        ServicePhase.Stopped -> ServiceUiState.Stopped
        is ServicePhase.Error -> ServiceUiState.Error(phase.reason)
    }

    /**
     * Derive the PTT control state (S2) from the service state + audio grant. Disabled when
     * the service is not [ServiceUiState.Running] (no-service) or when audio is not granted
     * (no-audio); otherwise [PttUiState.Idle] unless [transmitting].
     */
    fun pttState(
        service: ServiceUiState,
        audioGranted: Boolean,
        transmitting: Boolean,
    ): PttUiState = when {
        service !is ServiceUiState.Running -> PttUiState.DisabledNoService
        !audioGranted -> PttUiState.DisabledNoAudio
        transmitting -> PttUiState.Transmitting
        else -> PttUiState.Idle
    }

    // -------------------------------------------------------------------------
    // Pairing one-shot events (S5 — AC-UI-23/24/25)
    // -------------------------------------------------------------------------

    /** Map a `MeshNode.PairingOutcome` to a one-shot [PairingUiEvent] (AC-UI-24). */
    fun toPairingEvent(outcome: MeshNode.PairingOutcome): PairingUiEvent {
        val hex = idHex(outcome.deviceId)
        return when (outcome) {
            is MeshNode.PairingOutcome.Installed ->
                PairingUiEvent.Paired(outcome.deviceId, hex)
            is MeshNode.PairingOutcome.RejectedNotBonded ->
                PairingUiEvent.Rejected(outcome.deviceId, hex, "Pairing rejected: peer is not bonded")
            is MeshNode.PairingOutcome.RejectedIdMismatch ->
                PairingUiEvent.Rejected(outcome.deviceId, hex, "Pairing rejected: device identity mismatch")
            is MeshNode.PairingOutcome.RejectedInvalidKey ->
                PairingUiEvent.Rejected(outcome.deviceId, hex, "Pairing rejected: invalid key")
        }
    }

    /** Map a `BondRemoved` connection event to the "Unpaired" one-shot event (AC-UI-25). */
    fun bondRemovedEvent(deviceId: DeviceId): PairingUiEvent =
        PairingUiEvent.Unpaired(deviceId, idHex(deviceId))

    // -------------------------------------------------------------------------
    // Channels (S3 — AC-UI-15/16/17)
    // -------------------------------------------------------------------------

    /**
     * One declared channel's backend facts, captured by the bus from `ChannelRegistry`
     * (`kindOf` + `isSubscribed`). Android-free so the projection stays testable.
     */
    data class ChannelSnapshot(
        val id: ChannelId,
        val kind: ChannelKind,
        val subscribed: Boolean,
    )

    /** Project the declared-channel snapshots into the [ChannelUiState] list (S3). */
    fun toChannelStates(snapshots: List<ChannelSnapshot>): List<ChannelUiState> =
        snapshots
            .sortedBy { it.id }
            .map { snap ->
                when (val k = snap.kind) {
                    ChannelKind.Group -> ChannelUiState(
                        id = snap.id,
                        kind = ChannelUiKind.GROUP,
                        label = "Group ${snap.id}",
                        recipientId = null,
                        selected = snap.subscribed,
                        contentDescription = "Group channel ${snap.id}${selectedSuffix(snap.subscribed)}",
                    )
                    is ChannelKind.Private -> ChannelUiState(
                        id = snap.id,
                        kind = ChannelUiKind.PRIVATE,
                        label = "Private ${idHex(k.destinationId)}",
                        recipientId = k.destinationId,
                        selected = snap.subscribed,
                        contentDescription =
                            "Private channel with ${idHex(k.destinationId)}${selectedSuffix(snap.subscribed)}",
                    )
                }
            }

    private fun selectedSuffix(selected: Boolean): String = if (selected) ", selected" else ""
}
