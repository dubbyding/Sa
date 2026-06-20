# TASKS — intercom-ui (v1)

> Waves: W1 = [T1]; W2 = [T2, T3]; W3 = [T4, T5, T6, T7, T8] (largest group = 5);
> W4 = [T9]; W5 = [T10]. All `verify_commands` cwd = repo root `.`.
> Disjoint-files invariant holds within every `parallel_group`.

---

## T1 — Enable Jetpack Compose + convert MainActivity to a Compose host

- id: T1
- status: pending
- difficulty: hard
- role: lead
- model: opus
- parallel_group: W1
- depends_on: []
- outcome: Compose builds and runs. Version catalog + `build.gradle.kts` gain Compose (BOM,
  `activity-compose`, `material3`, `lifecycle-viewmodel-compose`, `lifecycle-runtime-compose`,
  `ui`, `ui-tooling`/`ui-tooling-preview`, `material-icons-extended`); `buildFeatures.compose=true`;
  `composeOptions.kotlinCompilerExtensionVersion = "1.5.14"` (Kotlin 1.9.24). `MainActivity`
  becomes `ComponentActivity` with a minimal `setContent {}` placeholder that still performs the
  existing fail-closed permission→service-start handoff. Manifest theme verified Compose-compatible.
- affected_files:
  - gradle/libs.versions.toml
  - app/build.gradle.kts
  - app/src/main/java/com/rajmaharjan/MainActivity.kt
  - app/src/main/AndroidManifest.xml
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug"}
- risk: MED — Compose compiler↔Kotlin version compat; converting the app entry point. GitNexus
  upstream(MainActivity)=0 dependents (LOW blast).
- acceptance_checks: precondition for AC-UI-* (Compose dependency); preserves AC-UI-03 fail-closed
  re-check in the interim `MainActivity`.
- rollback_notes: revert the 4 files; AppCompat shell restored. No backend touched.
- reviewer_path: Codex → Gemini CLI → reviewer.md (security-review eligible: entry-point + perms).

---

## T2 — IntercomTheme: palette, bundled Fira fonts, Material3 type scale

- id: T2
- status: pending
- difficulty: medium
- role: mid
- model: sonnet
- parallel_group: W2
- depends_on: [T1]
- outcome: `ui/theme/` realizing DESIGN.md §2–3: fixed `darkColorScheme` (dynamic color OFF), the
  semantic state-color tokens, Fira Sans + Fira Code bundled in `res/font` (offline), Material3
  `Typography` mapping + named `dataTextStyle` (Fira Code). `IntercomTheme {}` wrapper. All text
  `sp`, no hardcoded text dp.
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/theme/Color.kt
  - app/src/main/java/com/rajmaharjan/ui/theme/Type.kt
  - app/src/main/java/com/rajmaharjan/ui/theme/Theme.kt
  - app/src/main/java/com/rajmaharjan/ui/theme/Font.kt
  - app/src/main/res/font/ (bundled .ttf: fira_sans_regular/medium/semibold, fira_code_regular)
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:assembleDebug"}
- risk: LOW — additive new files + font assets.
- acceptance_checks: AC-UI-27 (palette/type recorded+realized), AC-UI-28 (contrast tokens),
  AC-UI-29 (dark theme), AC-UI-30 (typography scale, no hardcoded text sizes).
- rollback_notes: delete `ui/theme/` + `res/font/` additions; no other code depends on it until W3.
- reviewer_path: Codex → Gemini CLI → reviewer.md.

---

## T3 — Service→UI state bridge + IntercomViewModel + UiState contract (the hard one)

- id: T3
- status: pending
- difficulty: hard
- role: lead
- model: opus
- parallel_group: W2
- depends_on: [T1]
- outcome: `ui/bridge/MeshStateBus` (process-scoped singleton: `StateFlow<ServiceUiState>`,
  `StateFlow<Map<DeviceId,PeerRowUiState>>`, `StateFlow<List<ChannelUiState>>`,
  `SharedFlow<PairingUiEvent>` replay=0) + `MeshStatePublisher` interface. Additive publish calls
  wired into `MeshForegroundService` (running/starting/stopped/error transitions; PTT intent action
  constants) and `MeshAssembly` (tee the existing `ConnectionEvent` listener into the bus reducer;
  route existing `onPairingResult`/`onDrop` into the SharedFlow; minimal additive read accessor for
  channels/`selfId`; cancel bus subscription in `stop`/`stopMesh`). `ui/viewmodel/IntercomViewModel`
  (reads the bus, exposes combined `IntercomUiState`, maps `PermissionGate`, is the sole caller of
  `ChannelRegistry.subscribe/unsubscribe`, sends start/stop/PTT `Intent`s). `IntercomUiState` +
  nested screen states + lambda signatures + pure mappers in `StateMappers.kt`. **This task freezes
  the UiState/lambda contract the W3 screens compile against.**
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/bridge/MeshStateBus.kt
  - app/src/main/java/com/rajmaharjan/ui/bridge/MeshStatePublisher.kt
  - app/src/main/java/com/rajmaharjan/ui/viewmodel/IntercomViewModel.kt
  - app/src/main/java/com/rajmaharjan/ui/viewmodel/IntercomUiState.kt
  - app/src/main/java/com/rajmaharjan/ui/viewmodel/StateMappers.kt
  - app/src/main/java/com/rajmaharjan/MeshForegroundService.kt
  - app/src/main/java/com/rajmaharjan/MeshAssembly.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug"}
- risk: MED — touches the FGS + assembly (additive only). GitNexus upstream(MeshAssembly)=0,
  upstream(MainActivity)=0 → LOW backend blast. HIGH-attention because it is the trust-adjacent
  service path; must NOT alter security/permission gates, start/stop ordering, or wire format.
- acceptance_checks: AC-UI-07, AC-UI-08, AC-UI-09 (service state via StateFlow, no polling),
  AC-UI-16 (VM sole subscribe/unsubscribe caller), AC-UI-20 (peer StateFlow), AC-UI-24 (pairing
  SharedFlow, no redelivery), AC-UI-03 (fail-closed re-check exposed). Sub lifecycle (R7) safe.
- rollback_notes: revert the two additive backend edits (publish calls + accessor) and delete
  `ui/bridge`+`ui/viewmodel`; backend returns to pre-build behavior (sinks already existed).
- reviewer_path: Codex → Gemini CLI → reviewer.md. **security-review REQUIRED** (service/trust path).

---

## T4 — S1 OnboardingScreen (permissions / onboarding)

- id: T4
- status: pending
- difficulty: medium
- role: mid
- model: sonnet
- parallel_group: W3
- depends_on: [T2, T3]
- outcome: Stateless `OnboardingScreen(state: OnboardingUiState, onGrant, onRetry, onOpenSettings)`
  realizing DESIGN.md §4 S1: per-permission rows sourced from `PermissionGate.requiredPermissions`,
  ≥56 dp CTA, states loading/needed/denied/permanentlyDenied, warning banner + rationale, full
  content descriptions / TalkBack.
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/OnboardingScreen.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:assembleDebug"}
- risk: LOW — stateless composable against frozen contract.
- acceptance_checks: AC-UI-01, AC-UI-02, AC-UI-04, AC-UI-05, AC-UI-06 (AC-UI-03 re-check logic lives
  in T3/T9).
- rollback_notes: delete the file.
- reviewer_path: Codex → Gemini CLI → reviewer.md.

---

## T5 — S2 MainScreen + PttButton + ServiceStateChip

- id: T5
- status: pending
- difficulty: medium
- role: mid
- model: sonnet
- parallel_group: W3
- depends_on: [T2, T3]
- outcome: Stateless `MainScreen` + `PttButton` + `ServiceStateChip` per DESIGN.md §4 S2: top bar
  with running/stopped chip (dot+label+overflow "Stop intercom"), center PTT (~96 dp, ≥64 dp target,
  `primary` idle → `transmit` orange + pulse + "ON AIR" while held via `pointerInput` press-hold,
  ≤100 ms `animateColorAsState`, reduced-motion gated), disabled-dim states, active-channel label,
  peer-count summary, error banner. Content descriptions reflect transmitting/idle/disabled reason.
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/MainScreen.kt
  - app/src/main/java/com/rajmaharjan/ui/components/PttButton.kt
  - app/src/main/java/com/rajmaharjan/ui/components/ServiceStateChip.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:assembleDebug"}
- risk: LOW — stateless composables.
- acceptance_checks: AC-UI-07, AC-UI-08, AC-UI-10, AC-UI-11, AC-UI-12, AC-UI-13, AC-UI-14.
- rollback_notes: delete the three files.
- reviewer_path: Codex → Gemini CLI → reviewer.md.

---

## T6 — S3 ChannelPickerSheet

- id: T6
- status: pending
- difficulty: medium
- role: mid
- model: sonnet
- parallel_group: W3
- depends_on: [T2, T3]
- outcome: Stateless `ChannelPickerSheet(state: ChannelUiState, onSelect)` modal sheet per DESIGN.md
  §4 S3: grouped Group / Private sections (private peer id in Fira Code), selected `primary` check,
  rows ≥48 dp, states empty/group/private/capacity(info, MAX_CHANNELS=256), disabled when service
  stopped. Selection invokes `onSelect` only (VM is sole registry caller — AC-UI-16).
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/ChannelPickerSheet.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:assembleDebug"}
- risk: LOW.
- acceptance_checks: AC-UI-15, AC-UI-16 (UI side: lambda only), AC-UI-17, AC-UI-18.
- rollback_notes: delete the file.
- reviewer_path: Codex → Gemini CLI → reviewer.md.

---

## T7 — S4 PeerListSection + PeerRow + SignalBars

- id: T7
- status: pending
- difficulty: medium
- role: mid
- model: sonnet
- parallel_group: W3
- depends_on: [T2, T3]
- outcome: Stateless `PeerListSection` + `PeerRow` + `SignalBars` per DESIGN.md §4 S4: `LazyColumn`
  with stable keys, per-row connection dot, peer id (Fira Code) + bond badge (lock/"Bonded" vs
  "Unbonded"), 4 stepped signal bars from RSSI buckets + dBm in Fira Code, states
  empty/connected/disconnected(greyed)/bonded-vs-unbonded, full row content description
  ("Peer AB:CD, connected, bonded, signal strong, minus 67 dBm"). Bucket thresholds per DESIGN.md.
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/PeerListSection.kt
  - app/src/main/java/com/rajmaharjan/ui/components/PeerRow.kt
  - app/src/main/java/com/rajmaharjan/ui/components/SignalBars.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:assembleDebug"}
- risk: LOW.
- acceptance_checks: AC-UI-19, AC-UI-20 (UI side: renders StateFlow), AC-UI-21, AC-UI-22, AC-UI-26
  (initiate-pairing affordance labels, if surfaced here).
- rollback_notes: delete the three files.
- reviewer_path: Codex → Gemini CLI → reviewer.md.

---

## T8 — S5 PairingHost (snackbar / banner one-shot events)

- id: T8
- status: pending
- difficulty: easy
- role: junior
- model: haiku
- parallel_group: W3
- depends_on: [T2, T3]
- outcome: Stateless `PairingHost` per DESIGN.md §4 S5: collects `SharedFlow<PairingUiEvent>` (passed
  in / hoisted), success(`Installed`)→green snackbar, rejections→red inline banner with non-jargon
  reason, in-progress→neutral chip, `BondRemoved`→gray "Unpaired" snackbar, `liveRegion`
  announcement, dismiss ≥48 dp.
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/PairingHost.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:assembleDebug"}
- risk: LOW.
- acceptance_checks: AC-UI-23, AC-UI-24 (UI side: collect once), AC-UI-25, AC-UI-26.
- rollback_notes: delete the file.
- reviewer_path: Codex → Gemini CLI → reviewer.md.
- note: if the parallel cap is held to 4, T8 runs in a trailing W3b mini-wave (still depends_on T2,T3).

---

## T9 — IntercomApp host + navigation wiring in MainActivity

- id: T9
- status: pending
- difficulty: medium
- role: lead
- model: sonnet
- parallel_group: W4
- depends_on: [T4, T5, T6, T7, T8]
- outcome: `IntercomApp` + `IntercomNavHost` (route enum: Onboarding ↔ Main; ChannelPicker as sheet;
  PairingHost overlaid on Main) wired to the real `IntercomViewModel`; `MainActivity.setContent`
  hosts it. The permission→service-start handoff now flows through OnboardingScreen via the VM,
  **preserving the fail-closed `PermissionGate.hasAllRequiredPermissions()` re-check on return**
  (not the dialog result map). Stop action sends the stop `Intent`; PTT down/up send PTT intents.
- affected_files:
  - app/src/main/java/com/rajmaharjan/ui/IntercomApp.kt
  - app/src/main/java/com/rajmaharjan/ui/IntercomNavHost.kt
  - app/src/main/java/com/rajmaharjan/MainActivity.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug"}
- risk: MED — final wiring of the entry point; regression risk on the fail-closed permission path.
- acceptance_checks: AC-UI-01 (onboarding shown when perms missing), AC-UI-03 (re-check on return),
  AC-UI-08 (stop intent), AC-UI-11/12 (PTT intents + disabled), end-to-end nav.
- rollback_notes: revert `MainActivity` to the T1 placeholder host; delete the two `IntercomApp`/nav
  files. Backend untouched.
- reviewer_path: Codex → Gemini CLI → reviewer.md. **security-review REQUIRED** (perm re-check path).

---

## T10 — IntercomViewModel + state-mapping JVM unit tests

- id: T10
- status: pending
- difficulty: medium
- role: mid
- model: sonnet
- parallel_group: W5
- depends_on: [T3, T9]
- outcome: JVM unit tests (`app/src/test/`) covering the pure/testable logic: permission flow →
  `OnboardingUiState` (granted/denied/permanently-denied, fail-closed), `ConnectionEvent` reduction
  → peer map, RSSI→bucket boundaries (incl. null→"—" and edge values -55/-67/-80), service-state
  reduction (starting/running/stopped/error), `PairingOutcome`→one-shot `PairingUiEvent` (no
  redelivery), PTT state transitions. Optional compile-only Compose `androidTest` stubs (device-
  gated, NOT a passing gate this build).
- affected_files:
  - app/src/test/java/com/rajmaharjan/ui/viewmodel/IntercomViewModelTest.kt
  - app/src/test/java/com/rajmaharjan/ui/viewmodel/StateMappersTest.kt
- verify_commands:
  - {cwd: ".", cmd: "./gradlew :app:testDebugUnitTest :app:lintDebug"}
- risk: LOW — tests only.
- acceptance_checks: validates AC-UI-03, AC-UI-05, AC-UI-09, AC-UI-13, AC-UI-20, AC-UI-21, AC-UI-24
  via JVM tests (the enforced gate per §6).
- rollback_notes: delete the test files.
- reviewer_path: Codex → Gemini CLI → reviewer.md.
