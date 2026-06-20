# TASKS — ble-mesh-intercom v1

> **R2 (2026-06-19):** 12 tasks. Authenticated **DeviceId↔identity binding** added
> (`deviceId == H(publicKey)`), concrete device-gated `AndroidBleTransport`, and
> `onBonded` made private. **Frozen (DONE):** T1, T2, T3, T4, T5, T6, T7, T11.
> **Revised:** T8 (status reset → pending), T9 (status reset → pending). **New:** T12.
> See PLAN §14 + RECAP "Replan R2". (R1 history below.)
>
> **R1 (2026-06-19):** 11 tasks across 5 waves (authenticated pairing added).
> Frozen: T1, T2. Revised: T3, T7, T8, T9. New: T11. See PLAN §13 + RECAP "Replan R1".
>
> Difficulty→role→model: easy→junior→haiku,
> medium→mid→sonnet, hard→lead→opus. Default verify is
> `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`.
> Tasks in the same `parallel_group` have disjoint `affected_files`. Max parallel
> group size = 3 (group W2). See PLAN.md for waves, contract table, and review path.

---

## T1 — Shared wire message models

- **id:** T1
- **status:** pending
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W0
- **depends_on:** []
- **outcome:** Define the four canonical wire-message data classes
  (`RoutingAnnouncement`, `AudioPacket`, `AckPacket`, `PairingPacket`) plus the
  `Neighbour{neighbourId,cost}` value type and shared id/channel typealiases, in
  `com.rajmaharjan.serialization`. These are the contract every other layer
  imports. Immutable Kotlin `data class`es per the kotlin standard. No codec logic
  yet (that is T2). Architect-owned contract — field set must match
  USER_STORY §Message formats exactly.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/serialization/Messages.kt`
  - `app/src/test/java/com/rajmaharjan/serialization/MessagesTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** HIGH — wire contract; every layer compiles against these types.
- **acceptance_checks:** Supports AC-23, AC-24, AC-25, AC-26 (field set for each
  packet); enables AC-17/AC-18 (signature field present on AudioPacket).
- **rollback_notes:** New file only; delete `Messages.kt`/`MessagesTest.kt` to
  revert. No existing symbols depend on it yet.
- **reviewer_path:** Reviewer + Lead + Architect + security-review (contract feeds
  signed bytes).

---

## T2 — Binary codec (encode/decode + canonical bytes + malformed handling)

- **id:** T2
- **status:** pending
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W0
- **depends_on:** [T1]
- **outcome:** Implement the big-endian, length-prefixed binary codec for all four
  packet types: `encode(msg): ByteArray` / `decode(bytes): Message`, a typed
  `SerializationException`, and the **canonical-bytes** helper for AudioPacket that
  **excludes the signature field and the mutable `ttl`** from the signed region
  (per PLAN §10 — required so relay TTL decrement does not invalidate signatures,
  AC-19). Round-trip and malformed-buffer unit tests. This freezes the wire format;
  document the byte layout (handoff to T10 docs).
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/serialization/BinaryCodec.kt`
  - `app/src/main/java/com/rajmaharjan/serialization/SerializationException.kt`
  - `app/src/test/java/com/rajmaharjan/serialization/BinaryCodecTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** HIGH — wire contract; off-by-one/endianness/unsigned bugs are silent;
  canonical-bytes definition is security-load-bearing.
- **acceptance_checks:** AC-23, AC-24, AC-25, AC-26 (round-trip identity for each
  type); AC-27 (truncated/malformed → typed exception, no crash). Canonical-bytes
  helper enables AC-17/AC-18/AC-19.
- **rollback_notes:** New files; delete to revert. Until T3 consumes
  canonical-bytes, no downstream breakage.
- **reviewer_path:** Reviewer + Lead + security-review (mandatory — wire contract).

---

## T3 — Security: EC keypair, sign/verify, AUTH-GATED peer-key store + P-256 enforcement

- **id:** T3
- **status:** pending   _(REVISED in R1 — reset from `blocked`; the old T3 source
  is the snapshot baseline being revised. Closes codex findings #1 + #2.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W1
- **depends_on:** [T1, T2]
- **outcome:** Implement the `security` layer: session-scoped EC keypair generation
  (in-memory only, no cross-session persistence in v1), `sign(canonicalBytes)`,
  `verify(sourceId, canonicalBytes, signature)`, and an in-memory peer-public-key
  store keyed by `deviceId`. **R1 changes to `PeerKeyStore` (CRITICAL):**
  1. **Auth-gated install (AC-28/AC-29 — closes codex finding #1).** Change the
     install signature so a key is installed **only** when the caller proves the
     `deviceId` is authenticated (e.g.
     `install(packet: PairingPacket, authenticated: Boolean): Boolean`, or an
     `AuthenticatedPeer`/`PairingAuthorization` token type — pick one and document
     it). When not authenticated → **install nothing, do not overwrite an existing
     key, return false.** Overwrite/rotation of an already-installed key likewise
     requires `authenticated == true` (AC-29). The authentication signal is the BLE
     bond state, threaded in from `connection`/wiring (PLAN D1/D2); `security` does
     **not** read Android APIs — it consumes a plain boolean/token (stays
     platform-free, JVM-testable). No production caller exists yet (blast-radius
     re-check: only tests call `install`), so this signature change breaks nothing
     downstream.
  2. **P-256 curve enforcement (AC-30 — closes codex finding #2).** After decoding,
     require an `ECPublicKey` on **secp256r1/NIST P-256**; reject any other curve
     (return false, store nothing). Compare against the named-curve params (e.g.
     `AlgorithmParameters.getInstance("EC")` initialized to `secp256r1`).
  Signing operates on the T2 canonical bytes. Invalid/missing signature → caller
  must drop (verify returns false; do not throw for a bad signature).
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/security/KeyManager.kt`
  - `app/src/main/java/com/rajmaharjan/security/PacketSigner.kt`
  - `app/src/main/java/com/rajmaharjan/security/PeerKeyStore.kt`
  - `app/src/test/java/com/rajmaharjan/security/PacketSignerTest.kt`
  - `app/src/test/java/com/rajmaharjan/security/PeerKeyStoreTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** **CRITICAL** — crypto + trust establishment; an install bug =
  peer impersonation; privacy-critical; GUARDS Auth/Permissions (security layer is
  the crypto authority; never weaken trust checks; never log key material).
- **acceptance_checks:** AC-15 (keypair gen + session persist), AC-17 (sign
  outgoing), AC-18 (verify + drop on invalid/missing), AC-19 (verify uses stored
  sourceId key — relay never re-signs), **AC-28 (install only when authenticated;
  unauthenticated PairingPacket installs nothing — negative test: unauthenticated
  install attempt → false, store unchanged, verify of forged-as-victim packet →
  false), AC-29 (overwrite/rotate requires authenticated — negative test:
  unauthenticated re-pair never overwrites an installed key), AC-30 (non-P-256 EC
  key rejected — negative test with a secp384r1 key → install false, nothing
  stored).** _(Old AC-16 install-on-receipt semantics removed; key-transport via
  PairingPacket retained under AC-28.)_
- **rollback_notes:** Edits to existing T3 files. The install-signature change is
  contained — only tests call it today (blast-radius confirmed). Re-run
  security-review on any later change; the original impersonation finding MUST be
  re-verified closed.
- **reviewer_path:** Reviewer + Lead + Architect + **security-review (blocking —
  must confirm the codex impersonation finding #1 and curve finding #2 are
  closed)**.

---

## T4 — Routing: distance-vector table, announcements, TTL, expiry, forward-fail

- **id:** T4
- **status:** pending
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W2
- **depends_on:** [T2]
- **outcome:** Implement the `routing` layer as pure-Kotlin (no Android deps):
  `RoutingTable` (destination → next-hop + cost), build a `RoutingAnnouncement`
  from current neighbours, apply received announcements to install/update routes,
  next-hop lookup, **TTL decrement at each relay hop and drop at 0**, **route
  expiry** removing entries with no refreshing announcement inside the configured
  window (inject a clock for testability), and **forward-fail discard** (next hop
  gone → drop, never re-queue/loop). Takes RSSI as a cost input via an interface
  (implemented by `connection` in T7). Three-node A–B–C forwarding unit test plus
  TTL, expiry, and forward-fail tests.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/routing/RoutingTable.kt`
  - `app/src/main/java/com/rajmaharjan/routing/RoutingEngine.kt`
  - `app/src/test/java/com/rajmaharjan/routing/RoutingTableTest.kt`
  - `app/src/test/java/com/rajmaharjan/routing/RoutingEngineTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** HIGH — state-machine correctness; loops/stale-route accumulation/
  duplication; idempotency-sensitive (GUARDS Idempotency: routing retransmission).
- **acceptance_checks:** AC-5 (periodic announcement + neighbour update), AC-6
  (route install with next-hop+cost), AC-7 (3-node A→B→C forward), AC-8 (TTL
  decrement + drop at 0), AC-9 (route expiry on stale), AC-10 (forward-fail discard,
  no loop).
- **rollback_notes:** New files in own package; delete to revert. No other layer
  imports it until W4 wiring.
- **reviewer_path:** Reviewer + Lead + security-review (mandatory — protocol/routing
  correctness).

---

## T5 — Channel: subscription registry + play/relay decision

- **id:** T5
- **status:** pending
- **difficulty:** medium
- **role:** mid-implementer
- **model:** sonnet
- **parallel_group:** W2
- **depends_on:** [T2]
- **outcome:** Implement the `channel` layer as pure-Kotlin: a subscription registry
  and a `decide(packet, selfDeviceId)` returning a sealed result
  (`Play`/`Relay`/`PlayAndRelay`/`Drop`). Group channel → play **and** relay;
  private channel → **only** the `destinationId` device plays, all other hops relay
  **silently** (relay-only). Privacy-critical: a non-recipient must never play a
  private-channel packet. Exhaustive `when` over the sealed result. Unit tests for
  subscribed-plays, unsubscribed-relays, group play+relay, private recipient-only.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/channel/ChannelRegistry.kt`
  - `app/src/main/java/com/rajmaharjan/channel/PlayRelayDecider.kt`
  - `app/src/test/java/com/rajmaharjan/channel/PlayRelayDeciderTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** MEDIUM — privacy-critical (private-channel mis-play is a privacy
  violation, not just a bug).
- **acceptance_checks:** AC-11 (subscribed plays), AC-12 (unsubscribed relays, no
  play), AC-13 (group: relay + play), AC-14 (private: only destinationId plays,
  hops relay silently).
- **rollback_notes:** New files in own package; delete to revert.
- **reviewer_path:** Reviewer + Lead (private-channel relay-silent is
  privacy-sensitive).

---

## T6 — Audio: Codec interface + stub, capture/playback seams, dropout handling

- **id:** T6
- **status:** pending
- **difficulty:** medium
- **role:** mid-implementer
- **model:** sonnet
- **parallel_group:** W2
- **depends_on:** [T2]
- **outcome:** Implement the `audio` layer with framework types isolated behind
  interfaces. Define a `Codec` interface (`encode(frame)`/`decode(bytes)`) and a
  **pass-through/mock stub** impl for unit tests — **do not pick a real codec**
  (open question). Define `AudioCapture`/`AudioPlayback` seams (interfaces) so the
  `AudioRecord`/`AudioTrack`-backed impls can be added/instrumented later without
  changing the pipeline. Wire a pure-Kotlin pipeline path: capture-frame → codec
  encode → (hand to serialization for AudioPacket), and decode → playback **only
  when** a play decision passes (consumes T5 decider via interface). Graceful
  dropout: a capture dropout during reconnect must not crash; capture resumes when
  restored (modeled with the seam + a unit test on the resume logic).
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/audio/Codec.kt`
  - `app/src/main/java/com/rajmaharjan/audio/PassThroughCodec.kt`
  - `app/src/main/java/com/rajmaharjan/audio/AudioPipeline.kt`
  - `app/src/test/java/com/rajmaharjan/audio/AudioPipelineTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
  - `{ cwd: ., cmd: ./gradlew :app:connectedDebugAndroidTest }`  *(OPTIONAL / device-gated — real AudioRecord/AudioTrack I/O; skip when no device/emulator)*
- **risk:** MEDIUM — real-time constraints + RECORD_AUDIO permission; codec is TBD
  (interface only).
- **acceptance_checks:** AC-20 (capture → compressed frames via Codec; mock codec
  acceptable), AC-21 (decompress + play only when subscription check passes),
  AC-22 (capture dropout during reconnect does not crash; resumes).
- **rollback_notes:** New files in own package; delete to revert. The `Codec`
  interface is intentionally swappable — replacing the stub later is non-breaking.
- **reviewer_path:** Reviewer + Mid.

---

## T7 — Connection: peer/RSSI registry + auto-reconnect + BOND/IDENTITY contract

- **id:** T7
- **status:** pending   _(REVISED in R1 — adds the bond-state / authenticated-
  identity contract used to gate key install.)_
- **difficulty:** medium
- **role:** mid-implementer
- **model:** sonnet
- **parallel_group:** W3 _(now first-in-series within W3; T8 depends on it)_
- **depends_on:** [T2]
- **outcome:** Implement the `connection` layer: a peer registry tracking
  connected/known peers and their **RSSI** (exposed via a routing-cost input
  interface consumed by T4), disconnect detection, and **auto-reconnect
  scheduling** with backoff + dedupe for flapping peers (GUARDS Retries/Timeouts:
  define scope, limit, backoff, failure outcome). Reconnect must **not** re-run the
  pairing handshake for known peers. Driven by an abstract BLE-event source
  (interface) so it is JVM-unit-testable without real GATT; the real source is
  provided by `ble` (T8).
  **R1 addition — authenticated-identity / bond contract (PLAN D2):** extend the
  `ConnectionEvents` source with a **bond event** (peer bonded / bond-removed) and
  expose an authoritative, thread-safe **`isBonded(deviceId): Boolean`** (plus the
  bonded-address↔`deviceId` mapping the bond is established against). This is the
  single owner of the authenticated-identity signal that `security`/wiring consume
  to gate `PeerKeyStore.install` (AC-28/AC-29). `connection` stays platform-free —
  it receives bond events from `ble` (T8) via the event interface, it does not call
  Android bonding APIs itself. Unit tests: disconnect → schedules reconnect; return
  → resume without re-pair; RSSI exposed for routing cost; **bond event marks a
  peer bonded and `isBonded` flips true; bond-removed flips it false; an unbonded
  peer reports `isBonded == false`.**
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/connection/PeerRegistry.kt`
  - `app/src/main/java/com/rajmaharjan/connection/ReconnectScheduler.kt`
  - `app/src/main/java/com/rajmaharjan/connection/ConnectionEvents.kt`
  - `app/src/test/java/com/rajmaharjan/connection/PeerRegistryTest.kt`
  - `app/src/test/java/com/rajmaharjan/connection/ReconnectSchedulerTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** **HIGH** _(raised from MEDIUM in R1)_ — async lifecycle; reconnect
  storms; idempotency of reconnect scheduling (GUARDS); now also the owner of the
  **authenticated-identity signal** that gates key install — a wrong `isBonded`
  re-opens the impersonation hole.
- **acceptance_checks:** AC-2 (detect disconnect + schedule reconnect, no user
  action), AC-3 (re-establish on return without re-pairing), AC-4 (track RSSI per
  peer, expose for routing cost), **AC-28/AC-29 (bond signal: `isBonded(deviceId)`
  reflects bond/bond-removed events; defaults false for unbonded peers).**
- **rollback_notes:** New files in own package; delete to revert.
- **reviewer_path:** Reviewer + Lead + **security-review** (now carries the
  bond/identity signal used to gate key install).

---

## T8 — BLE: concrete device-gated AndroidBleTransport + onBonded-private + LE-SC

- **id:** T8
- **status:** pending   _(REVISED in R2 — reset from `blocked`. The R1 seam
  (BleTransport/GattConnectionManager/BleBondManager/BleAdvertiser + BleTransportTest)
  is the FROZEN-shape baseline being completed, NOT rewritten: keep the platform-free
  seam and JVM tests intact; add the concrete Android impl, make `onBonded`/
  `onBondRemoved` private, and enforce LE-SC. Closes R2 findings #1 + #2; AC-32/AC-33.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W3 _(series: T8 ← T7 (T7 now DONE) — T8 emits the bond contract T7 owns)_
- **depends_on:** [T7]
- **outcome:** Complete the `ble` layer. The R1 transport seam (`BleTransport` +
  `ConnectionEventEmitter`, `GattConnectionManager`, `BleBondManager`, `BleAdvertiser`)
  and the JVM `BleTransportTest` already exist and are correct in shape — **preserve
  them**. R2 adds the three things the second security review found undelivered:
  1. **Concrete `AndroidBleTransport` (R2 finding #1 — was missing).** Implement the
     real `BleTransport` wrapping `BluetoothAdapter`/`BluetoothGatt`/`BluetoothLeAdvertiser`:
     advertise, scan/discovery, `connectGatt` connect/disconnect lifecycle, and
     `readRemoteRssi`, forwarding each `BluetoothGattCallback` (on its binder thread)
     into the existing `GattConnectionManager` entry points via the injected
     `CallbackDispatcher` (never block the callback thread; no `GlobalScope`, no
     hardcoded `Dispatchers`). **Drive bonding for real:** `bond(deviceId)` resolves
     the address and calls `BluetoothDevice.createBond()`; register an
     `ACTION_BOND_STATE_CHANGED` `BroadcastReceiver` (and tear it down on stop) that
     forwards each transition into `BleBondManager.onBondStateChanged(address, prev,
     current)`. This impl is compiled and exercised **on-device only** (instrumented,
     device-gated); the JVM seam and `BleTransportTest` are unchanged.
  2. **`onBonded` / `onBondRemoved` made `private` (R2 finding #2 — AC-32).** Today
     they are public and emit on address-resolution alone, so a caller can mint a
     `Bonded` fact without a real bond. Make both `private`; the **only** public entry
     to a bond fact becomes `onBondStateChanged(current = BONDED)`. Update
     `BleTransportTest` to drive bonds via `onBondStateChanged` (not the now-private
     methods). A `Bonded` event must be unreachable except through a real `BOND_BONDED`
     transition.
  3. **LE Secure Connections enforcement (R2 finding — AC-33).** Bonding must use LE
     Secure Connections so the link-layer pairing is OS-authenticated; a legacy /
     unauthenticated pairing must **not** yield a `Bonded` event. Express the policy so
     the decision point is checkable: the `AndroidBleTransport` only forwards a
     `BONDED` transition into `BleBondManager` when the OS reports a Secure-Connections
     bond (guard the receiver forward), and document the check. (The pure-Kotlin guard
     is unit-checkable where expressible; the real LE-SC negotiation is device-gated.)
  The app owns no key-confirmation UI — bonding's numeric-comparison/passkey prompt is
  the OS's. Manifest/runtime permissions (`BLUETOOTH_CONNECT` etc.) are handled in T10.
  **No change to the FROZEN `serialization`/`security` contracts.**
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/ble/BleTransport.kt`
  - `app/src/main/java/com/rajmaharjan/ble/GattConnectionManager.kt`
  - `app/src/main/java/com/rajmaharjan/ble/BleAdvertiser.kt`
  - `app/src/main/java/com/rajmaharjan/ble/BleBondManager.kt`
  - `app/src/main/java/com/rajmaharjan/ble/AndroidBleTransport.kt`  _(NEW — concrete impl)_
  - `app/src/test/java/com/rajmaharjan/ble/BleTransportTest.kt`
  - `app/src/androidTest/java/com/rajmaharjan/ble/GattConnectionInstrumentedTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
  - `{ cwd: ., cmd: ./gradlew :app:connectedDebugAndroidTest }`  *(OPTIONAL / device-gated — real BLE GATT + bonding + LE-SC; skip when no device/emulator)*
- **risk:** **HIGH** — stateful GATT, binder-thread callbacks, firmware-dependent;
  **OS-level secure-pairing/bonding surface** — the trust anchor for key install
  (GUARDS Auth/Permissions). A bond minted without a real `BOND_BONDED`, or a
  legacy-pairing bond, re-opens the impersonation hole at the platform boundary.
- **acceptance_checks:** AC-1 (discover + GATT connect without manual pairing after
  first setup — concrete `AndroidBleTransport`), AC-2/AC-3 (drop + reconnect via
  emitted events to `connection`), AC-4 (RSSI callbacks feed `connection`),
  AC-28/AC-29 (drive real BLE bonding; emit `BOND_BONDED` / bond-removed into the
  `connection` contract that gates key install), **AC-32 (`onBonded`/`onBondRemoved`
  private — `Bonded` reachable only via `onBondStateChanged(current = BONDED)`;
  negative test: there is no public method that emits `Bonded` without a `BONDED`
  transition), AC-33 (LE Secure Connections required — a legacy/unauthenticated
  pairing yields no `Bonded` event; device-gated, with the pure-Kotlin guard
  unit-checked where expressible).**
- **rollback_notes:** R1 seam files are edited (onBonded→private) + one new file
  (`AndroidBleTransport.kt`); the instrumented test is additive and non-blocking when
  no device is present. Revert by restoring `onBonded`/`onBondRemoved` visibility and
  deleting `AndroidBleTransport.kt`.
- **reviewer_path:** Reviewer + Lead + **security-review (blocking — confirm: (a) a
  `Bonded` fact cannot be minted without a real `BOND_BONDED`; (b) LE-SC is required;
  (c) the concrete impl never blocks a binder thread and resolves id before emit)**.

---

## T9 — Wiring: mesh-node assembly + foreground service

- **id:** T9
- **status:** pending   _(REVISED in R2 — also wires the DeviceId↔identity binding
  (T12) into the inbound `PairingPacket` path; still pending from R1.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W4
- **depends_on:** [T3, T4, T5, T6, T7, T8, T11, T12]
- **outcome:** Wire the layers into a `MeshNode` orchestrator and a long-running
  **foreground service** hosting ongoing BLE scan/connect + mic capture. Inbound
  path: ble→connection→deserialize→**verify signature (drop on invalid)**→channel
  decide→(play and/or relay with TTL decrement)→ble. Outbound: capture→codec→
  build AudioPacket→**sign**→serialize→route next-hop→ble. Lifecycle-scoped
  coroutines, no `GlobalScope`; tear down on stop. This is the integration seam —
  no new layer logic, just composition against the frozen contracts.
  **R1 addition — authenticated pairing path (PLAN D1/D2, AC-28/AC-29):** wire the
  inbound `PairingPacket` path through **T11's `AuthenticatedPairingManager`** so a
  received `PairingPacket` only reaches `PeerKeyStore.install` with the
  authenticated flag/token derived from `connection.isBonded(deviceId)`:
  `ble bond → connection marks bonded → pairing packet arrives → manager checks
  bonded → install` (else **drop**, observably — GUARDS: do not swallow a rejected
  pairing). Verify-before-side-effect ordering extends to **authenticate-before-
  install**. A `MeshNodeTest` must assert an unauthenticated/unbonded `PairingPacket`
  does **not** install a key (no impersonation at the integration seam).
  **R2 addition — DeviceId↔identity binding (PLAN §14 D4/D5, AC-31):** thread T12's
  `DeviceIdAuthenticator` into the same inbound `PairingPacket` path so the install
  gate becomes **bonded AND `deviceId == H(publicKey)`**. Compose T12 into the install
  predicate **without editing the FROZEN T3/T11 files** — the `AuthenticatedPairingManager`
  is constructed at the wiring seam with a `BondStatusProvider` (from `connection`) and
  the install callback now also consults `DeviceIdAuthenticator` (e.g. wrap the
  connection-backed `BondStatusProvider` so it returns `true` only when
  `isBonded(deviceId) && DeviceIdAuthenticator.matches(packet)`), keeping all new logic
  in T12's files and the wiring. The Android `BondStatusProvider` is the
  `connection.PeerRegistry` injected here. `MeshNodeTest` must also assert a **bonded
  but id-mismatched** `PairingPacket` (`deviceId != H(publicKey)`, e.g. attacker key
  under a victim id) does **not** install — the R2 advertised-id impersonation vector
  is closed at the integration seam. No new layer logic; composition only.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/MeshNode.kt`
  - `app/src/main/java/com/rajmaharjan/MeshForegroundService.kt`
  - `app/src/test/java/com/rajmaharjan/MeshNodeTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** **HIGH** _(raised from MEDIUM in R1)_ — integration; must not swallow
  failures in security/BLE/routing (GUARDS Observability); preserve
  verify-before-side-effect **and authenticate-before-install** ordering — this is
  the seam where a wiring mistake re-opens the impersonation hole.
- **acceptance_checks:** Integrates AC-17/AC-18 (sign out / verify+drop in),
  AC-8/AC-10 (TTL + forward-fail in the relay path), AC-11..14 (channel decision in
  the inbound path), AC-22 (service keeps capture alive across reconnect),
  AC-28/AC-29 (inbound PairingPacket installs only when bonded; unbonded → drop, no
  install — integration-level negative test), **AC-31 (install only when
  `deviceId == H(publicKey)`; bonded-but-id-mismatched PairingPacket → no install —
  integration-level negative test closing the R2 advertised-id vector).**
- **rollback_notes:** New files at package root; delete to revert. Depends on all
  layers (incl. T11, T12) — must roll back after them if reverting the whole build.
- **reviewer_path:** Reviewer + Lead + **security-review** (the auth-gated install is
  wired here — confirm install is never reached without **both** a bonded identity
  **and** `deviceId == H(publicKey)`).

---

## T10 — Manifest: foreground-service types + runtime BLE/audio permission gating + data-model docs

- **id:** T10
- **status:** pending
- **difficulty:** medium
- **role:** mid-implementer
- **model:** sonnet
- **parallel_group:** W4
- **depends_on:** [T9]
- **outcome:** Declare the foreground `<service>` with the correct
  `foregroundServiceType`s (`connectedDevice` + `microphone`; API 34+ requires
  `FOREGROUND_SERVICE_CONNECTED_DEVICE` / `FOREGROUND_SERVICE_MICROPHONE`
  permissions) and `FOREGROUND_SERVICE` in the manifest (existing BLE/audio
  `uses-permission` entries already present — extend, do not weaken). Add a runtime
  permission-gating helper that checks `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`/
  `BLUETOOTH_ADVERTISE` and `RECORD_AUDIO` grants **before** BLE/mic calls (GUARDS:
  never weaken permission checks; always check before BLE calls). Author the wire
  format byte-layout doc in `.claude/context/data-models/` matching T2 (GOAL
  success-signal #5).
- **affected_files:**
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/java/com/rajmaharjan/PermissionGate.kt`
  - `app/src/test/java/com/rajmaharjan/PermissionGateTest.kt`
  - `.claude/context/data-models/wire-format.md`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** MEDIUM — permission gating is security-relevant (GUARDS
  Auth/Permissions); manifest service types block the pipeline if wrong.
- **acceptance_checks:** Enables AC-1..AC-4 and AC-20..AC-22 at runtime (permissions
  + foreground service); GOAL success-signal #2 (lint), #3 (assembleDebug installs on
  API 31+), #5 (wire format documented).
- **rollback_notes:** Manifest change is additive (new service + service-type
  permissions); revert by removing the added `<service>`/permissions and new files.
  Existing permissions untouched.
- **reviewer_path:** Reviewer + Lead (permission/manifest surface per GUARDS).

---

## T11 — Security: AuthenticatedPairingManager (auth-pairing state machine) [NEW — R1]

- **id:** T11
- **status:** pending   _(NEW in R1 — fresh id; T1..T10 already exist, never reused.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W1 _(series: T11 ← T3 — consumes the revised `PeerKeyStore`
  auth-gated install contract.)_
- **depends_on:** [T3]
- **outcome:** Implement an `AuthenticatedPairingManager` in the `security` layer
  that owns the **authenticated-pairing state machine** decoupling the BLE bond
  signal from key installation (PLAN D1/D2, AC-28/AC-29). Responsibilities:
  - Take a received `PairingPacket` plus an **authentication signal** for its
    `deviceId` — an injected `BondStatusProvider`-style interface
    (`isBonded(deviceId): Boolean`) satisfied at runtime by `connection` (T7) and
    by a fake in unit tests — and call `PeerKeyStore.install` with the authenticated
    flag/token **only when bonded**; otherwise reject (no install, no overwrite) and
    surface the rejection observably (return a typed result / log a non-secret
    reason — GUARDS Observability: do not silently swallow a failed pairing).
  - Enforce the re-pair/rotation rule (AC-29): an already-installed key is replaced
    only under a current authenticated bond.
  - Stay **platform-free** (no Android imports) — it consumes the boolean/token
    abstraction, keeping it JVM-unit-testable; the Android binding is done by
    wiring (T9) injecting the `connection` bond provider.
  Unit tests: bonded `deviceId` → install succeeds; **unbonded `deviceId` → install
  rejected, store unchanged, and a victim-impersonation attempt (attacker key under
  victim deviceId, unbonded) does NOT verify**; re-pair while bonded overwrites;
  re-pair while unbonded does not overwrite (AC-29).
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/security/AuthenticatedPairingManager.kt`
  - `app/src/main/java/com/rajmaharjan/security/BondStatusProvider.kt`
  - `app/src/test/java/com/rajmaharjan/security/AuthenticatedPairingManagerTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** **CRITICAL** — this is the trust gate that closes the codex
  impersonation finding; a logic error here re-opens it. GUARDS Auth/Permissions +
  Async/Protocol Stability (validate the bond before the install side effect).
- **acceptance_checks:** **AC-28 (install only when bonded; unauthenticated →
  rejected, observable), AC-29 (re-pair/overwrite requires authenticated bond).**
  Disjoint from T3 (new files) so it does not collide with the revised T3 store.
- **rollback_notes:** New files in own package; delete to revert. No production
  caller until T9 wires it.
- **reviewer_path:** Reviewer + Lead + Architect + **security-review (blocking —
  the explicit fix for the original impersonation finding)**.

---

## T12 — Security: DeviceIdAuthenticator (deviceId == H(publicKey) binding) [NEW — R2]

- **id:** T12
- **status:** pending   _(NEW in R2 — fresh id; T1..T11 already exist, never reused.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W2.5 _(series: depends on the FROZEN T3 store + T11 manager
  contracts; composed into the install gate by T9 wiring. Disjoint new files — does NOT
  edit T3/T11.)_
- **depends_on:** [T3, T11]
- **outcome:** Add a `DeviceIdAuthenticator` to the `security` layer that closes the
  R2 advertised-DeviceId impersonation finding by binding the mesh `DeviceId` to the
  peer's key (PLAN §14 D4/D5, AC-31). Responsibilities:
  - **Derive** `deviceIdFor(publicKeyEncoded: ByteArray): DeviceId` = the **low 64
    bits** of `SHA-256(publicKeyEncoded)` (the X.509 SubjectPublicKeyInfo DER produced
    by `KeyManager.publicKeyEncoded`), as a `Long` (the FROZEN `DeviceId` typealias —
    no width change). Pin the byte order (e.g. big-endian over the first 8 hash bytes)
    and document it; the same derivation is what an honest peer's own `DeviceId` must be
    computed from at identity-creation time.
  - **Enforce** `matches(packet: PairingPacket): Boolean` = `packet.deviceId ==
    deviceIdFor(packet.publicKey)`. Malformed/empty key bytes → `false` (never throws),
    consistent with `PeerKeyStore`'s fail-closed decode.
  - Stay **platform-free** (JCA `MessageDigest("SHA-256")` only, no Android imports);
    JVM-unit-testable. Log no key material.
  - **Composition, not reopening (R2 hard rule):** T12 owns **new files only**; it does
    NOT edit the DONE/FROZEN `PeerKeyStore.kt` / `AuthenticatedPairingManager.kt`. The
    enforcement is threaded into the install gate at the **wiring seam (T9)** by
    composing `matches(packet)` with the connection-backed `BondStatusProvider` so the
    install callback returns `true` only when **bonded AND id-matches**. (The existing
    `PeerKeyStore.install { authenticate() }` callback signature already accommodates an
    extra predicate with no change to its frozen source.)
  Unit tests: `deviceIdFor` is deterministic and matches a known SHA-256 vector;
  `matches` is `true` for a self-consistent packet (`deviceId` == derived) and **`false`
  for an attacker packet** (victim `deviceId`, attacker `publicKey` → derived id ≠
  victim id); malformed key bytes → `false`; a non-P-256 key still fails downstream P-256
  check (defence in depth). **Adversarial test:** a `PairingPacket` carrying a victim's
  advertised `DeviceId` but the attacker's key does not match and would not install.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/security/DeviceIdAuthenticator.kt`
  - `app/src/test/java/com/rajmaharjan/security/DeviceIdAuthenticatorTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** **CRITICAL** — this is the binding that makes the advertised `DeviceId`
  self-authenticating; without it the R1 bond gate is defeated by an attacker bonding on
  its own MAC while advertising a victim's id. A derivation or comparison bug re-opens
  the impersonation hole (GUARDS Auth/Permissions: `security` is the crypto authority;
  never weaken trust checks; never log key material).
- **acceptance_checks:** **AC-31 (install only when `deviceId == H(publicKey)`;
  id-mismatched PairingPacket rejected — adversarial negative test: victim id + attacker
  key → `matches` false, nothing installable).** Disjoint files from T3/T11 (FROZEN), so
  no collision; composed into the gate by T9.
- **rollback_notes:** New files in own package; delete to revert. No production caller
  until T9 composes it into the install gate; the FROZEN T3/T11 files are untouched.
- **reviewer_path:** Reviewer + Lead + Architect + **security-review (blocking — confirm
  the derivation matches the identity-creation derivation, the comparison is exact, and
  no `publicKey` whose `H(publicKey)` ≠ the announced `deviceId` can install)**.

---

## Wave / Parallel-Group Summary

| Group | Tasks | Size | Depends on prior wave |
|---|---|---|---|
| W0 | T1 ✅ → T2 ✅ (series) | done | — |
| W1 | T3 ✅ → T11 ✅ (series) | done | T1, T2 |
| W2 | T4 ✅, T5 ✅, T6 ✅ (parallel) | done | T2 (+ W1 merged) |
| W2.5 | **T12 (new R2)** (series) | 1 at a time | T3, T11 (FROZEN) |
| W3 | T7 ✅, then **T8 (R2-revised)** | 1 at a time (T8←T7) | T2 |
| W4 | **T9 (R2-revised)** → T10 (series) | 1 at a time | all (incl. T11, T12) |

- **Total tasks:** 12 — **hard:** 9 (T1, T2, T3, T4, T8, T9, T11, **T12**); **medium-
  role:** T5, T6, T10 (T7 medium-role but HIGH-risk); **easy:** 0.
- **Current state:** DONE/FROZEN = T1, T2, T3, T4, T5, T6, T7, T11. PENDING (R2) = T8,
  T9, T10, **T12**.
- **Max parallel group size:** 3 (W2). Within the default cap of 4. **R2 needs no cap
  increase** — T12 runs in series (after FROZEN T3/T11), and revised T8/T9 stay in
  series within their waves.
- **R2 ledger:** frozen (DONE) **T1, T2, T3, T4, T5, T6, T7, T11**; revised **T8, T9**
  (reset → pending); new **T12**; unchanged-pending **T10**.
- **R1 ledger (history):** frozen **T1, T2**; revised **T3, T7, T8, T9**; new **T11**;
  unchanged **T4, T5, T6, T10**.
