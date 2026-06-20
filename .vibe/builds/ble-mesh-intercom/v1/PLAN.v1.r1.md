# PLAN — ble-mesh-intercom v1

> Architect plan for the foundational, all-seven-layer build of the Sā BLE mesh
> audio intercom. Pairs with `USER_STORY.md` (AC-1..AC-27), `GOAL.md`, and the
> repo design doc `plan.md`. Implementers must also follow `AGENTS.md`,
> `.vibe/GUARDS.md`, and `.claude/standards/{languages/kotlin.md,frameworks/android.md,languages/git.md}`.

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
| **W0** | Foundation contracts — shared message models + binary codec | T1, T2 | series (T2←T1) | wire format frozen + documented |
| **W1** | Security contract — keypair, sign/verify, peer-key + pairing store | T3 | series | crypto contract frozen; **security-review** |
| **W2** | Consumer layers (contracts frozen) | T4 routing, T5 channel, T6 audio | parallel (≤3) | each unit-tested |
| **W3** | Connection + BLE platform | T7 connection, T8 ble | parallel (2) | testable seams; ble instrumented optional |
| **W4** | Wiring / mesh node / foreground service + runtime permissions + data-model docs | T9, T10 | series (T10←T9) | assembleDebug installs on API 31+ |

W0 and W1 are deliberately **series and first** because they are the contracts
everyone consumes. W2 only starts once T2 (codec) and T3 (security) interfaces
are merged. **Max parallel group size used = 3** (Wave 2). Default cap is 4, so
we are within it (see Execution Cap).

## 4. Dependency / Contract Table (replaces blast-radius)

One row per layer. "Exposes contract" is what other layers compile against;
"Risk" reflects correctness + contract sensitivity, not destructive blast radius.

| Layer (`com.rajmaharjan.*`) | Depends on | Exposes contract | ACs | Risk |
|---|---|---|---|---|
| `serialization` | (none) + shared models | Binary codec: `encode/decode` for the 4 packet types; canonical byte form; typed `SerializationException` | AC-23..27 | **HIGH** — wire contract; every producer/consumer depends on byte layout; feeds security's signed bytes |
| `security` | `serialization` (canonical bytes) | `KeyManager` (EC keypair), `sign(bytes)`, `verify(sourceId, bytes, sig)`, peer-public-key store, pairing-key install | AC-15..19 | **HIGH** — crypto correctness; drop-on-invalid; privacy-critical; **security-review** |
| `routing` | shared models (+ RSSI input contract from `connection`) | Distance-vector `RoutingTable`, announcement build/apply, TTL decrement, route expiry, forward-fail discard, next-hop lookup | AC-5..10 | **HIGH** — state-machine correctness; no forwarding loops; protocol contract |
| `channel` | shared models | Subscription registry; `decide(packet) → Play/Relay/PlayAndRelay/Drop` | AC-11..14 | MEDIUM (privacy-critical) — private-channel relay-silent must be exact |
| `audio` | `serialization` (AudioPacket), `Codec` iface | `Codec` interface + stub; capture/playback seams behind interfaces; dropout handling | AC-20..22 | MEDIUM — real-time + permission risk; codec TBD |
| `connection` | `ble` callbacks (events) | Peer registry (connected/known), RSSI state, reconnect scheduling, disconnect detection | AC-2..4 | MEDIUM — async lifecycle; reconnect dedupe/backoff |
| `ble` | (Android platform) + `connection` events out | GATT advertise/scan/connect lifecycle, RSSI callbacks behind a testable transport seam | AC-1..4 | **HIGH** (platform) — stateful GATT, binder-thread callbacks; **security-review** (pairing surface) |
| wiring/service | all layers | Foreground service, runtime-permission gating, mesh-node assembly | AC-22 (service), platform | MEDIUM — integration; permission gating per GUARDS |

**HIGH-risk contract rows: `serialization`, `security`, `routing`** (plus the
`ble` platform layer is high-risk operationally). These get the deepest review
and (where noted) mandatory **security-review**.

## 5. Layer / Package Ownership Map

Each task owns one package directory under
`app/src/main/java/com/rajmaharjan/<layer>/` and its mirror test directory under
`app/src/test/java/com/rajmaharjan/<layer>/`. This natural package ownership is
what keeps parallel-group `affected_files` **disjoint**.

- `serialization` → models + codec (T1 shared models live here as the contract home; T2 codec)
- `security` → keypair, sign/verify, peer-key store (T3)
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
- `security` (T3): Reviewer + Lead + Architect + **security-review** (mandatory)
- `routing` (T4): Reviewer + Lead
- `channel` (T5): Reviewer + Lead (private-channel relay-silent is privacy-sensitive)
- `audio` (T6): Reviewer + Mid
- `connection` (T7): Reviewer + Lead
- `ble` (T8): Reviewer + Lead + **security-review** (pairing/lifecycle surface)
- wiring/service (T9), manifest/permissions (T10): Reviewer + Lead (permission gating per GUARDS)

**security-review is mandatory for `security`, `ble`, `routing`, and
`serialization`.**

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
- **PairingPacket:** `deviceId`, length-prefixed `publicKey`.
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
