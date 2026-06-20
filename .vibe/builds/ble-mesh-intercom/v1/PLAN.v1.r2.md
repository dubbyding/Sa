# PLAN — ble-mesh-intercom v1

> Architect plan for the foundational, all-seven-layer build of the Sā BLE mesh
> audio intercom. Pairs with `USER_STORY.md` (AC-1..AC-30), `GOAL.md`, and the
> repo design doc `plan.md`. Implementers must also follow `AGENTS.md`,
> `.vibe/GUARDS.md`, and `.claude/standards/{languages/kotlin.md,frameworks/android.md,languages/git.md}`.

> **REVISION R1 (2026-06-19) — authenticated pairing.** A security review (codex
> gpt-5.5) found a BLOCKING impersonation hole in T3: `PeerKeyStore.install`
> trusted an unauthenticated `PairingPacket.deviceId` and silently installed /
> overwrote the peer's public key, so any peer could claim a victim's deviceId,
> install its own key, and forge audio that verifies as the victim. The user
> decided v1 must add **FULL AUTHENTICATED PAIRING**: key installation is now
> gated by an authenticated channel (Android BLE bonding) that binds the installed
> key+deviceId to an OS-authenticated identity. A second finding (Medium) — the
> store accepted any EC curve — is folded in (enforce P-256/secp256r1, reject
> others). New ACs AC-28..AC-30. Frozen: T1, T2 (wire format unchanged — see
> Decision D1 in §11). Revised: T3, T7, T8, T9. New: **T11** (pairing/bonding
> authentication manager). See RECAP "Replan R1" for the full ledger.

## 1. State of the Code (verified) & the "Blast-Radius" Note

This is **greenfield**. The `app` module currently contains only stub
`com/rajmaharjan/<layer>/Package.kt` files (KDoc-only, no symbols), plus
`MainActivity.kt`, `AndroidManifest.xml`, and the two example tests. There is
**no prior version** and therefore **no RECAP** to learn from.

GitNexus was consulted as required (`query` against repo `Sā`): it returned
**0 processes, 0 process-symbols** and only file-level definitions for the stubs.
This is expected for greenfield — `impact`/`context` on existing symbols is
near-empty because there is almost nothing to break.

**Therefore the usual destructive blast-radius table does not apply.** The real
risk here is **contract design between brand-new layers**, not breaking existing
callers. We replace blast-radius with a **Dependency / Contract table**
(section 4). The discipline still holds in reverse: once a contract layer
(`serialization`, `security`) is implemented and consumed, *changing it later*
becomes a true blast-radius event — so we freeze those contracts first.

### R1 blast-radius re-check (authenticated pairing)

Re-run before revising T3/T7/T8/T9. GitNexus `impact` on `PeerKeyStore.install`
and `PairingPacket` returned **"Target not found"** — the Sā index is **stale**
(it still reflects the greenfield plan-time snapshot: 0 processes, only stub
file-level defs; the merged T1/T2/T3 symbols are not indexed). Per CLAUDE.md we
fell back to direct code reading + ripgrep and **say so here**. Findings:

- `PairingPacket` (FROZEN wire model) and `BinaryCodec`'s pairing encode/decode
  (FROZEN) are consumed **only** within the `security` layer and serialization
  tests. **No other layer compiles against them yet.**
- `PeerKeyStore.install(packet)` has **no production callers** — only unit tests.
  The future production caller is the inbound pairing path in **T9 wiring**
  (not yet built).

**Consequence:** the authenticated-pairing seam is almost entirely *new wiring*,
not a destructive edit. `PeerKeyStore.install`'s signature can change freely
(no production caller breaks), and **the frozen `PairingPacket` wire format does
NOT need a new field** — the authenticated-identity signal is sourced from the
BLE bond state at the call site, not the wire (Decision D1, §11). The change is
HIGH-risk by *nature* (crypto/trust + platform pairing), not by blast radius.

## 2. Implementation Approach

The build is organised so that **the dependency order is the spine**. The two
contract layers — `serialization` (the binary wire format) and `security`
(keypair + sign/verify) — define interfaces that every other layer consumes.
They are built **first, in series**, then frozen. Only after the contracts are
stable do the independent consumer layers (`routing`, `channel`, `connection`,
`audio`) fan out in parallel. The Android platform layers (`ble` real GATT) and
the final wiring/foreground-service step come last.

Guiding principles:

- **Pure-Kotlin, JVM-unit-testable core.** Routing tables, TTL, route expiry,
  channel play/relay decision, serialization round-trips, and sign/verify are all
  framework-free and covered by `./gradlew :app:testDebugUnitTest` without a
  device. Android framework types (`BluetoothGatt`, `AudioRecord`/`AudioTrack`)
  are isolated behind interfaces so the bulk of the logic is testable off-device.
- **v1 is signing only — no payload encryption** (per GOAL Out-of-Scope). No
  encryption tasks are planned.
- **The audio codec is an open question.** We plan a `Codec` *interface* plus a
  pass-through/mock stub for unit tests. We do **not** pick a real codec — see
  Open Questions (section 11).
- **Contracts are additive-friendly.** Message formats reserve room for later
  evolution (replay-prevention fields, encryption) without structurally
  blocking it, per GUARDS "Async/Protocol Stability".

## 3. Phases / Waves

| Wave | Theme | Tasks | Parallel? | Gate |
|---|---|---|---|---|
| **W0** | Foundation contracts — shared message models + binary codec | T1 ✅, T2 ✅ | series (T2←T1) | **DONE** — wire format frozen + documented |
| **W1** | Security contract — keypair, sign/verify, **authenticated** peer-key store + `AuthenticatedPairingManager` | T3 (revised), **T11 (new)** | series (T11←T3) | crypto + auth-gated install frozen; **security-review** |
| **W2** | Consumer layers (contracts frozen) | T4 routing, T5 channel, T6 audio | parallel (≤3) | each unit-tested |
| **W3** | Connection + BLE platform | T7 connection (revised), T8 ble (revised) | series (T8←T7) | testable seams; bond-state surface exposed; ble instrumented optional |
| **W4** | Wiring / mesh node / foreground service + runtime permissions + data-model docs | T9 (revised), T10 | series (T10←T9) | assembleDebug installs on API 31+; **install gated on authenticated bond** |

W0 and W1 are deliberately **series and first** because they are the contracts
everyone consumes. W1 now contains **two** tasks: T3 (the crypto authority,
revised to install only on an authenticated identity + P-256 enforcement) and the
new **T11 `AuthenticatedPairingManager`** which owns the authenticated-pairing
state machine inside the `security` layer. T11 follows T3 in series (it consumes
the revised `PeerKeyStore.install` contract). W2 only starts once T2 (codec) and
the W1 security/auth contracts are merged. **Max parallel group size used = 3**
(Wave 2). Default cap is 4, so we are within it (see Execution Cap). No cap
increase is needed by R1 — T11 runs in series within W1, and revised T7/T8 now
run **in series** (T8←T7) because T8 must emit the bond-state contract that T7
exposes (see Decision D2).

## 4. Dependency / Contract Table (replaces blast-radius)

One row per layer. "Exposes contract" is what other layers compile against;
"Risk" reflects correctness + contract sensitivity, not destructive blast radius.

| Layer (`com.rajmaharjan.*`) | Depends on | Exposes contract | ACs | Risk |
|---|---|---|---|---|
| `serialization` | (none) + shared models | Binary codec: `encode/decode` for the 4 packet types; canonical byte form; typed `SerializationException` | AC-23..27 | **HIGH** — wire contract; every producer/consumer depends on byte layout; feeds security's signed bytes |
| `security` | `serialization` (canonical bytes) | `KeyManager` (EC keypair), `sign(bytes)`, `verify(sourceId, bytes, sig)`, **authenticated** peer-public-key store (`install` gated on an authenticated identity + **P-256 curve enforcement**), `AuthenticatedPairingManager` (auth-pairing state machine) | AC-15, AC-17..19, **AC-28..30** | **CRITICAL** — crypto + **trust establishment**; an install bug = peer impersonation (forged audio verifies as victim); drop-on-invalid; privacy-critical; **security-review (blocking)** |
| `routing` | shared models (+ RSSI input contract from `connection`) | Distance-vector `RoutingTable`, announcement build/apply, TTL decrement, route expiry, forward-fail discard, next-hop lookup | AC-5..10 | **HIGH** — state-machine correctness; no forwarding loops; protocol contract |
| `channel` | shared models | Subscription registry; `decide(packet) → Play/Relay/PlayAndRelay/Drop` | AC-11..14 | MEDIUM (privacy-critical) — private-channel relay-silent must be exact |
| `audio` | `serialization` (AudioPacket), `Codec` iface | `Codec` interface + stub; capture/playback seams behind interfaces; dropout handling | AC-20..22 | MEDIUM — real-time + permission risk; codec TBD |
| `connection` | `ble` callbacks (events) | Peer registry (connected/known), RSSI state, reconnect scheduling, disconnect detection, **bond-state contract** (`isBonded(deviceId)` / bonded-address↔peer-identity mapping) consumed by `security`/wiring for auth-gated install | AC-2..4, **AC-28/AC-29 (bond signal)** | **HIGH** — async lifecycle; reconnect dedupe/backoff; now also carries the **authenticated-identity signal** for key install |
| `ble` | (Android platform) + `connection` events out | GATT advertise/scan/connect lifecycle, RSSI callbacks, **BLE bonding (`createBond` / `BOND_BONDED` / `ACTION_BOND_STATE_CHANGED`) behind the transport seam**, emitting bond events into `connection` | AC-1..4, **AC-28/AC-29 (OS pairing)** | **HIGH** (platform) — stateful GATT, binder-thread callbacks; **OS-level secure pairing surface**; **security-review (blocking)** |
| wiring/service | all layers | Foreground service, runtime-permission gating, mesh-node assembly | AC-22 (service), platform | MEDIUM — integration; permission gating per GUARDS |

**CRITICAL-risk row: `security`** (key install = trust establishment after R1).
**HIGH-risk contract rows: `serialization`, `routing`, `connection` (now carries
the bond/identity signal), and the `ble` platform layer (now hosts OS pairing).**
These get the deepest review and (where noted) mandatory **security-review**.

## 5. Layer / Package Ownership Map

Each task owns one package directory under
`app/src/main/java/com/rajmaharjan/<layer>/` and its mirror test directory under
`app/src/test/java/com/rajmaharjan/<layer>/`. This natural package ownership is
what keeps parallel-group `affected_files` **disjoint**.

- `serialization` → models + codec (T1 shared models live here as the contract home; T2 codec)
- `security` → keypair, sign/verify, **authenticated** peer-key store (T3) +
  `AuthenticatedPairingManager` auth-pairing state machine (**T11**)
- `routing` → table, announcements, TTL, expiry (T4)
- `channel` → subscriptions + play/relay decision (T5)
- `audio` → Codec iface + stub, capture/playback seams (T6)
- `connection` → peer/RSSI registry + reconnect (T7)
- `ble` → GATT transport behind a seam (T8)
- wiring → `com.rajmaharjan` root: mesh node + foreground service (T9); manifest + permissions (T10)

Shared message models (the 4 packet data classes) live in
`com.rajmaharjan.serialization` as the contract's natural home (T1), so the codec
and all consumers import one canonical definition. This is an explicit ownership
decision: the wire-contract owner owns the wire models.

## 6. Branching & Commit Strategy

- **Working branch: `feature/ble-mesh-intercom`** — already created and currently
  checked out. Confirmed **NOT** a forbidden branch.
- **Forbidden commit/PR branches (hard stop):** `main`, `master`, `dev`,
  `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`,
  `release/*`, `hotfix/*`. Never commit the build on any of these.
- **Commit cadence: per wave.** Group commits by changed layer/package per
  `.claude/standards/languages/git.md`. Branch is non-ticketed (`feature/...`), so
  use plain Conventional Commits with the layer as scope, e.g.
  `feat(serialization): add binary codec for the four packet types`,
  `feat(security): sign and verify audio packets`. Docs/manifest under `agentic`
  or the dominant layer scope as appropriate.
- **Subject-only commits.** No body, no `Co-Authored-By`, no AI attribution, no
  emoji prefix; only a `BREAKING CHANGE:` footer if ever required. Subject ≤72
  chars, imperative.

## 7. Validation Strategy

- **Per-task default verify:**
  `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`.
  Every task must pass lint + JVM unit tests + debug assembly.
- **Instrumented tests** (`:app:connectedDebugAndroidTest`) are added **only** to
  tasks that genuinely need device coverage — the real-BLE GATT task (T8) and the
  real audio I/O seams (T6) — and are marked **optional / device-gated** per GOAL
  ("Instrumented BLE/audio tests are out of scope for v1 unless a harness is
  available"). They must not block the build when no device is present.
- **Success signal (from GOAL):** unit tests cover routing (TTL/expiry/
  forward-fail), channel (play/relay/group/private), serialization (round-trip +
  malformed), security (sign/verify/drop-invalid); lint clean; `assembleDebug`
  installs on an API 31+ target; all 7 packages have their primary types; wire
  format documented in `.claude/context/data-models/`.

## 8. Review Path

Per `USER_STORY.md` "Recommended Reviewer Path": preferred external harness is
**Codex**, then **Gemini CLI**, fallback to a `reviewer`-role sub-agent.

- `serialization` (T1, T2): Reviewer + Lead + **security-review** (wire contract feeds signed bytes)
- `security` (T3 revised, **T11 new**): Reviewer + Lead + Architect + **security-review (blocking — re-verify the original codex impersonation finding is closed)**
- `routing` (T4): Reviewer + Lead
- `channel` (T5): Reviewer + Lead (private-channel relay-silent is privacy-sensitive)
- `audio` (T6): Reviewer + Mid
- `connection` (T7 revised): Reviewer + Lead + **security-review** (now carries the bond/identity signal used to gate key install)
- `ble` (T8 revised): Reviewer + Lead + **security-review (blocking)** (OS pairing/bonding + lifecycle surface)
- wiring/service (T9 revised): Reviewer + Lead + **security-review** (the auth-gated install is wired here — verify install is never called without a bonded identity)
- manifest/permissions (T10): Reviewer + Lead (permission gating per GUARDS)

**security-review is mandatory for `security` (T3, T11), `ble` (T8),
`connection` (T7), wiring (T9), `routing`, and `serialization`.** After R1,
the pairing/bonding seam (T7/T8/T9/T11) and the crypto authority (T3) all carry
**blocking** security-review.

## 9. Rollout Ordering

1. **W0** `serialization` models + codec → freeze + document the byte layout.
2. **W1** `security` keypair + sign/verify over the canonical bytes → freeze.
3. **W2** `routing`, `channel`, `audio` in parallel against frozen contracts.
4. **W3** `connection`, then real `ble` GATT behind the connection seam.
5. **W4** mesh-node wiring + foreground service + runtime permission gating +
   data-model docs; final `assembleDebug` on API 31+.

Contracts ship before consumers; nothing irreversible is wired before
sign/verify and the codec are merged. This ordering also satisfies the GOAL gate
"an architect or lead has confirmed the layer-boundary contracts and
foreground-service design before build-execute begins" — those decisions are
captured in sections 4, 5, and 10.

## 10. Contract Notes — Wire Format Intent (high level)

Compact binary, **big-endian**, length-prefixed variable fields, fixed-width
scalars. Detailed byte layout is authored in T2 and documented in
`.claude/context/data-models/` per the GOAL success signal. High-level intent:

- **Common:** unsigned-aware handling; `deviceId`/`channelId`/`packetId` as
  fixed-width integers; variable byte fields (`payload`, `signature`,
  `publicKey`, `neighbours[]`) carry an explicit length prefix.
- **RoutingAnnouncement:** `senderId`, `sequenceNumber`, `neighbourCount`, then
  `neighbourCount` × {`neighbourId`, `cost`}.
- **AudioPacket:** `sourceId`, `destinationId`, `channelId`, `ttl`, then
  length-prefixed `payload`, then length-prefixed `signature`. The **canonical
  bytes signed** are the packet **excluding the signature field and the mutable
  `ttl`** (TTL is decremented by relays per AC-8, so it must not be inside the
  signed region — otherwise every hop would invalidate the signature, conflicting
  with AC-19 "relays pass signature unmodified"). This decision is binding and
  must be encoded in T2/T3.
- **AckPacket:** `senderId`, `packetId`, `status` (enum byte).
- **PairingPacket:** `deviceId`, length-prefixed `publicKey`. **(FROZEN — R1 does
  NOT add a field; see Decision D1.)** The key carried here is **untrusted on its
  own** after R1: it is only installed once the sender's `deviceId` has been bound
  to an **authenticated BLE bond** (out-of-band of the wire). The `PairingPacket`
  is the key-*transport*; trust comes from the OS bond, not from the packet.
- **Malformed input:** truncated/over-long length prefixes throw a typed
  `SerializationException`; never crash (AC-27).
- **Forward-compatibility:** layout leaves room to add a nonce/timestamp later for
  replay protection without removing/reordering existing fields (GUARDS additive
  evolution).

## 11. Tradeoffs & Rejected Alternatives

- **Distance-vector vs flooding (chosen: distance-vector).** Flooding does not
  scale to ~20 nodes and saturates BLE bandwidth/battery. Distance-vector keeps
  control traffic compact (`plan.md §Networking`). Rejected: flooding.
- **Binary vs JSON wire format (chosen: binary).** BLE bandwidth is scarce; JSON
  is too heavy and field-fragile. Binary fixed-width + length-prefixed is compact
  and deterministic. Rejected: JSON.
- **Sign-only vs encrypt-now (chosen: sign-only for v1).** Signing proves origin +
  integrity and is sufficient per GOAL; encryption adds key-exchange complexity
  with no v1 requirement. Layout reserves room to add encryption later. Rejected:
  payload encryption in v1.
- **TTL inside vs outside the signed region (chosen: outside).** TTL mutates per
  hop; including it would break relay signature pass-through (AC-19). Rejected:
  signing TTL.
- **Concrete codec now vs `Codec` interface + stub (chosen: interface + stub).**
  Codec/bitrate are open; locking one in risks a breaking contract change.
  Rejected: picking a real codec in v1.
- **Shared models in a separate `model` package vs in `serialization` (chosen: in
  `serialization`).** The wire-contract owner owns the wire models; avoids a new
  cross-cutting package whose ownership is ambiguous. Rejected: standalone models
  package.
- **Cross-session key persistence (deferred).** In-memory keys only for v1 per
  GOAL; re-pairing on restart is an accepted limitation.
- **(R1) Authenticated pairing via BLE bonding vs OOB fingerprint (chosen: BLE
  bonding).** See Decision D1 in §13.
- **(R1) Bond signal origin: `ble` emits → `connection` owns → `security`/wiring
  consume (chosen).** See Decision D2 in §13.
- **(R1) Wire field for fingerprint/nonce (REJECTED).** Adding a field to the
  FROZEN `PairingPacket` was rejected — the authenticated-identity signal is the
  OS bond state, sourced at the call site, so no wire change is needed (D1).

## 12. Execution Cap

- **Default parallel cap: 4.** The maximum parallel group used in this plan is
  **3** (Wave 2: `routing` + `channel` + `audio`), so the plan stays within the
  default cap and needs no cap increase.
- All tasks within any parallel group own **disjoint** `affected_files` (distinct
  package directories + their mirror test directories), so no two parallel tasks
  touch the same file.
- If the user wishes to compress the schedule, Wave 2 could absorb `connection`
  (T7) for a group of 4 — still within cap — but `ble` (T8) should remain after
  `connection` because it feeds connection events. The user **may raise the cap**
  if they want W2+W3 consumer layers to run as a single wave of 5; this plan does
  not assume that and keeps groups ≤ 3.
- **(R1) No cap change required.** T11 runs in series within W1 (T11←T3); revised
  T7/T8 now run **in series** (T8←T7, was parallel) so the bond contract is
  defined by T7 before `ble` (T8) emits it. Max parallel group remains **3** (W2).

## 13. R1 — Authenticated-Pairing Design Decisions & New ACs

### Decision D1 — Authentication mechanism: **Android BLE bonding** (chosen)

The user requires that key installation be gated by an authenticated channel:
either OS-level BLE bonding (numeric comparison / passkey) **or** an out-of-band
public-key fingerprint confirmation. **Chosen: Android BLE bonding.** Rationale:

- **v1 has no UX layer** (GOAL Out-of-Scope: "No user-facing UI"). An OOB
  fingerprint-confirmation flow *requires* a UI surface (show + compare two
  fingerprints, get a human "yes"). BLE bonding's numeric-comparison/passkey UX is
  **provided by the Android OS**, so it works in a UI-less library/service build —
  the only thing v1 owns is reading the resulting `BOND_BONDED` state.
- **OS-provided MITM resistance.** BLE Secure Connections (LE Secure Connections,
  numeric comparison) gives authenticated pairing at the link layer for free; we
  do not re-implement a key-confirmation protocol in app code (smaller crypto
  surface, fewer footguns — aligns with GUARDS "do not introduce new secret /
  trust conventions casually").
- **Binds identity to an OS-authenticated address.** After bonding, the peer's
  Bluetooth address is an OS-authenticated identity. `connection` maps that bonded
  address ↔ the peer's mesh `deviceId`; `security` installs the `PairingPacket`
  key **only** for a `deviceId` whose bond is `BOND_BONDED`. An attacker cannot
  forge a victim's bond, so it cannot install a key under the victim's deviceId.

**The install gate (precise rule, binding on T3/T9/T11):** `PeerKeyStore.install`
takes the public key **plus an `authenticated: Boolean` (or an `AuthenticatedPeer`
token) proving the deviceId is bonded**. If not authenticated → **reject, do not
install, do not overwrite** (returns false). Re-pair / key rotation for an
already-known deviceId likewise requires a *current* authenticated bond
(AC-29) — a bare `PairingPacket` can never overwrite an installed identity key.

**Trade-off accepted:** BLE bonding binds trust to the *Bluetooth address*, not
directly to the mesh `deviceId`; the `connection` layer owns the
bonded-address↔deviceId mapping and must establish it from an authenticated
exchange on the bonded link (T7). Documented as the v1 trust anchor; tightening
to per-key OOB fingerprinting is future work (see USER_STORY out-of-scope).

### Decision D2 — Bond-signal data flow: `ble` → `connection` → `security`/wiring

The OS bond lifecycle (`createBond`, `ACTION_BOND_STATE_CHANGED`, `BOND_BONDED`)
is an Android-platform concern → it lives in **`ble` (T8)** behind the transport
seam. `ble` **emits** bond events into the existing `connection` event contract
(T7's `ConnectionEvents`), keeping `connection` and `security` platform-free.
**`connection` (T7)** owns the authoritative `isBonded(deviceId)` /
bonded-address↔deviceId state. **Wiring (T9)** passes that authenticated signal
into `PeerKeyStore.install` (via T11's `AuthenticatedPairingManager`), so the
inbound pairing path is: `ble bond → connection marks bonded → pairing packet
arrives → manager checks bonded(deviceId) → install` (else drop). This keeps
layer ownership intact (GUARDS Cross-cutting Contracts: the bond signal has one
explicit owner — `connection` — not an accidental cross-layer owner) and means
T8 must run **after** T7 (T7 defines the contract T8 emits).

### Decision D3 — P-256 curve enforcement (codex finding #2, Medium)

`PeerKeyStore` (T3) must, after decoding a peer key, require an `ECPublicKey`
whose curve is **secp256r1 / NIST P-256** (compare the decoded `ECParameterSpec`
against the named-curve params, e.g. via `AlgorithmParameters("EC")` for
`secp256r1`). Any other curve → reject (return false, install nothing). Negative
test required: a well-formed non-P-256 EC key (e.g. secp384r1) → `install` false
and no key stored. This closes the "accepts any EC curve" gap independent of the
authentication work.

### New Acceptance Criteria (added to USER_STORY)

- **AC-28 — Auth-gated install:** A received `PairingPacket` installs the carried
  public key **only** when its `deviceId` is bound to an authenticated BLE bond
  (`BOND_BONDED`). An unauthenticated `PairingPacket` installs nothing and returns
  failure (closes the codex impersonation finding). Unit-testable at the security
  layer via an injected authentication signal.
- **AC-29 — Re-pair/overwrite requires re-authentication:** Overwriting or
  rotating an already-installed identity key for a known `deviceId` requires a
  *current* authenticated bond; a bare unauthenticated `PairingPacket` can never
  overwrite an installed key.
- **AC-30 — Non-P-256 rejected:** A peer public key on any curve other than
  secp256r1/P-256 is rejected by `PeerKeyStore` (install returns false, nothing
  stored), even when otherwise well-formed.

These supersede the old AC-16 ("store public key keyed by deviceId" with no auth
step), which encoded the threat-model gap. AC-16's *key-transport* intent
(exchange a `PairingPacket` carrying deviceId+publicKey) survives; its
*install-on-receipt* semantics are replaced by AC-28/AC-29. AC-15, AC-17, AC-18,
AC-19 are unchanged.
