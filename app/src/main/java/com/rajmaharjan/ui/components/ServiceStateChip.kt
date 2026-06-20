package com.rajmaharjan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.ServiceUiState

/**
 * Small chip showing the foreground-service lifecycle state.
 *
 * Always renders a colored dot **plus** a text label — color is never the sole indicator
 * (DESIGN.md §1 accessibility, AC-UI-07, AC-UI-08).
 *
 * States:
 * - [ServiceUiState.Running]  → green dot  + "Connected"
 * - [ServiceUiState.Starting] → yellow dot + "Starting…"
 * - [ServiceUiState.Stopped]  → gray dot   + "Stopped"
 * - [ServiceUiState.Error]    → red dot    + "Error"
 */
@Composable
fun ServiceStateChip(
    service: ServiceUiState,
    modifier: Modifier = Modifier,
) {
    val colors = IntercomTheme.colors

    val dotColor: Color
    val label: String
    val chipDescription: String

    when (service) {
        is ServiceUiState.Running -> {
            dotColor = colors.connected
            label = "Connected"
            chipDescription = "Service running, connected"
        }
        is ServiceUiState.Starting -> {
            dotColor = colors.warningYellow
            label = "Starting…"
            chipDescription = "Service starting"
        }
        is ServiceUiState.Stopped -> {
            dotColor = colors.disconnected
            label = "Stopped"
            chipDescription = "Service stopped"
        }
        is ServiceUiState.Error -> {
            dotColor = colors.errorRed
            label = "Error"
            chipDescription = "Service error: ${service.reason}"
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.semantics { contentDescription = chipDescription },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            // Colored dot — ALWAYS paired with the text label below (never color-only, AC-UI-08)
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color = dotColor, shape = CircleShape),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

// ── Previews ─────────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF0B0F14, name = "Chip — Running")
@Composable
private fun ServiceStateChipRunningPreview() {
    IntercomTheme {
        ServiceStateChip(service = ServiceUiState.Running)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0F14, name = "Chip — Error")
@Composable
private fun ServiceStateChipErrorPreview() {
    IntercomTheme {
        ServiceStateChip(service = ServiceUiState.Error(reason = "Bluetooth unavailable"))
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0F14, name = "Chip — Starting")
@Composable
private fun ServiceStateChipStartingPreview() {
    IntercomTheme {
        ServiceStateChip(service = ServiceUiState.Starting)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0F14, name = "Chip — Stopped")
@Composable
private fun ServiceStateChipStoppedPreview() {
    IntercomTheme {
        ServiceStateChip(service = ServiceUiState.Stopped)
    }
}
