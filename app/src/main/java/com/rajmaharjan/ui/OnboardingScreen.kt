package com.rajmaharjan.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.OnboardingUiState
import com.rajmaharjan.ui.viewmodel.PermissionRowUiState

// ── Permission icon map ───────────────────────────────────────────────────────

/**
 * Returns a [ImageVector] heuristically matched to the raw Android permission string.
 * Covers the permissions declared in [PermissionGate]: BT scan/connect/advertise,
 * RECORD_AUDIO, ACCESS_FINE/COARSE_LOCATION. Falls back to a generic lock icon so
 * icon is never absent (color is never the sole signal).
 */
private fun iconForPermission(permission: String): ImageVector = when {
    permission.contains("BLUETOOTH", ignoreCase = true) &&
            permission.contains("SCAN", ignoreCase = true) -> Icons.Filled.Bluetooth
    permission.contains("BLUETOOTH", ignoreCase = true) -> Icons.Filled.Bluetooth
    permission.contains("RECORD_AUDIO", ignoreCase = true) -> Icons.Filled.Mic
    permission.contains("LOCATION", ignoreCase = true) -> Icons.Filled.MyLocation
    else -> Icons.Filled.Lock
}

// ── OnboardingScreen ──────────────────────────────────────────────────────────

/**
 * Stateless S1 permission-onboarding screen (DESIGN.md §4 S1, AC-UI-01..06).
 *
 * Renders four states from [OnboardingUiState]:
 * - [OnboardingUiState.Loading]  — centered progress indicator.
 * - [OnboardingUiState.Needed]   — per-permission rows + "Grant permissions" CTA.
 * - [OnboardingUiState.Denied]   — warning banner + rationale rows + "Retry" CTA.
 * - [OnboardingUiState.PermanentlyDenied] — warning banner + rationale rows + "Open Settings".
 *
 * [OnboardingUiState.Granted] is intentionally not rendered here — the host screen
 * shows S2 when the state reaches Granted.
 *
 * Stateless: no ViewModel, no backend. Renders [state], calls lambdas.
 */
@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    onGrant: () -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            is OnboardingUiState.Loading -> LoadingContent()

            is OnboardingUiState.Needed -> PermissionContent(
                permissions = state.permissions,
                warningBanner = null,
                ctaLabel = "Grant permissions",
                ctaDescription = "Grant permissions button",
                onCta = onGrant,
            )

            is OnboardingUiState.Denied -> PermissionContent(
                permissions = state.permissions,
                warningBanner = "Some permissions were denied. Grant them to continue.",
                ctaLabel = "Retry",
                ctaDescription = "Retry permission request button",
                onCta = onRetry,
            )

            is OnboardingUiState.PermanentlyDenied -> PermissionContent(
                permissions = state.permissions,
                warningBanner = "Permissions permanently denied. Open Settings to grant them manually.",
                ctaLabel = "Open Settings",
                ctaDescription = "Open app settings button",
                onCta = onOpenSettings,
            )

            // Granted: host navigates away; this screen renders nothing.
            is OnboardingUiState.Granted -> Unit
        }
    }
}

// ── Loading state ─────────────────────────────────────────────────────────────

@Composable
private fun LoadingContent() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = "Checking permissions, please wait" },
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Checking permissions…",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ── Permission content (Needed / Denied / PermanentlyDenied) ──────────────────

@Composable
private fun PermissionContent(
    permissions: List<PermissionRowUiState>,
    warningBanner: String?,
    ctaLabel: String,
    ctaDescription: String,
    onCta: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        // ── App mark + purpose ─────────────────────────────────────────────
        Text(
            text = "Sā Intercom",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Permissions required to connect with nearby riders over Bluetooth.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(24.dp))

        // ── Warning banner (Denied / PermanentlyDenied) ────────────────────
        if (warningBanner != null) {
            WarningBanner(message = warningBanner)
            Spacer(Modifier.height(16.dp))
        }

        // ── Permission rows ────────────────────────────────────────────────
        if (permissions.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    permissions.forEachIndexed { index, row ->
                        PermissionRow(row = row)
                        if (index < permissions.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        // ── Primary CTA ────────────────────────────────────────────────────
        Button(
            onClick = onCta,
            modifier = Modifier
                .fillMaxWidth()
                .sizeIn(minHeight = 56.dp)
                .semantics { contentDescription = ctaDescription },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                text = ctaLabel,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

// ── Warning banner ────────────────────────────────────────────────────────────

@Composable
private fun WarningBanner(message: String) {
    val colors = IntercomTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = colors.warningYellow.copy(alpha = 0.12f),
                shape = RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Warning: $message"
                liveRegion = LiveRegionMode.Polite
            },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null, // described by merged semantics above
            tint = colors.warningYellow,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.warningYellow,
        )
    }
}

// ── Permission row ────────────────────────────────────────────────────────────

@Composable
private fun PermissionRow(row: PermissionRowUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minHeight = 48.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = row.contentDescription
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            imageVector = iconForPermission(row.permission),
            contentDescription = null, // row semantics carry the full description
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = row.rationale,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ── Previews ──────────────────────────────────────────────────────────────────

private val previewPermissions = listOf(
    PermissionRowUiState(
        permission = "android.permission.BLUETOOTH_SCAN",
        label = "Bluetooth scan",
        rationale = "Required to find nearby riders",
        contentDescription = "Bluetooth scan permission, required to find nearby riders",
    ),
    PermissionRowUiState(
        permission = "android.permission.BLUETOOTH_CONNECT",
        label = "Bluetooth connect",
        rationale = "Required to link with other devices",
        contentDescription = "Bluetooth connect permission, required to link with other devices",
    ),
    PermissionRowUiState(
        permission = "android.permission.RECORD_AUDIO",
        label = "Microphone",
        rationale = "Required to transmit voice over the mesh",
        contentDescription = "Microphone permission, required to transmit voice over the mesh",
    ),
)

@Preview(
    name = "Onboarding — Loading (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewOnboardingLoading() {
    IntercomTheme {
        OnboardingScreen(
            state = OnboardingUiState.Loading,
            onGrant = {},
            onRetry = {},
            onOpenSettings = {},
        )
    }
}

@Preview(
    name = "Onboarding — Needed (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewOnboardingNeeded() {
    IntercomTheme {
        OnboardingScreen(
            state = OnboardingUiState.Needed(previewPermissions),
            onGrant = {},
            onRetry = {},
            onOpenSettings = {},
        )
    }
}

@Preview(
    name = "Onboarding — Denied (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewOnboardingDenied() {
    IntercomTheme {
        OnboardingScreen(
            state = OnboardingUiState.Denied(previewPermissions),
            onGrant = {},
            onRetry = {},
            onOpenSettings = {},
        )
    }
}

@Preview(
    name = "Onboarding — PermanentlyDenied (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewOnboardingPermanentlyDenied() {
    IntercomTheme {
        OnboardingScreen(
            state = OnboardingUiState.PermanentlyDenied(previewPermissions),
            onGrant = {},
            onRetry = {},
            onOpenSettings = {},
        )
    }
}
