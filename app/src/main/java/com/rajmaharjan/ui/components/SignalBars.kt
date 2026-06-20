package com.rajmaharjan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.SignalBucket

/**
 * 4 stepped rising bars representing signal strength.
 *
 * Bars 1..4 increase in height left→right. Bars up to [bucket].bars are
 * filled (`connected` green when any bars filled); remaining bars are dim.
 * NONE(0) renders all bars dim — the caller already shows "—" dBm text.
 *
 * This composable is purely presentational. It renders a pre-computed
 * [SignalBucket]; it does NOT recompute RSSI→bucket (that lives in
 * StateMappers.signalBucket). Per DESIGN.md §4 S4.
 *
 * @param bucket the pre-mapped signal bucket (from PeerRowUiState).
 * @param modifier optional layout modifier.
 */
@Composable
fun SignalBars(
    bucket: SignalBucket,
    modifier: Modifier = Modifier,
) {
    val filledColor = IntercomTheme.colors.connected
    val emptyColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)

    // Accessibility handled by the parent PeerRow contentDescription; this
    // element is decorative within that row.
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Bar heights increase progressively: 5, 8, 11, 14 dp
        val barHeights = listOf(5.dp, 8.dp, 11.dp, 14.dp)
        val barWidth = 4.dp

        barHeights.forEachIndexed { index, height ->
            val barNumber = index + 1 // 1-based
            val filled = barNumber <= bucket.bars
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(height)
                    .clip(RectangleShape)
                    .background(if (filled) filledColor else emptyColor),
            )
        }
    }
}

// ── Previews ──────────────────────────────────────────────────────────────────

@Preview(name = "SignalBars – FOUR (dark)", showBackground = true,
    backgroundColor = 0xFF0B0F14, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSignalBarsFour() {
    IntercomTheme { SignalBars(bucket = SignalBucket.FOUR) }
}

@Preview(name = "SignalBars – THREE (dark)", showBackground = true,
    backgroundColor = 0xFF0B0F14, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSignalBarsThree() {
    IntercomTheme { SignalBars(bucket = SignalBucket.THREE) }
}

@Preview(name = "SignalBars – TWO (dark)", showBackground = true,
    backgroundColor = 0xFF0B0F14, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSignalBarsTwo() {
    IntercomTheme { SignalBars(bucket = SignalBucket.TWO) }
}

@Preview(name = "SignalBars – ONE (dark)", showBackground = true,
    backgroundColor = 0xFF0B0F14, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSignalBarsOne() {
    IntercomTheme { SignalBars(bucket = SignalBucket.ONE) }
}

@Preview(name = "SignalBars – NONE (dark)", showBackground = true,
    backgroundColor = 0xFF0B0F14, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSignalBarsNone() {
    IntercomTheme { SignalBars(bucket = SignalBucket.NONE) }
}
