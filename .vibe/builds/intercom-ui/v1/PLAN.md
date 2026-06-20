# PLAN — intercom-ui (v1)

> Architect plan. Realizes `DESIGN.md` (binding) against the FROZEN backend under
> `com.rajmaharjan`. No protocol/wire/state-machine changes. The only backend touch is an
> **additive, UI-support state seam** on the service/assembly (justified in §4). Source of
> truth read: `USER_STORY.md` (3 stories, AC-UI-01..30), `GOAL.md`, `DESIGN.md`, and the live
> code (`MainActivity`, `MeshForegroundService`, `MeshAssembly`, `MeshNode`, `PermissionGate`,
> `PeerRegistry`, `ConnectionEvents`, `ChannelRegistry`, `build.gradle.kts`, `libs.versions.toml`).

---

## 1. Design realization (AC-UI-27 — recorded BEFORE implementation)

Produced via `ui-ux-pro-max` and pinned in `DESIGN.md`. The implementer realizes it verbatim:

- **Style:** Dark Mode (OLED) only — no light mode (sunlight-hostile), no glassmorphism, no
  decorative gradients. Utility/tactical, glanceable, big-touch.
- **Palette:** fixed `darkColorScheme`, dynamic color **OFF**. `background/surface #0B0F14`,
  `surfaceContainer #161C24`, `surfaceContainerHigh #1F2731`, `outline #33414F`, `onSurface
  #F2F5F7`, `onSurfaceVariant #AEB8C2`, `primary #3B82F6`, `onPrimary #0B0F14`. Semantic state
  tokens: `transmit #F97316`, `connected/bonded #22C55E`, `disconnected #6B7280`, `error
  #EF4444`, `warning #FACC15`. **Color is never the sole signal** — every state pairs an icon +
  text label (AC-UI-28 contrast verified ≥4.5:1 in DESIGN.md).
- **Typography:** "Dashboard Data" pairing → **Fira Sans** (UI text, 400/500/600) +
  **Fira Code** (mono — device ids, dBm, channel ids), both **bundled in `res/font`** (offline;
  no runtime web-font fetch). Material3 `Typography` mapping per DESIGN.md §3; a named
  `dataTextStyle` (Fira Code) for numeric/id data. All `sp`, respects `fontScale`, no hardcoded
  text dp (AC-UI-30).
- **Touch / motion / a11y:** PTT ≥64 dp (rendered ~96 dp), all other controls ≥48 dp; ≤1–2
  animated elements per view; PTT pulse + color transitions gated on reduced-motion
  (`ANIMATOR_DURATION_SCALE == 0`); `semantics { contentDescription; liveRegion }` everywhere;
  Material Symbols / vector drawables only (no emoji).

Screens map 1:1 to DESIGN.md §4: **S1 Onboarding**, **S2 Main (PTT + service state)**, **S3
Channel picker** (modal sheet), **S4 Peer list**, **S5 Pairing outcomes** (snackbar/banner host).

---

## 2. Implementation approach & phases

A new, **mostly-additive** `com.rajmaharjan.ui` tree plus one new process-scoped state seam.
Backend layers (`ble`, `connection`, `routing`, `channel`, `security`, `audio`, `serialization`)
are read-only. `MainActivity` is converted (AppCompat→Compose host); `MeshForegroundService` /
`MeshAssembly` get a thin additive publish call into the new state bus.

- **Phase 0 — Enablement (blocks all):** add Jetpack Compose to the build (R1). Version catalog +
  `build.gradle.kts` `buildFeatures.compose` + `composeOptions` (Compose compiler **1.5.14** for
  Kotlin 1.9.24), Compose BOM, activity-compose, material3, lifecycle-viewmodel-compose,
  lifecycle-runtime-compose, ui-tooling(-preview), material-icons-extended. `MainActivity`
  → `ComponentActivity` + minimal `setContent`. (T1)
- **Phase 1 — Foundation:** theme/fonts (T2) + the state seam & ViewModel (T3, the hard one).
  These two are independent (disjoint files) and may run in parallel after T1.
- **Phase 2 — Screens (parallel):** five stateless screen composables + shared components (T4–T8),
  each in its own file, all depending only on T2+T3's public `UiState`/lambda contracts.
- **Phase 3 — Integration:** host wiring + navigation in `MainActivity` (T9), then ViewModel /
  state-mapping JVM unit tests (T10).

State hoisting per DESIGN.md §5: screens are **stateless** `@Composable`s taking a `UiState`
slice + lambdas; the single `IntercomViewModel` owns all state (`StateFlow` for
peer/channel/service/permission, `SharedFlow` for one-shot pairing events); `derivedStateOf` for
computed values (peer-count, RSSI bucket) to limit recomposition; stable `key`s in `LazyColumn`.

---

## 3. Layer / package ownership

New tree under `app/src/main/java/com/rajmaharjan/`:

- `ui/` — `IntercomApp` (nav host root), `OnboardingScreen`, `MainScreen`, `ChannelPickerSheet`,
  `PeerListSection`, `PairingHost` (snackbar/banner), shared components (`PttButton`,
  `ServiceStateChip`, `SignalBars`, `PeerRow`, `StateBanner`), and an `IntercomNavHost`/route enum.
- `ui/theme/` — `Color.kt` (tokens), `Type.kt` (Typography + `dataTextStyle`), `Theme.kt`
  (`IntercomTheme` wrapping `MaterialTheme(darkColorScheme)`, dynamic color OFF), `Font.kt`
  (`FontFamily` from `res/font`).
- `ui/viewmodel/` — `IntercomViewModel` (`AndroidViewModel`), `IntercomUiState` (+ nested per-screen
  state: `OnboardingUiState`, `ServiceUiState`, `PttUiState`, `ChannelUiState`, `PeerUiState`,
  `PairingUiEvent`), and pure mapping helpers (`StateMappers.kt`: `ConnectionEvent` reduction,
  RSSI→bucket, `PeerState`→`PeerRowUiState`).
- `ui/bridge/` — `MeshStateBus` (process-scoped singleton state holder; see §4) and the small
  `MeshStatePublisher` interface the service/assembly write into.

Modified:

- `MainActivity.kt` — `ComponentActivity` + `setContent { IntercomTheme { IntercomApp(viewModel) } }`.
  Keeps the **fail-closed** permission re-check semantics (re-check
  `PermissionGate.hasAllRequiredPermissions()` on return, not the dialog map) — now driven through
  the ViewModel/OnboardingScreen instead of inline Toast.
- `MeshForegroundService.kt` — additive: publish running/stopped/error transitions and route the
  existing `onPairingResult`/`onDrop` sinks into `MeshStateBus`. No lifecycle/threading change.
- `MeshAssembly.kt` — additive only if peer/channel observation needs it (see §4 decision); the
  preferred design subscribes the bus to the **already-present** `ConnectionEvent` stream and reads
  `ChannelRegistry`/`selfId` via a minimal additive accessor — **no** change to assembly logic,
  ordering, or the security/permission gates.
- `app/build.gradle.kts`, `gradle/libs.versions.toml`, `AndroidManifest.xml` (theme compat only —
  verify `Theme.Sa` works under a Compose host or swap to a Material3-compatible parent),
  `res/font/*` (new bundled `.ttf`).

`DeviceId = Long`, `ChannelId = Int` (confirmed in `serialization/Messages.kt`) — the UI renders
`DeviceId` as truncated hex in Fira Code (resolves USER_STORY Q2: no alias system exists).

---

## 4. ARCHITECTURAL DECISION — the service→UI state bridge (R2/R6/R7)

**Decision:** Introduce a **process-scoped singleton state holder, `MeshStateBus`** (in
`ui/bridge/`), that owns the Compose-facing reactive state and is **written into by the
started (not bound) service**, **observed by `IntercomViewModel`** via `StateFlow`/`SharedFlow`.
The UI sends **start/stop via explicit `Intent`** to `MeshForegroundService` (never binds).

How each observable is sourced (verified against code):

- **Service running state (AC-UI-07/08/09):** the service publishes `Starting → Running` after a
  successful `startMesh()` and `Stopped` in `stopMesh()/onDestroy`; the `onStartCommand` BT-adapter-
  null / missing-permission guards (`btManager?.adapter == null` → `stopSelf`) publish `Error(Bt
  unavailable)`. Derived from a `StateFlow<ServiceUiState>`, not polled (AC-UI-07).
- **Peers + RSSI + bond (AC-UI-19/20/21):** `MeshAssembly.start()` already builds a `PeerRegistry`
  and subscribes it to `meshTransport.subscribe { event -> registry.onEvent(event); … }`. The bus
  taps the **same `ConnectionEvent` stream** (a second listener via the existing
  `ConnectionEventSource.subscribe`, **or** a one-line tee in the assembly's existing listener) and
  reduces events (`Connected/Disconnected/RssiReading/Bonded/BondRemoved`) into a
  `StateFlow<Map<DeviceId, PeerRowUiState>>`. R7 lifecycle: the subscription's `Subscription.cancel`
  is invoked on service `stopMesh`; the ViewModel only **reads** the bus `StateFlow` (no raw
  subscription in the VM) → no leak in `onCleared`.
- **Pairing outcomes (AC-UI-23/24/25):** the service already injects real
  `onPairingResult: (PairingOutcome) -> Unit` / `onDrop` lambdas into `MeshAssembly`. Those lambdas
  additionally `tryEmit` into the bus's `MutableSharedFlow<PairingUiEvent>` (replay=0, one-shot →
  no redelivery on recomposition). `BondRemoved` (a `ConnectionEvent`) → "Unpaired" event.
- **Channels (AC-UI-15/16/17):** `ChannelRegistry` is built inside the assembly. The bus exposes a
  `StateFlow<List<ChannelUiState>>` derived from a minimal additive read accessor on the assembly
  (`declaredChannels()` / `kindOf` / `isSubscribed`), and the ViewModel is the **sole caller** of
  `subscribe`/`unsubscribe` (via a bus action delegated to the assembly), per AC-UI-16.
- **Permissions (AC-UI-01..06):** read-only via `PermissionGate` from the Activity/ViewModel; the
  ViewModel maps `requiredPermissions`/`missingPermissions`/`hasAllRequiredPermissions` to
  `OnboardingUiState`. No bus needed.
- **PTT (AC-UI-10..14):** press = start, release = stop, signalled to the service via explicit
  `Intent` action extras (`ACTION_PTT_DOWN`/`ACTION_PTT_UP`) — non-blocking, off the main thread on
  the service side. Visual state flips locally in the composable in ≤100 ms (`animateColorAsState`,
  reduced-motion aware) independent of the IPC round-trip (AC-UI-11). NOTE: wiring PTT to actually
  gate capture is bounded by the FROZEN capture pump (it floods on a 20 ms tick whenever the audio
  grant holds); v1 UI delivers the **control + visual contract + intent**; deeper capture gating is
  out of scope (GOAL "no audio path changes") and flagged for the implementer.

**Why a singleton bus (not the alternatives):**

- **Rejected — Bound service (`onBind` Binder):** `MeshForegroundService.onBind` returns `null` by
  design (started, sticky service). Adding a Binder changes the service contract and lifecycle,
  risks leaks across config changes, and couples the VM to the service instance. Heavier than
  needed for read-mostly state.
- **Rejected — `BroadcastReceiver` per event:** works for coarse running/stopped, but high-rate
  `RssiReading`/peer churn over broadcasts is wasteful, serialization-bound, and awkward to model as
  `StateFlow`; ordering/coalescing is manual. Keep broadcasts out.
- **Rejected — `SharedPreferences`/`DataStore` flag:** GOAL explicitly excludes persistence; a flag
  can't carry peer/pairing streams. No.
- **Chosen — process-scoped singleton `StateFlow`/`SharedFlow`:** the service and VM live in the
  same process; an `object MeshStateBus` (or a DI-free singleton holder) is the standard, lowest-
  latency, leak-safe bridge for a started FGS. The service is the sole writer; the VM is a pure
  reader; lifecycle of the underlying `ConnectionEvent` subscription is owned by the service
  (cancelled in `stopMesh`). Additive — touches no protocol, no security gate, no ordering.

**Blast radius of the seam: LOW.** GitNexus `impact(upstream)` — `MeshAssembly` = 0 dependents
(LOW), `MainActivity` = 0 dependents (LOW). The additive accessor + publish calls add no upstream
breakage. `PeerRegistry` shows 7 direct callers (MEDIUM) but the UI **does not modify**
`PeerRegistry` — it only observes the existing event stream — so that MEDIUM does not apply to this
change. No HIGH/CRITICAL rows. The seam is additive UI-support wiring, explicitly allowed (NOT a
protocol change).

---

## 5. Branching & commit strategy

- Branch `feature/intercom-ui` is already created off `feature/ble-mesh-intercom` — work proceeds
  there. **Forbidden-branch hard stop** enforced in `/build-commit` & `/build-pr`
  (`main/master/dev/develop/qa/staging/stage/prod/production/uat/release*/hotfix*`).
- **Commit cadence:** one commit per completed task (or per wave for tightly-coupled screens),
  grouped by changed layer/package — `agentic` for `.vibe/**`/`.claude/**`, else by package
  (`ui`, `ui.theme`, `ui.viewmodel`, `ui.bridge`, build/config). Subject-only messages, no body,
  no trailers, no AI attribution (lone exception: a required `BREAKING CHANGE:` footer — not
  expected here).
- One PR at the end against the base branch via `/build-pr`.

---

## 6. Validation strategy

- **Per task:** `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug` (cwd `.`).
  T1 must make all three green before any screen task starts.
- **Unit tests (the testable gate — no device available):** JVM tests on `IntercomViewModel` +
  pure mapping logic in `ui/viewmodel/StateMappers.kt`:
  - permission flow: `missingPermissions`/`hasAllRequiredPermissions` → `OnboardingUiState`
    (granted/denied/permanently-denied), fail-closed re-check (AC-UI-03/04/05).
  - `ConnectionEvent` reduction: Connected/Disconnected/RssiReading/Bonded/BondRemoved →
    `Map<DeviceId, PeerRowUiState>` (AC-UI-20/21).
  - RSSI→bucket: ≥-55→4, -55..-67→3, -67..-80→2, <-80→1, null→"—" (DESIGN.md §4 S4).
  - service state reduction: Starting/Running/Stopped/Error (AC-UI-09).
  - pairing reduction: `PairingOutcome`→`PairingUiEvent` one-shot, no redelivery (AC-UI-24).
  - PTT state transitions: idle/transmitting/disabled-no-service/disabled-no-audio (AC-UI-13).
- **Compose instrumented UI tests are compile-only / device-gated** (no emulator). Any
  `androidTest` Compose tests are added so they compile but are NOT a passing gate this build;
  `connectedDebugAndroidTest` is noted as device-gated. a11y/contrast/TalkBack/font-scale and the
  ≤100 ms PTT response are **manual on-device** checks per GOAL success signal.

---

## 7. Risk / Impact table

| Area / symbol | Change | GitNexus impact | Risk | Mitigation |
|---|---|---|---|---|
| Compose enablement (`build.gradle.kts`, catalog) | add deps + `buildFeatures.compose` + compiler 1.5.14 | n/a (build) | MED (version compat) | pin compiler 1.5.14 ↔ Kotlin 1.9.24; verify `assembleDebug` green in T1 before fan-out |
| `MainActivity` | AppCompat→Compose host | upstream **0**, LOW | MED | preserve fail-closed permission re-check exactly; manual launch check |
| `MeshForegroundService` | additive publish + intent actions | n/a (host shell) | LOW | additive only; no scope/threading change; idempotent guards untouched |
| `MeshAssembly` | additive read accessor + event tee | upstream **0**, LOW | LOW | no change to start/stop ordering, security/permission gates |
| `MeshStateBus` (new) | new singleton seam | new | LOW | sole writer = service; VM read-only; sub cancelled in `stopMesh` |
| `PeerRegistry` (observe only) | **none** (read via events) | upstream 7, MED | LOW (not modified) | UI never mutates it; observes existing `ConnectionEvent` stream |
| `ChannelRegistry` (subscribe/unsubscribe) | call existing API via VM | additive | LOW | VM is sole caller (AC-UI-16); no registry change |
| `PermissionGate` (read only) | none | n/a | LOW | consumed read-only; fail-closed semantics preserved |

**No HIGH/CRITICAL impact rows.** Highest residual risks are build-tool version compat (T1) and
not regressing the fail-closed permission path in `MainActivity` (T9) — both gated by reviewer +
verify.

---

## 8. Review path

Per `review-routing-rules.md` (authored in Claude Code): **Primary Codex → Secondary Gemini CLI →
Fallback reviewer sub-agent (`reviewer.md`)**. High depth (cross-layer, new package, Compose dep
change, a11y, service→UI seam). Reviewer must specifically check: fail-closed permission re-check
not regressed; PTT signal non-blocking; bus subscriptions lifecycle-safe (cancelled on stop / no VM
leak in `onCleared`); **no backend protocol/BLE/routing/audio/serialization change**; dynamic color
OFF + bundled fonts (offline) + no color-only state. `/build-execute` also runs per-task reviewer;
the bridge task (T3) and MainActivity (T9) are high-risk paths → security-review eligible.

---

## 9. Rollout ordering & contract notes

T1 (build/Compose) **must land green first** — everything else fails to compile without it. Then
T2+T3 (foundation) in parallel; then the 5 screens (T4–T8) in parallel against T2/T3's frozen
`UiState`/lambda contracts; then T9 (host+nav) wires real VM↔bus; then T10 (tests) gates VM logic.
**Contract freeze:** T3 publishes the `IntercomUiState` + screen-state shapes + lambda signatures
**before** the screen wave starts, so the parallel screens compile against a stable surface (avoids
churn). No external/wire contracts change; the only new internal contract is `MeshStateBus` +
`IntercomUiState`, owned by `ui`.

---

## 10. Tradeoffs

- Singleton bus = simplest leak-safe bridge for a same-process started FGS, at the cost of a
  process-global object (acceptable; single-Activity single-service app, no multi-process).
- PTT v1 ships the control + visual + intent contract but does not re-gate the FROZEN 20 ms capture
  pump (audio path frozen per GOAL) — flagged, deferred.
- No light mode (DESIGN.md: sunlight-hostile) — AC-UI-29 satisfied by dark-as-system-default;
  light/dark "both tested" reduces to: dark is the only theme, verified under system dark + light
  settings (app stays dark by design). Recorded as an intentional deviation from a literal reading
  of AC-UI-29, consistent with the binding DESIGN.md.
- Compose instrumented tests compile-only this build (no device) — accepted; JVM VM tests are the
  enforced gate.

## 11. Parallelism

Largest `parallel_group` = **5** (the five screen tasks T4–T8, disjoint files). This exceeds the
default cap of 4 → cap negotiated at `/build-plan`.

**Execution Cap: 5** (user-approved). W3 runs all five screen tasks (T4–T8) in a single wave; their
`affected_files` are disjoint, so concurrent execution is conflict-free. No 4+1 split needed.
