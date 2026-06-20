package com.rajmaharjan.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.rajmaharjan.R

/**
 * Fira Sans — UI text (titles, labels, body, buttons).
 * Weights: 400 Regular / 500 Medium / 600 SemiBold.
 * TTFs bundled in res/font/ (offline app — no network fetch).
 */
val FiraSans = FontFamily(
    Font(R.font.fira_sans_regular, FontWeight.Normal),
    Font(R.font.fira_sans_medium, FontWeight.Medium),
    Font(R.font.fira_sans_semibold, FontWeight.SemiBold),
)

/**
 * Fira Code — monospace for technical/numeric data:
 * device IDs, RSSI values, channel IDs.
 * Weight: 400 Regular.
 * TTF bundled in res/font/ (offline app — no network fetch).
 */
val FiraCode = FontFamily(
    Font(R.font.fira_code_regular, FontWeight.Normal),
)
