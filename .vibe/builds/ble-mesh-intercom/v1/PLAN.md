# PLAN — ble-mesh-intercom v1

> Architect plan for the foundational, all-seven-layer build of the Sā BLE mesh
> audio intercom. Pairs with `USER_STORY.md` (AC-1..AC-30), `GOAL.md`, and the
> repo design doc `plan.md`. Implementers must also follow `AGENTS.md`,
> `.vibe/GUARDS.md`, and `.claude/standards/{languages/kotlin.md,frameworks/android.md,languages/git.md}`.

> **REVISION R3 (2026-06-19) — production runtime assembly + GATT data plane.** The
> build-level review (codex + internal opus; RECAP "Build-Level Review") found the
> **security objective fully met** but the **production runtime is not assembled**: the
> shipped artifact starts an empty foreground service that forms no mesh. The USER has
> decided **v1 must be a device-runnable intercom**, not just a verified foundation. R3
> promotes the deferred runtime to BLOCKING in-scope work and folds in the regardless-of-
> scope defects. **In scope now:** (1) **Production runtime assembly** — the service builds
> the real object graph (local identity: `KeyManager` keypair → `DeviceId := H(own
> publicKey)`; `MeshNode` + `AndroidBleTransport` + `PeerRegistry` + `ReconnectScheduler` +
> `AuthenticatedPairingManager` + `DeviceIdAuthenticator` + audio pipeline), injects REAL
> observability sinks (not no-op), consults `PermissionGate` before BLE/mic, launches the
> capture→send / routing / reconnect pumps on `meshScope`, and tears down cleanly. (2) **GATT
> characteristic data plane** — a GATT server exposing one mesh-frame characteristic
> (write + notify) and a client write/notify so serialized frames cross BLE, wired to
> `MeshNode.onInbound` and `MeshNode.PacketLink`. (3) **Inbound `RoutingAnnouncement` /
> `AckPacket` dispatch** — `MeshNode.onInbound` applies announcements via
> `RoutingEngine.applyAnnouncement` (AC-5/AC-6) and emits periodic announcements; v1 Ack
> handling decided (drop, see Decision D10). (4) **`MainActivity`** requests runtime
> permissions and starts the foreground service. **Folded-in defects:** (5) HIGH — AC-31
> defence-in-depth at the security authority (new T16, no FROZEN edit); (6) MEDIUM — DeviceId
> doc/impl wording made consistent ("first 8 bytes, big-endian"); (7) MEDIUM —
> `PermissionGate` adds `ACCESS_FINE_LOCATION` for API<31 BLE scan. **GATT data plane is
> framed at the transport layer — NO FROZEN `Messages.kt`/`BinaryCodec` change** (see §15
> D8). Frozen (DONE, unchanged): **T1..T8, T11, T12** (T8 device-gated transport stays as
> delivered; the GATT *data plane* is net-new, not a T8 edit). Revised → pending: **T9**
> (runtime assembly + announcement/ack dispatch + GATT data-plane wiring), **T10**
> (`PermissionGate` API<31 + `MainActivity`). New: **T13** (GATT data-plane transport), **T14**
> (production runtime assembly inside the service — depends on T13), **T15** (`MainActivity`
> perms + start service), **T16** (AC-31 defence-in-depth security task). New ACs
> **AC-34..AC-39**. See §15 and RECAP "Replan R3".

> **REVISION R2 (2026-06-19) — authenticated DeviceId↔identity binding.** A second
> security review (internal + codex, both BLOCKING) of the delivered T8 trust anchor
> found the R1 fix is defeated **one layer below the bond**: the BLE bond
> authenticates the peer's MAC address, but the mesh `DeviceId` is taken from an
> **advertised, in-the-clear** payload (`DeviceAddressResolver` maps MAC→DeviceId
> from a scanned peer's *claimed* id). An attacker can bond genuinely on its **own**
> MAC while advertising a **victim's `DeviceId`** → `connection.isBonded(victimId)`
> becomes true → `AuthenticatedPairingManager` installs the attacker's key under the
> victim's identity. Two further findings: (2) `BleBondManager.onBonded` /
> `onBondRemoved` are **public** and emit `Bonded` on address-resolution alone (no
> bond-state proof) — a caller can mint a bond fact without a real `BOND_BONDED`; and
> (3) there is **no concrete `AndroidBleTransport`** — the `ble` layer is interface +
> emitter + bond-state logic only; nothing calls `createBond()`, registers an
> `ACTION_BOND_STATE_CHANGED` receiver, or enforces LE Secure Connections, so
> AC-28/AC-29 cannot be claimed closed on-device.
>
> **USER DECISION:** add an **authenticated DeviceId↔bonded-identity binding** — the
> `DeviceId` trusted by the security gate must be cryptographically tied to the
> bonded LE identity, not an advertised claim. Plus deliver a concrete, device-gated
> `AndroidBleTransport` and make `onBonded`/`onBondRemoved` private. **Chosen binding:
> `DeviceId := H(publicKey)`** (truncated SHA-256 of the peer's P-256 SubjectPublicKeyInfo),
> enforced at **install time** in `security`. This makes the advertised `DeviceId`
> **self-authenticating** and the `PairingPacket` internally consistent — an attacker
> cannot produce a `publicKey` that hashes to a victim's `DeviceId` (preimage
> resistance), so it can never install a key under the victim's id regardless of which
> MAC bonded or what id was advertised. **No FROZEN contract changes** — this is a pure
> validation rule (`deviceId == H(publicKey)`) over the existing `PairingPacket`
> fields; `Messages.kt`/`BinaryCodec` are untouched. Frozen: **T1, T2, T3, T4, T5,
> T6, T7, T11** (all DONE). Revised: **T8** (concrete AndroidBleTransport +
> onBonded-private + emit-only-on-real-BOND_BONDED + LE-SC), **T9** (wire the
> identity-binding path). New: **T12** (`DeviceIdAuthenticator` —
> `deviceId == H(publicKey)` derivation + enforcement, threaded into the install
> gate; security-layer, JVM-testable). New ACs **AC-31..AC-33**. See §14 and RECAP
> "Replan R2".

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
| **W3** | Connection + BLE platform | T7 ✅, T8 (R2-revised) | series (T8←T7) | concrete `AndroidBleTransport` device-gated; bond emitted only on real `BOND_BONDED`; LE-SC enforced; onBonded private |
| **W2.5** | **Identity binding (R2)** — `DeviceId := H(publicKey)` derivation + enforcement | **T12 (new)** | series (after T3) | `deviceId == H(publicKey)` enforced at install; JVM-tested; **blocking security-review** |
| **W4** | Wiring / mesh node / foreground service + runtime permissions + data-model docs | T9 (R3-revised), T10 (R3-revised) | series (T10←T9) | assembleDebug installs on API 31+; **install gated on authenticated bond AND `deviceId == H(publicKey)`** |
| **W5** | **GATT data plane (R3)** — characteristic server/client carrying serialized mesh frames behind the transport seam | **T13 (new)** | series (after T8) | frames cross BLE write/notify; framing at transport layer; **no FROZEN contract change**; **blocking security-review**; device-gated |
| **W2.6** | **AC-31 defence-in-depth (R3)** — id-binding composed at the security authority boundary | **T16 (new)** | series (after T11/T12) | a direct manager/store caller cannot install an id-mismatched key; **blocking security-review**; JVM-tested |
| **W6** | **Production runtime assembly + app entry (R3)** — service builds the real graph + pumps; activity requests perms + starts service | **T14 (new)** → **T15 (new)** | series (T14←T9,T13,T16; T15←T14) | `MeshForegroundService.startMesh/stopMesh` assemble + run the real mesh; perms consulted; clean teardown; app reachable |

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
| `security` | `serialization` (canonical bytes) | `KeyManager` (EC keypair), `sign(bytes)`, `verify(sourceId, bytes, sig)`, **authenticated** peer-public-key store (`install` gated on an authenticated identity + **P-256 curve enforcement** + **`deviceId == H(publicKey)` self-authenticating-identity check, R2**), `AuthenticatedPairingManager` (auth-pairing state machine), **`DeviceIdAuthenticator` (R2 — derives `H(publicKey)`, enforces deviceId binding)** | AC-15, AC-17..19, **AC-28..33** | **CRITICAL** — crypto + **trust establishment + identity binding**; an install bug = peer impersonation; **an unbound DeviceId = impersonation via advertised id (R2 finding)**; drop-on-invalid; privacy-critical; **security-review (blocking)** |
| `routing` | shared models (+ RSSI input contract from `connection`) | Distance-vector `RoutingTable`, announcement build/apply, TTL decrement, route expiry, forward-fail discard, next-hop lookup | AC-5..10 | **HIGH** — state-machine correctness; no forwarding loops; protocol contract |
| `channel` | shared models | Subscription registry; `decide(packet) → Play/Relay/PlayAndRelay/Drop` | AC-11..14 | MEDIUM (privacy-critical) — private-channel relay-silent must be exact |
| `audio` | `serialization` (AudioPacket), `Codec` iface | `Codec` interface + stub; capture/playback seams behind interfaces; dropout handling | AC-20..22 | MEDIUM — real-time + permission risk; codec TBD |
| `connection` | `ble` callbacks (events) | Peer registry (connected/known), RSSI state, reconnect scheduling, disconnect detection, **bond-state contract** (`isBonded(deviceId)` / bonded-address↔peer-identity mapping) consumed by `security`/wiring for auth-gated install | AC-2..4, **AC-28/AC-29 (bond signal)** | **HIGH** — async lifecycle; reconnect dedupe/backoff; now also carries the **authenticated-identity signal** for key install |
| `ble` | (Android platform) + `connection` events out | GATT advertise/scan/connect lifecycle, RSSI callbacks, **a concrete `AndroidBleTransport` (R2) that actually calls `createBond`, registers an `ACTION_BOND_STATE_CHANGED` receiver, and enforces LE Secure Connections** behind the transport seam; emits bond events into `connection` **only on a real `BOND_BONDED`** (R2 — `onBonded`/`onBondRemoved` now private, reachable only via `onBondStateChanged(current = BONDED)`) | AC-1..4, **AC-28/AC-29 (OS pairing), AC-32 (bond only on real BOND_BONDED), AC-33 (LE Secure Connections)** | **HIGH** (platform) — stateful GATT, binder-thread callbacks; **OS-level secure pairing surface**; **security-review (blocking)** |
| `ble` **data plane (R3)** | `ble` transport seam + `serialization` (frame bytes) | **GATT mesh-frame characteristic** (write + notify) — a GATT *server* exposing the characteristic and a *client* write/notify so serialized frames cross BLE; bridged to `MeshNode.onInbound` (inbound notify/write) and `MeshNode.PacketLink.send` (outbound write). Behind the transport seam so `MeshNode` stays JVM-testable. | AC-35 (frame exchange), AC-1 (real connect) | **HIGH** (platform) — stateful GATT server/client, binder-thread callbacks, MTU/fragmentation; carries every mesh frame; **security-review (blocking)** — must not bypass the signature/channel/install gates in `MeshNode` |
| wiring/service **(R3)** | all layers + GATT data plane | Foreground service that **assembles the real object graph** (local identity `KeyManager`→`DeviceId:=H(own pub)`, MeshNode + AndroidBleTransport + PeerRegistry + ReconnectScheduler + AuthenticatedPairingManager + DeviceIdAuthenticator + audio seams), injects **real** observability sinks, consults `PermissionGate` before BLE/mic, runs the capture/route/reconnect pumps on `meshScope`, tears down cleanly; `MainActivity` requests perms + starts the service | AC-22, **AC-34, AC-36, AC-37**, platform | **HIGH** _(raised from MEDIUM in R3)_ — this is where a wiring mistake re-opens the impersonation hole or leaks a pump past teardown; permission gating per GUARDS; observability per GUARDS (no no-op sinks in production) |

**CRITICAL-risk row: `security`** (key install = trust establishment after R1; after
R2 it also owns the **`deviceId == H(publicKey)` identity binding** — the
last line of defence against an advertised-DeviceId impersonation that the bond alone
does not stop).
**HIGH-risk contract rows: `serialization`, `routing`, `connection` (carries the
bond/identity signal), and the `ble` platform layer (now hosts a *concrete*
`AndroidBleTransport` driving real OS pairing — R2).**
These get the deepest review and (where noted) mandatory **security-review**.

> **R2 CRITICAL escalation.** The R1 bond gate is *necessary but not sufficient*: it
> authenticates the **MAC**, not the mesh **DeviceId**. Without the R2
> `deviceId == H(publicKey)` binding (enforced in `security`/T12) an attacker who bonds
> on its own MAC while advertising a victim's DeviceId installs a key under the victim's
> identity. The identity binding is therefore a **CRITICAL** trust surface in its own
> right, distinct from the bond.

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
- `ble` (T8 revised R2): Reviewer + Lead + **security-review (blocking)** (OS pairing/bonding + lifecycle surface; concrete `AndroidBleTransport` device-gated; onBonded-private; LE-SC enforcement; bond emitted only on real `BOND_BONDED`)
- `security` (T12 new R2): Reviewer + Lead + Architect + **security-review (blocking — confirm `deviceId == H(publicKey)` closes the advertised-DeviceId impersonation; a mismatch installs nothing)**
- wiring/service (T9 revised R2): Reviewer + Lead + **security-review** (the auth-gated install is wired here — verify install is never called without a bonded identity **AND** the identity-binding check is in the inbound `PairingPacket` path)
- manifest/permissions (T10): Reviewer + Lead (permission gating per GUARDS)

**security-review is mandatory for `security` (T3, T11, **T12**), `ble` (T8),
`connection` (T7), wiring (T9), `routing`, and `serialization`.** After R1,
the pairing/bonding seam (T7/T8/T9/T11) and the crypto authority (T3) all carry
**blocking** security-review. **After R2, the identity-binding task (T12), the
concrete `AndroidBleTransport` (T8), and the wiring that threads the binding (T9) all
carry blocking security-review** — the reviewer MUST confirm the advertised-DeviceId
impersonation vector is closed (no `publicKey` whose `H(publicKey)` ≠ the announced
`deviceId` can install).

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
- **(R2) No cap change required.** T12 (identity binding) is a single new task that
  runs **in series** (depends on the frozen T3/T11 contract); revised T8 and T9 stay
  in series within their existing waves. Max parallel group remains **3** (W2). T12's
  `affected_files` (new `security` files) are disjoint from the frozen DONE tasks, so
  it never collides. **No parallel-cap flag.**
- **(R3) No cap change required.** All four R3 net-new tasks run **in series** with
  respect to their dependencies and each other on the critical path: T16 (security
  defence-in-depth) after FROZEN T11/T12; T13 (GATT data plane) after FROZEN T8; then
  revised T9 (consumes T13's seam + T16's composed gate) → T14 (service assembly,
  depends on T9+T13+T16) → revised T10 / T15 (`MainActivity`+perms). T16 and T13 have
  **disjoint** `affected_files` (`security/*` vs `ble/*`) and no dependency on each
  other, so they *could* run as a parallel group of **2** — still well within the cap
  of 4 (max parallel group stays **3**, W2). **No parallel-cap flag, no cap increase
  request.** Note: T9 and T14 both touch the `com.rajmaharjan` root package but are
  **disjoint files** (T9 owns `MeshNode.kt`/`MeshNodeTest.kt`; T14 owns
  `MeshForegroundService.kt` + new `MeshAssembly`/`GattDataPlaneLink` wiring files +
  service test) and run in series regardless.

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

## 14. R2 — Authenticated DeviceId↔Identity Binding: Design Decisions & New ACs

### The finding R2 closes (why R1 alone is insufficient)

R1 gated key install on a `BOND_BONDED` bond. But a BLE bond authenticates the peer's
**Bluetooth MAC address**, while the mesh `DeviceId` is sourced from an **advertised,
in-the-clear** value: in the delivered T8 seam, `DeviceAddressResolver.resolve(address)`
maps a MAC → `DeviceId` from "a scanned peer advertises its id, paired to its address"
(its own KDoc). So the bond signal `isBonded(deviceId)` is only as trustworthy as the
advertised id, and the advertised id is attacker-controlled. **Attack chain (verified by
code reading):** attacker bonds genuinely on its **own** MAC while advertising a
**victim's** `DeviceId` → resolver binds attackerMAC→victimId → `BleBondManager.onBonded`
emits `Bonded(victimId)` → `PeerRegistry.isBonded(victimId)` = true →
`AuthenticatedPairingManager` installs `PairingPacket{deviceId=victim, publicKey=attackerKey}`
under the victim's identity → attacker forges audio that verifies as the victim. **The R1
authenticated-pairing fix is defeated one layer below the bond.**

### Decision D4 — Identity binding mechanism: **`DeviceId := H(publicKey)`** (chosen)

The `DeviceId` trusted by the security gate must be cryptographically tied to the key it
authorizes, not to an advertised claim. Options weighed:

- **(a) `DeviceId = truncate(SHA-256(publicKey))` (CHOSEN).** Derive the mesh id
  deterministically from the peer's P-256 SubjectPublicKeyInfo DER (the same
  `publicKey` already carried in `PairingPacket` and generated by `KeyManager`). Take the
  **first 8 bytes of `SHA-256(publicKeyEncoded)`, big-endian** (the low-64-bits-of-the-digest
  convention pinned by `DeviceIdAuthenticator`) as the `DeviceId` (`Long`, the FROZEN
  typealias — no width change). At install, enforce `packet.deviceId == H(packet.publicKey)`.
  A peer cannot claim a `DeviceId` it does not hold the matching key for (second-preimage
  resistance: finding a different `publicKey` that hashes to a target 64-bit id is
  infeasible to forge against a *specific* victim, and the attacker would also need that
  key to sign — defeating the impersonation). The advertised id becomes
  **self-authenticating** and the `PairingPacket` **internally consistent**
  (deviceId ⇔ publicKey). **Closes the hole without a device, purely in software,
  JVM-testable.**
- **(b) Confirm the claimed `DeviceId` over the bonded encrypted link** (exchange +
  challenge-response after `BOND_BONDED`). Rejected for v1: needs an on-device encrypted
  GATT exchange protocol (more crypto surface, not JVM-testable without a device,
  larger footgun area — conflicts with GUARDS "do not introduce new trust conventions
  casually"). (a) subsumes its goal with no protocol.
- **(c) Bind to the BLE LE identity / IRK.** Rejected: the IRK is not exposed to apps in
  a usable, portable way; ties the mesh identity to a platform-private value; not
  JVM-testable. (a) is independent of the link layer entirely.

**(a) is chosen.** It is the soundest: it removes the *advertised-id* trust assumption
rather than patching the resolver, it requires no device and no wire change, and it
composes with the R1 bond gate (bond still proves a live, OS-authenticated link; the
hash binding proves the id belongs to the key). Defence in depth: **install requires
both** `isBonded(deviceId) == true` **and** `deviceId == H(publicKey)`.

> **64-bit truncation trade-off (documented).** `DeviceId` is a 64-bit `Long` (FROZEN).
> A 64-bit identity space gives ~2⁶⁴ second-preimage resistance against forging a key for
> a *chosen* victim id — infeasible. A *birthday* collision between two honest peers is
> ~2³², acceptably remote for a ≤~20-node rider mesh and, critically, **not an
> impersonation vector** (a collision still requires the attacker to hold a key hashing to
> the id, which it cannot choose). Widening the id or adding a separate fingerprint field
> is future work and would be a FROZEN-contract change (flagged, not taken).

### Decision D5 — Enforcement location: `security` (T12), NOT a wire field

The check `deviceId == H(publicKey)` is enforced **at install time in the `security`
layer** via a new `DeviceIdAuthenticator` (T12), threaded into the existing install gate
alongside the bond callback. **No change to the FROZEN `PairingPacket` / `Messages.kt` /
`BinaryCodec`** — both fields the rule needs (`deviceId`, `publicKey`) already exist on
the wire; the rule is pure validation over them. This honours the R2 hard rule (no silent
frozen-contract change) and the GUARDS "prefer additive; enforce at the correct local
boundary — the `security` layer is the crypto authority." T3 and T11 are DONE/FROZEN;
rather than reopen them, T12 adds the enforcement as a new component that the install path
consults (PLAN R2 hard rule). T12 may be composed into the gate either as an additional
predicate in `AuthenticatedPairingManager`'s install callback **without editing the frozen
files** (T12 owns new files; T9 wiring composes them) — see TASKS T12/T9 for the exact
seam.

### Decision D6 — `ble` hardening (findings #1 + #2)

- **Concrete `AndroidBleTransport` (T8, was undelivered).** Implement the real
  `BleTransport` that calls `BluetoothDevice.createBond()`, registers/tears down an
  `ACTION_BOND_STATE_CHANGED` `BroadcastReceiver`, forwards OS bond-state transitions into
  `BleBondManager.onBondStateChanged`, and requests **LE Secure Connections** (reject /
  do not emit `Bonded` for a legacy/unauthenticated pairing). Compiled and **device-gated**
  (instrumented, non-blocking when no device) — the JVM seam is unchanged so unit tests
  still drive bond state directly.
- **`onBonded` / `onBondRemoved` made private (finding #2).** They currently emit on
  address-resolution alone. Make them `private` so the **only** path to a `Bonded` fact is
  `onBondStateChanged(current = BONDED)` — a bond fact can never be minted without a real
  `BOND_BONDED` transition. (`onBondStateChanged` stays the single public entry point for
  the receiver and for JVM tests.)

### New Acceptance Criteria (added to USER_STORY)

- **AC-31 — DeviceId authenticated to identity:** A received `PairingPacket` installs only
  when `deviceId == H(publicKey)` (first 8 bytes of `SHA-256`, big-endian, of the P-256
  SubjectPublicKeyInfo). A `PairingPacket` whose `deviceId` does not equal `H(publicKey)`
  installs nothing and is rejected — even when bonded. Closes the advertised-DeviceId
  impersonation vector. JVM-testable in `security`.
- **AC-32 — Bond only on real `BOND_BONDED`:** `BleBondManager` emits `ConnectionEvent.Bonded`
  **only** via `onBondStateChanged(current = BONDED)`; `onBonded`/`onBondRemoved` are
  private. No caller can mint a bond fact on address-resolution alone.
- **AC-33 — LE Secure Connections required:** The concrete `AndroidBleTransport` drives
  bonding with LE Secure Connections; a legacy / unauthenticated pairing does not produce a
  `Bonded` event (device-gated assertion; the seam keeps it unit-checkable where the policy
  is expressed in pure Kotlin).

These build on (do not supersede) AC-28..AC-30. The install gate is now: **bonded
(AC-28/29) AND P-256 (AC-30) AND `deviceId == H(publicKey)` (AC-31)** — all three
required; any one failing installs nothing.

## 15. R3 — Production Runtime Assembly + GATT Data Plane: Design Decisions & New ACs

### The finding R3 closes (why the foundation is not yet a runnable intercom)

The build-level review confirmed the **trust chain is closed** but found the **production
runtime is never constructed**: `MeshForegroundService.startMesh()`/`stopMesh()` are empty
stubs; `MeshNode`/`AndroidBleTransport` have **zero production call sites** (built only in
tests); `MeshNode.onInbound` drops `RoutingAnnouncement`/`AckPacket` at `else -> Unit`
(AC-5/AC-6 never fire through the real path); `MeshNode.PacketLink` is a **send-only seam
with no GATT data plane** behind it (frames cannot cross BLE); and `MainActivity` neither
requests permissions nor starts the service. The shipped APK starts an empty foreground
notification and forms no mesh. The USER decided **v1 must be device-runnable**, so these
become BLOCKING in-scope work. Instrumented / device-gated tests remain the verification
boundary for real BLE and audio I/O (per GOAL); the JVM-testable composition stays
JVM-tested.

### Decision D7 — GATT data plane: one mesh-frame characteristic (write + notify)

**Where the data plane lives.** The FROZEN `BleTransport` carries only connection
lifecycle + bonding; it has **no data-frame path**, and `MeshNode.PacketLink` is the
explicit send seam already named for this. R3 adds the GATT data plane as a **net-new
component (T13)** behind that seam — **not** an edit to the delivered/FROZEN T8 transport
(T8 stays as shipped). MeshNode stays platform-free and JVM-testable; the real GATT
server/client is device-gated like the rest of T8.

**The characteristic.** Reuse the existing advertised **`SERVICE_UUID`
(`0000fe2c-0000-1000-8000-00805f9b34fb`)** that `AndroidBleTransport` already advertises
(so discovery, connect, and the data service share one service identity), and add **one
mesh-frame characteristic** under a sibling characteristic UUID
(`0000fe2d-0000-1000-8000-00805f9b34fb`) with:
- **WRITE / WRITE_NO_RESPONSE** — a client sends a serialized frame to a directly-connected
  neighbour (the production `PacketLink.send(nextHop, frame)`).
- **NOTIFY** (+ the standard CCCD `00002902-...`) — a server pushes an inbound frame to a
  subscribed connected client. Inbound frames (server `onCharacteristicWriteRequest`, and
  client `onCharacteristicChanged` notifications) are handed to `MeshNode.onInbound(frame)`.

**Server + client both required.** Each node runs a **GATT server** (`BluetoothGattServer`,
opened in the service lifecycle) exposing the characteristic, AND acts as a **GATT client**
on the connections `AndroidBleTransport` already opens. A node writes to a neighbour's
characteristic (client role) and receives via its own server's write-requests /
its client notifications — a symmetric peer data path. The bridge object (T13) translates
between the byte-level GATT callbacks (binder threads, marshalled off-thread via the
existing `CallbackDispatcher`) and the two MeshNode seams: outbound `PacketLink.send` →
client `writeCharacteristic`; inbound bytes → `onInbound`.

**Verify/gate ordering preserved.** The data plane is **dumb bytes only** — it performs no
signature verify, no channel decision, no install. Every inbound frame goes straight to
`MeshNode.onInbound`, which already enforces verify-before-side-effect, the channel
decision, and the bonded+`H(publicKey)` install gate. Security-review (blocking) must
confirm the data plane never short-circuits those gates.

### Decision D8 — Framing / MTU: length-prefixed fragmentation at the transport, NOT the wire model

A serialized mesh frame (esp. an `AudioPacket` with payload + ECDSA signature, or a
`RoutingAnnouncement` with up to 64 neighbours) can exceed a single BLE ATT MTU (default
23 → 20 usable bytes; negotiated commonly 185–512). **v1 handles this with a transport-layer
fragmentation header that does NOT touch the FROZEN `Messages.kt`/`BinaryCodec`:**

- After connect, request a larger MTU (`requestMtu(517)`); use the negotiated payload size.
- If a serialized frame fits the negotiated MTU, send it in one GATT write/notification.
- If it does not, T13 splits it into chunks behind a **small transport framing header**
  (e.g. `[u16 totalLen][u16 offset][bytes…]` or a `[u8 fragIdx][u8 fragCount]` scheme) that
  lives **entirely inside the data-plane component** — the reassembler buffers per-sender
  until the full frame is reconstructed, then calls `onInbound` with the **exact original
  serialized bytes**. The wire models the codec produces are never modified, reordered, or
  re-prefixed; `BinaryCodec.encode`/`decode` see identical bytes on both ends.
- **Bounded reassembly (GUARDS DoS/Idempotency):** cap in-flight reassembly buffers
  (per-sender size + count limits) and drop a partial/oversize/garbled reassembly observably
  — never grow unboundedly, never block a binder thread.

**FROZEN-contract check: NONE touched.** The fragmentation header is a transport envelope
*around* the already-serialized frame, stripped before `onInbound`. **No `Messages.kt`,
`BinaryCodec`, or wire-model change.** This is FLAGGED as the one place a frozen change
*could* have been forced and explicitly was **not** — the framing is additive at the BLE
transport layer only.

### Decision D9 — Local node identity at service start

The node's own identity is created **once, at service start, in the assembly seam (T14)**:

```
val keyManager = KeyManager.generate()                                  // T3, session keypair
val selfId = DeviceIdAuthenticator().deviceIdFor(keyManager.publicKeyEncoded)  // T12 derivation
```

`selfId` (the `DeviceId := H(own publicKey)`) is then passed to **every** collaborator that
needs it: `MeshNode(selfId=…)`, `RoutingEngine(selfId=…)`, and
`AndroidBleTransport(selfDeviceId=selfId)` (which advertises it as service data so peers can
bind address→id). This guarantees the local node's advertised id is itself self-authenticating
under the same rule R2 enforces for peers — the node literally cannot advertise an id it does
not hold the key for. The keypair is in-memory only (AC-15; cross-session persistence remains
out of scope). The assembly seam is the single owner of identity creation; no other layer
mints an id.

### Decision D10 — v1 `AckPacket` handling: drop (no production behaviour)

`MeshNode.onInbound` currently routes `RoutingAnnouncement` and `AckPacket` to `else -> Unit`.
R3 decides:
- **`RoutingAnnouncement` → applied (AC-5/AC-6).** Inbound announcements call
  `RoutingEngine.applyAnnouncement(...)` so received routes install/update through the real
  packet path (today the engine works only in isolation). The service also drives **periodic
  announcement emission** (`RoutingEngine.buildAnnouncement(connectedPeers)` →
  `BinaryCodec.encode` → broadcast to connected neighbours via the data plane) on a
  `meshScope` pump, and an expiry/`pruneExpiredRoutes` + `removeRoutesVia` sweep on
  neighbour disconnect.
- **`AckPacket` → observably dropped in v1.** Acks are specified only for "critical control
  messages"; v1 has none (audio is loss-tolerant; routing uses periodic refresh, not acks).
  Rather than add an un-exercised ack path, v1 **drops inbound `AckPacket` via an observable
  drop event** (a new `DropReason.UNSUPPORTED_ACK` or similar) — never silently swallowed
  (GUARDS Observability). Emitting acks is **out of scope for v1** (documented in
  USER_STORY/GOAL). This keeps the dispatch exhaustive and honest without speculative code.

### Decision D11 — AC-31 defence-in-depth at the security authority (HIGH finding #5)

Today `deviceId == H(publicKey)` is enforced only in the `MeshNode` wiring pre-gate; a
future *direct* caller of `AuthenticatedPairingManager`/`PeerKeyStore` would re-open the
advertised-id vector. The FROZEN T3/T11 files must not be rewritten. R3 adds a **new security
task (T16)** that composes the binding **at the authority boundary** without editing the
frozen sources:

- T16 introduces an **`IdentityBoundPairingAuthority`** (new file in `security`) — a thin
  composition that wraps `AuthenticatedPairingManager` and a `DeviceIdAuthenticator`,
  exposing the *only* sanctioned entry point for an inbound `PairingPacket`: it runs
  `DeviceIdAuthenticator.matches(packet)` **first** (reject → `RejectedIdMismatch`), then
  delegates to `AuthenticatedPairingManager.handlePairing`. This is the same composition
  `MeshNode` does today, lifted into `security` so the crypto authority — not the wiring —
  owns the full gate. `MeshNode` (T9) is rewired to call this single authority instead of
  composing the two pieces itself.
- It does **not** edit `PeerKeyStore.kt`/`AuthenticatedPairingManager.kt` (FROZEN). It also
  adds a **guard comment** at the manager's entry documenting that callers MUST go through
  `IdentityBoundPairingAuthority` (the comment is additive doc, permissible on the frozen
  file only as a non-behavioural note; if even that is disallowed by the freeze, the comment
  lives in the new T16 file's KDoc referencing the manager). Defence-in-depth: a direct
  manager call still cannot install an id-mismatched key once callers are funnelled through
  the authority, and the latent coupling the review flagged is removed.

### Decision D12 — DeviceId wording consistency (MEDIUM finding #6)

The impl (`DeviceIdAuthenticator`) and its pinned test take the **first 8 bytes of
`SHA-256`, big-endian**; several docs say "low 64 bits". These are the **same value**, but
an independent implementer following "low 64 bits" could read it as the *trailing* 8 bytes.
R3 standardises the wording to **"first 8 bytes of SHA-256, big-endian"** across PLAN
(§14 D4, the 64-bit-truncation note, AC-31), USER_STORY (AC-31, threat-model note), GOAL
(in-scope), the wire-format doc (`.claude/context/data-models/wire-format.md`), and confirms
the `DeviceIdAuthenticator` KDoc already states it (it does — keep). The *value* is
unchanged; only the prose is disambiguated. (Folded into T16's scope as the doc fix
accompanying the security composition, plus the doc-only PLAN/USER_STORY/GOAL edits done in
this replan.)

### Decision D13 — `PermissionGate` API<31 location for BLE scan (MEDIUM finding #7)

`PermissionGate.BLE_PERMISSIONS` lists only the API-31+ runtime Bluetooth permissions, so on
a minSdk-26 device `hasBlePermissions()` can return `true` while a scan fails for want of
`ACCESS_FINE_LOCATION` (declared `maxSdkVersion=30` in the manifest). R3 revises **T10** so
the gate is **SDK-aware**: on `Build.VERSION.SDK_INT < 31` the required BLE set includes
`ACCESS_FINE_LOCATION` (and the legacy scan path), and on 31+ it uses the
`BLUETOOTH_SCAN/CONNECT/ADVERTISE` set as today. Because the gate is JVM-tested via an
injected SDK-int (or an injected required-permission list), the version branch stays
unit-testable off-device. Fail-closed semantics are preserved (one missing grant → `false`).

### New Acceptance Criteria (added to USER_STORY)

- **AC-34 — Service assembles + runs the mesh graph.** `MeshForegroundService.startMesh()`
  constructs the real object graph (local identity `KeyManager`→`DeviceId:=H(own publicKey)`;
  `MeshNode` + `AndroidBleTransport` + `PeerRegistry` + `ReconnectScheduler` +
  `AuthenticatedPairingManager`/identity-bound authority + `DeviceIdAuthenticator` + audio
  seams), injects **real** (non-no-op) observability sinks, consults `PermissionGate` before
  starting BLE/mic, launches the capture→send / routing / reconnect pumps on `meshScope`, and
  `stopMesh()`/`onDestroy` tear it all down (scope cancelled, transport stopped, GATT server
  closed) with no leak. Verified by a JVM test over an extracted **assembly seam** (the
  pure-Kotlin wiring/teardown logic) using fakes + a device-gated instrumented test for the
  real `Service` lifecycle.
- **AC-35 — GATT data plane exchanges frames.** A serialized mesh frame written to the mesh
  characteristic on one node is received by the peer and delivered to `MeshNode.onInbound`
  with **byte-identical** content (including correct reassembly of a frame larger than one
  MTU). The data plane performs no verify/channel/install itself — it only carries bytes.
  Device-gated for real GATT; the framing/fragmentation reassembly logic is JVM-unit-tested
  off-device.
- **AC-36 — Received announcements update routes end-to-end.** An inbound `RoutingAnnouncement`
  arriving through the real packet path (`onInbound`) is applied via
  `RoutingEngine.applyAnnouncement`, installing/refreshing routes (AC-5/AC-6) — proven by a
  two-`MeshNode` test: node A's announcement, delivered to node B, installs a route in B's
  table; a subsequent audio packet for the announced destination is relayed via the learned
  next-hop. Periodic announcement emission and route expiry/`removeRoutesVia` on disconnect
  are wired on `meshScope`.
- **AC-37 — App requests permissions + starts the service.** `MainActivity` requests the
  runtime permissions reported by `PermissionGate.missingPermissions()` (BLE + audio, SDK-aware)
  and, once granted, starts `MeshForegroundService` (`startForegroundService`). The app is
  reachable/runnable from the launcher; missing permissions are requested, not assumed.
- **AC-38 — AC-31 enforced at the security authority.** The `deviceId == H(publicKey)` binding
  is composed inside `security` (a new `IdentityBoundPairingAuthority`), so a caller invoking
  the pairing authority directly **cannot** install an id-mismatched key even without going
  through `MeshNode`. Adversarial victim-id+attacker-key packet → rejected at the authority.
  No FROZEN `PeerKeyStore`/`AuthenticatedPairingManager` source edit. JVM-tested.
- **AC-39 — `AckPacket` handled (dropped) observably in v1.** Inbound `AckPacket` is dispatched
  to an observable drop (not `else -> Unit`, not silent); emitting acks is out of scope for v1
  (Decision D10). `onInbound` dispatch is exhaustive and honest.

These build on AC-1..AC-33. The security install gate is unchanged in strength (bonded AND
P-256 AND `deviceId == H(publicKey)`); R3 only moves its composition into the authority
(AC-38) and finally wires the runtime that exercises it.
