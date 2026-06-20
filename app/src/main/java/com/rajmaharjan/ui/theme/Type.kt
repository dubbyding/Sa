package com.rajmaharjan.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Material3 type scale — "Dashboard Data" pairing per DESIGN.md §3.
 *
 * All sizes in sp; system font scale respected (no hardcoded px or dp).
 * Min body size is 16 sp per spec.
 */
val IntercomTypography = Typography(
    // Fira Sans 600 — big state word ("ON AIR", "STOPPED")
    displaySmall = TextStyle(
        fontFamily = FiraSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp,
    ),
    // Fira Sans 600 — screen titles
    headlineSmall = TextStyle(
        fontFamily = FiraSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp,
    ),
    // Fira Sans 500 — section headers, channel names
    titleMedium = TextStyle(
        fontFamily = FiraSans,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    // Fira Sans 400 — rationale text, descriptions (min 16 sp)
    bodyLarge = TextStyle(
        fontFamily = FiraSans,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
    ),
    // Fira Sans 500 — buttons
    labelLarge = TextStyle(
        fontFamily = FiraSans,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
)

/**
 * Named data text style — Fira Code 400 for device IDs, dBm readings,
 * channel IDs, and signal bar fallback text. Tabular alignment in peer list.
 *
 * Use this wherever DESIGN.md §3 calls for "bodyMedium (data)" / Fira Code.
 * All sizes in sp.
 */
val dataTextStyle = TextStyle(
    fontFamily = FiraCode,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.sp,
)
