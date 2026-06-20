package com.rajmaharjan.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.ui.components.PeerRow
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.PeerListUiState
import com.rajmaharjan.ui.viewmodel.PeerRowUiState
import com.rajmaharjan.ui.viewmodel.SignalBucket

/**
 * S4 — Peer + signal status list (DESIGN.md §4 S4, AC-UI-19..22).
 *
 * Stateless composable: receives the full [PeerListUiState] and renders it.
 * The ViewModel owns all state; this composable has no side effects.
 *
 * States:
 * - **empty** ([PeerListUiState.isEmpty]): "Searching for riders…" + indeterminate
 *   progress indicator (TalkBack: "Searching for riders, scanning").
 * - **populated**: [LazyColumn] of [PeerRow]s. Each row uses [PeerRowUiState.deviceId]
 *   as the stable `key` to avoid spurious recompositions on list updates (DESIGN.md §5,
 *   anti-pattern guard).
 *
 * @param state the current peer list state from [IntercomUiState.peers].
 * @param modifier optional layout modifier.
 */
@Composable
fun PeerListSection(
    state: PeerListUiState,
    modifier: Modifier = Modifier,
) {
    if (state.isEmpty) {
        // ── Empty state ───────────────────────────────────────────────────────
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp)
                .semantics {
                    contentDescription = "Searching for riders, scanning"
                },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Searching for riders…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    } else {
        // ── Peer list ─────────────────────────────────────────────────────────
        LazyColumn(modifier = modifier.fillMaxWidth()) {
            items(
                items = state.peers,
                // Stable key: deviceId (Long) — prevents spurious recomposition on
                // list updates triggered by ConnectionEvent stream (DESIGN.md §5).
                key = { peer -> peer.deviceId },
            ) { peer ->
                PeerRow(
                    peer = peer,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// ── Previews ──────────────────────────────────────────────────────────────────

@Preview(
    name = "PeerListSection – empty (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewPeerListEmpty() {
    IntercomTheme {
        PeerListSection(state = PeerListUiState())
    }
}

@Preview(
    name = "PeerListSection – connected + bonded (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewPeerListConnectedBonded() {
    IntercomTheme {
        PeerListSection(
            state = PeerListUiState(
                peers = listOf(
                    PeerRowUiState(
                        deviceId = 0xABCDL,
                        idHex = "AB:CD",
                        connected = true,
                        bonded = true,
                        rssiDbm = -67,
                        signal = SignalBucket.THREE,
                        contentDescription = "Peer AB:CD, connected, bonded, signal good, minus 67 dBm",
                    ),
                    PeerRowUiState(
                        deviceId = 0x1234L,
                        idHex = "12:34",
                        connected = true,
                        bonded = false,
                        rssiDbm = -52,
                        signal = SignalBucket.FOUR,
                        contentDescription = "Peer 12:34, connected, unbonded, signal strong, minus 52 dBm",
                    ),
                ),
            ),
        )
    }
}

@Preview(
    name = "PeerListSection – disconnected (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewPeerListDisconnected() {
    IntercomTheme {
        PeerListSection(
            state = PeerListUiState(
                peers = listOf(
                    PeerRowUiState(
                        deviceId = 0xEF01L,
                        idHex = "EF:01",
                        connected = false,
                        bonded = false,
                        rssiDbm = null,
                        signal = SignalBucket.NONE,
                        contentDescription = "Peer EF:01, disconnected, unbonded, no signal",
                    ),
                ),
            ),
        )
    }
}
