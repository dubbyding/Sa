# RECAP — intercom-ui (v1)

Branch `feature/intercom-ui` (off `feature/ble-mesh-intercom`). Design driven by `ui-ux-pro-max` → `DESIGN.md` (dark OLED tactical palette, Fira Sans/Code, semantic state colors, per-screen specs). Implementation: Jetpack Compose + Material3.

## Build execution summary (all 5 waves complete)

| Task | Outcome | Verify | Review | Security |
|------|---------|--------|--------|----------|
| T1 | Compose enabled (BOM 2024.06.00, compiler 1.5.14); MainActivity→ComponentActivity host | pass | approved | pass |
| T2 | IntercomTheme: dark scheme, semantic `IntercomColors`, bundled Fira TTFs, type scale + `dataTextStyle` | pass | approved | n/a |
| T3 | MeshStateBus service→UI bridge + IntercomViewModel + frozen UiState contract (additive backend hooks) | pass | approved | pass |
| T4 | OnboardingScreen (S1) | pass | approved | n/a |
| T5 | MainScreen + PttButton + ServiceStateChip (S2) | pass | approved | n/a |
| T6 | ChannelPickerSheet (S3) | pass | approved | n/a |
| T7 | PeerListSection + PeerRow + SignalBars (S4) | pass | approved | n/a |
| T8 | PairingHost (S5) | pass | approved | n/a |
| T9 | IntercomApp + state-driven nav + MainActivity wiring (fail-closed perm path preserved) | pass | approved | pass |
| T10 | IntercomViewModel + StateMappers JVM tests (+ additive MeshStatePublisher read accessors) | pass | approved | n/a |

Final gate: `:app:testDebugUnitTest` **386 tests, 0 failures** + `:app:lintDebug` + `:app:assembleDebug` all green (~17–18s, no hang). 79 new UI unit tests.

## Notable events

- **Critical regression found & fixed during T1:** the capture pump (from remediation commit `1d0d401`) had no suspension point on the audio-granted path → infinite busy-loop that hung `testDebugUnitTest` (and was the true cause of earlier "slow gradle", mis-diagnosed as a daemon pile-up). Hotfix (unconditional per-iteration `delay`) applied to `MeshAssembly.kt` → suite went from ∞-hang to ~15s green. Hotfix kept on this branch only (user decision); the pushed `feature/ble-mesh-intercom` PR still carries the regression.
- Security gates (T1/T3/T9): fail-closed `PermissionGate.hasAllRequiredPermissions()` re-check preserved end-to-end (dialog grant-map never trusted); service→UI bridge is observe-only (no protocol/crypto/ordering change); VM is sole `ChannelRegistry` caller.

## Residual risks / follow-ups

- **Capture-pump cadence drift:** the hotfix delay makes capture cadence ≈ readLatency + period (~2× frame gap when `read()` blocks). Refine later (subtract read latency or fixed-rate ticker).
- **Backend PR red:** `feature/ble-mesh-intercom` (pushed) still has the busy-loop; backport the hotfix when convenient.
- **`onStart` in `IntercomActions` is unwired** — remove or KDoc-guard so a future screen can't start the service bypassing the gate.
- **PTT v1 is visual-only** (control + Intent + ON-AIR visual); does NOT gate the frozen 20ms capture pump — by design (audio path frozen).
- **`atCapacity` always false in v1** — the bus publishes only the default channel; meaningful once full channel list is published (future build).
- **Compose instrumented UI tests are compile-only/device-gated** (no emulator) — JVM ViewModel/mapper tests are the enforced gate this build.
- Release-config items (targetSdk 35, R8 minify, `material-icons-extended` size, signing) explicitly OUT of scope per user.
- Minor UI: `rememberModalBottomSheetState` inside a conditional (T9 — choppy dismiss); `OnboardingScreen` host-guarded dead `Granted` branch.

## Next

`/build-review intercom-ui` → cross-cutting review; then `/build-commit`, `/build-pr`.

---

## Build-Level Review

**Reviewer:** build-level cross-cutting (post per-task). **GitNexus:** USED — `impact(MeshStateBus, upstream)` = 17 impacted, **risk LOW**, 0 processes / 0 modules affected (confirms the seam is additive, not on any execution flow). `detect_changes(compare main)` returned a 555 KB payload that exceeds the tool's token cap; not consumed — blast radius assessed from `impact` + direct code read instead. **Approval signal: APPROVED (with non-blocking findings).** **BLOCKING findings: none.**

### Findings (severity-ordered)

All HIGH-priority security/integration invariants hold. No blocking defect. Findings below are LOW/INFO — track, do not gate.

1. **[LOW — integration completeness] Three channel ACs are wired only at the unit level, not end-to-end.** `MeshAssembly.publishedChannelIds` is hardcoded to `listOf(defaultChannelId)` — the bus only ever publishes the single default **Group** channel. Consequence, traced through the live seam:
   - **AC-UI-15 (Group vs Private):** the Private branch of `StateMappers.toChannelStates` + `ChannelPickerSheet`'s Private section are reachable in unit tests/previews but **no Private channel is ever published** at runtime in v1. Group path is genuinely wired.
   - **AC-UI-17 capacity:** `ChannelPickerUiState.atCapacity` derives from `channels.size >= 256`; with exactly 1 channel ever published it is permanently `false`. The `CapacityInfoRow` is dead at runtime. (RECAP already flags this.)
   - **AC-UI-17 empty state:** once Running there is always ≥1 channel, so the picker "No channels yet" empty state cannot occur in the Running path (it shows pre-start only). Acceptable for v1; note it is design, not a bug.
   These are the v1 single-channel posture (RECAP "atCapacity inert"); the UI is forward-compatible — when the assembly publishes the full list later, the screens light up with no UI change. Recorded as known, accepted.

2. **[LOW — contract/AC interpretation] AC-UI-26 "initiate pairing affordance" has no runtime affordance.** `PeerRow` renders bond state but exposes **no user-initiated pairing control** — pairing is protocol-driven (the authority decides; UI only surfaces `PairingOutcome`). AC-UI-26 is phrased conditionally ("Any 'initiate pairing' affordance … is clearly labeled"), so it is satisfied vacuously. There is no lambda for user-initiated pairing in `IntercomActions`, by design. Confirm with PO that surfacing-only (no manual "pair" button) is the intended v1 scope.

3. **[LOW — a11y/display] `StateMappers.idHex` truncates an 8-byte `DeviceId` to its high 2 bytes** (`"%02X:%02X"` of bytes 7–6). Two distinct peers that differ only in their low 6 bytes render and announce **identically** ("AB:CD") in the peer list, channel labels, and pairing snackbars. Resolves USER_STORY Q2 (no alias system) but collision-prone. Low impact (display/TalkBack only; the reducer keys on the full `Long`, so state is correct), but consider widening the hex for disambiguation in a later build.

4. **[INFO — layering] Backend → UI package dependency (intentional).** `MeshAssembly` and `MeshForegroundService` import `com.rajmaharjan.ui.bridge.MeshStatePublisher` and `com.rajmaharjan.ui.viewmodel.StateMappers.{ServicePhase,ChannelSnapshot}`. This inverts the usual UI→backend direction. It is the PLAN §4 additive seam (publisher is an interface; the backend writes through it and never reads bus flows), and `impact` confirms LOW risk, but the two value types the service publishes (`ServicePhase`, `ChannelSnapshot`) physically living under `ui.viewmodel` means the backend now compile-depends on the `ui` tree. Cosmetic; if a future build wants a clean backend with no `ui` import, relocate those two pure types to a neutral package. Not a regression.

5. **[INFO] `IntercomActions.onStart` is unwired** (RECAP-flagged). The VM exposes `onStart` → `commander.start()`, but no screen calls it (service start is owned by `MainActivity` after the permission gate). Dead lambda; harmless but should be removed or KDoc-guarded so a future screen can't start the service bypassing the fail-closed gate. **Security-relevant** only in that respect — currently inert.

### Test Gaps

- **No integration/contract test across the VM↔service seam.** All 386 unit tests (79 new) exercise the VM against a `FakePublisher` and the mappers in isolation — both excellent. But **nothing tests that the real `MeshStateBus` writes (`publishServicePhase`/`publishConnectionEvent`/`publishPairingOutcome`/`publishChannels`/`setSubscriptionAction`) land on the exact flows the VM combines.** A wiring break — e.g. the service publishing to one bus method while the VM reads a different flow, or `MainActivity`'s `ServiceCommander`/`PermissionsView` wiring drifting — would NOT be caught by any test. The `FakePublisher` re-implements the contract, so a divergence between `MeshStateBus` and the fake is invisible. Recommend a small JVM test that drives the **real `MeshStateBus`** singleton through `MeshStatePublisher` and asserts the VM's `uiState`/`pairingEvents` reflect it (no Android needed — bus + VM are pure).
- **Compose UI is device-gated / not run** (RECAP-flagged) — the ≤100 ms PTT visual response (AC-UI-11), TalkBack content descriptions (AC-UI-06/12/14/22/26), WCAG-AA contrast (AC-UI-28), and font-scale (AC-UI-30) are verified by code inspection + previews only, never executed. This is the principal coverage gap; manual on-device pass required before shipping.
- **`MainActivity` permission mapping is untested.** `toSnapshot()` (esp. `permanentlyDenied` via `shouldShowRequestPermissionRationale`) and `permissionLabel()` live in the Activity (Android-bound) and have no test. The fail-closed *decision* is tested at the mapper level; the Activity-side snapshot construction is not.

### Rollout or Contract Risks

- **Cross-branch hazard with `feature/ble-mesh-intercom` (the base branch).** The capture-pump busy-loop **hotfix in `MeshAssembly.launchPumps` lives only on this branch**; the pushed backend PR still carries the ∞-loop regression. When this UI branch merges back, the `MeshAssembly.kt` hunk will conflict with / supersede the backend branch's version. Coordinate: the hotfix (unconditional per-iteration `delay`) must survive the merge, and the backend PR should be backported (RECAP follow-up). This is the highest rollout risk.
- **Capture cadence drift** (RECAP-flagged): the hotfix delay makes capture cadence ≈ readLatency + period when `read()` blocks. Audio-path, out of this build's scope; refine later.
- **PTT is visual + intent only** — `ACTION_PTT_DOWN/UP` flip `MeshAssembly.transmitting` (an `AtomicBoolean`) but do **not** gate the frozen 20 ms capture pump. The pump transmits whenever the audio grant holds regardless of PTT. By design (audio path frozen); ensure the PO understands v1 PTT does not actually mute/unmute the mic.
- **`allowBackup` flipped true→false** in the manifest (not mentioned in PLAN/RECAP). Sensible for a security-adjacent app, but it is a behavioral change outside the stated UI scope — confirm it was intentional.
- New manifest permissions (`WAKE_LOCK`, `FOREGROUND_SERVICE*`, `ACCESS_COARSE_LOCATION`) were added; these align the manifest with the existing service's `foregroundServiceType` and lint requirements. Additive, correct, but also slightly beyond "no structural manifest change" as scoped in USER_STORY — acceptable (they fix real lint/runtime requirements).

### Open Questions or Assumptions

- **Q (PO):** Is surfacing-only pairing (no manual "pair" button) the intended v1 scope? (AC-UI-26 affordance.)
- **Q (PO):** Confirm `allowBackup=false` was intended.
- **Assumption:** `detect_changes` could not be consumed (oversized); blast-radius confidence rests on `impact(MeshStateBus)=LOW`, the additive-only nature of every backend hunk read directly, and 0 affected processes/modules. No backend protocol/crypto/ordering/wire change was found in the diff — the security rollup holds:
  - Fail-closed permission re-check intact: `MainActivity` and `MeshForegroundService.onStartCommand` both decide on `PermissionGate.hasAllRequiredPermissions()`, never the OS result map (the map is explicitly `_`-ignored). The new `Error("Permissions required")` publish is observe-only and precedes `stopSelf()`.
  - Service→UI bridge is observe-only: pairing tee runs the real sink first then mirrors the already-decided verdict; the connection-event tee mirrors the same event the authoritative `PeerRegistry` consumes; PTT/stop intents are handled **before** the promotion path so control actions never re-promote or bypass the gate.
  - VM is the sole `ChannelRegistry` caller: selection routes VM → `publisher.requestSubscribe` → assembly's registered `SubscriptionAction` → `reg.subscribe/unsubscribe`; no Compose lambda touches the registry (verified in `ChannelPickerSheet` + nav host).

### Approval or Escalation Recommendation

**APPROVED — proceed to `/build-commit`.** No blocking findings. The integration seam connects end-to-end for the surfaces that have backing data (service state, peers, group channel, pairing outcomes, onboarding, PTT control + visual). All HIGH-risk invariants (fail-closed perms, observe-only bridge, sole registry caller, no wire/crypto change) are intact in combination. Before `/build-pr` or shipping, address: (1) add the real-`MeshStateBus`↔VM integration test (highest-value gap), (2) resolve the `feature/ble-mesh-intercom` merge/hotfix coordination, (3) run the manual on-device a11y/contrast/PTT-latency pass, and (4) PO sign-off on the open questions. ACs satisfied only at the unit level (not end-to-end in v1): **AC-UI-17** (capacity + empty in Running path) and the **Private-channel half of AC-UI-15** — both are the accepted single-channel v1 posture, forward-compatible.
