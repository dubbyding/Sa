package com.rajmaharjan.ui.components

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rajmaharjan.ui.theme.IntercomTheme
import com.rajmaharjan.ui.viewmodel.PttUiState
import androidx.compose.foundation.gestures.detectTapGestures

/**
 * Large circular push-to-talk button (DESIGN.md §4 S2, AC-UI-10..14).
 *
 * - Rendered size: 96 dp diameter.
 * - Touch target: ≥ 64 dp via [Modifier.sizeIn] (DESIGN.md §1).
 * - Idle: [MaterialTheme.colorScheme.primary] (blue) fill.
 * - Transmitting: [IntercomTheme.colors.transmit] (orange) fill + "ON AIR" label + pulse ring.
 * - Disabled ([PttUiState.DisabledNoService] / [PttUiState.DisabledNoAudio]): dimmed, not clickable.
 * - Color transition: [animateColorAsState] with tween(100 ms) — ≤ 100 ms spec.
 * - Pulse ring: gated on [Settings.Global.ANIMATOR_DURATION_SCALE] — skipped when 0 (reduced-motion).
 * - Press gesture: [detectTapGestures] via [Modifier.pointerInput]; [onDown] on press, [onUp] on release/cancel.
 * - Accessibility: [contentDescription] reflects current state for TalkBack.
 */
@Composable
fun PttButton(
    ptt: PttUiState,
    onDown: () -> Unit,
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IntercomTheme.colors
    val context = LocalContext.current

    val isTransmitting = ptt is PttUiState.Transmitting
    val isDisabled = ptt is PttUiState.DisabledNoService || ptt is PttUiState.DisabledNoAudio

    // ── Content description (TalkBack, AC-UI-13) ─────────────────────────────
    val contentDesc = when (ptt) {
        is PttUiState.Transmitting      -> "Transmitting, release to stop"
        is PttUiState.Idle              -> "Push to talk"
        is PttUiState.DisabledNoService -> "Push to talk disabled, no service"
        is PttUiState.DisabledNoAudio   -> "Push to talk disabled, audio unavailable"
    }

    // ── Fill color — animated ≤ 100 ms (AC-UI-12) ───────────────────────────
    val targetFill: Color = when {
        isDisabled      -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        isTransmitting  -> colors.transmit
        else            -> MaterialTheme.colorScheme.primary
    }
    val fillColor by animateColorAsState(
        targetValue = targetFill,
        animationSpec = tween(durationMillis = 100),
        label = "pttFillColor",
    )

    // ── Reduced-motion gate (DESIGN.md §1, AC-UI-14) ────────────────────────
    val animatorScale = remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }
    val motionEnabled = animatorScale != 0f

    // ── Pulse ring animation (transmitting only, motion-gated) ────────────────
    // rememberInfiniteTransition is only used — and therefore only schedules
    // Choreographer frames — when isTransmitting && motionEnabled. In all other
    // states `pulseScale` is a plain static 1f so the frame budget is not burned.
    val pulseScale: Float = if (isTransmitting && motionEnabled) {
        val infiniteTransition = rememberInfiniteTransition(label = "pttPulse")
        val animatedScale by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulseScale",
        )
        animatedScale
    } else {
        1f
    }

    // ── Gesture modifier (disabled when not interactive) ─────────────────────
    val gestureModifier = if (!isDisabled) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    onDown()
                    try {
                        awaitRelease()
                    } finally {
                        onUp()
                    }
                },
            )
        }
    } else {
        Modifier
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .sizeIn(minWidth = 64.dp, minHeight = 64.dp)
            .semantics { contentDescription = contentDesc },
    ) {
        // Pulse ring — only visible when transmitting and motion enabled
        if (isTransmitting && motionEnabled) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .scale(pulseScale)
                    .border(
                        width = 3.dp,
                        color = colors.transmit.copy(alpha = 0.45f),
                        shape = CircleShape,
                    ),
            )
        }

        // Main circular button
        Surface(
            shape = CircleShape,
            color = fillColor,
            modifier = Modifier
                .size(96.dp)
                .then(gestureModifier),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isTransmitting) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "ON AIR",
                            style = MaterialTheme.typography.displaySmall,
                            color = Color(0xFF0B0F14), // onPrimary / fill text
                        )
                    }
                }
            }
        }
    }
}

// ── Previews ─────────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF0B0F14, name = "PTT — Idle")
@Composable
private fun PttButtonIdlePreview() {
    IntercomTheme {
        PttButton(
            ptt = PttUiState.Idle,
            onDown = {},
            onUp = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0F14, name = "PTT — Transmitting")
@Composable
private fun PttButtonTransmittingPreview() {
    IntercomTheme {
        PttButton(
            ptt = PttUiState.Transmitting,
            onDown = {},
            onUp = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0F14, name = "PTT — Disabled No Service")
@Composable
private fun PttButtonDisabledNoServicePreview() {
    IntercomTheme {
        PttButton(
            ptt = PttUiState.DisabledNoService,
            onDown = {},
            onUp = {},
        )
    }
}
