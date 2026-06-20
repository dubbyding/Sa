# TASKS — ble-mesh-intercom v1

> **R3 (2026-06-19):** 16 tasks. **Production runtime assembly + GATT data plane** promoted
> to BLOCKING in-scope (v1 is now a **device-runnable intercom**). The service builds the real
> object graph (local identity `KeyManager`→`DeviceId:=H(own pub)`) + pumps; a GATT mesh-frame
> characteristic carries serialized frames behind the `PacketLink` seam; `onInbound` applies
> `RoutingAnnouncement` (AC-5/6) + drops `AckPacket` observably; `MainActivity` requests perms +
> starts the service; AC-31 composed at the security authority; `PermissionGate` API<31 fix.
> **Frozen (DONE, unchanged):** T1, T2, T3, T4, T5, T6, T7, **T8**, T11, T12. **Revised → pending:**
> T9 (runtime assembly wiring + announcement/ack dispatch + GATT data-plane bridge), T10
> (`PermissionGate` SDK-aware + `MainActivity` moved to T15). **New:** T13 (GATT data plane), T14
> (production runtime assembly in the service), T15 (`MainActivity` perms + start service), T16
> (AC-31 defence-in-depth security authority). **No FROZEN `Messages.kt`/`BinaryCodec` change**
> (GATT framing is transport-layer — PLAN §15 D8). See PLAN §15 + RECAP "Replan R3". (R1/R2 history below.)
>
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

## T9 — Wiring: MeshNode orchestrator (inbound dispatch + announcement/ack + data-plane bridge)

- **id:** T9
- **status:** pending   _(REVISED in R3 — reset from `done`. The delivered `MeshNode`
  (audio sign/verify + channel + relay + the bonded+`H(publicKey)` pairing gate) is the
  baseline being EXTENDED, not rewritten: keep all existing paths/tests. R3 adds the
  inbound `RoutingAnnouncement`/`AckPacket` dispatch the review found missing
  (`else -> Unit`), routes the pairing gate through T16's `IdentityBoundPairingAuthority`,
  and exposes the inbound/outbound seam the T13 GATT data plane bridges to. The foreground
  service ASSEMBLY moves to the new T14; T9 is now the pure-Kotlin `MeshNode` only.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W4
- **depends_on:** [T3, T4, T5, T6, T7, T8, T11, T12, T13, T16]
- **outcome:** Complete the `MeshNode` orchestrator (the pure-Kotlin integration seam;
  no Android, JVM-testable). Existing paths stay: inbound audio
  verify→channel→play/relay+TTL (AC-17/18, AC-8/10, AC-11..14); outbound
  capture→sign→serialize→route→`link.send` (AC-17); inbound pairing gate (AC-28/29/31).
  **R3 additions (PLAN §15 D10/D11):**
  1. **Inbound `RoutingAnnouncement` dispatch (AC-5/AC-6, AC-36).** Replace
     `onInbound`'s `else -> Unit` so a decoded `RoutingAnnouncement` calls
     `RoutingEngine.applyAnnouncement(...)`, installing/refreshing routes through the
     **real packet path** (today the engine is exercised only in isolation). Inject a
     hook/callback so the owning service (T14) can drive periodic
     `RoutingEngine.buildAnnouncement(connectedPeers)` emission + expiry/`removeRoutesVia`
     — but the *application* of a received announcement lives here.
  2. **Inbound `AckPacket` → observable drop (AC-39, PLAN D10).** Dispatch `AckPacket` to
     an **observable drop** (e.g. a new `DropReason.UNSUPPORTED_ACK` + `onDrop` event), not
     `else -> Unit`, not silent. Emitting acks is out of scope for v1. `onInbound` dispatch
     becomes exhaustive over the four wire types.
  3. **Pairing gate via the security authority (AC-38).** Replace MeshNode's *own*
     composition of `DeviceIdAuthenticator.matches` + `AuthenticatedPairingManager` with a
     single call into **T16's `IdentityBoundPairingAuthority`** (the crypto authority now
     owns the full bonded+`H(publicKey)` gate). MeshNode maps the authority's result to its
     existing `PairingOutcome` sink. The strength of the gate is unchanged; ownership moves
     into `security`. Keep the integration negative tests (unbonded → no install;
     bonded-but-id-mismatched → no install).
  4. **Inbound/outbound data-plane seam (AC-35).** Keep `PacketLink.send` as the outbound
     send seam; confirm `onInbound(frame)` is the single inbound entry the T13 GATT data
     plane calls. MeshNode performs no GATT itself — it stays platform-free; the bridge is
     T13/T14. (No change to the byte contract: the data plane hands `onInbound` the exact
     bytes `BinaryCodec.encode` produced.)
  **Verify/authenticate-before-side-effect ordering is preserved end to end** — the seam
  where a wiring mistake re-opens the impersonation hole. No new *layer* logic; composition
  + dispatch only.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/MeshNode.kt`
  - `app/src/test/java/com/rajmaharjan/MeshNodeTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** **HIGH** — integration trust seam; must not swallow failures in
  security/BLE/routing (GUARDS Observability); preserve verify-before-side-effect **and
  authenticate-before-install** ordering. The new announcement-apply path consumes UNSIGNED
  input — it relies on `RoutingEngine`'s existing hardening (negative-cost/oversize/dup
  drops), do NOT weaken it.
- **acceptance_checks:** AC-17/AC-18, AC-8/AC-10, AC-11..14, AC-28/AC-29, AC-31 (retained),
  **AC-36 (inbound `RoutingAnnouncement` applied via `applyAnnouncement` — two-MeshNode test:
  A's announcement installs a route in B, a later audio packet relays via the learned
  next-hop), AC-38 (pairing routed through `IdentityBoundPairingAuthority` — adversarial
  victim-id+attacker-key still rejected), AC-39 (`AckPacket` → observable drop, dispatch
  exhaustive).**
- **rollback_notes:** Edits `MeshNode.kt` + its test (additive dispatch branches + authority
  swap). Revert by restoring `else -> Unit` and the inline pairing composition. Depends on
  T13 (data-plane seam) + T16 (authority) — roll back after them.
- **reviewer_path:** Reviewer + Lead + **security-review (blocking — confirm install is never
  reached without bonded **and** `deviceId == H(publicKey)` via the authority; confirm the
  announcement-apply path keeps `RoutingEngine`'s untrusted-input hardening; confirm no inbound
  type is silently swallowed).**

---

## T10 — Manifest + SDK-aware PermissionGate (API<31 location) + data-model docs

- **id:** T10
- **status:** pending   _(REVISED in R3 — reset from `done`. The delivered manifest
  (service types + perms) and the JVM-tested `PermissionGate` are the baseline being
  EXTENDED, not rewritten. R3 fixes the MEDIUM review finding: `BLE_PERMISSIONS` omits
  `ACCESS_FINE_LOCATION` for API<31 BLE scan (minSdk 26) → `hasBlePermissions()` can be
  `true` while scan fails. Also folds the DeviceId wording fix into the wire-format doc.
  `MainActivity` runtime-permission request + service start moves to the NEW T15.)_
- **difficulty:** medium
- **role:** mid-implementer
- **model:** sonnet
- **parallel_group:** W4
- **depends_on:** [T9]
- **outcome:** Keep the manifest foreground `<service>` (`connectedDevice|microphone`) and
  permissions as delivered (extend, never weaken). **R3 fix (PLAN §15 D13):** make
  `PermissionGate` **SDK-aware** so the required-BLE set on `Build.VERSION.SDK_INT < 31`
  includes `ACCESS_FINE_LOCATION` (the manifest declares it `maxSdkVersion=30`) in addition
  to the legacy scan path, while API 31+ keeps the `BLUETOOTH_SCAN/CONNECT/ADVERTISE` set.
  Inject the SDK int (or the required-permission list) so the version branch stays
  JVM-unit-testable off-device; preserve fail-closed semantics (one missing grant → `false`)
  and `missingPermissions()`/`hasAllRequiredPermissions()`. Add/extend unit tests covering
  both the API<31 and API≥31 required sets. Update the wire-format byte-layout doc
  (`.claude/context/data-models/wire-format.md`) — author it if absent (GOAL success-signal
  #5) and ensure the DeviceId derivation reads **"first 8 bytes of SHA-256, big-endian"**
  (PLAN §15 D12), consistent with `DeviceIdAuthenticator`.
- **affected_files:**
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/java/com/rajmaharjan/PermissionGate.kt`
  - `app/src/test/java/com/rajmaharjan/PermissionGateTest.kt`
  - `.claude/context/data-models/wire-format.md`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** MEDIUM — permission gating is security-relevant (GUARDS Auth/Permissions); an
  SDK-branch bug silently re-opens the scan-fails-but-gate-passes gap on API<31.
- **acceptance_checks:** Enables AC-1..AC-4 / AC-20..AC-22 at runtime; GOAL success-signal
  #2 (lint), #3 (assembleDebug on API 31+), #5 (wire format documented); **the API<31 branch
  requires `ACCESS_FINE_LOCATION` for `hasBlePermissions()` (unit-tested both SDK branches)**;
  DeviceId wording consistent (D12).
- **rollback_notes:** Edits `PermissionGate.kt`+test + doc; manifest unchanged from delivered.
  Revert the SDK-aware branch to restore the API-31-only set.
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

## T13 — BLE: GATT mesh-frame data plane (characteristic server/client + framing) [NEW — R3]

- **id:** T13
- **status:** pending   _(NEW in R3 — fresh id; T1..T12 exist, never reused. Net-new: the
  delivered T8 transport carries only connection-lifecycle + bonding and has NO data path;
  this adds the mesh-frame characteristic behind the `MeshNode.PacketLink` seam without
  editing FROZEN T8.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W5 _(series after FROZEN T8; disjoint files from T16 so the two could
  pair as a group of 2 — within cap; consumed by T9/T14.)_
- **depends_on:** [T8]
- **outcome:** Implement the **GATT data plane** (PLAN §15 D7/D8) — the production path that
  carries serialized mesh frames over BLE, bridged to the two `MeshNode` seams. New `ble`
  files only; the FROZEN `BleTransport`/`AndroidBleTransport`/seam stay as delivered.
  1. **Mesh-frame characteristic.** Reuse the existing advertised `SERVICE_UUID`
     (`0000fe2c-…`) and add ONE mesh-frame characteristic under a sibling UUID
     (`0000fe2d-…`) with **WRITE / WRITE_NO_RESPONSE** (client→peer frame) and **NOTIFY**
     (+ CCCD `00002902-…`, server→client push).
  2. **GATT server.** A `BluetoothGattServer` (opened in the service lifecycle, closed on
     stop) exposing the characteristic; `onCharacteristicWriteRequest` and notification
     paths deliver inbound bytes to a `(frame: ByteArray) -> Unit` sink wired to
     `MeshNode.onInbound`. Reuse the injected `CallbackDispatcher` to marshal off the binder
     thread — **no `GlobalScope`, no hardcoded `Dispatchers`**.
  3. **GATT client + outbound send.** A `MeshNode.PacketLink` implementation
     (`GattDataPlaneLink`) that resolves `nextHop` → the open `BluetoothGatt` (from the
     transport's connection map) and `writeCharacteristic`s the frame; subscribes to peer
     notifications and routes `onCharacteristicChanged` bytes to the same inbound sink.
  4. **MTU + framing (PLAN §15 D8 — NO FROZEN change).** Request a larger MTU on connect;
     send a frame in one write/notification when it fits, else split behind a **transport-
     layer fragmentation header** (e.g. `[u16 totalLen][u16 offset]` or `[u8 idx][u8 cnt]`)
     held entirely in this component; reassemble per-sender and call the inbound sink with
     the **byte-identical original serialized frame**. **Bounded reassembly** (per-sender
     size + count caps; drop partial/oversize/garbled observably; never block a binder
     thread; never grow unboundedly — GUARDS DoS/Idempotency/Observability). The wire models
     `BinaryCodec` produces are NEVER modified — the header is an envelope stripped before
     `onInbound`.
  The framing/reassembly logic is **pure-Kotlin and JVM-unit-tested** (split→reassemble
  round-trip, including a frame larger than one MTU, and bounded-buffer drop); the real
  `BluetoothGattServer`/`BluetoothGatt` paths are **device-gated** (instrumented, additive,
  non-blocking when no device). **No change to FROZEN `serialization`/`security`/T8 files.**
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/ble/MeshGattDataPlane.kt`  _(NEW — server + client + framing)_
  - `app/src/main/java/com/rajmaharjan/ble/GattFrameFramer.kt`  _(NEW — pure-Kotlin fragment/reassemble)_
  - `app/src/test/java/com/rajmaharjan/ble/GattFrameFramerTest.kt`  _(NEW — JVM framing round-trip + bounds)_
  - `app/src/androidTest/java/com/rajmaharjan/ble/MeshGattDataPlaneInstrumentedTest.kt`  _(NEW — device-gated frame write/notify)_
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
  - `{ cwd: ., cmd: ./gradlew :app:connectedDebugAndroidTest }`  *(OPTIONAL / device-gated — real GATT characteristic write/notify + reassembly; skip when no device/emulator)*
- **risk:** **HIGH** — stateful GATT server/client, binder-thread callbacks, MTU/fragment
  reassembly (DoS surface); carries every mesh frame. Must NOT verify/decide/install itself
  — all gates stay in `MeshNode`. A reassembly bug corrupts frames or unbounds memory.
- **acceptance_checks:** **AC-35 (a frame written on one node arrives byte-identical at the
  peer's `onInbound`, incl. a >1-MTU frame correctly reassembled; the data plane performs no
  verify/channel/install)**, AC-1 (real GATT connect carries the data service). Framing
  round-trip + bounded-drop JVM-tested; real GATT device-gated.
- **rollback_notes:** New files only; delete to revert. No production caller until T14 wires
  the server/link into the service and connects the inbound sink to `MeshNode.onInbound`.
- **reviewer_path:** Reviewer + Lead + **security-review (blocking — confirm the data plane
  is dumb bytes only and cannot bypass MeshNode's verify/channel/install gates; confirm
  bounded reassembly (no unbounded buffer / DoS); confirm no binder thread is blocked and no
  `GlobalScope`/hardcoded dispatcher; confirm NO FROZEN wire-model change — framing is a
  transport envelope).**

---

## T14 — Wiring: production runtime assembly inside the foreground service [NEW — R3]

- **id:** T14
- **status:** pending   _(NEW in R3 — fresh id. The delivered `MeshForegroundService` shell
  (notification, scope, lifecycle) is the baseline being COMPLETED: fill the empty
  `startMesh()`/`stopMesh()` stubs with the real assembly + pumps. Closes the BLOCKING
  "production runtime not assembled" finding; AC-34.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W6 _(series: T14 ← T9, T13, T16; then T15 ← T14.)_
- **depends_on:** [T9, T13, T16]
- **outcome:** Assemble + run the real mesh in the foreground service (PLAN §15 D7/D9/D10).
  1. **Local identity (PLAN D9).** At start: `val km = KeyManager.generate()`;
     `val selfId = DeviceIdAuthenticator().deviceIdFor(km.publicKeyEncoded)`. Pass `selfId`
     to `MeshNode`, `RoutingEngine`, and `AndroidBleTransport(selfDeviceId = selfId)`. The
     assembly seam is the single owner of identity creation; in-memory only (AC-15).
  2. **Object graph (AC-34).** Construct `PeerRegistry`, `ReconnectScheduler`,
     `RoutingTable`+`RoutingEngine` (RSSI cost from `PeerRegistry`), `PlayRelayDecider`,
     the audio pipeline (real `AudioRecord`/`AudioTrack`-backed seams, device-gated),
     `PacketSigner`(km), `PeerKeyStore`, `AuthenticatedPairingManager` + T16's
     `IdentityBoundPairingAuthority` (bond provider = `PeerRegistry`), the
     `AndroidBleTransport` (+ `start()`), and the T13 GATT data plane
     (`MeshGattDataPlane` server + `GattDataPlaneLink`). Subscribe `PeerRegistry` to the
     transport's `ConnectionEventSource`; wire the data plane's inbound sink →
     `MeshNode.onInbound`; pass `GattDataPlaneLink` as `MeshNode.link`.
  3. **REAL observability sinks (review finding — no no-op in production).** Inject concrete
     `onPairingResult` / `onDrop` sinks that log non-secret context (deviceId, drop reason,
     sequence — never key material; GUARDS Observability/Privacy) instead of the no-op
     defaults.
  4. **PermissionGate before BLE/mic (GUARDS).** Consult `PermissionGate` (backed by
     `ContextCompat.checkSelfPermission`) before starting scan/advertise/connect/bond and
     before capture; if a required grant is missing, do NOT start that subsystem (the
     activity, T15, requests them).
  5. **Pumps on `meshScope` (PLAN D10; AC-22, AC-36).** Launch: capture→`MeshNode.captureAndSend`
     loop; a periodic `RoutingEngine.buildAnnouncement(PeerRegistry.connectedPeers())` →
     encode → broadcast-to-neighbours pump; a route expiry/`pruneExpiredRoutes` +
     `removeRoutesVia`-on-disconnect sweep; the reconnect pump via `ReconnectScheduler`. No
     `GlobalScope`; all on the existing `SupervisorJob`+`meshScope`.
  6. **Clean teardown.** `stopMesh()` stops the transport (`AndroidBleTransport.stop()`),
     closes the GATT server, stops capture, and is idempotent; `onDestroy` already cancels
     `meshScope`. Nothing outlives the service.
  Extract the **pure-Kotlin assembly/teardown wiring** into a testable `MeshAssembly`
  collaborator (no `Service`/`Context`-bound logic in the untestable parts) so AC-34 can be
  JVM-verified with fakes (graph built, sinks non-no-op, pumps started, teardown stops
  everything); the `Service` glue + real Android collaborators are device-gated.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/MeshForegroundService.kt`
  - `app/src/main/java/com/rajmaharjan/MeshAssembly.kt`  _(NEW — pure-Kotlin assembly/teardown seam)_
  - `app/src/test/java/com/rajmaharjan/MeshAssemblyTest.kt`  _(NEW — JVM assembly/teardown with fakes)_
  - `app/src/androidTest/java/com/rajmaharjan/MeshForegroundServiceInstrumentedTest.kt`  _(NEW — device-gated service lifecycle)_
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
  - `{ cwd: ., cmd: ./gradlew :app:connectedDebugAndroidTest }`  *(OPTIONAL / device-gated — real Service start/stop + transport + GATT; skip when no device/emulator)*
- **risk:** **HIGH** — the production trust seam: a wiring mistake (wrong bond provider, no-op
  sink left in, pump not cancelled, PermissionGate skipped, GATT server not closed) re-opens
  the impersonation hole, leaks resources past teardown, or starts BLE/mic without a grant.
  Off-plan `kotlinx-coroutines` dependency already present (surfaced at commit).
- **acceptance_checks:** **AC-34 (service assembles the real graph with local
  `DeviceId:=H(own pub)`, real observability sinks, PermissionGate consulted, pumps on
  `meshScope`, clean teardown — JVM via `MeshAssembly`, device-gated for the `Service`),**
  AC-22 (capture survives reconnect under the real pumps), AC-36 (periodic announcement
  emission + apply wired). GOAL device-runnable.
- **rollback_notes:** New `MeshAssembly`(+test)/instrumented files + filled service stubs.
  Revert by restoring the empty `startMesh()`/`stopMesh()` and deleting the new files.
- **reviewer_path:** Reviewer + Lead + **security-review (blocking — confirm: local id is
  `H(own publicKey)`; the bond provider is the real `PeerRegistry`; pairing goes through the
  T16 authority; observability sinks are non-no-op and log no key material; PermissionGate is
  consulted before every BLE/mic start; the GATT server + transport + capture are all stopped
  on teardown with no `meshScope` leak).**

---

## T15 — App entry: MainActivity requests runtime permissions + starts the service [NEW — R3]

- **id:** T15
- **status:** pending   _(NEW in R3 — fresh id. Splits the app-reachability concern out of
  the old T10. Closes the review finding that `MainActivity` neither requests permissions nor
  starts the service; AC-37.)_
- **difficulty:** medium
- **role:** mid-implementer
- **model:** sonnet
- **parallel_group:** W6 _(series after T14 — needs the runnable service.)_
- **depends_on:** [T10, T14]
- **outcome:** Make the app runnable from the launcher (PLAN §15; AC-37). In `MainActivity`:
  use `PermissionGate.missingPermissions()` (the SDK-aware T10 gate) to drive a runtime
  permission request via the AndroidX `ActivityResultContracts.RequestMultiplePermissions`
  launcher; on all-granted, `ContextCompat.startForegroundService(this, Intent(this,
  MeshForegroundService::class.java))`. If the user denies, surface a minimal rationale/retry
  (no full UI in scope — a Toast/snackbar-level prompt is sufficient; do NOT build a feature
  UI). The activity stays a **thin shell** (android.md) — it owns no mesh logic, only the
  permission→start handoff. Keep it lint-clean and crash-safe if permissions are revoked.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/MainActivity.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** MEDIUM — permission UX + service start; a missing grant before start would crash
  the foreground service on API 34+. Must request before start and handle denial gracefully.
- **acceptance_checks:** **AC-37 (MainActivity requests the `PermissionGate`-reported missing
  permissions and, once granted, starts `MeshForegroundService`; app reachable from the
  launcher; missing perms requested not assumed).** GOAL device-runnable.
- **rollback_notes:** Edits `MainActivity.kt` only. Revert to the UI-shell-only version.
- **reviewer_path:** Reviewer + Lead (permission request + service start per GUARDS; confirm
  request-before-start and graceful denial).

---

## T16 — Security: IdentityBoundPairingAuthority (AC-31 defence-in-depth at the authority) [NEW — R3]

- **id:** T16
- **status:** pending   _(NEW in R3 — fresh id. Closes the HIGH review finding that AC-31 is
  enforced only at the MeshNode wiring pre-gate, leaving latent coupling if a future caller
  hits the manager/store directly. New files only — does NOT edit the FROZEN T3/T11/T12
  sources; AC-38.)_
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W2.6 _(series after FROZEN T11/T12; disjoint files from T13 — could
  pair as a group of 2, within cap; consumed by T9/T14.)_
- **depends_on:** [T11, T12]
- **outcome:** Add an **`IdentityBoundPairingAuthority`** to the `security` layer (PLAN §15
  D11) — the single sanctioned entry point for an inbound `PairingPacket`, composing the full
  install gate **inside the crypto authority** instead of the wiring. It wraps the FROZEN
  `AuthenticatedPairingManager` and a `DeviceIdAuthenticator`: it runs
  `DeviceIdAuthenticator.matches(packet)` **first** (mismatch / non-P-256 →
  `RejectedIdMismatch`, no install), then delegates to
  `AuthenticatedPairingManager.handlePairing` (bond-gated atomic install). Returns a typed
  result that distinguishes id-mismatch, not-bonded, invalid-key, installed (observable;
  GUARDS Observability) — logs no key material. This is the same composition `MeshNode` does
  today, **lifted into `security`** so the authority — not the wiring — owns the bonded AND
  `deviceId == H(publicKey)` AND P-256 gate. Add a **guard note** (KDoc on the new authority,
  cross-referencing the manager) stating that `AuthenticatedPairingManager` /
  `PeerKeyStore.install` MUST be reached only via this authority for the id binding to hold;
  do **not** edit the FROZEN manager/store source. T9 is rewired to call this authority;
  T14 constructs it (bond provider = `PeerRegistry`). **No FROZEN T3/T11/T12 file edit; no
  wire change.** Also carries the DeviceId wording-consistency note (D12) in its KDoc
  ("first 8 bytes of SHA-256, big-endian").
  Unit tests: id-matched + bonded → `Installed`; **victim-id + attacker-key → `RejectedIdMismatch`
  with nothing installable even when the (faked) bond provider says bonded** (the core
  defence-in-depth proof — a direct authority caller cannot install an id-mismatched key);
  id-matched but unbonded → `RejectedNotBonded`; bonded + id-matched but non-P-256 →
  rejected.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/security/IdentityBoundPairingAuthority.kt`  _(NEW)_
  - `app/src/test/java/com/rajmaharjan/security/IdentityBoundPairingAuthorityTest.kt`  _(NEW)_
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** **CRITICAL** — this is the lifted trust gate; a composition bug (running the bond
  check before/instead of the id check, or exposing a bypass) re-opens the advertised-id
  impersonation vector. `security` is the crypto authority (GUARDS Auth/Permissions); never
  weaken trust checks; never log key material. Must NOT edit the FROZEN manager/store.
- **acceptance_checks:** **AC-38 (the `deviceId == H(publicKey)` binding is enforced inside the
  security authority — a direct authority caller cannot install an id-mismatched key;
  adversarial victim-id+attacker-key → rejected even when bonded; no FROZEN source edit).**
  Disjoint new files; consumed by T9/T14.
- **rollback_notes:** New files only; delete to revert (T9 falls back to its inline
  composition — but R3 prefers the authority). FROZEN T3/T11/T12 untouched.
- **reviewer_path:** Reviewer + Lead + Architect + **security-review (blocking — confirm the
  id check runs first and unconditionally, the authority is the only sanctioned entry, no
  FROZEN file is edited, and an id-mismatched key cannot install via any path through this
  authority).**

---

## Wave / Parallel-Group Summary

| Group | Tasks | Size | Depends on prior wave |
|---|---|---|---|
| W0 | T1 ✅ → T2 ✅ (series) | done | — |
| W1 | T3 ✅ → T11 ✅ (series) | done | T1, T2 |
| W2 | T4 ✅, T5 ✅, T6 ✅ (parallel) | done | T2 (+ W1 merged) |
| W2.5 | T12 ✅ (series) | done | T3, T11 (FROZEN) |
| W3 | T7 ✅, T8 ✅ (series) | done | T2 |
| W2.6 | **T16 (new R3)** (series) | 1 (can pair w/ T13 → 2) | T11, T12 (FROZEN) |
| W5 | **T13 (new R3)** (series) | 1 (can pair w/ T16 → 2) | T8 (FROZEN) |
| W4 | **T9 (R3-revised)** → **T10 (R3-revised)** (series) | 1 at a time | T13, T16 (+ all layers) |
| W6 | **T14 (new R3)** → **T15 (new R3)** (series) | 1 at a time | T9, T13, T16 ; T15←T14 |

- **Total tasks:** 16 — **hard:** 12 (T1, T2, T3, T4, T8, T9, T11, T12, **T13, T14, T16**);
  **medium-role:** T5, T6, T10, **T15** (T7 medium-role but HIGH-risk); **easy:** 0.
- **Current state:** DONE/FROZEN = **T1, T2, T3, T4, T5, T6, T7, T8, T11, T12.** PENDING (R3) =
  **T9, T10, T13, T14, T15, T16.**
- **Max parallel group size:** 3 (W2). Within the default cap of 4. **R3 needs no cap
  increase** — all four R3 net-new tasks are on a series critical path
  (T16, T13 → T9, T10 → T14 → T15); T13 and T16 have disjoint files and no mutual dependency,
  so they *may* run as a group of **2** (still within cap). T9 (owns `MeshNode.kt`) and T14
  (owns `MeshForegroundService.kt`+`MeshAssembly.kt`) are disjoint files but run in series.
- **R3 ledger:** frozen (DONE) **T1, T2, T3, T4, T5, T6, T7, T8, T11, T12**; revised **T9, T10**
  (reset → pending); new **T13, T14, T15, T16**. **No FROZEN `Messages.kt`/`BinaryCodec`/T8
  change** (GATT framing is transport-layer).
- **R2 ledger (history):** frozen (DONE) **T1, T2, T3, T4, T5, T6, T7, T11**; revised **T8, T9**
  (reset → pending); new **T12**; unchanged-pending **T10**.
- **R1 ledger (history):** frozen **T1, T2**; revised **T3, T7, T8, T9**; new **T11**;
  unchanged **T4, T5, T6, T10**.
