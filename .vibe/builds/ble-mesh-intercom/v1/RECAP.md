# RECAP — ble-mesh-intercom v1

_Placeholder. Filled by `/build-recap ble-mesh-intercom`._

## Build-Level Review (2026-06-19)

Reviewer path: alternative harness **codex (gpt-5.5)** + internal **opus** reviewer (cross-cutting only; per-task review done in execute). GitNexus refreshed (2,046 nodes / 3,762 edges) before review. All 12 tasks `done`. Clean build green (lint + unit + assembleDebug + assembleDebugAndroidTest). Diff: 44 new Kotlin files (~8.4k lines) — file count on-plan (45 planned); off-plan: `kotlinx-coroutines` dep in `build.gradle.kts`/version catalog (T9 service scope).

### Findings (severity-ordered)

- **SECURITY TRUST CHAIN — CLEARED (both reviewers).** No end-to-end path installs a key without **bonded AND `deviceId == H(publicKey)` AND P-256**. The advertised BLE id is explicitly an untrusted transport hint; the install gate (`MeshNode.onInboundPairing`: `DeviceIdAuthenticator.matches` pre-gate → `AuthenticatedPairingManager` bond-gated atomic `PeerKeyStore.install`) closes the R1/R2 impersonation vectors. Adversarial victim-id+attacker-key proven at unit (`DeviceIdAuthenticatorTest`) and integration (`MeshNodeTest.AC28_29_31`) level.
- **BLOCKING (codex) / Rollout-Medium (opus) — production runtime not assembled.** `MeshForegroundService.startMesh()`/`stopMesh()` are empty stubs (`MeshForegroundService.kt:102`); `MeshNode`/`AndroidBleTransport` have **zero production call sites** (constructed only in tests). The shipped artifact starts an empty foreground service — it does not form a mesh, pair, or capture audio.
- **BLOCKING (codex) — inbound `RoutingAnnouncement`/`AckPacket` ignored.** `MeshNode.onInbound` dispatches them to `else -> Unit` (`MeshNode.kt:182`), so AC-5/AC-6 route-table updates never happen through the real packet path (engine works in isolation).
- **BLOCKING (codex) — no production packet data plane.** `MeshNode.PacketLink` is a send seam only (`MeshNode.kt:123`); no GATT characteristic server/client / notify-write / receive wiring exists, so mesh frames cannot be exchanged over BLE end-to-end.
- **HIGH (both) — AC-31 enforced only at the MeshNode wiring pre-gate, not inside the security authority.** `AuthenticatedPairingManager.handlePairing` → `PeerKeyStore.install` enforces only bonded + P-256; the `deviceId==H(publicKey)` check lives in `MeshNode`. Latent coupling: any future direct caller of the manager/store re-opens the advertised-id vector. (Sound today — `MeshNode` is the only caller.)
- **MEDIUM (codex) — DeviceId derivation doc/impl wording drift.** Docs say "low 64 bits" of SHA-256; impl + pinned test take the **first 8 bytes** (big-endian). Same value as implemented, but an independent impl following the doc wording could derive a different id. Fix the wording to "first 8 bytes, big-endian" everywhere.
- **MEDIUM (codex) — `PermissionGate` omits API<31 BLE-scan location.** `BLE_PERMISSIONS` checks only API-31+ Bluetooth perms; on minSdk-26 devices scan needs `ACCESS_FINE_LOCATION` (declared `maxSdkVersion=30` in manifest) → `hasBlePermissions()` can return true while scan fails.

### Test Gaps
- No production-wiring test that starts `MeshForegroundService` and proves the seams are connected.
- No end-to-end test: BLE bytes → `RoutingAnnouncement` → route-table update → later audio relay (two MeshNode instances).
- No real `PacketLink`/GATT frame write-notify-read integration test.
- No test asserting production `PermissionGate` is consulted before BLE/mic calls.
- `MeshNode.PairingOutcome.RejectedInvalidKey` unreachable in practice (non-P-256 fails `matches` first) — no integration assertion.
- Device-gated ACs (AC-1..4 real GATT/RSSI, AC-20..22 real audio I/O, AC-33 real LE-SC) unverifiable in JVM — covered only by the additive, device-gated instrumented test (expected per GOAL).

### Rollout / Contract Risks
- App not runnable as a mesh on-device (stubs + no data plane + `MainActivity` neither requests permissions nor starts the service).
- `SecureBondPolicy.authenticatedLink()` fail-closed default has no production authenticated-link probe injected.
- `kotlinx-coroutines` dependency added off-plan (not in any task's `affected_files`) — surface at commit.
- Observability sinks (`onPairingResult`/`onDrop`) default to no-op and aren't wired in the (stub) service.

### Open Questions / Assumptions
- **SCOPE (decisive):** Is v1 the **verified layered foundation** (seams + JVM-tested logic + security closed; real device I/O and production assembly deferred) — in which case the three "blocking" items are expected deferrals and the verdict is *approved-with-non-blocking*? Or a **device-runnable intercom** — in which case the missing runtime assembly + GATT data plane + inbound-announcement dispatch are genuinely **BLOCKING**? GOAL scopes the seven layers + JVM tests with instrumented tests/UI out of scope, which supports the foundation reading; codex judged against a runnable artifact.
- GitNexus MCP `impact`/`context` not exercised by either reviewer (CLI index refreshed but MCP tools deferred) — trust chain traced by direct reading.

### Approval Recommendation
- **codex:** BLOCKING (judged as a runnable app).
- **internal opus:** APPROVED-WITH-NON-BLOCKING for the foundation scope; escalate to BLOCKING only if a device-runnable v1 was expected.
- **Net:** verdict hinges on the scope question above. Security objective fully met; the divergence is "verified foundation" vs "runnable app." Pending user decision before `/build-commit`.

## Replan R3

- **Date:** 2026-06-19
- **Revision:** R3 (in-place revision of v1 PLAN.md + TASKS.md — version folder NOT bumped).
- **Trigger / reason:** The build-level review (codex + internal opus; see "Build-Level
  Review" above) found the **security objective fully met** but the **production runtime not
  assembled**: `MeshForegroundService.startMesh()`/`stopMesh()` are empty stubs;
  `MeshNode`/`AndroidBleTransport` have zero production call sites; `MeshNode.onInbound`
  drops `RoutingAnnouncement`/`AckPacket` at `else -> Unit` (AC-5/6 never fire end-to-end);
  `MeshNode.PacketLink` is a send-only seam with no GATT data plane behind it (frames cannot
  cross BLE); and `MainActivity` neither requests permissions nor starts the service. The
  shipped APK starts an empty foreground notification and forms no mesh. The codex/opus
  divergence was purely the **scope question** ("verified foundation" vs "runnable app").
  **USER DECISION: v1 must be a device-runnable intercom** — the three "blocking" runtime
  items are promoted to BLOCKING in-scope, plus the review's regardless-of-scope defects are
  folded in.
- **In-scope additions (BLOCKING):** (1) **production runtime assembly** in the service
  (real object graph + local identity `KeyManager`→`DeviceId:=H(own pub)` + real
  observability sinks + `PermissionGate` consult + capture/route/reconnect pumps + clean
  teardown); (2) **GATT characteristic data plane** (server/client write+notify carrying
  serialized frames behind `PacketLink`); (3) **inbound `RoutingAnnouncement` apply** via
  `RoutingEngine.applyAnnouncement` + periodic emission; (4) **`MainActivity`** perms +
  service start. **Folded defects:** (5) HIGH — AC-31 defence-in-depth at the security
  authority; (6) MEDIUM — DeviceId doc/impl wording consistency; (7) MEDIUM —
  `PermissionGate` API<31 `ACCESS_FINE_LOCATION`.
- **GATT data-plane + framing decision (PLAN §15 D7/D8):** ONE mesh-frame characteristic
  (`0000fe2d-…`) under the **existing advertised** `SERVICE_UUID` (`0000fe2c-…`), with
  **WRITE/WRITE_NO_RESPONSE** (client→peer) and **NOTIFY** (+CCCD, server→client). Each node
  runs a `BluetoothGattServer` and a GATT client; inbound bytes → `MeshNode.onInbound`,
  outbound `MeshNode.PacketLink.send` → client `writeCharacteristic`. The data plane is
  **dumb bytes only** — it never verifies/decides/installs; all gates stay in `MeshNode`.
  **MTU/fragmentation: a transport-layer fragmentation header** (length/offset envelope)
  splits frames larger than the negotiated MTU and reassembles per-sender (bounded buffers,
  observable drop on partial/oversize) before handing `onInbound` the **byte-identical
  original serialized frame**. New `ble` files only (`MeshGattDataPlane`, `GattFrameFramer`)
  — the FROZEN/DONE T8 transport is NOT edited.
- **FROZEN contract impact: NONE.** The GATT framing is an **envelope around** the
  already-serialized frame, stripped before `onInbound` — **no `Messages.kt` / `BinaryCodec`
  change, no wire-model change.** This was the one place a frozen change *could* have been
  forced (frames exceeding a single MTU) and was explicitly **avoided** by keeping
  fragmentation at the BLE transport layer (FLAGGED and resolved in PLAN §15 D8). `DeviceId`
  stays the FROZEN 64-bit `Long`; the D12 wording fix changes prose only, not the value.
- **Local-identity decision (PLAN §15 D9):** the node's own identity is created once at
  service start in the assembly seam (T14): `KeyManager.generate()` → `selfId =
  DeviceIdAuthenticator().deviceIdFor(km.publicKeyEncoded)`, then passed to `MeshNode`,
  `RoutingEngine`, and `AndroidBleTransport(selfDeviceId=selfId)` (advertised as service
  data). The local node's advertised id is thus self-authenticating under the same R2 rule;
  in-memory only (AC-15). The assembly seam is the single owner of identity creation.
- **`AckPacket` decision (PLAN §15 D10):** v1 **receives and observably drops** `AckPacket`
  (new drop reason; never silent); **emitting acks is out of scope** (audio loss-tolerant;
  routing uses periodic refresh). `RoutingAnnouncement` is applied; `onInbound` dispatch
  becomes exhaustive.
- **Frozen task ids (DONE — unchanged):** **T1, T2, T3, T4, T5, T6, T7, T8, T11, T12.**
  T8's device-gated transport stays as delivered (the GATT *data plane* is net-new, not a T8
  edit); T3/T11/T12 security sources are untouched (the AC-31 defence-in-depth is a new
  composing task, not a reopening).
- **Revised task ids (reset → pending):** **T9** (MeshNode: inbound
  `RoutingAnnouncement`-apply + `AckPacket` observable-drop dispatch; pairing routed through
  the new T16 authority; inbound/outbound data-plane seam confirmed — the foreground-service
  *assembly* moved out to T14), **T10** (SDK-aware `PermissionGate` adding API<31
  `ACCESS_FINE_LOCATION` + the DeviceId wording fix in the wire-format doc; `MainActivity`
  moved out to T15).
- **New task ids:** **T13** — GATT mesh-frame data plane (server/client + pure-Kotlin
  framing; `ble`; device-gated + JVM-tested framing; series after FROZEN T8; HIGH; blocking
  security-review). **T14** — production runtime assembly inside `MeshForegroundService`
  (fills the empty stubs; extracts a JVM-testable `MeshAssembly` seam; series after
  T9/T13/T16; HIGH; blocking security-review). **T15** — `MainActivity` runtime-permission
  request + `startForegroundService` (series after T14; MEDIUM). **T16** —
  `IdentityBoundPairingAuthority` composing the `deviceId==H(publicKey)` binding at the
  `security` authority boundary, new files only, NO FROZEN edit (series after FROZEN
  T11/T12; CRITICAL; blocking security-review).
- **New acceptance criteria:** **AC-34** (service assembles + runs the graph), **AC-35**
  (GATT data plane exchanges frames byte-identical incl. >1-MTU reassembly), **AC-36**
  (received announcements update routes end-to-end), **AC-37** (app requests perms + starts
  service), **AC-38** (AC-31 enforced at the security authority), **AC-39** (`AckPacket`
  observable drop; ack emission out of scope). Build on AC-1..AC-33.
- **Parallel cap / risk flags:** **No cap increase needed.** All four R3 net-new tasks sit on
  a series critical path (T16, T13 → T9, T10 → T14 → T15); T13 (`ble/*`) and T16
  (`security/*`) are disjoint with no mutual dependency and *may* pair as a group of 2 —
  still within the cap of 4 (max parallel group stays 3, W2). T9 (`MeshNode.kt`) and T14
  (`MeshForegroundService.kt`+`MeshAssembly.kt`) are disjoint files but run in series. The
  `ble` data plane (T13), the runtime assembly (T14), the MeshNode dispatch (T9), and the
  security authority (T16) all carry **blocking** security-review (the data plane must not
  bypass MeshNode's gates; the assembly must use the real bond provider + non-no-op sinks +
  consult PermissionGate; the authority must enforce id-binding first). **No FROZEN-contract
  change flagged** (GATT framing is transport-layer; DeviceId stays 64-bit).
- **GitNexus note:** Per CLAUDE.md the index was refreshed (2,046 nodes / 3,762 edges) before
  the build-level review, but the MCP `impact`/`context` tools surfaced as **deferred** in
  this replan session (not loaded) and the CLI index has historically lagged the merged
  symbols (R1/R2 `impact` returned "target not found"). The runtime-assembly blast radius was
  therefore grounded by **direct code reading** of the delivered tree — `MeshNode`,
  `MeshForegroundService`, `AndroidBleTransport`/`BleTransport` (confirmed: data path absent;
  `PacketLink` send-only; `onInbound` `else -> Unit`; `SERVICE_UUID` already advertised),
  `RoutingEngine` (`applyAnnouncement`/`buildAnnouncement` present, unused by the packet
  path), `PeerRegistry`, `KeyManager`/`DeviceIdAuthenticator` (local-identity derivation),
  `AudioPipeline`, `PermissionGate` (API-31-only set), and the manifest. Said so here per
  the fallback rule. Refresh + exercise MCP `impact` on `MeshNode.onInbound`,
  `MeshForegroundService.startMesh`, and `PeerKeyStore.install` before the next
  `/build-review`.
- **Rationale summary:** R1 made the bond necessary; R2 made the trusted identity sufficient;
  **R3 makes the verified foundation actually run.** The security objective is unchanged in
  strength — R3 only lifts the AC-31 composition into the crypto authority (defence-in-depth)
  and finally assembles + wires the runtime that exercises the closed trust chain on a real
  device, with the GATT data plane added behind the existing `PacketLink` seam and zero
  FROZEN wire-format change.

## Replan R2

- **Date:** 2026-06-19
- **Revision:** R2 (in-place revision of v1 PLAN.md + TASKS.md — version folder NOT bumped).
- **Trigger / reason:** A second security review (internal + codex, both **BLOCKING**)
  of the delivered T8 trust anchor found the R1 authenticated-pairing fix is **defeated
  one layer below the bond**: the BLE bond authenticates the peer's **MAC**, but the mesh
  `DeviceId` is taken from an **advertised, in-the-clear** payload
  (`DeviceAddressResolver` maps MAC→DeviceId from a scanned peer's *claimed* id). An
  attacker can bond genuinely on its **own** MAC while advertising a **victim's**
  `DeviceId` → `connection.isBonded(victimId)` becomes true →
  `AuthenticatedPairingManager` installs the attacker's key under the victim's identity.
  Two supporting findings: (#2) `BleBondManager.onBonded`/`onBondRemoved` are **public**
  and emit `Bonded` on address-resolution alone (a caller can mint a bond fact without a
  real `BOND_BONDED`); (#1) there is **no concrete `AndroidBleTransport`** — the `ble`
  layer is interface + emitter + bond-state logic only (nothing calls `createBond()`,
  registers an `ACTION_BOND_STATE_CHANGED` receiver, or enforces LE Secure Connections),
  so AC-28/AC-29 cannot be claimed closed on-device.
- **Chosen approach (Decision D4 — `DeviceId := H(publicKey)`):** bind the mesh
  `DeviceId` to the key the install authorizes. `DeviceId` = the **low 64 bits**
  (big-endian) of `SHA-256` over the peer's P-256 X.509 SubjectPublicKeyInfo DER (the
  `publicKey` already carried in `PairingPacket`). Enforce `packet.deviceId ==
  H(packet.publicKey)` at **install time** in `security`. The advertised id becomes
  **self-authenticating** and the `PairingPacket` internally consistent; an attacker
  cannot produce a `publicKey` that hashes to a chosen victim's `DeviceId` (preimage
  resistance), so the advertised-id vector is closed regardless of which MAC bonded.
  Defence in depth: install now requires **bonded (AC-28/29) AND P-256 (AC-30) AND
  `deviceId == H(publicKey)` (AC-31)**. Rejected alternatives: (b) confirm the id over
  the bonded encrypted link (needs an on-device exchange protocol, not JVM-testable, more
  crypto surface); (c) bind to the BLE IRK (not app-exposed, ties identity to a
  platform-private value). See PLAN §14 D4/D5/D6.
- **FROZEN contract impact: NONE.** The binding is a **pure validation rule** over the
  two fields the FROZEN `PairingPacket` already carries (`deviceId`, `publicKey`) — **no
  new wire field, no `Messages.kt`/`BinaryCodec` change.** `DeviceId` stays the FROZEN
  64-bit `Long` typealias (truncation, not a width change). Enforced in `security` (the
  crypto authority) and composed into the install gate at the wiring seam **without
  editing the DONE/FROZEN T3/T11 files** (R2 hard rule: add a new task, don't reopen).
- **Frozen task ids (DONE — unchanged):** **T1, T2, T3, T4, T5, T6, T7, T11.** Where the
  binding needs enforcement near the DONE security store/manager, R2 adds it as a **new
  task (T12)** composed in by wiring (T9), rather than editing the frozen files.
- **Revised task ids:** **T8** (concrete device-gated `AndroidBleTransport` +
  `onBonded`/`onBondRemoved` made private + emit `Bonded` only on a real `BOND_BONDED` +
  LE Secure Connections enforcement; status reset blocked→pending; closes findings #1+#2,
  AC-32/AC-33), **T9** (wires T12's `DeviceIdAuthenticator` into the inbound
  `PairingPacket` install gate so it is bonded **AND** `deviceId == H(publicKey)`;
  +integration negative test for the bonded-but-id-mismatched packet; depends_on +T12;
  still pending).
- **New task ids:** **T12** — `DeviceIdAuthenticator` (security layer; derives
  `H(publicKey)`, enforces `deviceId == H(publicKey)`; platform-free, JVM-testable;
  new files only — does NOT edit T3/T11; series after the FROZEN T3/T11; CRITICAL;
  blocking security-review).
- **New acceptance criteria:** **AC-31** (install only when `deviceId == H(publicKey)`;
  rejected even when bonded if mismatched — closes the advertised-id vector), **AC-32**
  (bond emitted only via a real `BOND_BONDED`; `onBonded` private), **AC-33** (LE Secure
  Connections required). Build on, do not supersede, AC-28..AC-30.
- **Parallel cap / risk flags:** **No cap increase needed** — T12 runs in series (after
  FROZEN T3/T11); revised T8/T9 stay in series within their waves; max parallel group
  stays 3 (W2). `security` row stays **CRITICAL** and now also owns the identity binding;
  the `ble` concrete transport (T8), T12, and the wiring (T9) all carry **blocking**
  security-review. **No FROZEN-contract change flagged** (the binding is additive
  validation only).
- **GitNexus note:** Re-checked per CLAUDE.md — `impact` on `PeerKeyStore`/`install`
  again returned "target not found": the Sā index is **still stale** (merged T1–T11
  symbols not indexed). Fell back to direct code reading of the delivered T8 seam +
  trust chain (`ble/*`, `connection/PeerRegistry`, `security/{PeerKeyStore,
  AuthenticatedPairingManager,BondStatusProvider}`, `serialization/Messages`). Refresh
  the index (`node .gitnexus/run.cjs analyze`) before the next `/build-review`.
- **Rationale summary:** R1 made the bond *necessary*; R2 makes the trusted identity
  *sufficient*. The bond proves a live OS-authenticated link to a MAC; the
  `deviceId == H(publicKey)` binding proves the announced mesh id actually belongs to the
  offered key. Together — plus emitting bonds only on a real `BOND_BONDED` and requiring
  LE-SC, and finally shipping a concrete `AndroidBleTransport` — the advertised-DeviceId
  impersonation vector is closed end to end, with no wire-format change and no reopening
  of any FROZEN/DONE task.

## Replan R1

- **Date:** 2026-06-19
- **Revision:** R1 (in-place revision of v1 PLAN.md + TASKS.md — version folder NOT bumped).
- **Trigger / reason:** Security review (codex gpt-5.5) on T3 found a **BLOCKING
  peer-impersonation hole** — `PeerKeyStore.install` trusted an unauthenticated
  `PairingPacket.deviceId` and silently installed/overwrote the peer's public key,
  so any peer could claim a victim's `deviceId`, install its own key, and forge
  audio that verifies as the victim. This matched the OLD AC-16 (store-by-deviceId,
  no auth), so it was a **threat-model gap in the spec**, not just an impl bug. A
  second finding (Medium): `PeerKeyStore` accepted any EC curve. **User decision:**
  v1 must add **FULL AUTHENTICATED PAIRING** — key install gated on an authenticated
  channel.
- **Chosen approach:** **Android BLE bonding** (OS-level secure pairing: numeric
  comparison / passkey via LE Secure Connections), NOT OOB fingerprint
  confirmation. Rationale: v1 has **no UX layer**, so an OOB fingerprint flow (which
  needs a UI to show/compare/confirm) is infeasible; BLE bonding's confirmation UX
  is **provided by the OS**, and the bond gives OS-authenticated MITM resistance for
  free. The app only reads `BOND_BONDED`. See PLAN §13 Decision D1.
- **Frozen task ids (unchanged):** **T1** (wire models), **T2** (binary codec).
  The frozen `PairingPacket` wire format was **NOT** changed — the authenticated-
  identity signal is the OS bond state sourced at the call site, not a wire field
  (PLAN §13 D1; blast-radius re-check confirmed `PairingPacket`/`install` have no
  production consumers yet, so the install signature could change freely).
- **Revised task ids:** **T3** (install gated on an authenticated identity + P-256
  curve enforcement + new negative tests; status reset blocked→pending; risk
  HIGH→CRITICAL), **T7** (connection now owns the bond / `isBonded(deviceId)`
  contract; risk MEDIUM→HIGH; +security-review), **T8** (ble now drives BLE bonding
  and emits bond events; now series after T7; +blocking security-review), **T9**
  (wiring routes the inbound `PairingPacket` through the auth gate; risk
  MEDIUM→HIGH; +security-review; depends_on +T11).
- **New task ids:** **T11** — `AuthenticatedPairingManager` (security-layer
  auth-pairing state machine; consumes the bond signal, gates `PeerKeyStore.install`;
  series after T3 in W1; CRITICAL; blocking security-review).
- **Unchanged task ids:** T4, T5, T6, T10.
- **New acceptance criteria:** **AC-28** (install only when bonded; unauthenticated
  → rejected), **AC-29** (re-pair/overwrite requires re-authentication), **AC-30**
  (non-P-256 peer key rejected). Old **AC-16** superseded by AC-28/AC-29
  (key-transport intent retained; install-on-receipt semantics removed).
- **Parallel cap / risk flags:** **No cap increase needed** — T11 is series within
  W1 (T11←T3) and revised T7/T8 are now series (T8←T7); max parallel group stays 3
  (W2). `security` row raised to **CRITICAL**; `connection`/`ble`/wiring pairing
  seam all now carry (blocking) security-review.
- **GitNexus note:** `impact`/`context` returned "target not found" — the Sā index
  is **stale** (greenfield plan-time snapshot; merged T1–T3 symbols not indexed).
  Per CLAUDE.md, fell back to direct code reading + ripgrep for the blast-radius
  re-check. Index should be refreshed (`node .gitnexus/run.cjs analyze`) before the
  next `/build-review`.
- **Rationale summary:** The fix is overwhelmingly **new wiring** rather than a
  destructive edit. Bonding lives in `ble` (platform), the authoritative bond signal
  is owned by `connection`, the auth-pairing state machine is a new `security`
  component (T11), and wiring (T9) threads the bond into `PeerKeyStore.install`.
  Layer ownership and the frozen wire contract stay intact; the crypto authority
  (`security`) gains a hard authenticate-before-install gate that closes the
  impersonation finding, plus P-256 enforcement.
