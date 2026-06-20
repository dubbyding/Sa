# TASKS — ble-mesh-intercom v1

> 10 tasks across 5 waves. Difficulty→role→model: easy→junior→haiku,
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

## T3 — Security: EC keypair, sign/verify, peer-key + pairing store

- **id:** T3
- **status:** pending
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W1
- **depends_on:** [T1, T2]
- **outcome:** Implement the `security` layer: session-scoped EC keypair generation
  (in-memory only, no cross-session persistence in v1), `sign(canonicalBytes)`,
  `verify(sourceId, canonicalBytes, signature)`, an in-memory peer-public-key store
  keyed by `deviceId`, and `PairingPacket` install (store received public key).
  Signing operates on the T2 canonical bytes. Invalid/missing signature → caller
  must drop (verify returns false; do not throw for a bad signature). Unit tests:
  sign→verify round trip, tampered-bytes rejection, unknown-peer rejection,
  missing-signature rejection.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/security/KeyManager.kt`
  - `app/src/main/java/com/rajmaharjan/security/PacketSigner.kt`
  - `app/src/main/java/com/rajmaharjan/security/PeerKeyStore.kt`
  - `app/src/test/java/com/rajmaharjan/security/PacketSignerTest.kt`
  - `app/src/test/java/com/rajmaharjan/security/PeerKeyStoreTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** HIGH — crypto correctness; privacy-critical; GUARDS Auth/Permissions
  (security layer is the crypto authority; never log key material).
- **acceptance_checks:** AC-15 (keypair gen + session persist), AC-16 (pairing
  exchange + store by deviceId), AC-17 (sign outgoing), AC-18 (verify + drop on
  invalid/missing), AC-19 (verify uses stored sourceId key — relay never re-signs).
- **rollback_notes:** New files; delete to revert. Contract is freshly introduced;
  no prior consumers. Re-run security-review on any later change.
- **reviewer_path:** Reviewer + Lead + Architect + security-review (mandatory).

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

## T7 — Connection: peer/RSSI registry + auto-reconnect scheduling

- **id:** T7
- **status:** pending
- **difficulty:** medium
- **role:** mid-implementer
- **model:** sonnet
- **parallel_group:** W3
- **depends_on:** [T2]
- **outcome:** Implement the `connection` layer: a peer registry tracking
  connected/known peers and their **RSSI** (exposed via a routing-cost input
  interface consumed by T4), disconnect detection, and **auto-reconnect
  scheduling** with backoff + dedupe for flapping peers (GUARDS Retries/Timeouts:
  define scope, limit, backoff, failure outcome). Reconnect must **not** re-run the
  pairing handshake for known peers. Driven by an abstract BLE-event source
  (interface) so it is JVM-unit-testable without real GATT; the real source is
  provided by `ble` (T8). Unit tests: disconnect → schedules reconnect; return →
  resume without re-pair; RSSI exposed for routing cost.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/connection/PeerRegistry.kt`
  - `app/src/main/java/com/rajmaharjan/connection/ReconnectScheduler.kt`
  - `app/src/main/java/com/rajmaharjan/connection/ConnectionEvents.kt`
  - `app/src/test/java/com/rajmaharjan/connection/PeerRegistryTest.kt`
  - `app/src/test/java/com/rajmaharjan/connection/ReconnectSchedulerTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** MEDIUM — async lifecycle; reconnect storms; idempotency of reconnect
  scheduling (GUARDS).
- **acceptance_checks:** AC-2 (detect disconnect + schedule reconnect, no user
  action), AC-3 (re-establish on return without re-pairing), AC-4 (track RSSI per
  peer, expose for routing cost).
- **rollback_notes:** New files in own package; delete to revert.
- **reviewer_path:** Reviewer + Lead.

---

## T8 — BLE: GATT advertise/scan/connect lifecycle + RSSI behind a transport seam

- **id:** T8
- **status:** pending
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W3
- **depends_on:** [T7]
- **outcome:** Implement the `ble` layer wrapping `BluetoothAdapter`/`BluetoothGatt`:
  BLE advertisement, scan/discovery, GATT connect/disconnect lifecycle, and RSSI
  callbacks — **emitting the `connection` event contract** (the `ConnectionEvents`
  source from T7) so `connection` stays platform-free. Keep a **testable transport
  seam**: the GATT-touching code sits behind an interface so connection/routing
  logic is unit-testable while the real impl is exercised only on-device. Never
  block binder/GATT callback threads — hand off to a coroutine dispatcher
  (kotlin/android standards). Reconnect to known peers without re-pairing prompts
  after first setup. Instrumented coverage for real GATT is **optional/device-gated**.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/ble/BleTransport.kt`
  - `app/src/main/java/com/rajmaharjan/ble/GattConnectionManager.kt`
  - `app/src/main/java/com/rajmaharjan/ble/BleAdvertiser.kt`
  - `app/src/test/java/com/rajmaharjan/ble/BleTransportTest.kt`
  - `app/src/androidTest/java/com/rajmaharjan/ble/GattConnectionInstrumentedTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
  - `{ cwd: ., cmd: ./gradlew :app:connectedDebugAndroidTest }`  *(OPTIONAL / device-gated — real BLE GATT; skip when no device/emulator)*
- **risk:** HIGH — stateful GATT, binder-thread callbacks, firmware-dependent;
  pairing surface (GUARDS Auth/Permissions).
- **acceptance_checks:** AC-1 (discover + GATT connect without manual pairing after
  first setup), AC-2/AC-3 (drop + reconnect via emitted events to `connection`),
  AC-4 (RSSI callbacks feed `connection`).
- **rollback_notes:** New files in own package; delete to revert. The instrumented
  test is additive and non-blocking when no device is present.
- **reviewer_path:** Reviewer + Lead + security-review (mandatory — pairing/lifecycle
  surface).

---

## T9 — Wiring: mesh-node assembly + foreground service

- **id:** T9
- **status:** pending
- **difficulty:** hard
- **role:** lead-engineer
- **model:** opus
- **parallel_group:** W4
- **depends_on:** [T3, T4, T5, T6, T7, T8]
- **outcome:** Wire the layers into a `MeshNode` orchestrator and a long-running
  **foreground service** hosting ongoing BLE scan/connect + mic capture. Inbound
  path: ble→connection→deserialize→**verify signature (drop on invalid)**→channel
  decide→(play and/or relay with TTL decrement)→ble. Outbound: capture→codec→
  build AudioPacket→**sign**→serialize→route next-hop→ble. Lifecycle-scoped
  coroutines, no `GlobalScope`; tear down on stop. This is the integration seam —
  no new layer logic, just composition against the frozen contracts.
- **affected_files:**
  - `app/src/main/java/com/rajmaharjan/MeshNode.kt`
  - `app/src/main/java/com/rajmaharjan/MeshForegroundService.kt`
  - `app/src/test/java/com/rajmaharjan/MeshNodeTest.kt`
- **verify_commands:**
  - `{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }`
- **risk:** MEDIUM (integration) — must not swallow failures in security/BLE/routing
  (GUARDS Observability); preserve verify-before-side-effect ordering.
- **acceptance_checks:** Integrates AC-17/AC-18 (sign out / verify+drop in),
  AC-8/AC-10 (TTL + forward-fail in the relay path), AC-11..14 (channel decision in
  the inbound path), AC-22 (service keeps capture alive across reconnect).
- **rollback_notes:** New files at package root; delete to revert. Depends on all
  layers — must roll back after them if reverting the whole build.
- **reviewer_path:** Reviewer + Lead.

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

## Wave / Parallel-Group Summary

| Group | Tasks | Size | Depends on prior wave |
|---|---|---|---|
| W0 | T1 → T2 (series) | 1 at a time | — |
| W1 | T3 | 1 | T1, T2 |
| W2 | T4, T5, T6 (parallel) | **3** | T2 (+ T3 merged) |
| W3 | T7, then T8 | 2 (T8←T7) | T2 |
| W4 | T9 → T10 (series) | 1 at a time | all |

- **Total tasks:** 10 — **hard:** 6 (T1, T2, T3, T4, T8, T9); **medium:** 4 (T5, T6, T7, T10); **easy:** 0.
- **Max parallel group size:** 3 (W2). Within the default cap of 4.
