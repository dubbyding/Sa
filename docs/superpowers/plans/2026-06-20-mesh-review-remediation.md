# Mesh Intercom — Full Review Remediation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Close every remaining HIGH/MEDIUM/LOW finding from the branch review (the 5 CRITICALs are already fixed). Release-config items (targetSdk bump, R8 minify, signing) are explicitly OUT by user decision.

**Architecture:** Layer-grouped remediation. Each task owns one layer's files (disjoint), is independently testable, and commits subject-only. High-risk concurrency/BLE/crypto edits verify behavior against code; shared-symbol edits run GitNexus impact first.

**Tech Stack:** Kotlin, Android `app` module, JUnit4 JVM tests, `java.nio.ByteBuffer` codec, ECDSA P-256 (JCA), Coroutines.

## Global Constraints

- `canonicalBytes` is the signed region; excludes `signature` + mutable `ttl`; includes `packetId` (already landed). Do not alter the signed byte order.
- Verify-before-side-effect on inbound audio; dedup runs post-verify (already landed) — keep that order.
- `payload`/`signature`/`publicKey` ByteArrays immutable-by-contract; relay shares arrays via `copy(ttl-1)`.
- Layer ownership intact; protocol/wire constants pinned (tags, AckStatus ordinals, scalar widths).
- `MeshNode`, `RoutingEngine`, `RoutingTable`, `ChannelRegistry`, `ReconnectScheduler` are documented single-threaded-by-caller — but several are reached from BLE binder callbacks; where the review found a real concurrent path, make the structure thread-safe rather than only documenting.
- Build/verify: `./gradlew :app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`. Instrumented tests compile-checked only.
- Commits subject-only, explicit paths, no trailers/AI attribution. Branch `feature/ble-mesh-intercom`.
- OUT OF SCOPE (user): targetSdk 34→35, R8 minify, release signing config. Do not touch `app/build.gradle.kts` signing/minify/sdk.
- DEFERRED WITH NOTE (architectural, not a bug — record in report, do not implement): full `KeyManager` migration to AndroidKeyStore (breaks the documented session-scoped, JVM-testable design; v2 decision).

---

### Task 6: Serialization hardening

**Files:** `serialization/BinaryCodec.kt`, `serialization/Messages.kt`; tests `serialization/BinaryCodecTest.kt`.

Findings to close:
- MED `BinaryCodec.kt:237` — `ArrayList<Neighbour>(count)` preallocates up to 65535 from attacker count. Fix: cap initial capacity: `ArrayList<Neighbour>(minOf(count, buf.remaining() / (8 + 4)))` (the byte-budget check already precedes it; this just bounds the preallocation).
- MED `BinaryCodec.kt:114` — `encode(RoutingAnnouncement)` size computed in Int (`size * 12`). The `MAX_NEIGHBOURS` (0xFFFF) guard precedes it so it cannot overflow today; harden by computing `size` with `Long` arithmetic and asserting it fits `Int` before `newBuffer`, defense-in-depth.
- MED `Messages.kt:116` — AudioPacket read-only ByteArray contract is convention-only. Fix (non-breaking): add KDoc-referenced accessor `fun payloadCopy(): ByteArray = payload.copyOf()` is NOT wanted (relay shares arrays). Instead add a clear `@JvmField`-free note is already present — so the actionable fix is a test asserting the relay-share contract holds (`copy(ttl=...)` shares the same payload reference) so a future refactor that breaks it fails. Add that test.
- MED `BinaryCodecTest.kt` — add negative-path tests: (a) two-blob AudioPacket where payload consumes all remaining leaving signature-length-prefix truncated → expect `SerializationException`; (b) `encode` oversize: a `PairingPacket`/`AudioPacket` blob `> MAX_BLOB_LENGTH` throws, and `RoutingAnnouncement` with `> MAX_NEIGHBOURS` throws.
- LOW `BinaryCodec.kt:181` — add a known-answer golden-vector test for `canonicalBytes` (hand-computed bytes for a fixed packet incl. packetId) so any field-order/endianness regression is caught.
- LOW `BinaryCodec.kt` — the `getUnsignedShort`/`getBlob` remaining-bytes comparisons use consistent `>`; verify and leave a one-line comment if already consistent (no code change if so).

- [ ] **Step 1:** Run impact: `impact({target:"decodeRouting",direction:"upstream",repo:"Sā"})` and `impact({target:"canonicalBytes",direction:"upstream",repo:"Sā",summaryOnly:true})`; note blast radius in the report.
- [ ] **Step 2:** TDD each finding: write the failing test, then the fix. New tests: oversize-encode throws, two-blob truncation throws, capacity cap (behavioral — a forged count with no body still throws without OOM), canonicalBytes golden vector, relay-array-share contract.
- [ ] **Step 3:** `./gradlew :app:testDebugUnitTest --tests "*serialization*"` → PASS.
- [ ] **Step 4:** Commit `fix(serialization): bound preallocation and add negative-path + golden coverage`.

---

### Task 7: Security hardening

**Files:** `security/KeyManager.kt`, `security/PacketSigner.kt`; tests `security/KeyManagerTest.kt` (new), `security/PacketSignerTest.kt`.

Findings:
- MED `KeyManager.kt:73` — pin the entropy source: `generator.initialize(ECGenParameterSpec(CURVE_NAME), SecureRandom())` (add `import java.security.SecureRandom`).
- MED `KeyManager.kt:39-77` — add a `destroy()`/teardown that drops the private-key reference (and calls `PrivateKey.destroy()` inside `runCatching`, since most JCA keys throw `DestroyFailedException`). Wire it where the key's owner tears down if such a hook exists; otherwise expose it and note the caller. DEFER full AndroidKeyStore migration (note in report).
- MED `PacketSigner.kt:72` — `verify` keeps returning `false` on failure, but distinguish an unexpected provider/JCA error from a normal bad signature: catch `SignatureException`/`IllegalArgumentException` → return false silently; for any other `Exception` → return false BUT invoke an injected `onUnexpected: (Throwable) -> Unit = {}` observability hook (no secrets) so a crypto outage is not indistinguishable from a bad signature. Keep the default no-op so existing callers compile.
- LOW (new) `KeyManagerTest.kt` — assert: generated key curve is `secp256r1`/P-256; `publicKeyEncoded` returns a defensive copy (mutating the returned array does not affect a second call); two `KeyManager` instances produce different keys.
- HIGH(doc) `PacketSigner` — add a KDoc note that `sourceId` authenticity rests entirely on the install gate and that key rotation transfers signing authority (observability already exists via pairing sink). Doc-only.

- [ ] **Step 1:** Impact: `impact({target:"PacketSigner",direction:"upstream",repo:"Sā",summaryOnly:true})`; `context({name:"KeyManager",repo:"Sā"})` to find the teardown owner.
- [ ] **Step 2:** TDD: KeyManagerTest first (curve + defensive copy), then SecureRandom pin; PacketSigner unexpected-error hook test (inject a signer that throws a non-signature exception → verify returns false AND the hook fires).
- [ ] **Step 3:** `./gradlew :app:testDebugUnitTest --tests "*security*"` → PASS.
- [ ] **Step 4:** Commit `fix(security): pin EC entropy, surface unexpected verify errors, add KeyManager tests`.

---

### Task 8: BLE transport lifecycle (AndroidBleTransport)

**Files:** `ble/AndroidBleTransport.kt`; tests under `ble/` where a JVM seam exists (much is `@SuppressLint` platform code — compile + assemble are the gate).

Findings:
- HIGH `:219-220` — `connect()` stores the GATT handle only after `connectGatt` returns; a binder-thread `STATE_DISCONNECTED` can run cleanup before the assignment, re-inserting a leaked handle. Fix: register the connection/intent before/atomically with connect, or guard the callback's `remove` against an unregistered handle and ensure the post-return assignment cannot resurrect a closed handle (e.g. track a per-handle closed flag; if closed before assignment, close again and do not store).
- HIGH `:223-227`/`:296-300` — double-close: `disconnect()` does `disconnect()`+`close()` while the callback path also `close()`s. Fix: per-`BluetoothGatt` `AtomicBoolean closed`; close exactly once; all paths check-and-set before `close()`.
- MED `:205-211` — `startScan`/`stopScan` not idempotent (contract says idempotent). Fix: a `scanning` flag like `BleAdvertiser`; no-op redundant start/stop.
- MED `:185`/`:299` — `stop()` closes handles without `disconnect()` first. Fix: `disconnect()` then `close()` per handle (respecting the once-guard).
- LOW `:340-345` — `advertiseCallback.onStartFailure` swallows `errorCode`. Fix: surface it via an existing observability/log hook so a permanently-failing advertise is visible.

- [ ] **Step 1:** Impact: `context({name:"AndroidBleTransport",repo:"Sā"})`; identify every `close()`/`gattConnections` mutation site.
- [ ] **Step 2:** Implement the once-close guard + idempotent scan flag + connect/cleanup race fix + disconnect-before-close + advertise error surfacing. Add JVM tests for any logic extractable without the platform (e.g. the idempotent-scan flag if behind a seam); otherwise document manual verification.
- [ ] **Step 3:** `./gradlew :app:testDebugUnitTest --tests "*ble*"` and `:app:assembleDebug` → PASS.
- [ ] **Step 4:** Commit `fix(ble): close GATT once, idempotent scan, fix connect/cleanup race`.

---

### Task 9: BLE data plane + framing + bond policy

**Files:** `ble/MeshGattDataPlane.kt`, `ble/GattFrameFramer.kt`, `ble/SecureBondPolicy.kt`; tests `ble/GattFrameFramerTest.kt`, `ble/BleTransportTest.kt`.

Findings:
- HIGH `MeshGattDataPlane.kt:293-316` — GATT server declares NOTIFY + writable CCCD but has no `onDescriptorWriteRequest` (CCCD write with `responseNeeded` times out) and never calls `notifyCharacteristicChanged`. Fix: override `onDescriptorWriteRequest` to ACK the CCCD (sendResponse GATT_SUCCESS) and track subscribers; implement the server→client notify push via `notifyCharacteristicChanged` for the outbound path that currently assumes notify works.
- MED `MeshGattDataPlane.kt:251-261` — outbound `link` does unbounded `writeCharacteristic` (WRITE_TYPE_NO_RESPONSE) with no result check; full queue silently drops fragments. Fix: check the write result; on failure queue/pace (await `onCharacteristicWrite`) or at minimum drop-and-log so loss is observable.
- MED `MeshGattDataPlane.kt:122,220,236` — `payloadBudgets` keyed by `BluetoothGatt`, removed only via `onClientDisconnected`; a missed disconnect leaks the entry. Fix: evict on the same disconnect path the transport uses and clear all on `stop()`.
- LOW `MeshGattDataPlane.kt:304-308` — server ACKs every write with `GATT_SUCCESS` before checking the characteristic UUID. Fix: send the response after the UUID check; return an error status for unknown characteristics.
- LOW `GattFrameFramer.kt:323` — partial-assembly `updatedAtMillis` refreshed on every fragment (slow-drip keeps a slot alive forever). Fix: anchor TTL to first-fragment (creation) time, or cap total assembly lifetime independent of recency. Add a test for the slow-drip case.
- MED `SecureBondPolicy.kt:72-80` — default `authenticatedLink()` probe is `{ false }`; if on-device wiring omits a real probe, every bond is dropped → bonding inert. Fix: VERIFY the wiring in `AndroidBleTransport`/`MeshAssembly` supplies a real `linkIsAuthenticatedSecure` probe; if it does not, wire one; document the finding's resolution in the report.

- [ ] **Step 1:** Impact: `context({name:"MeshGattDataPlane",repo:"Sā"})`, `context({name:"SecureBondPolicy",repo:"Sā"})`; trace the bond-probe wiring end to end and state in the report whether it was already real or you wired it.
- [ ] **Step 2:** TDD the framer slow-drip TTL anchor (JVM-testable). Implement the CCCD/notify path, write-result flow control, budget eviction, post-UUID ACK on the platform side (compile/assemble gate). Wire/confirm the bond probe.
- [ ] **Step 3:** `./gradlew :app:testDebugUnitTest --tests "*ble*"` and `:app:assembleDebug` → PASS.
- [ ] **Step 4:** Commit `fix(ble): implement CCCD notify path, fragment flow control, framer lifetime cap`.

---

### Task 10: Routing / channel / connection correctness + concurrency

**Files:** `routing/RoutingEngine.kt`, `routing/RoutingTable.kt`, `connection/ReconnectScheduler.kt`, `connection/PeerRegistry.kt`, `channel/ChannelRegistry.kt`; tests under `routing/`, `connection/`, `channel/`.

Findings:
- HIGH `RoutingTable.kt:71` — `routes` plain `HashMap` mutated by upsert/remove/pruneExpired while `relay()` reads; reached off BLE callbacks. Fix: back with `ConcurrentHashMap` (PeerRegistry already does) OR enforce single-thread via the assembly and document; prefer `ConcurrentHashMap` since the access is genuinely concurrent. Add a concurrency test (parallel upsert + prune + nextHop).
- HIGH `ReconnectScheduler.kt:148-163` — `pump()` writes `states[deviceId]=...` while iterating `states.entries` → undefined even single-threaded. Fix: iterate a snapshot (`states.entries.toList()`) or collect mutations and apply after the loop. Add a test that pumps many simultaneously-due peers.
- MED `RoutingEngine.kt:215` — `relay()` never drops when `sourceId == selfId` or when nextHop == arrival link (no data-plane split-horizon). Fix: drop when `packet.sourceId == selfId`; if the arrival link is available to relay, drop when nextHop equals it. (The MeshNode dedup already breaks loops, but split-horizon is cheaper and defense-in-depth.)
- MED `ReconnectScheduler.kt:119,161` — no backoff jitter → synchronized retry waves. Fix: add bounded randomized jitter to `nextDueMillis` (inject a `jitter: () -> Long` or a seeded RNG so it stays testable/deterministic in tests).
- MED `RoutingEngine.kt:240` — `sequenceNumber` is generated/wrapped but `applyAnnouncement` ignores it; a stale/replayed lower-seq announcement applies as fresh. Fix: track last-seen seq per sender and reject older-or-equal (handle wrap with a window), OR if v1 intentionally ignores it, remove the false ordering guarantee from the docs. Prefer consuming it (reject `<=`).
- MED `RoutingTable.kt:176` — `pruneExpired` assumes monotonic clock; a wall-clock step-back makes routes never expire. Fix: bind the route clock to a monotonic source in the assembly wiring (it already has `MonotonicClock`), and/or guard the subtraction; document the contract.
- LOW `ReconnectScheduler.kt:197` — `saturatedAdd` guards positive overflow only; document `b >= 0` precondition (callers honor it) or guard both directions.
- LOW `PeerRegistry.kt:103` — `connectedPeers()/bondedPeers()` allocate a fresh Set per call (hot path). Fix: minor — acceptable; add a comment or cache only if cheap. Low priority.
- LOW `ChannelRegistry.kt:65` — `kinds` map unbounded; channel kind is attacker-assertable. Fix: add a `MAX_CHANNELS` cap consistent with `RoutingTable.MAX_ROUTES`.

- [ ] **Step 1:** Impact: `impact` upstream on `RoutingTable`, `ReconnectScheduler`, `RoutingEngine` (`summaryOnly:true`, `repo:"Sā"`); warn in report if HIGH/CRITICAL.
- [ ] **Step 2:** TDD: concurrency test for RoutingTable; many-due-peers pump test; split-horizon (sourceId==self dropped) test; jitter test (with injected RNG, due time lands in `[base, base+jitterMax)`); sequence-number staleness test (lower seq rejected); channel cap test. Then implement.
- [ ] **Step 3:** `./gradlew :app:testDebugUnitTest --tests "*routing*" --tests "*connection*" --tests "*channel*"` → PASS.
- [ ] **Step 4:** Commit `fix(routing): thread-safe tables, split-horizon, backoff jitter, seq staleness, channel cap`.

> Note: this task touches three layers but they are tightly coupled by the pump/relay flow; splitting would fragment the concurrency reasoning. Keep as one task.

---

### Task 11: App / service / audio lifecycle

**Files:** `MeshForegroundService.kt`, `MeshAssembly.kt`, `MeshNode.kt` (broadcast send), `audio/AudioPipeline.kt` + the device-backed capture/playback seams in `MeshForegroundService`, `AndroidManifest.xml`, a new notification drawable. Tests `MeshAssemblyTest.kt`, `MeshNodeTest.kt`, `audio/`.

Findings:
- HIGH `MeshForegroundService.kt:112` — `startMesh()` (builds factories, AudioRecord/AudioTrack, GATT server, scan/advertise) runs synchronously on the main thread in `onStartCommand`. Fix: keep `startForeground` synchronous; move `startMesh()` onto `callbackWorker`/`meshScope` (off main). Ensure teardown still races-safe.
- HIGH (audio) — `AudioTrack`/`AudioPlayback` never released: `MeshAssembly.stop()` closes `capture` only. Fix: make the playback seam `AutoCloseable` (`track?.stop(); track?.release()`), expose it from the assembly, close it in `stop()` (mirror the `capture as? AutoCloseable` line at `MeshAssembly.kt:372`).
- HIGH — no wakelock; 20ms capture pump on `Dispatchers.Default` is Doze-throttled, defeating backgrounded capture (AC-22). Fix: declare `WAKE_LOCK` in manifest; acquire a `PARTIAL_WAKE_LOCK` while the mesh is active (in the service start path), release in `onDestroy`/`stopMesh`.
- HIGH `MeshAssembly.kt:325-329` — capture pump `delay(20)` on top of blocking `AudioRecord.read` → systematic under-read; and spins when not recording. Fix: drive cadence off the blocking read (remove the fixed extra delay on the capture path), or size the period to frame-duration minus read latency. Keep a small yield so cancellation works.
- MED (the verified self-send) `MeshAssembly.kt:328` + `MeshNode.captureAndSend` — `destinationId = selfId` → `nextHop(selfId)` null → voice never leaves. Fix: introduce a reserved group/broadcast destination. Add `const val BROADCAST_DEVICE_ID: DeviceId = 0L` is risky (0 may be valid) — use a clearly-reserved sentinel like `DeviceId.MIN_VALUE` documented as the broadcast address. In `MeshNode.captureAndSend`, when `destinationId == BROADCAST`, flood the encoded signed frame to the connected peers (the capture pump must pass `connectedPeers` in, like `announce` does) instead of unicast `nextHop`. Update the pump to pass `registry.connectedPeers()` and the broadcast destination. Add a test: broadcast capture sends to every connected peer; a peer dedups via the existing packetId guard.
- MED `MeshForegroundService.kt:299,257`/`MeshAssembly.kt:226` — `AudioRecord` constructed in a field initializer before the `hasAudioPermission()` gate. Fix: construct the `AudioRecord` lazily only after the audio grant holds.
- MED `MeshForegroundService.kt:274` — notification uses private platform drawable `stat_sys_data_bluetooth`. Fix: add an app-owned monochrome vector `@drawable/ic_mesh_notification` and use it.
- MED `MeshForegroundService.kt:111-115` — false "active" notification when BLE adapter null / grants missing and nothing starts. Fix: reflect actual state (or `stopSelf` when nothing can start; the new perm-gate already stops on missing grants — extend to adapter-null/no-subsystem-started).
- MED `AndroidManifest.xml:19` — `ACCESS_COARSE_LOCATION` unused and unbounded. Fix: remove it (FINE is bounded `maxSdkVersion=30`; COARSE is not used by `PermissionGate`).
- MED `MeshAssembly.kt:362-379` — `stop()` cancels pump jobs without `join`; an in-flight pump can touch nulled collaborators. Fix: make `stop()` `join` the jobs (suspend) or guard pump bodies against null/cancellation before touching `transport`/`dataPlane`.
- LOW `MeshForegroundService.kt:77,84` — `defaultDispatcher`/`meshScope` claim injectable but aren't. Fix: either add an injection seam (test constructor/overridable) or correct the KDoc to drop the claim. Prefer correcting the doc (minimal).
- LOW (capture) — `readFrame()` self-starts recording in `runCatching`; a permanent failure spins silently. Fix: surface a one-time capture-init failure via the existing drop/log sink.
- LOW `AndroidManifest.xml:35` — `allowBackup="true"`. Fix: set `allowBackup="false"` (security app, in-memory key).

- [ ] **Step 1:** Impact: `impact({target:"captureAndSend",direction:"upstream",repo:"Sā"})` and `context({name:"MeshAssembly",repo:"Sā"})` before the broadcast change.
- [ ] **Step 2:** TDD the JVM-testable pieces in `MeshNode`/`MeshAssembly`: broadcast flood (sends to each connected peer), playback seam closed on stop, AudioRecord lazily created after grant, stop() joins pumps. Platform-only pieces (wakelock, notification icon, off-main start) are compile/assemble-gated; add the manifest + drawable.
- [ ] **Step 3:** `./gradlew :app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug` → PASS.
- [ ] **Step 4:** Commit grouped: `fix(app): broadcast capture, release audio, wakelock, off-main start, manifest hardening`.

---

### Task 12: Final verification + impact sweep

- [ ] **Step 1:** `./gradlew :app:testDebugUnitTest` → all PASS.
- [ ] **Step 2:** `./gradlew :app:lintDebug` → no new errors.
- [ ] **Step 3:** `./gradlew :app:assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 4:** Refresh GitNexus (`node .gitnexus/run.cjs analyze`) and confirm no unexpected symbol drift; `detect_changes({scope:"compare",base_ref:"main"})`.

---

## Deferred (recorded, not implemented)

- Full `KeyManager` → AndroidKeyStore migration (v2 arch; breaks session-scoped JVM-testable design).
- Release config: targetSdk 35, R8 minify, signing (user-excluded).
- Pure-perf LOW `PeerRegistry.connectedPeers()` allocation churn (acceptable; comment only).

## Self-Review

- **Coverage:** every non-CRITICAL finding from the 5 review passes maps to T6–T11 (or the Deferred list). Self-send → T11 (verified real). Concurrency HIGHs (RoutingTable, ReconnectScheduler) → T10. BLE HIGHs (connect race, double-close, CCCD) → T8/T9. Audio/FGS HIGHs → T11.
- **Type consistency:** `BROADCAST_DEVICE_ID: DeviceId` defined once (T11) and used by both the pump and `captureAndSend`; `onUnexpected: (Throwable)->Unit` default no-op (T7) consistent at definition + call.
- **Placeholder scan:** approach + file:line + fix given per finding; concrete code shown for the non-obvious ones (capacity cap, saturatedAdd, broadcast sentinel). Remediation-sweep style (implementers read current code for exact context) is a deliberate deviation from verbatim-everywhere, justified by breadth.
