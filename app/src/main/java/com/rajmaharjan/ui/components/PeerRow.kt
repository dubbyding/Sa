package com.rajmaharjan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.theme.dataTextStyle
import com.rajmaharjan.ui.viewmodel.PeerRowUiState
import com.rajmaharjan.ui.viewmodel.SignalBucket

/**
 * One peer row in the S4 peer list.
 *
 * Minimum height ≥56 dp (DESIGN.md §4 S4 / DESIGN.md §1 touch targets).
 *
 * Layout (left → right):
 * - Connection dot: green filled circle when connected, gray when disconnected.
 *   Never color-only — the full row contentDescription covers the state for TalkBack.
 * - Center: peer id in [dataTextStyle] (Fira Code) + bond badge (lock icon +
 *   "Bonded" green / lock-open + "Unbonded" gray — icon + label pair, not color alone).
 * - Right: [SignalBars] + dBm value in [dataTextStyle] (or "—" when rssiDbm is null).
 *
 * The row is dim (alpha 0.4) when disconnected (DESIGN.md §4 S4 "greyed").
 * [PeerRowUiState.contentDescription] is applied to the row root for TalkBack
 * (e.g. "Peer AB:CD, connected, bonded, signal strong, minus 67 dBm").
 *
 * @param peer pre-mapped peer state from [PeerListUiState.peers].
 * @param modifier optional layout modifier.
 */
@Composable
fun PeerRow(
    peer: PeerRowUiState,
    modifier: Modifier = Modifier,
) {
    val colors = IntercomTheme.colors
    val dotColor = if (peer.connected) colors.connected else colors.disconnected
    val bondColor = if (peer.bonded) colors.connected else colors.disconnected
    val rowAlpha = if (peer.connected) 1f else 0.4f
    val dBmText = peer.rssiDbm?.let { "$it dBm" } ?: "—"

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .alpha(rowAlpha)
            .semantics(mergeDescendants = true) {
                contentDescription = peer.contentDescription
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ── Left: connection dot ─────────────────────────────────────────
            // Color paired with the row contentDescription text — not color-only.
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )

            Spacer(modifier = Modifier.width(12.dp))

            // ── Center: peer id + bond badge ─────────────────────────────────
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = peer.idHex,
                    style = dataTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Icon + label pair — never color alone (DESIGN.md §1 + §2).
                    Icon(
                        imageVector = if (peer.bonded) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = null, // parent row contentDescription covers bond state
                        tint = bondColor,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = if (peer.bonded) "Bonded" else "Unbonded",
                        style = dataTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal),
                        color = bondColor,
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // ── Right: signal bars + dBm ─────────────────────────────────────
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                SignalBars(bucket = peer.signal)
                Text(
                    text = dBmText,
                    style = dataTextStyle.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── Previews ──────────────────────────────────────────────────────────────────

@Preview(
    name = "PeerRow – connected bonded (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewPeerRowConnectedBonded() {
    IntercomTheme {
        PeerRow(
            peer = PeerRowUiState(
                deviceId = 0xABCDL,
                idHex = "AB:CD",
                connected = true,
                bonded = true,
                rssiDbm = -67,
                signal = SignalBucket.THREE,
                contentDescription = "Peer AB:CD, connected, bonded, signal good, minus 67 dBm",
            ),
        )
    }
}

@Preview(
    name = "PeerRow – disconnected unbonded (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewPeerRowDisconnected() {
    IntercomTheme {
        PeerRow(
            peer = PeerRowUiState(
                deviceId = 0xEF01L,
                idHex = "EF:01",
                connected = false,
                bonded = false,
                rssiDbm = null,
                signal = SignalBucket.NONE,
                contentDescription = "Peer EF:01, disconnected, unbonded, no signal",
            ),
        )
    }
}

@Preview(
    name = "PeerRow – connected unbonded strong signal (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewPeerRowConnectedUnbonded() {
    IntercomTheme {
        PeerRow(
            peer = PeerRowUiState(
                deviceId = 0x1234L,
                idHex = "12:34",
                connected = true,
                bonded = false,
                rssiDbm = -52,
                signal = SignalBucket.FOUR,
                contentDescription = "Peer 12:34, connected, unbonded, signal strong, minus 52 dBm",
            ),
        )
    }
}
