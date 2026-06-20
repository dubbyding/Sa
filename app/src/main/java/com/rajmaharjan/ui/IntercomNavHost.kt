package com.rajmaharjan.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.rajmaharjan.ui.viewmodel.IntercomActions
import com.rajmaharjan.ui.viewmodel.IntercomUiState
import com.rajmaharjan.ui.viewmodel.OnboardingUiState
import com.rajmaharjan.ui.viewmodel.PairingUiEvent
import kotlinx.coroutines.flow.SharedFlow

/**
 * State-driven navigation host (T9, DESIGN.md §4 nav/overlay structure).
 *
 * Does NOT use navigation-compose — two top-level destinations are not enough to warrant the
 * dependency and the route is fully derivable from [uiState]:
 *
 * - **Onboarding** ([OnboardingScreen]) — shown when [IntercomUiState.onboarding] is anything
 *   other than [OnboardingUiState.Granted]. Covers Loading, Needed, Denied, PermanentlyDenied.
 * - **Main** ([MainScreen]) — shown when onboarding is [OnboardingUiState.Granted].
 *   - [ChannelPickerSheet] presented as a [ModalBottomSheet] when ephemeral
 *     `pickerOpen` is `true` (opened from Main's channel-label tap; dismissed on select or
 *     sheet dismiss).
 *   - [PeerListSection] presented as a [ModalBottomSheet] when ephemeral `peerListOpen`
 *     is `true` (opened from Main's peer-count tap).
 *   - [PairingHost] overlaid on top of Main at all times while Main is the active destination;
 *     it collects the one-shot [pairingEvents] and writes snackbars to [snackbarHostState].
 *
 * All lambda wiring goes through [actions] (the VM's stable surface); no VM is touched here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntercomNavHost(
    uiState: IntercomUiState,
    pairingEvents: SharedFlow<PairingUiEvent>,
    actions: IntercomActions,
    snackbarHostState: SnackbarHostState,
) {
    // Ephemeral sheet-open flags — local to this nav host, not persisted.
    var pickerOpen by remember { mutableStateOf(false) }
    var peerListOpen by remember { mutableStateOf(false) }

    // Route is derived from onboarding state: not-Granted → S1, Granted → S2+overlays.
    if (uiState.onboarding !is OnboardingUiState.Granted) {
        // ── S1: Onboarding ─────────────────────────────────────────────────────
        OnboardingScreen(
            state = uiState.onboarding,
            onGrant = actions.onGrant,
            onRetry = actions.onRetry,
            onOpenSettings = actions.onOpenSettings,
        )
    } else {
        // ── S2: Main (+ S3 channel picker + S4 peer list + S5 pairing overlay) ─
        MainScreen(
            state = uiState.main,
            onStop = actions.onStop,
            onPttDown = actions.onPttDown,
            onPttUp = actions.onPttUp,
            onOpenChannelPicker = { pickerOpen = true },
            onOpenPeers = { peerListOpen = true },
        )

        // S3 — Channel picker sheet (ephemeral local state, no navigation-compose)
        if (pickerOpen) {
            ChannelPickerSheet(
                state = uiState.channels,
                onSelect = { channelId ->
                    actions.onSelectChannel(channelId)
                    pickerOpen = false
                },
                onDismiss = { pickerOpen = false },
            )
        }

        // S4 — Peer list sheet (ephemeral local state; PeerListSection wrapped in
        // a ModalBottomSheet so it matches the channel picker UX pattern).
        if (peerListOpen) {
            val peerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { peerListOpen = false },
                sheetState = peerSheetState,
            ) {
                PeerListSection(state = uiState.peers)
            }
        }

        // S5 — Pairing outcome overlay: always mounted while Main is active so
        // one-shot events fired during Main are never missed (replay=0 — AC-UI-24).
        PairingHost(
            pairingEvents = pairingEvents,
            snackbarHostState = snackbarHostState,
        )
    }
}
