# GOAL — ble-mesh-intercom v1

## Problem Statement

Riders in a group have no practical, infrastructure-free voice intercom. Consumer BLE intercoms are expensive, proprietary hardware. Stock Android Bluetooth offers no mesh or relay. The Sā app solves this by turning a commodity Android phone into a self-healing BLE mesh node: phones discover each other, route compressed voice audio across multiple hops, enforce channel privacy, and authenticate every packet — all without cellular data or a central server.

There is no prior implementation. This build establishes every foundational layer: BLE lifecycle, connection management, distance-vector routing, channel play/relay logic, EC signing, audio capture + playback, and binary serialization. Every subsequent feature in the app will build on the contracts and boundaries defined here.

---

## Target Outcome

By the end of v1:

- Two or more paired Android phones form a BLE mesh, exchange routing announcements, and route audio packets across hops using a distance-vector table.
- Riders can speak on a **group channel** (all nodes play and relay) or a **private channel** (only the addressed recipient plays; all hops relay silently).
- Every audio packet is signed by the originating device; relays pass the signature untouched; recipients verify and drop packets with invalid signatures.
- Known peers reconnect automatically after a dropout, without user intervention and without re-running the pairing handshake.
- All four message types (RoutingAnnouncement, AudioPacket, AckPacket, PairingPacket) serialize to and deserialize from a compact binary format without information loss.
- The seven-layer package structure (`ble`, `connection`, `routing`, `channel`, `security`, `audio`, `serialization`) is in place with clear ownership boundaries and stable internal contracts.

---

## In-Scope (v1)

- **`ble`**: BLE advertisement, GATT server/client setup, device discovery, connect/disconnect lifecycle, RSSI callbacks.
- **`connection`**: Peer tracking (connected/known), RSSI state, auto-reconnect scheduling, disconnect detection.
- **`routing`**: Distance-vector routing table, periodic `RoutingAnnouncement` broadcast, route installation from neighbour advertisements, TTL decrement and drop-at-zero, route expiry on stale entries, forward-fail discard.
- **`channel`**: Channel subscription registry, play-vs-relay decision per received packet, group channel (play + relay), private channel (relay-only for non-recipient nodes).
- **`security`**: EC keypair generation (session-scoped; no cross-session persistence in v1), **authenticated** `PairingPacket` exchange, per-packet signing with private key, signature verification with stored peer public key, drop-on-invalid. **(R1) Authenticated pairing is IN scope:** key installation is gated on an OS-authenticated **BLE bond** (`BOND_BONDED`) binding the `deviceId` to an authenticated identity — no unauthenticated `PairingPacket` may install/overwrite a key (AC-28/AC-29); peer keys are enforced to **P-256** (AC-30). **(R2) Authenticated DeviceId↔identity binding is IN scope:** the mesh `DeviceId` trusted by the install gate must equal **`H(publicKey)`** (the **first 8 bytes of `SHA-256`, big-endian**, of the P-256 SubjectPublicKeyInfo); a `PairingPacket` whose `deviceId != H(publicKey)` installs nothing even when bonded (AC-31). This closes the advertised-DeviceId impersonation that the bond alone did not stop. Enforced as a pure validation rule in `security` (`DeviceIdAuthenticator`), **composed at the security authority (R3, `IdentityBoundPairingAuthority`, AC-38)** so a direct caller cannot bypass it — **no wire-format change**.
- **`ble` / `connection` (R1+R2, pairing seam)**: drive Android **BLE bonding** via a **concrete, device-gated `AndroidBleTransport`** (R2 — `createBond`, an `ACTION_BOND_STATE_CHANGED` receiver, LE Secure Connections) in `ble`; emit bond events into `connection` **only on a real `BOND_BONDED`** (R2 — `onBonded`/`onBondRemoved` private; AC-32/AC-33); expose an authoritative `isBonded(deviceId)` / bonded-address↔deviceId mapping consumed by `security`/wiring to gate key install (alongside the R2 `deviceId == H(publicKey)` check).
- **`audio`**: Microphone capture interface, compression interface (codec is **TBD** — a stub or interface placeholder is acceptable for v1; do not lock in a concrete codec), audio playback, graceful dropout handling.
- **`serialization`**: Binary encode/decode for all four message types; length-prefixed variable fields; typed exception on malformed input.
- **Android plumbing**: Runtime permission handling for BLE (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE`, `ACCESS_FINE_LOCATION` where required — **SDK-aware: included for API<31 BLE scan, R3**) and audio (`RECORD_AUDIO`); foreground service design for ongoing BLE + mic capture.
- **(R3) Device-runnable production runtime is IN scope.** v1 must run as a real mesh on-device, not just a verified foundation. This adds: (a) **production runtime assembly** — `MeshForegroundService` builds the real object graph (local identity `KeyManager`→`DeviceId:=H(own publicKey)`, the full layer graph, the GATT data plane), injects **real** observability sinks, consults `PermissionGate` before BLE/mic, runs the capture/route/reconnect pumps on `meshScope`, and tears down cleanly (AC-34); (b) a **GATT mesh-frame data plane** — a GATT characteristic (write + notify) carrying serialized frames behind the `MeshNode.PacketLink` seam, with transport-layer MTU fragmentation (**no wire-format change**) bridged to `MeshNode.onInbound`/`PacketLink` (AC-35); (c) **inbound `RoutingAnnouncement` dispatch** applying received routes via `RoutingEngine.applyAnnouncement` + periodic announcement emission (AC-36); (d) **`MainActivity`** requesting runtime permissions and starting the service (AC-37); (e) **AC-31 defence-in-depth** composed at the security authority (AC-38). **Instrumented / device-gated tests remain the verification boundary for real BLE and audio I/O**; the JVM-testable composition stays JVM-tested.
- **Tests**: JVM unit tests for routing (TTL, expiry, forward-fail), channel (play/relay decisions), serialization (round-trip for all 4 types, malformed-input error), and security (sign/verify, drop-on-invalid). Instrumented tests for BLE and audio are out of scope for v1 unless a device/emulator harness is available.

---

## Out-of-Scope (v1)

| Item | Reason / Future Work Reference |
|---|---|
| **Payload encryption** | Signing is sufficient for v1 per `plan.md §Security`. Encryption (shared session key or recipient-public-key encrypt) is explicitly deferred. |
| **Final codec choice + target bitrate** | Codec and bitrate are open questions in `plan.md §Open Questions`. The `audio` layer must expose a stable interface; the concrete codec is a future decision. |
| **Group-channel forwarding optimization** | Controlled multicast vs. limited flood is unresolved. v1 uses per-route unicast forwarding. |
| **Cross-session key + peer persistence** | Keys and peer identities are in-memory only for v1. App restart requires re-pairing. |
| **Replay attack prevention** | No nonce or timestamp in v1 message formats. The design should not structurally prevent adding this later. |
| **Out-of-band fingerprint confirmation** | v1 anchors pairing trust to the OS-authenticated **BLE bond** + the `deviceId == H(publicKey)` binding (no UI needed). Per-key OOB public-key fingerprint confirmation is deferred until a UI layer exists (R1 Decision D1). |
| **Wider DeviceId / full-fingerprint field** | v1 binds `DeviceId` (64-bit `Long`, FROZEN) to `H(publicKey)` via 64-bit truncation (R2 Decision D4). A *birthday* collision between honest peers is ~2³² and is **not** an impersonation vector. Widening the id space or adding a separate full-key-fingerprint wire field is future work (a FROZEN-contract change). |
| **Cross-session bond/identity persistence** | Bonds may persist at the OS level, but the app's in-memory `deviceId`↔bond mapping and peer keys are session-scoped in v1 (consistent with in-memory keys); re-pairing after app restart is accepted. |
| **Sequence-number wrap-around hardening** | `RoutingAnnouncement.sequenceNumber` overflow handling is deferred. |
| **UI / UX** | No user-facing UI is in scope for v1. The build is a library/service layer only. |
| **`AckPacket` emission** | v1 receives `AckPacket` and drops it observably (AC-39); it does not *emit* acks. Audio is loss-tolerant and routing uses periodic refresh — no v1 control message requires an ack. Ack-driven critical control flows are future work. |
| **Final UI / UX** | Still out of scope. R3 adds only a thin `MainActivity` permission-request → service-start handoff (AC-37); no feature UI. |
| **Instrumented BLE/audio tests (as the *sole* proof)** | Real on-device BLE/audio I/O (real GATT connect/RSSI/bonding/LE-SC, real `AudioRecord`/`AudioTrack`, the live `Service` lifecycle, real characteristic write/notify) is verified by **additive, device-gated instrumented tests** that are non-blocking when no device is present. They are the verification boundary for real hardware behaviour; the JVM-testable composition (framing, assembly seam, dispatch, gates) is JVM-tested and IS required. |

---

## Success Signal

v1 is complete when all of the following are true:

1. `./gradlew :app:testDebugUnitTest` passes with unit tests covering routing (TTL/expiry/forward-fail), channel (play/relay/group/private), serialization (round-trip + malformed), security (sign/verify/drop-invalid, **authenticated-pairing gate AC-28/AC-29, P-256 enforcement AC-30, DeviceId↔identity binding `deviceId == H(publicKey)` AC-31 incl. the adversarial victim-id+attacker-key negative test, bond-only-on-real-`BOND_BONDED` AC-32, authority-level defence-in-depth AC-38**), and **the R3 runtime composition: GATT framing fragment/reassemble round-trip incl. >1-MTU (AC-35), inbound `RoutingAnnouncement`-apply two-`MeshNode` end-to-end + `AckPacket` observable drop (AC-36/AC-39), `MeshAssembly` graph-build/teardown with real sinks + PermissionGate (AC-34), and the SDK-aware `PermissionGate` API<31 location branch**.
2. `./gradlew :app:lintDebug` passes with no new errors.
3. `./gradlew :app:assembleDebug` produces a debug APK that installs without manifest errors on API 31+ target.
4. All seven layer packages exist under `com.rajmaharjan` with their primary classes and interfaces in place.
5. The binary wire format for all four message types is documented in `.claude/context/data-models/` and matches the serialization implementation (DeviceId derivation worded **"first 8 bytes of SHA-256, big-endian"**, R3).
6. An architect or lead has confirmed the layer-boundary contracts and foreground-service design before `build-execute` begins.
7. **(R3) Device-runnable.** The shipped artifact forms a real mesh on-device: launching the app requests permissions and starts `MeshForegroundService`, which assembles the live object graph (local `DeviceId:=H(own publicKey)`), advertises/scans/connects, exchanges serialized frames over the **GATT data plane**, applies received `RoutingAnnouncement`s, and routes signed audio — with clean teardown. Verified by the JVM composition tests (AC-34/35/36) plus the additive **device-gated** instrumented tests for real BLE/audio I/O (non-blocking when no device).
