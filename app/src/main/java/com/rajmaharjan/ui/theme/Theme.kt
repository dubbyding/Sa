package com.rajmaharjan.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// ── Fixed dark color scheme — dynamic color OFF ──────────────────────────────

private val IntercomDarkColorScheme = darkColorScheme(
    background = Background,
    surface = Surface,
    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceContainerHigh,
    outline = Outline,
    onSurface = OnSurface,
    onSurfaceVariant = OnSurfaceVariant,
    primary = Primary,
    onPrimary = OnPrimary,
)

// ── Semantic state color holder ───────────────────────────────────────────────

/**
 * App-level state-color tokens that sit outside the Material3 role system.
 * Exposed via [LocalIntercomColors] / [IntercomTheme.colors].
 *
 * Every token MUST be paired with an icon + text label — never color alone.
 */
data class IntercomColors(
    /** PTT live / transmit active — orange. */
    val transmit: Color = Transmit,
    /** Peer online / service running — green. */
    val connected: Color = Connected,
    /** Peer offline / service stopped — gray. */
    val disconnected: Color = Disconnected,
    /** Rejected pairing, BT error, bond failed — red. */
    val errorRed: Color = ErrorRed,
    /** Permission rationale, channel capacity, no-audio — yellow. */
    val warningYellow: Color = WarningYellow,
)

private val DefaultIntercomColors = IntercomColors()

val LocalIntercomColors = staticCompositionLocalOf { DefaultIntercomColors }

// ── IntercomTheme ─────────────────────────────────────────────────────────────

/**
 * Single theme wrapper for the entire Intercom UI.
 *
 * Applies:
 * - Fixed [IntercomDarkColorScheme] (dynamic color OFF — DESIGN.md §2).
 * - [IntercomTypography] + [dataTextStyle] (DESIGN.md §3).
 * - [LocalIntercomColors] providing semantic state tokens.
 *
 * Usage:
 * ```kotlin
 * IntercomTheme {
 *     // your composable content
 * }
 * ```
 *
 * Access semantic colors from any composable:
 * ```kotlin
 * val colors = IntercomTheme.colors
 * ```
 */
@Composable
fun IntercomTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIntercomColors provides DefaultIntercomColors) {
        MaterialTheme(
            colorScheme = IntercomDarkColorScheme,
            typography = IntercomTypography,
            content = content,
        )
    }
}

/**
 * Convenience accessor for [IntercomColors] anywhere inside [IntercomTheme].
 */
object IntercomTheme {
    val colors: IntercomColors
        @Composable
        @ReadOnlyComposable
        get() = LocalIntercomColors.current
}
