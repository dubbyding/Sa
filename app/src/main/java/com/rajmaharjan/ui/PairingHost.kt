package com.rajmaharjan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.PairingUiEvent
import kotlinx.coroutines.flow.SharedFlow

/**
 * Pairing-outcome host (S5, DESIGN.md §4 S5, AC-UI-23..26).
 *
 * Collects one-shot [PairingUiEvent]s from a [SharedFlow] (replay=0, no redelivery on
 * recomposition — AC-UI-24) and renders the appropriate snackbar or inline banner:
 *
 * - [PairingUiEvent.Paired]: green snackbar "Paired with AB:CD"
 * - [PairingUiEvent.Rejected]: red inline [PairingRejectionBanner] with non-jargon reason
 * - [PairingUiEvent.Unpaired]: gray "Unpaired" snackbar
 *
 * The rejection banner visibility is ephemeral local state (cleared on dismiss or new event
 * of another kind). The caller is stateless except for this banner toggle. Snackbar/banner
 * both announced via `liveRegion`. Dismiss targets ≥48 dp.
 *
 * @param pairingEvents the `SharedFlow<PairingUiEvent>` from the ViewModel (no redelivery)
 * @param snackbarHostState the host state to show snackbars (passed from the caller for hoisting)
 * @param modifier optional modifier applied to the banner overlay column
 */
@Composable
fun PairingHost(
    pairingEvents: SharedFlow<PairingUiEvent>,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    // Ephemeral banner state — null means no active rejection banner.
    var rejectionReason by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pairingEvents) {
        pairingEvents.collect { event ->
            when (event) {
                is PairingUiEvent.Paired -> {
                    rejectionReason = null
                    val message = "Paired with ${event.idHex}"
                    snackbarHostState.showSnackbar(
                        message = message,
                        duration = SnackbarDuration.Short,
                    )
                }

                is PairingUiEvent.Rejected -> {
                    // Show the inline red banner instead of a snackbar (DESIGN.md §4 S5).
                    rejectionReason = event.reason
                }

                is PairingUiEvent.Unpaired -> {
                    rejectionReason = null
                    val message = "Unpaired from ${event.idHex}"
                    snackbarHostState.showSnackbar(
                        message = message,
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
    }

    val reason = rejectionReason
    if (reason != null) {
        Box(modifier = modifier) {
            PairingRejectionBanner(
                reason = reason,
                onDismiss = { rejectionReason = null },
            )
        }
    }
}

/**
 * Inline rejection banner for pairing failures (DESIGN.md §4 S5).
 * Rendered as a red banner with error icon, reason text, and close button.
 *
 * @param reason non-jargon reason (e.g. "Invalid key" or "Bond not found")
 * @param onDismiss callback when the close button is pressed
 * @param modifier optional modifier
 */
@Composable
fun PairingRejectionBanner(
    reason: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IntercomTheme.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.errorRed.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Pairing failed: $reason"
                liveRegion = LiveRegionMode.Polite
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Error,
                contentDescription = null,
                tint = colors.errorRed,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Pairing failed",
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    color = colors.errorRed,
                )
                Text(
                    text = reason,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = IntercomTheme.colors.let {
                        androidx.compose.material3.MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Dismiss pairing error",
                tint = colors.errorRed,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * Preview of the pairing rejection banner (dark theme).
 */
@Preview(showBackground = true)
@Composable
private fun PairingRejectionBannerPreview() {
    IntercomTheme {
        PairingRejectionBanner(
            reason = "Invalid encryption key",
            onDismiss = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}
