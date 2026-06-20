package com.rajmaharjan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.ui.components.PttButton
import com.rajmaharjan.ui.components.ServiceStateChip
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.MainUiState
import com.rajmaharjan.ui.viewmodel.PttUiState
import com.rajmaharjan.ui.viewmodel.ServiceUiState

/**
 * S2 — Main / PTT + service state screen (DESIGN.md §4 S2, AC-UI-07..14).
 *
 * Stateless composable: all state comes in via [state]; all actions are forwarded
 * via lambdas. No ViewModel, no coroutine scope, no backend calls.
 *
 * Layout:
 * - Top app bar: [ServiceStateChip] on the left + overflow menu with "Stop intercom"
 * - Center: [PttButton] (~96 dp)
 * - Below PTT: active-channel label (clickable → [onOpenChannelPicker])
 * - Peer count summary (clickable → [onOpenPeers])
 * - Error banner when [ServiceUiState.Error]
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: MainUiState,
    onStop: () -> Unit,
    onPttDown: () -> Unit,
    onPttUp: () -> Unit,
    onOpenChannelPicker: () -> Unit,
    onOpenPeers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    // Service state chip — left side of app bar (AC-UI-07, AC-UI-08)
                    ServiceStateChip(service = state.service)
                },
                actions = {
                    // Overflow menu
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Stop intercom",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onStop()
                                },
                                modifier = Modifier.sizeIn(minHeight = 48.dp),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp),
        ) {
            // Error banner — shown when service is in error state (AC-UI-14)
            if (state.service is ServiceUiState.Error) {
                ErrorBanner(reason = state.service.reason)
                Spacer(modifier = Modifier.height(24.dp))
            }

            // Center: PTT button — dominant element (AC-UI-10, AC-UI-11, AC-UI-12, AC-UI-13)
            PttButton(
                ptt = state.ptt,
                onDown = onPttDown,
                onUp = onPttUp,
            )

            Spacer(modifier = Modifier.height(32.dp))

            // Active channel label — tap to open channel picker (AC-UI-15 affordance)
            val channelLabel = state.activeChannelLabel ?: "No channel selected"
            Text(
                text = channelLabel,
                style = MaterialTheme.typography.titleMedium,
                color = if (state.activeChannelLabel != null)
                    MaterialTheme.colorScheme.onSurface
                else
                    MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .sizeIn(minHeight = 48.dp)
                    .clickable(onClick = onOpenChannelPicker)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = if (state.activeChannelLabel != null)
                            "Active channel: ${state.activeChannelLabel}. Tap to change channel."
                        else
                            "No channel selected. Tap to pick a channel."
                        role = Role.Button
                    },
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Peer count summary — tap to open peer list (AC-UI-19 affordance)
            val peerCountText = when (state.connectedPeerCount) {
                0 -> "No peers connected"
                1 -> "1 peer connected"
                else -> "${state.connectedPeerCount} peers connected"
            }
            Text(
                text = peerCountText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .sizeIn(minHeight = 48.dp)
                    .clickable(onClick = onOpenPeers)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = "$peerCountText. Tap to view peers."
                        role = Role.Button
                    },
            )
        }
    }
}

// ── Error banner ──────────────────────────────────────────────────────────────

@Composable
private fun ErrorBanner(reason: String, modifier: Modifier = Modifier) {
    val colors = IntercomTheme.colors
    Surface(
        color = colors.errorRed.copy(alpha = 0.15f),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Error: $reason" },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // Leading error icon — pairs icon + text per DESIGN.md §2 (color alone is not a signal)
            // contentDescription null: the row's merged contentDescription already conveys the message
            Icon(
                imageVector = Icons.Filled.Error,
                contentDescription = null,
                tint = colors.errorRed,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Error: $reason",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.errorRed,
            )
        }
    }
}

// ── Previews ─────────────────────────────────────────────────────────────────

@Preview(
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    name = "MainScreen — Idle",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun MainScreenIdlePreview() {
    IntercomTheme {
        MainScreen(
            state = MainUiState(
                service = ServiceUiState.Running,
                ptt = PttUiState.Idle,
                activeChannelLabel = "Channel 1",
                connectedPeerCount = 3,
            ),
            onStop = {},
            onPttDown = {},
            onPttUp = {},
            onOpenChannelPicker = {},
            onOpenPeers = {},
        )
    }
}

@Preview(
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    name = "MainScreen — Transmitting",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun MainScreenTransmittingPreview() {
    IntercomTheme {
        MainScreen(
            state = MainUiState(
                service = ServiceUiState.Running,
                ptt = PttUiState.Transmitting,
                activeChannelLabel = "Channel 1",
                connectedPeerCount = 2,
            ),
            onStop = {},
            onPttDown = {},
            onPttUp = {},
            onOpenChannelPicker = {},
            onOpenPeers = {},
        )
    }
}

@Preview(
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    name = "MainScreen — Stopped (Disabled PTT)",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun MainScreenStoppedPreview() {
    IntercomTheme {
        MainScreen(
            state = MainUiState(
                service = ServiceUiState.Stopped,
                ptt = PttUiState.DisabledNoService,
                activeChannelLabel = null,
                connectedPeerCount = 0,
            ),
            onStop = {},
            onPttDown = {},
            onPttUp = {},
            onOpenChannelPicker = {},
            onOpenPeers = {},
        )
    }
}

@Preview(
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    name = "MainScreen — Error",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun MainScreenErrorPreview() {
    IntercomTheme {
        MainScreen(
            state = MainUiState(
                service = ServiceUiState.Error(reason = "Bluetooth unavailable"),
                ptt = PttUiState.DisabledNoService,
                activeChannelLabel = null,
                connectedPeerCount = 0,
            ),
            onStop = {},
            onPttDown = {},
            onPttUp = {},
            onOpenChannelPicker = {},
            onOpenPeers = {},
        )
    }
}
