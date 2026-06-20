# GOAL — intercom-ui (v1)

## Problem Statement

The Sā BLE mesh intercom backend (BLE transport, audio pipeline, routing engine, channel manager, security/pairing, serialization) is complete and running as a foreground service. However, the app has no usable UI: `MainActivity` is a thin AppCompat shell that requests permissions, shows a Toast on denial, and starts the service — nothing more. There is no way for a rider to see who is connected, pick a channel, transmit audio, pair a new peer, or understand the app's state. The app is not operable by an end user.

## Target Outcome

A complete Jetpack Compose UI that makes the Sā app operable by a real user without knowledge of BLE internals. A rider can:

1. Launch the app, grant permissions via a clear onboarding screen, and have the mesh service start correctly.
2. See the service running state and stop it intentionally from the UI.
3. Select a group or private channel from a channel picker.
4. Hold a push-to-talk button to transmit voice on the active channel.
5. View a live list of peers with their connection, bond, and signal strength status.
6. See pairing outcomes (bonded, rejected) surfaced as non-jargon feedback.

All visual and interaction design is produced via the `ui-ux-pro-max` skill (style, palette, typography, component states, accessibility) — not ad hoc. The implementation target is Android Jetpack Compose with Material 3.

## In Scope

- New `com.rajmaharjan.ui` package: Compose screens (onboarding, main/intercom), navigation, and theme.
- New `com.rajmaharjan.ui.viewmodel` package: `IntercomViewModel` (or equivalent state-holder) bridging `MeshForegroundService`, `PeerRegistry`, `ChannelRegistry`, `ConnectionEvent` stream, and `PairingOutcome` sink to Compose `StateFlow`/`SharedFlow` state.
- Conversion of `MainActivity` from `AppCompatActivity` + XML layout to `ComponentActivity` + Compose host.
- Jetpack Compose dependency setup: `build.gradle.kts`, `libs.versions.toml`, and `buildFeatures { compose = true }`.
- All six UI surfaces: permission/onboarding, foreground-service running state, push-to-talk control, channel picker (group/private), peer + connection/signal status list, pairing/bonding flow.
- Accessibility baseline: ≥ 48 dp touch targets (≥ 64 dp for PTT), WCAG AA contrast, TalkBack content descriptions, system font-size respect.
- Dark mode support (system theme).
- State coverage for every surface: loading, empty, error, denied-permission, disconnected, bonding-failed.

## Out of Scope

- No changes to any backend layer: `ble`, `connection`, `routing`, `channel`, `security`, `audio`, `serialization` packages are frozen for this build.
- No new BLE features, protocol messages, wire-format changes, or audio codec changes.
- No settings screen (network config, audio tuning, key management) unless it is trivially a one-screen addition already covered by an in-scope surface.
- No persistence layer changes (the security layer already uses in-memory key storage; this build does not add SharedPreferences, DataStore, or Room).
- No push notifications or background UI updates beyond what the foreground-service notification already provides.
- No CI/CD or release pipeline changes.
- No instrumented UI tests beyond what is reasonably added alongside each screen (covered by the implementer as part of the task, not a separate build).

## Success Signal

- A developer can launch the debug APK on an API 26–34 device, grant permissions on the onboarding screen, and reach the main intercom screen with the service running — without a Toast-only failure path.
- The PTT button transmits audio (visual state change confirmed; actual audio transmission confirmed by `MeshForegroundService` log output).
- The peer list shows at least one peer with connection and bond state when a second device running the app is in BLE range.
- The pairing flow surfaces a bonded or rejected outcome when a pairing packet is processed by `MeshNode`.
- `./gradlew :app:assembleDebug` passes with no new lint errors.
- `./gradlew :app:testDebugUnitTest` passes (ViewModel unit tests cover at least the permission-gate flow, PTT state transitions, and pairing outcome delivery).
- Design produced via `ui-ux-pro-max` with chosen style/palette/typography recorded in PLAN.md before implementation begins.
