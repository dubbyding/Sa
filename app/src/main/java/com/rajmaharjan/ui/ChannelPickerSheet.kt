package com.rajmaharjan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.theme.OnSurfaceVariant
import com.rajmaharjan.ui.theme.SurfaceContainerHigh
import com.rajmaharjan.ui.theme.WarningYellow
import com.rajmaharjan.ui.theme.dataTextStyle
import com.rajmaharjan.ui.viewmodel.ChannelPickerUiState
import com.rajmaharjan.ui.viewmodel.ChannelUiKind
import com.rajmaharjan.ui.viewmodel.ChannelUiState

// ── Constants ─────────────────────────────────────────────────────────────────

private val ROW_MIN_HEIGHT = 48.dp
private val SECTION_PADDING_HORIZONTAL = 16.dp
private val SECTION_HEADER_PADDING_VERTICAL = 12.dp
private val ROW_PADDING_VERTICAL = 4.dp
private val ICON_SIZE = 24.dp
private val ICON_SPACING = 12.dp
private val CHECK_SPACING = 8.dp

// ── Public composable ─────────────────────────────────────────────────────────

/**
 * S3 — Channel picker (DESIGN.md §4 S3, AC-UI-15..18).
 *
 * Stateless modal bottom sheet. The caller hoists selection and dismissal.
 *
 * Sections:
 * - **Group** channels (many-to-many icon) — AC-UI-15.
 * - **Private** channels (1:1, peer id in Fira Code / [dataTextStyle]) — AC-UI-15.
 * - Selected row shows a `primary` checkmark — AC-UI-15.
 * - `atCapacity` → info row "Channel limit reached" (not an error) — AC-UI-18.
 * - `enabled == false` → dim the entire content area (service stopped) — AC-UI-17.
 * - Empty state → "No channels yet" explanation — AC-UI-15.
 *
 * Selection calls [onSelect] only; the ViewModel is the sole caller of
 * `ChannelRegistry.subscribe`/`unsubscribe` — AC-UI-16.
 *
 * @param state              The S3 channel picker state slice.
 * @param onSelect           Called with the selected [ChannelId] when a row is tapped.
 *                           No registry access from here.
 * @param onDismiss          Called when the sheet should be dismissed.
 * @param modifier           Optional modifier for the sheet itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelPickerSheet(
    state: ChannelPickerUiState,
    onSelect: (ChannelId) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceContainerHigh,
        modifier = modifier,
    ) {
        ChannelPickerContent(state = state, onSelect = onSelect)
    }
}

// ── Internal content ──────────────────────────────────────────────────────────

@Composable
private fun ChannelPickerContent(
    state: ChannelPickerUiState,
    onSelect: (ChannelId) -> Unit,
) {
    // Dim entire content when service is stopped (disabled state — AC-UI-17).
    val contentAlpha = if (state.enabled) 1f else 0.38f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(contentAlpha)
            .then(if (!state.enabled) Modifier.semantics { stateDescription = "disabled" } else Modifier),
    ) {
        // Sheet drag-handle / title row
        Text(
            text = "Select channel",
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(horizontal = SECTION_PADDING_HORIZONTAL, vertical = SECTION_HEADER_PADDING_VERTICAL),
        )

        HorizontalDivider(color = androidx.compose.material3.MaterialTheme.colorScheme.outline)

        if (state.isEmpty) {
            // ── Empty state ──────────────────────────────────────────────────
            EmptyChannelsRow()
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                // ── Group section ────────────────────────────────────────────
                if (state.groupChannels.isNotEmpty()) {
                    item(key = "header_group") {
                        SectionHeader(label = "Group")
                    }
                    items(items = state.groupChannels, key = { it.id }) { channel ->
                        ChannelRow(
                            channel = channel,
                            enabled = state.enabled,
                            onSelect = onSelect,
                        )
                    }
                }

                // ── Private section ──────────────────────────────────────────
                if (state.privateChannels.isNotEmpty()) {
                    item(key = "header_private") {
                        SectionHeader(label = "Private")
                    }
                    items(items = state.privateChannels, key = { it.id }) { channel ->
                        ChannelRow(
                            channel = channel,
                            enabled = state.enabled,
                            onSelect = onSelect,
                        )
                    }
                }

                // ── Capacity info row ────────────────────────────────────────
                if (state.atCapacity) {
                    item(key = "capacity") {
                        CapacityInfoRow()
                    }
                }
            }
        }

        // Bottom padding for nav-bar inset
        Spacer(modifier = Modifier.size(16.dp))
    }
}

// ── Section header ────────────────────────────────────────────────────────────

@Composable
private fun SectionHeader(label: String) {
    Text(
        text = label.uppercase(),
        style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(
            fontWeight = FontWeight.Medium,
        ),
        color = OnSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = SECTION_PADDING_HORIZONTAL,
                vertical = SECTION_HEADER_PADDING_VERTICAL,
            ),
    )
}

// ── Channel row ───────────────────────────────────────────────────────────────

@Composable
private fun ChannelRow(
    channel: ChannelUiState,
    enabled: Boolean,
    onSelect: (ChannelId) -> Unit,
) {
    val primaryColor = androidx.compose.material3.MaterialTheme.colorScheme.primary
    val onSurfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface

    // Build the full content description for TalkBack — use pre-built value from state
    // (already set by StateMappers), falling back to a sensible default.
    val description = channel.contentDescription.ifBlank {
        val kindLabel = if (channel.kind == ChannelUiKind.GROUP) "group channel" else "private channel"
        val selectedLabel = if (channel.selected) ", selected" else ""
        "${channel.label}, $kindLabel$selectedLabel"
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minHeight = ROW_MIN_HEIGHT)
            .then(
                if (enabled) {
                    Modifier.clickable(
                        onClickLabel = "Select channel ${channel.label}",
                        onClick = { onSelect(channel.id) },
                    )
                } else {
                    Modifier
                }
            )
            .semantics { contentDescription = description }
            .padding(horizontal = SECTION_PADDING_HORIZONTAL, vertical = ROW_PADDING_VERTICAL),
    ) {
        // Leading icon: Group = people/groups, Private = person (1:1)
        Icon(
            imageVector = if (channel.kind == ChannelUiKind.GROUP) {
                Icons.Filled.Groups
            } else {
                Icons.Filled.Person
            },
            contentDescription = null, // described by the row semantics
            tint = if (channel.selected) primaryColor else OnSurfaceVariant,
            modifier = Modifier.size(ICON_SIZE),
        )

        Spacer(modifier = Modifier.width(ICON_SPACING))

        // Label column — channel name / peer id
        Column(modifier = Modifier.weight(1f)) {
            if (channel.kind == ChannelUiKind.PRIVATE) {
                // Private peer id in Fira Code (dataTextStyle) — DESIGN.md §4 S3
                Text(
                    text = channel.label,
                    style = dataTextStyle,
                    color = onSurfaceColor,
                )
            } else {
                Text(
                    text = channel.label,
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = onSurfaceColor,
                )
            }
        }

        // Trailing check when selected — primary color, always paired with icon+text above
        if (channel.selected) {
            Spacer(modifier = Modifier.width(CHECK_SPACING))
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null, // "selected" already in row content description
                tint = primaryColor,
                modifier = Modifier.size(ICON_SIZE),
            )
        }
    }
}

// ── Empty state row ───────────────────────────────────────────────────────────

@Composable
private fun EmptyChannelsRow() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SECTION_PADDING_HORIZONTAL, vertical = 32.dp)
            .semantics { contentDescription = "No channels yet. Channels appear once the mesh service is running and peers have been discovered." },
    ) {
        Text(
            text = "No channels yet",
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = "Channels appear once the mesh service is running and peers have been discovered.",
            style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
            color = OnSurfaceVariant,
        )
    }
}

// ── Capacity info row ─────────────────────────────────────────────────────────

@Composable
private fun CapacityInfoRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minHeight = ROW_MIN_HEIGHT)
            .padding(horizontal = SECTION_PADDING_HORIZONTAL, vertical = ROW_PADDING_VERTICAL)
            .semantics { contentDescription = "Channel limit reached. Maximum 256 channels." },
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = null, // described by row semantics
            tint = WarningYellow,
            modifier = Modifier.size(ICON_SIZE),
        )
        Spacer(modifier = Modifier.width(ICON_SPACING))
        Text(
            text = "Channel limit reached",
            style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
            color = WarningYellow,
        )
    }
}

// ── Previews ──────────────────────────────────────────────────────────────────

/**
 * Preview — dark, empty state (no channels).
 */
@Preview(
    name = "ChannelPickerSheet — empty (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
)
@Composable
private fun PreviewChannelPickerEmpty() {
    IntercomTheme {
        Box(modifier = Modifier.background(color = Color(0xFF0B0F14))) {
            ChannelPickerContent(
                state = ChannelPickerUiState(
                    channels = emptyList(),
                    selectedChannelId = null,
                    atCapacity = false,
                    enabled = true,
                ),
                onSelect = {},
            )
        }
    }
}

/**
 * Preview — dark, populated (group + private channels, one selected, at capacity).
 */
@Preview(
    name = "ChannelPickerSheet — populated (dark)",
    showBackground = true,
    backgroundColor = 0xFF0B0F14,
)
@Composable
private fun PreviewChannelPickerPopulated() {
    IntercomTheme {
        Box(modifier = Modifier.background(color = Color(0xFF0B0F14))) {
            ChannelPickerContent(
                state = ChannelPickerUiState(
                    channels = listOf(
                        ChannelUiState(
                            id = 1,
                            kind = ChannelUiKind.GROUP,
                            label = "Alpha",
                            selected = true,
                            contentDescription = "Alpha, group channel, selected",
                        ),
                        ChannelUiState(
                            id = 2,
                            kind = ChannelUiKind.GROUP,
                            label = "Bravo",
                            selected = false,
                            contentDescription = "Bravo, group channel",
                        ),
                        ChannelUiState(
                            id = 3,
                            kind = ChannelUiKind.PRIVATE,
                            label = "AB:CD:EF:01",
                            recipientId = 0xABCDEF01L,
                            selected = false,
                            contentDescription = "AB:CD:EF:01, private channel",
                        ),
                    ),
                    selectedChannelId = 1,
                    atCapacity = true,
                    enabled = true,
                ),
                onSelect = {},
            )
        }
    }
}
