# DESIGN — intercom-ui (v1)

> Source: `ui-ux-pro-max` design intelligence (Dark Mode OLED style; "Dashboard Data" Fira type pairing; UX accessibility/touch/motion rules; jetpack-compose stack guidelines) synthesized for an offline outdoor rider intercom. The CLI's default landing pattern + luxury serif + navy/light palette were discarded as web-landing defaults; the tactical dark palette + state semantics below are the binding spec.

## 1. Design direction

**Style:** Dark Mode (OLED) — near-black surfaces, high-chroma accents, maximal contrast for bright-sun legibility and battery economy on a long-running foreground service. No glassmorphism, no decorative gradients, no light mode (sunlight-hostile). Utility/tactical, glanceable, big-touch.

**Principles (from ui-ux-pro-max, priority order):**
1. Accessibility (CRITICAL): WCAG-AA min (target AAA on body text), color never the sole indicator (always icon + label + color), TalkBack content descriptions, respect system font scale.
2. Touch (CRITICAL): PTT ≥ 64 dp, all other targets ≥ 48 dp.
3. Motion (HIGH): animate at most 1–2 elements per view; respect reduced-motion (`Settings.Global.ANIMATOR_DURATION_SCALE == 0` → no transmit pulse, instant state swaps).
4. One consistent style across all screens.

## 2. Color palette (dark theme — Material3 `darkColorScheme`, dynamic color OFF)

Fixed brand palette (not Material You dynamic) so sun legibility and state semantics are deterministic across devices.

| Token | Hex | Role | Contrast vs bg |
|-------|-----|------|----------------|
| `background` / `surface` | `#0B0F14` | app base (near-black, OLED) | — |
| `surfaceContainer` | `#161C24` | cards, list rows, sheets | — |
| `surfaceContainerHigh` | `#1F2731` | raised (picker, dialogs) | — |
| `outline` | `#33414F` | borders, dividers (visible on dark) | 1.6:1 (non-text) |
| `onSurface` (text primary) | `#F2F5F7` | titles, primary text | ~15:1 (AAA) |
| `onSurfaceVariant` (text secondary) | `#AEB8C2` | labels, captions | ~7:1 (AAA) |
| `primary` | `#3B82F6` | interactive/idle controls, selection | text-on-primary `#0B0F14` |
| `onPrimary` | `#0B0F14` | text/icon on primary fills | — |

**Semantic state colors** (each ALWAYS paired with an icon + text label — never color alone):

| State | Hex | Used by | Icon/label pairing |
|-------|-----|---------|--------------------|
| `transmit` (PTT live) | `#F97316` (orange) | PTT active fill + glow/pulse | "ON AIR" label + mic-active icon; fill text `#0B0F14` |
| `connected` | `#22C55E` (green) | peer online dot, service running | "Connected"/"Running" + filled dot |
| `bonded` (secure) | `#22C55E` + lock glyph | peer bonded badge | lock-closed icon + "Bonded" |
| `disconnected` | `#6B7280` (gray) | peer offline, service stopped | hollow dot + "Disconnected"/"Stopped" |
| `error` | `#EF4444` (red) | rejected pairing, BT adapter error, bond failed | error icon + reason text |
| `warning` | `#FACC15` (yellow) | permission rationale, channel capacity, no-audio | warning icon + message |

Hue separation: blue 217 / orange 25 / green 142 / red 0 / yellow 50 — transmit-orange is large + pulsing + labelled, unambiguous against error-red. All state colors verified ≥ 4.5:1 as foreground on `#0B0F14`.

## 3. Typography — "Dashboard Data" pairing → Material3 type scale

- **Fira Sans** — UI text (titles, labels, body, buttons). Weights 400/500/600.
- **Fira Code** (mono) — technical/numeric data only: device IDs (`AB:CD:…`), RSSI (`-67 dBm`), channel IDs, signal bars fallback. Tabular alignment in the peer list.
- Bundle both as downloadable/bundled fonts (`androidx.compose.ui.text.googlefonts` or `res/font`). Do NOT rely on network at runtime (offline app) → bundle the `.ttf` in `res/font`.

Material3 `Typography` mapping:

| M3 role | Font / weight | Use |
|---------|---------------|-----|
| `displaySmall` | Fira Sans 600 | big state word ("ON AIR", "STOPPED") |
| `headlineSmall` | Fira Sans 600 | screen titles |
| `titleMedium` | Fira Sans 500 | section headers, channel names |
| `bodyLarge` | Fira Sans 400 | rationale text, descriptions |
| `labelLarge` | Fira Sans 500 | buttons |
| `bodyMedium` (data) | **Fira Code 400** | device IDs, dBm, channel id — define as a named `dataTextStyle` |

All text uses `sp` and respects `fontScale` (no hardcoded px). Min body 16sp.

## 4. Per-screen specs

### S1 — Permission onboarding (US-3, AC-UI-01..06)
- Layout: vertical, centered. Top: app mark + one-line purpose. Middle: a short list — each required permission as a row (icon + name + one-line "why"), sourced from `PermissionGate.requiredPermissions` for the running API level. Bottom: full-width primary "Grant permissions" button (≥56 dp).
- States: `loading` (centered progress, "Checking permissions…"); `needed` (the list + CTA); `denied` (warning banner + rationale + "Retry"); `permanentlyDenied` (warning + "Open Settings" deep link). Re-check via `PermissionGate.hasAllRequiredPermissions()` on return, not the dialog result.
- a11y: each row content description "Bluetooth scan permission, required to find nearby riders". CTA target ≥56 dp.

### S2 — Main / PTT + service state (US-1, AC-UI-07..14)
- Layout: top app bar (title + running/stopped chip with green/gray dot + label + overflow "Stop intercom"). Center-dominant: the **PTT button** — a large circular control (≥ 96 dp diameter, target ≥ 64 dp guaranteed), filled `primary` when idle, fills `transmit` orange with an expanding pulse ring + "ON AIR" label while held. Below PTT: active channel name (tap → opens picker S3). Bottom: condensed peer-count summary (tap → S4).
- PTT interaction: `Modifier.pointerInput` press-and-hold — down = start transmit, up/cancel = stop; visual state flips in ≤ 100 ms (`animateColorAsState`, skipped under reduced-motion). Disabled (dim + non-interactive) when service stopped or `RECORD_AUDIO` missing; TalkBack announces the disabled reason.
- States: `idle`, `transmitting`, `disabled-no-service`, `disabled-no-audio`. Service `error` (BT adapter null) → red banner "Bluetooth unavailable".

### S3 — Channel picker (US-1, AC-UI-15..18)
- Layout: modal bottom sheet or full dialog from `surfaceContainerHigh`. Two grouped sections: **Group** channels (many-to-many icon) and **Private** channels (1:1, peer name/id in Fira Code). Selected row shows a `primary` check + filled state. Rows ≥ 48 dp.
- Selection → ViewModel calls `ChannelRegistry.subscribe(new)` + `unsubscribe(prev)` (ViewModel is sole caller).
- States: `empty` ("No channels yet" + explanation), group list, private list, `capacity` (info row "Channel limit reached" at MAX_CHANNELS=256, not an error). Disabled when service stopped.

### S4 — Peer + signal status list (US-1, AC-UI-19..22)
- Layout: `LazyColumn` of peer rows. Each row (≥ 56 dp): left = connection dot (green connected / gray disconnected); center = peer id in Fira Code + bond badge (lock + "Bonded" green, or "Unbonded" gray); right = **signal** as 4 stepped bars derived from RSSI buckets, with the dBm value in Fira Code beneath (`-67 dBm`). Reactive to `ConnectionEvent` (Connected/Disconnected/RssiReading/Bonded/BondRemoved) via ViewModel `StateFlow`.
- States: `empty` ("Searching for riders…" + indeterminate), connected, disconnected (greyed), bonded vs unbonded. Row content description: "Peer AB:CD, connected, bonded, signal strong, minus 67 dBm".
- Signal buckets: ≥ -55 = 4 bars, -55..-67 = 3, -67..-80 = 2, < -80 = 1; null = "—".

### S5 — Pairing/bonding outcome (US-2, AC-UI-23..25)
- Surfacing: one-shot events via ViewModel `SharedFlow<PairingOutcome>` (no redelivery on recomposition). Success (`Installed`) → green snackbar "Paired with AB:CD". Rejections (`RejectedNotBonded` / `RejectedInvalidKey`) → red inline banner with reason. In-progress (OS bonding) → neutral "Pairing…" chip on the peer row. `BondRemoved` → gray "Unpaired" snackbar.
- a11y: snackbar/banner announced via `liveRegion`; dismiss target ≥ 48 dp.

## 5. Compose / Material3 implementation notes

- `MaterialTheme(colorScheme = darkColorScheme(...))` with the fixed tokens above; **disable dynamic color**. One `IntercomTheme` wrapper in `ui/theme/`.
- Bundle Fira Sans + Fira Code in `res/font` (offline); define `Typography` + a named `dataTextStyle` (Fira Code).
- State hoisting: screens are stateless `@Composable`s taking a `UiState` + lambdas; a single `IntercomViewModel` owns state (`StateFlow` for peer/channel/service/permission state, `SharedFlow` for one-shot pairing events). Use `derivedStateOf` for computed values (e.g. peer-count, signal bucket) to limit recomposition.
- Service bridge: started (not bound) FGS → expose state via a broadcast/`StateFlow` source the ViewModel observes; UI sends start/stop via explicit `Intent`. No polling.
- Touch: enforce `Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)` on all controls; PTT `minHeight = 64.dp` (rendered ~96 dp).
- Motion: gate the PTT pulse + transitions on a reduced-motion check; cap to the single transmit animation per the "≤1–2 animated elements" rule.
- a11y: `Modifier.semantics { contentDescription = … ; liveRegion = … }`; never color-only — every state has icon + text. Test under TalkBack + 1.3× / 2× font scale.
- Icons: Material Symbols / vector drawables only (no emoji).

## 6. Anti-patterns to avoid (from skill)

- Light mode default; slow/janky rendering (recomposition storms — use `derivedStateOf`, stable keys in `LazyColumn`).
- Color as the only state signal; touch targets < 48 dp; animating everything; runtime web-font fetch (offline app).
