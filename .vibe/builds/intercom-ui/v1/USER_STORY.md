# USER STORY — intercom-ui (v1)

## Raw Request

Design and build the Jetpack Compose UI for the BLE mesh intercom app. Surfaces: permission/onboarding flow, push-to-talk (PTT) control, channel picker (group/private), peer + connection/signal status list, pairing/bonding flow, foreground-service running state. Drive the visual + interaction design (style, palette, typography, component layout, states, accessibility) with the `ui-ux-pro-max` skill; implementation target is Android Jetpack Compose (Kotlin). Backend (BLE mesh, audio, routing, security) already exists under `com.rajmaharjan` — UI wires to those seams, no protocol changes.

---

## User Stories

### US-1 (Primary) — Talk on a channel

As a rider in a BLE mesh group,
I want a clear push-to-talk control and channel picker on my phone screen,
so that I can join a group or private voice channel, transmit audio with a single sustained press, and see who is in range and connected — all without touching underlying BLE or audio settings.

### US-2 — Pair a new peer

As a rider meeting someone for the first time,
I want a pairing/bonding flow that shows me incoming pairing requests and their outcome (bonded, rejected, failed),
so that new mesh participants can authenticate without me needing to understand BLE bond mechanics.

### US-3 — Grant permissions and start the intercom

As a first-time user launching the app,
I want a guided onboarding screen that explains why Bluetooth and microphone permissions are required and lets me grant them with a single tap,
so that the mesh foreground service starts correctly and I am never left with a silent, broken launch.

---

## Business Value

- Delivers the only user-visible surface of the app: without a UI the BLE mesh backend has no way to be operated by a real user.
- Replaces the current AppCompat shell (Toast-only denial, no feature UI) with a fully usable intercom interface, making the app shippable to riders.
- A polished, accessible design built via `ui-ux-pro-max` raises the product quality bar and reduces rework in later versions.
- Accessibility compliance (TalkBack, touch targets, contrast) broadens the potential user base and reduces support burden on riders using helmets with limited dexterity.

---

## Acceptance Criteria

### Permissions / Onboarding (US-3)

**AC-UI-01** A dedicated onboarding screen is shown on first launch (or when any required permission is missing) before the service is started; it replaces the current Toast-only denial path in `MainActivity`.

**AC-UI-02** The onboarding screen explains, in plain language, why Bluetooth (SCAN, CONNECT, ADVERTISE on API 31+; FINE_LOCATION on API ≤ 30) and microphone permissions are needed, matching the real `PermissionGate.requiredPermissions` set for the running API level.

**AC-UI-03** A single "Grant permissions" CTA taps through to the system permission dialog. After the user returns, `PermissionGate.hasAllRequiredPermissions()` is re-checked (not the dialog result map) before starting the service — identical to the existing fail-closed pattern.

**AC-UI-04** If the user denies one or more permissions, the screen shows a "Retry" path and a rationale message; it does NOT silently start the service or loop the permission request without a user action.

**AC-UI-05** State coverage: loading (checking grants on entry), granted (transitions to main screen), denied (shows rationale + retry), permanently-denied (directs user to Settings).

**AC-UI-06** All touch targets on the onboarding screen are ≥ 48 dp. Button labels and icons have content descriptions. Screen is navigable by TalkBack.

---

### Foreground-Service Running State

**AC-UI-07** The main screen has a visible running/stopped indicator that reflects whether `MeshForegroundService` is active. The UI derives this state from a ViewModel/state-holder that observes a `StateFlow<Boolean>` (or equivalent) updated via a broadcast receiver or service connection — not a polling loop.

**AC-UI-08** A "Stop intercom" action is available on the running state. Tapping it sends an explicit stop intent to `MeshForegroundService`; the UI reflects the stopped state without requiring an app restart.

**AC-UI-09** State coverage: starting (transitional), running, stopped, error (BT adapter unavailable — mirrors the `MeshForegroundService.onStartCommand` btManager == null guard).

---

### Push-to-Talk (US-1)

**AC-UI-10** A prominent PTT button is shown when the service is running. It is styled distinctly from all other controls (size, color, or shape) so it is immediately identifiable.

**AC-UI-11** PTT is active while the button is held (touch-down) and releases when the touch lifts; the button reflects the active/transmitting state visually (e.g. color, animation, or label change) in ≤ 100 ms of the gesture.

**AC-UI-12** PTT is disabled (not tappable, visually dimmed) when the service is stopped or audio permission is missing. TalkBack announces the disabled reason.

**AC-UI-13** State coverage: idle (service running, no transmission), transmitting, disabled-no-service, disabled-no-audio-permission.

**AC-UI-14** The PTT button touch target is ≥ 64 dp (larger than standard; primary action for gloved use). Content description is set and updates to reflect transmitting vs. idle state.

---

### Channel Picker (US-1)

**AC-UI-15** A channel picker control allows the user to select the active channel. The picker displays channels from `ChannelRegistry` (via ViewModel), distinguishing Group (many-to-many) from Private (one-to-one, with peer name/id) channels.

**AC-UI-16** Selecting a channel calls `ChannelRegistry.subscribe(channelId)` for the new channel and `ChannelRegistry.unsubscribe(channelId)` for the previous one. The ViewModel is the sole caller; no direct registry access from Compose lambdas.

**AC-UI-17** State coverage: no channels declared (empty state with explanatory message), one or more group channels, one or more private channels, channel capacity reached (MAX_CHANNELS = 256 — show info rather than error).

**AC-UI-18** The picker is disabled when the service is not running. Content descriptions present on all channel items.

---

### Peer + Connection / Signal Status List (US-1)

**AC-UI-19** A scrollable peer list shows all peers known to `PeerRegistry`, with per-peer: connection status (connected / disconnected), bond status (`PeerRegistry.isBonded`), and RSSI signal strength (displayed as signal bars or dBm value, sourced from `PeerState.rssi`).

**AC-UI-20** The list updates reactively when `ConnectionEvent`s arrive (Connected, Disconnected, RssiReading, Bonded, BondRemoved), via a `StateFlow` or `SharedFlow` exposed by the ViewModel.

**AC-UI-21** State coverage: empty (no peers discovered yet), peers connected, peers disconnected (shown with greyed indicator), peers bonded vs. unbonded.

**AC-UI-22** Each peer row has a content description that includes connection state and bond state (e.g. "Peer AB:CD, connected, bonded, signal strong"). Touch targets for any per-peer actions ≥ 48 dp.

---

### Pairing / Bonding Flow (US-2)

**AC-UI-23** When a pairing event (`PairingOutcome`) arrives (Installed, RejectedNotBonded, RejectedInvalidKey), the UI surfaces the outcome to the user: success as a brief confirmation (snackbar or banner), rejection as an inline error with the rejection reason.

**AC-UI-24** Pairing outcomes are streamed from the ViewModel via a `SharedFlow<PairingOutcome>` (or equivalent one-shot event channel) to avoid redelivery on recomposition.

**AC-UI-25** State coverage: pairing in progress (bonding state from OS), bonded (success), rejected-not-bonded, rejected-invalid-key, bond-removed (peer un-paired).

**AC-UI-26** Any "initiate pairing" affordance in the peer list is clearly labeled. Content descriptions present. Error states include a non-jargon explanation (e.g. "Could not pair: device not recognized by Bluetooth").

---

### Design Quality (all surfaces)

**AC-UI-27** Visual and interaction design for all screens is produced using the `ui-ux-pro-max` skill at the /build-plan (architect) stage: style, color palette, typography scale, and component layout are explicitly chosen (not ad hoc). The architect must record the chosen style/palette/font-pairing in PLAN.md before implementation begins.

**AC-UI-28** All text meets WCAG AA contrast ratio (≥ 4.5:1 for normal text, ≥ 3:1 for large text) against their backgrounds, including on the PTT active state.

**AC-UI-29** The app supports dark mode (system theme) at minimum. Light and dark variants are both tested.

**AC-UI-30** No hardcoded dp values for text sizes — use the Compose `MaterialTheme.typography` scale (or equivalent from the chosen design system) so user font-size preferences are respected.

---

## Impacted Layers / Packages

### New (to be created)

- `com.rajmaharjan.ui` — Jetpack Compose screens (`OnboardingScreen`, `MainScreen` containing PTT, channel picker, peer list, pairing events), navigation host, and theme/design-system files.
- `com.rajmaharjan.ui.viewmodel` — `IntercomViewModel` (or equivalent state-holder): exposes `StateFlow`/`SharedFlow` state to Compose; bridges the started (not bound) `MeshForegroundService` and observable sinks (`PeerRegistry`, `ChannelRegistry`, `ConnectionEvent` stream, `PairingOutcome` stream) to Compose-safe state. This is the primary new layer.

### Modified

- `com.rajmaharjan.MainActivity` — converted from `AppCompatActivity` + `setContentView(R.layout.activity_main)` to a Compose host (`ComponentActivity` + `setContent { … }`); delegates permission and navigation logic to the `OnboardingScreen` / `MainScreen` via the ViewModel rather than owning it inline.
- `app/build.gradle.kts` + `gradle/libs.versions.toml` — Jetpack Compose dependencies added (see Risks); `buildFeatures { compose = true }` block added; `composeOptions.kotlinCompilerExtensionVersion` set.
- `app/src/main/AndroidManifest.xml` — no structural changes expected; verify `android:theme` is compatible with a Compose-hosted activity (or switch to a Compose-compatible theme).

### Read-Only Seams (no modification to these layers)

The following backend layers are consumed by the ViewModel as observable sinks — their public API, wire format, and internal logic are NOT modified:

- `connection` (`PeerRegistry`, `ConnectionEventSource`, `ConnectionEvent`) — source of peer/RSSI/bond state.
- `channel` (`ChannelRegistry`, `ChannelKind`) — source of channel list; ViewModel calls `subscribe`/`unsubscribe` only.
- `MeshForegroundService` / `MeshAssembly` — service lifecycle; ViewModel starts/stops via Intent; observes running state via broadcast or service-started flag.
- `PermissionGate` — consumed read-only by the ViewModel to expose per-permission state to the UI.
- `security` (`AuthenticatedPairingManager`, `PairingOutcome` sink) — ViewModel subscribes to the pairing result sink to surface outcomes; no changes to pairing logic.
- `ble`, `routing`, `audio`, `serialization` — not touched.

---

## Risks

### R1 — Compose not yet a dependency (CONFIRMED BLOCKER)

Confirmed by reading `app/build.gradle.kts` and `gradle/libs.versions.toml`: Jetpack Compose is NOT present. Current dependencies are only `core-ktx`, `appcompat`, `material`, `kotlinx-coroutines-android`. Kotlin version is 1.9.24 (AGP 8.5.2). Before any Compose code can be written, the architect/implementer must:
- Add `buildFeatures { compose = true }` to `android {}` block.
- Set `composeOptions { kotlinCompilerExtensionVersion = "..." }` compatible with Kotlin 1.9.24 (Compose compiler 1.5.x series).
- Add `androidx.activity:activity-compose`, `androidx.compose.ui:ui`, `androidx.compose.material3:material3`, `androidx.lifecycle:lifecycle-viewmodel-compose`, and `androidx.lifecycle:lifecycle-runtime-compose` to `libs.versions.toml` and `build.gradle.kts`.
- Switch `MainActivity` from `AppCompatActivity` to `ComponentActivity`.
This is the first task in any implementation plan.

### R2 — Bridging a started (not bound) service to UI state

`MeshForegroundService` is a started service (`onBind` returns `null`). There is no Binder interface for the UI to observe service internals directly. The ViewModel must use an indirect mechanism: a `BroadcastReceiver` for service lifecycle events, a `SharedPreferences`/`DataStore` flag, or a singleton `StateFlow` updated by the service. The chosen pattern must be decided at plan time (R2 is an architectural decision, not an implementation detail).

### R3 — PTT real-time responsiveness

Push-to-talk requires low-latency touch response. `AudioCapture` runs on the `MeshForegroundService`'s `meshScope` (Dispatchers.Default). The UI must signal PTT start/stop to the service without blocking the main thread. The IPC mechanism (Intent extras, a singleton flag, or a `BroadcastReceiver`) must not add perceptible latency. The 100 ms visual response target (AC-UI-11) must be verified on a real device.

### R4 — Permission edge cases on API < 31

`PermissionGate` uses `ACCESS_FINE_LOCATION` on API ≤ 30 (not the `BLUETOOTH_*` set). The onboarding UI must surface the correct rationale per API level, sourced from `PermissionGate.requiredPermissions` — not a hardcoded list. This matches the existing `MainActivity` pattern (it already calls `permissionGate.missingPermissions()`).

### R5 — `ui-ux-pro-max` targets web/RN/Flutter/SwiftUI primarily

The `ui-ux-pro-max` skill lists React, Next.js, Vue, Svelte, SwiftUI, React Native, Flutter, and Tailwind as its stacks. Android-native Jetpack Compose is not explicitly listed. At /build-plan time, the architect must explicitly request an Android Compose mapping: Material 3 component equivalents for any web/RN component choices, Compose theming (`MaterialTheme`) for palette/typography, and Compose animation APIs for motion. Do not assume a direct 1:1 mapping.

### R6 — `PairingOutcome` sink is a callback, not a Flow

In `MeshAssembly`, `onPairingResult` and `onDrop` are injected as plain `(PairingOutcome) -> Unit` lambdas (called from the service's `meshScope`). The ViewModel cannot directly collect them as a `Flow`. A `MutableSharedFlow` bridge must be established — either in the ViewModel (if the service exposes a singleton state holder) or in a new thin wrapper injected into `MeshAssembly`. This wiring decision must be part of the plan.

### R7 — ConnectionEvent stream accessibility from ViewModel

`ConnectionEventSource.subscribe` returns a `Subscription` handle that must be cancelled to stop delivery. The ViewModel must manage this subscription's lifecycle (cancel in `onCleared`) to avoid leaks. The stream is currently consumed only by `MeshNode` inside the service — adding a second subscriber from the ViewModel may require a broadcast/multicasting adapter or a singleton registry.

---

## Recommended Implementation Tier

**Lead** — This build introduces a new cross-cutting `ui` package, wires Compose to multiple backend seams (connection, channel, security/pairing, service lifecycle), requires Compose dependency setup from scratch, and involves architectural decisions about service-to-UI state bridging (R2, R6, R7). It touches `MainActivity` (the app entry point) and must not regress the existing fail-closed permission and service-start behavior. Lead-level judgment is needed for the ViewModel architecture, the service binding pattern, and the PTT IPC mechanism.

---

## Recommended Reviewer Path

This build is authored in Claude Code, so per `review-routing-rules.md`:

**Primary:** Codex
**Secondary:** Gemini CLI
**Fallback:** Separate reviewer sub-agent using `.claude/agents/roles/reviewer.md`

Review depth should be high: this is a cross-layer change (new `ui` package wiring to `connection`, `channel`, `security`, and `MeshForegroundService`) with accessibility requirements, a Compose dependency change, and an architectural decision on service-to-UI state bridging. The reviewer should specifically check:
- Permission re-check path in the ViewModel (fail-closed behavior must not regress).
- PTT start/stop signal does not block the main thread.
- `PairingOutcome` and `ConnectionEvent` subscriptions are lifecycle-safe (cancelled in `onCleared`).
- No backend layer (protocol, BLE, routing, audio, serialization) is modified.

---

## Notes / Open Questions

- **Q1:** Should the UI support stopping the service from the main screen, or is stop only via the notification? (AC-UI-08 assumes yes — verify with product owner.)
- **Q2:** Is there a peer-naming system (alias/display name) beyond `DeviceId` (a byte array)? If not, the peer list should display a truncated hex of the id. This must be clarified before implementing AC-UI-19 and AC-UI-26.
- **Q3:** Will the architect choose a specific Material 3 dark-mode color scheme at /build-plan time, or leave palette to the implementer? Given AC-UI-27, this must be in PLAN.md.
