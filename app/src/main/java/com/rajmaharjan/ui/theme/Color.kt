package com.rajmaharjan.ui.theme

import androidx.compose.ui.graphics.Color

// ── Material3 dark color scheme tokens ──────────────────────────────────────
// Fixed brand palette — dynamic color OFF.
// Source: DESIGN.md §2.

val Background = Color(0xFF0B0F14)
val Surface = Color(0xFF0B0F14)
val SurfaceContainer = Color(0xFF161C24)
val SurfaceContainerHigh = Color(0xFF1F2731)
val Outline = Color(0xFF33414F)
val OnSurface = Color(0xFFF2F5F7)
val OnSurfaceVariant = Color(0xFFAEB8C2)
val Primary = Color(0xFF3B82F6)
val OnPrimary = Color(0xFF0B0F14)

// ── Semantic state colors ────────────────────────────────────────────────────
// App-level tokens — ALWAYS paired with an icon + text label, never color alone.
// Source: DESIGN.md §2 semantic state table.

/** PTT live / transmit active — orange. */
val Transmit = Color(0xFFF97316)

/** Peer online / service running — green. */
val Connected = Color(0xFF22C55E)

/** Peer offline / service stopped — gray. */
val Disconnected = Color(0xFF6B7280)

/** Rejected pairing, BT adapter error, bond failed — red. */
val ErrorRed = Color(0xFFEF4444)

/** Permission rationale, channel capacity, no-audio — yellow. */
val WarningYellow = Color(0xFFFACC15)
