# USER_STORY — ble-mesh-intercom v1

## Raw Request

Source: `plan.md` (repo root) — _Bluetooth Mesh Audio Intercom — Design Document_.

Android (Kotlin) app creating a **BLE mesh network** for group voice communication,
aimed at riders travelling together. Each rider's earpiece connects over Bluetooth to
their phone; phones relay audio to one another, forming a self-healing mesh.

### Core use cases
- **Two riders**: point-to-point intercom with auto-reconnect when back in range.
- **Group (3–20+)**: audio broadcast to everyone on a shared group channel.
- **Private channel**: talk to one rider; intermediate devices relay but do not play.
- **Out-of-range relay**: if A and C can't reach each other, audio hops through B.

### Design goals & constraints
- Low energy → BLE, light control traffic.
- Secure → layer own crypto (per-device keypair signing) atop BLE.
- Self-healing mesh → routes update as devices join/leave/move.
- Auto-reconnect → known peers re-pair seamlessly.
- Scalable → ~20 devices without choking the network.

### Networking
- **Distance-vector routing** (RIP-style), not flooding. Periodic compact routing-table
  announcements; neighbours update + rebroadcast.
- Routing table: destination → next hop + cost.
- **TTL** per packet (decrement each hop, drop at 0); **route expiry** on stale entries;
  forward-fail → discard (optionally notify sender). Audio loss-tolerant; acks only for
  critical control messages.

### Channel system
- Every transmission tagged with **channelId**. Play only subscribed channels; relay
  regardless. Group = relay + play; private = only recipient plays, hops relay silently.

### Security
- Per-device public/private keypair (e.g. EC/ECDSA) at setup; public keys exchanged in
  pairing handshake. Sender signs each packet; final recipient verifies; relays pass
  signature untouched; invalid signature → drop. Encryption optional/deferred — **signing
  sufficient for v1**.

### Message formats (compact binary, length-prefixed)
- **Routing Announcement**: senderId, sequenceNumber, neighbourCount, neighbours[]{neighbourId, cost}
- **Audio Packet**: sourceId, destinationId, channelId, payload, signature, ttl
- **Acknowledgment**: senderId, packetId, status
- **Pairing**: deviceId, publicKey

### Audio pipeline
- Capture mic → compress (low-bitrate codec) → serialize Audio Packet → BLE send.
- Receive → deserialize → verify signature → (decrypt) → decompress → playback only if
  subscribed; otherwise relay only.

### Connection management
- Track connected peers + RSSI; auto-reconnect to known/paired devices without re-pairing;
  detect drops, pause/buffer audio, resume cleanly.

### Suggested layers (Kotlin packages under `com.rajmaharjan`)
1. `ble` — BLE comms (BluetoothAdapter/BluetoothGatt; discovery, pairing, connect/disconnect)
2. `connection` — connected peers + RSSI; auto-reconnect
3. `routing` — distance-vector tables, announcements, TTL, expiry
4. `channel` — subscriptions; play vs relay vs both
5. `security` — keypair gen, key exchange, sign/verify (+ optional encryption)
6. `audio` — capture, compression, playback
7. `serialization` — binary encode/decode for all message types

### Open questions / future work
- Audio codec + target bitrate for BLE.
- When to add payload encryption atop signing.
- Group-channel forwarding strategy (controlled multicast vs limited flood).
- Persistence of paired-device identities + keys across sessions.

---

_Sections below this line are filled by the PM sub-agent._

---

## User Story

**Primary (group intercom):**
As a rider in a group of 2–20+ people,
I want my phone to form a self-healing BLE mesh with the other riders' phones, relay compressed voice audio along the mesh, and let me speak on a group channel so everyone hears me,
so that I can communicate hands-free during a ride without relying on mobile data or a central server.

**Private channel:**
As a rider,
I want to speak on a private channel addressed to one specific rider so that intermediate relay devices forward the audio but do not play it,
so that I can have a side conversation without broadcasting to the whole group.

**Out-of-range relay:**
As a rider who has drifted out of direct BLE range of the group,
I want my audio to hop through intermediate riders' phones transparently,
so that I stay connected to the group intercom even when not directly reachable.

---

## Business Value

- Provides a **data-free, infrastructure-free** voice intercom for rider groups — no cellular signal required.
- Differentiates from consumer intercoms (Cardo, Sena) by running on a commodity Android phone the rider already carries.
- Establishes the **foundational mesh + security + audio pipeline** that every subsequent feature (encryption, larger groups, voice-activated PTT, navigation audio mixing) builds on.
- Reduces safety risk by enabling clear, continuous communication without requiring riders to handle devices.

---

## Acceptance Criteria

Each criterion is independently testable in unit or instrumented tests unless otherwise noted.

### BLE + Connection

- AC-1: Two paired devices discover each other via BLE advertisement and establish a GATT connection without manual pairing prompts after the first setup.
- AC-2: When a connected device drops out of range, the `connection` layer detects the disconnect and schedules reconnect attempts without user intervention.
- AC-3: When the dropped device returns to range, the `connection` layer re-establishes the GATT link and resumes normal operation without re-running the pairing handshake.
- AC-4: The `connection` layer tracks RSSI for every connected peer and exposes it for routing cost input.

### Routing

- AC-5: Each device periodically emits a `RoutingAnnouncement` containing its current neighbour list with costs; neighbours update their routing tables upon receipt.
- AC-6: A routing table entry for a destination D is installed when a neighbour advertises reachability for D; the entry records next-hop and cost.
- AC-7: A packet sent from A to C (where A–B–C is the only path) is correctly forwarded through B using the routing table — verified with a three-node unit test.
- AC-8: TTL field is decremented at every relay hop; a packet whose TTL reaches 0 is discarded and not forwarded further.
- AC-9: A routing table entry expires and is removed when no `RoutingAnnouncement` refreshing it arrives within the configured route-expiry window.
- AC-10: When a forward attempt fails (next hop no longer connected), the packet is discarded; it is not re-queued in a loop.

### Channel — Play vs Relay Decision

- AC-11: A device subscribed to a channel **plays** received audio for that channel.
- AC-12: A device **not** subscribed to a channel **relays** received audio for that channel without playing it.
- AC-13: Group channel: all devices relay **and** play.
- AC-14: Private channel: only the `destinationId` device plays; all relay hops forward silently (relay-only).

### Security

- AC-15: On first launch the `security` layer generates an EC keypair and persists it for the session (cross-session persistence is out of scope for v1).
- AC-16: **(SUPERSEDED by R1 — replaced by AC-28/AC-29.)** ~~During the pairing handshake, devices exchange a `PairingPacket` containing `deviceId` and `publicKey`; the received public key is stored keyed by `deviceId`.~~ The *key-transport* intent survives (a `PairingPacket` still carries `deviceId`+`publicKey`), but **store-on-receipt without authentication was a threat-model gap** (any peer could claim a victim's deviceId and install its own key → impersonation, codex finding #1). Install is now **authenticated-gated** — see AC-28/AC-29.
- AC-17: Every outgoing `AudioPacket` carries a `signature` field produced by signing the packet's canonical byte representation with the device's private key.
- AC-18: Every received `AudioPacket` has its `signature` verified against the stored public key of `sourceId`; packets with an invalid or missing signature are **dropped** and not relayed or played.
- AC-19: Relay nodes pass the `signature` field through **unmodified**; they do not re-sign.

### Security — Authenticated Pairing (added in R1, 2026-06-19)

- AC-28: A received `PairingPacket`'s public key is installed for its `deviceId` **only when that `deviceId` is bound to an authenticated BLE bond (`BOND_BONDED`)**. An unauthenticated/unbonded `PairingPacket` installs nothing and is rejected (observably, not silently). This closes the impersonation vector: an attacker cannot install a key under a victim's `deviceId` without an OS-authenticated bond it cannot forge.
- AC-29: Overwriting or rotating an already-installed identity key for a known `deviceId` requires a **current authenticated bond**. A bare unauthenticated `PairingPacket` can never overwrite an installed key.
- AC-30: A peer public key on **any EC curve other than secp256r1 / NIST P-256** is rejected by `PeerKeyStore` (install returns false, nothing stored), even when otherwise well-formed (codex finding #2).

### Security — Authenticated DeviceId↔Identity Binding (added in R2, 2026-06-19)

- AC-31: A received `PairingPacket`'s public key is installed **only when `deviceId == H(publicKey)`** — where `H(publicKey)` is the **first 8 bytes of `SHA-256`, big-endian** (the low-64-bits-of-the-digest convention pinned by `DeviceIdAuthenticator`) over the peer's P-256 X.509 SubjectPublicKeyInfo DER. A `PairingPacket` whose `deviceId` does **not** equal `H(publicKey)` installs nothing and is rejected, **even when the device is bonded**. This closes the impersonation vector that survived R1: an attacker that bonds on its own MAC while advertising a victim's `DeviceId` still cannot install a key under the victim's id, because it cannot produce a `publicKey` that hashes to the victim's `DeviceId` (preimage resistance). The full install gate is now **bonded (AC-28/29) AND P-256 (AC-30) AND `deviceId == H(publicKey)` (AC-31)** — all three required. JVM-testable in `security`, including the adversarial victim-id + attacker-key negative test.
- AC-32: `BleBondManager` emits `ConnectionEvent.Bonded` **only** through `onBondStateChanged(current = BONDED)` — a real OS `BOND_BONDED` transition. The `onBonded` / `onBondRemoved` methods are **private**; no caller can mint a bond fact on address-resolution alone (closes R2 finding #2).
- AC-33: BLE bonding is driven with **LE Secure Connections**; a legacy / unauthenticated pairing does **not** produce a `Bonded` event. The concrete `AndroidBleTransport` only forwards a `BONDED` transition as authenticated identity when the OS reports a Secure-Connections bond (device-gated; the pure-Kotlin policy guard is unit-checked where expressible).

### Runtime Assembly + GATT Data Plane (added in R3, 2026-06-19 — v1 is now device-runnable)

- AC-34 — **Service assembles + runs the mesh graph.** `MeshForegroundService.startMesh()` constructs the real object graph — local identity (`KeyManager` keypair → `DeviceId := H(own publicKey)`), `MeshNode` + `AndroidBleTransport` + `PeerRegistry` + `ReconnectScheduler` + `AuthenticatedPairingManager`/`IdentityBoundPairingAuthority` + `DeviceIdAuthenticator` + audio seams + the GATT data plane — injects **real** (non-no-op) observability sinks, consults `PermissionGate` before starting BLE/mic, launches the capture→send / periodic-routing / reconnect pumps on the lifecycle `meshScope`, and tears everything down cleanly on `stopMesh()`/`onDestroy` (scope cancelled, transport stopped, GATT server closed, no leak). The pure-Kotlin assembly/teardown is JVM-tested via a `MeshAssembly` seam; the real `Service` lifecycle is device-gated.
- AC-35 — **GATT data plane exchanges frames.** A serialized mesh frame written to the mesh-frame characteristic on one node is received by the peer and delivered to `MeshNode.onInbound` **byte-identical**, including correct reassembly of a frame larger than one BLE MTU. The data plane carries bytes only — it performs no signature verify, no channel decision, and no key install (those stay in `MeshNode`). The framing/reassembly logic is JVM-unit-tested; real GATT write/notify is device-gated.
- AC-36 — **Received announcements update routes end-to-end.** An inbound `RoutingAnnouncement` arriving through the real packet path (`MeshNode.onInbound`) is applied via `RoutingEngine.applyAnnouncement`, installing/refreshing routes (AC-5/AC-6) — proven by a two-`MeshNode` test (A's announcement installs a route in B; a later audio packet relays via the learned next-hop). Periodic announcement emission and route expiry / `removeRoutesVia`-on-disconnect run on `meshScope`. The announcement-apply path keeps `RoutingEngine`'s existing untrusted-input hardening (negative-cost / oversize / duplicate-dest drops).
- AC-37 — **App requests permissions + starts the service.** `MainActivity` requests the runtime permissions reported by `PermissionGate.missingPermissions()` (BLE + audio, SDK-aware) and, once granted, starts `MeshForegroundService` (`startForegroundService`). The app is reachable/runnable from the launcher; missing permissions are requested before start, not assumed; denial is handled gracefully.
- AC-38 — **AC-31 enforced at the security authority.** The `deviceId == H(publicKey)` binding is composed **inside** the `security` layer (a new `IdentityBoundPairingAuthority` wrapping `DeviceIdAuthenticator` + `AuthenticatedPairingManager`), so a caller invoking the pairing authority directly cannot install an id-mismatched key even without going through `MeshNode`. Adversarial victim-id + attacker-key packet → rejected at the authority, even when (faked) bonded. No FROZEN `PeerKeyStore` / `AuthenticatedPairingManager` source is edited; the strength of the gate (bonded AND P-256 AND `deviceId == H(publicKey)`) is unchanged — only its ownership moves into the crypto authority. JVM-tested.
- AC-39 — **`AckPacket` handled (dropped) observably in v1.** Inbound `AckPacket` is dispatched to an observable drop (not `else -> Unit`, not silently swallowed); `MeshNode.onInbound` is exhaustive over the four wire types. **Emitting acks is out of scope for v1** — audio is loss-tolerant and routing uses periodic refresh rather than acks (no critical control message in v1 needs one).

### Audio Pipeline

- AC-20: The `audio` layer captures microphone input and produces compressed audio frames suitable for BLE bandwidth (codec TBD — flagged open; integration test may use a mock codec).
- AC-21: Received audio frames are decompressed and routed to playback only when the channel subscription check (AC-11/AC-12) passes.
- AC-22: A microphone-capture dropout during a BLE reconnect does not crash the app; capture resumes when the link is restored.

### Serialization — Binary Round-Trip

- AC-23: `RoutingAnnouncement` serializes to binary and deserializes back to an identical object (round-trip unit test; covers `senderId`, `sequenceNumber`, `neighbourCount`, `neighbours[]{neighbourId, cost}`).
- AC-24: `AudioPacket` serializes to binary and deserializes back to an identical object (round-trip unit test; covers `sourceId`, `destinationId`, `channelId`, `payload`, `signature`, `ttl`).
- AC-25: `AckPacket` serializes to binary and deserializes back to an identical object (round-trip unit test; covers `senderId`, `packetId`, `status`).
- AC-26: `PairingPacket` serializes to binary and deserializes back to an identical object (round-trip unit test; covers `deviceId`, `publicKey`).
- AC-27: Deserializing a truncated or malformed byte buffer throws a typed exception and does not crash the app.

---

## Impacted Layers / Packages

| Package (`com.rajmaharjan.*`) | Affected ACs | Nature of Change |
|---|---|---|
| `ble` | AC-1, AC-2, AC-3, AC-4 | BLE advertisement, GATT lifecycle, RSSI callbacks, reconnect scheduling |
| `connection` | AC-2, AC-3, AC-4 | Peer tracking, reconnect logic, RSSI state |
| `routing` | AC-5, AC-6, AC-7, AC-8, AC-9, AC-10 | Distance-vector table, TTL decrement, route expiry, forward-fail discard |
| `channel` | AC-11, AC-12, AC-13, AC-14 | Subscription registry, play-vs-relay decision |
| `security` | AC-15, AC-16, AC-17, AC-18, AC-19 | EC keypair gen, pairing handshake, sign/verify, drop-on-invalid |
| `audio` | AC-20, AC-21, AC-22 | Mic capture, compression stub/interface, playback, dropout handling |
| `serialization` | AC-23, AC-24, AC-25, AC-26, AC-27 | Binary codec for all 4 message types, error handling |

All 7 layers are touched. This is a foundational, cross-layer build.

---

## Risks

### Critical / High Risk

- **Crypto / signing (`security`)**: Incorrect keypair generation, wrong canonical serialization before signing, or mismatch between sign/verify byte layouts will silently drop legitimate packets or accept tampered ones. This is the highest-correctness-risk surface.
- **BLE connection lifecycle (`ble`, `connection`)**: Android BLE GATT is notoriously stateful, underdocumented, and device-firmware-dependent. Connection callbacks are delivered on arbitrary threads. Race conditions between disconnect events and reconnect scheduling are easy to introduce and hard to reproduce.
- **Routing state machine (`routing`)**: Distance-vector convergence, TTL enforcement, and route expiry must be implemented without introducing forwarding loops, stale-route accumulation, or packet duplication. Bugs here can silently deliver audio to wrong recipients or starve routes.
- **Serialization wire format (`serialization`)**: The binary layout is the app's internal wire contract. Off-by-one errors in length-prefixed fields, endianness mismatches, or unsigned-vs-signed byte handling are silent until a cross-device test runs.
- **Audio real-time constraints (`audio`)**: `AudioRecord` and `AudioTrack` APIs are real-time; buffer underruns are silent data loss. Android's `AudioRecord` requires foreground-service + `RECORD_AUDIO` permission at runtime; missing this blocks the entire pipeline.

### Medium Risk

- **Android runtime permissions**: `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE` (API 31+), `ACCESS_FINE_LOCATION` (API < 31 BLE scan), and `RECORD_AUDIO` are all runtime permissions. Missing any one of them causes silent failure or ANR on some OEM firmware. The foreground service for ongoing BLE and mic capture requires `FOREGROUND_SERVICE` and (API 34+) `FOREGROUND_SERVICE_CONNECTED_DEVICE` / `FOREGROUND_SERVICE_MICROPHONE` types declared in the manifest.
- **Channel play/relay decision correctness (`channel`)**: A bug that causes a private-channel relay node to play (instead of silently relay) is a privacy violation, not just a bug.
- **Codec interface (`audio`)**: The codec is an open question (see Out-of-Scope). The `audio` layer must expose a stable interface so the codec implementation can be swapped without touching the pipeline. Locking in a concrete codec now risks a breaking contract change.
- **Thread safety (`ble`, `connection`, `routing`)**: BLE callbacks, routing timer ticks, and audio capture run on different threads. Shared state (routing table, peer map, subscription registry) must be synchronized correctly.

### Lower Risk (still requires attention)

- Sequence number overflow in `RoutingAnnouncement` (wrap-around handling).
- Replay attacks via replayed signed packets (not in scope for v1, but the design should not structurally prevent a later fix).

### Threat-Model Note — Pairing / Identity Trust (updated R2, 2026-06-19)

- **Peer impersonation via unauthenticated key install (CLOSED in v1 by R1).** The
  original posture ("store the `PairingPacket` public key keyed by `deviceId`") let
  any peer claim a victim's `deviceId` and install its own key, then sign forged
  audio that verifies as the victim (codex finding #1, BLOCKING). v1 requires
  **authenticated pairing**: key installation is gated on an **OS-authenticated BLE
  bond** (`BOND_BONDED`) (AC-28/AC-29).
- **Impersonation via advertised `DeviceId` (CLOSED in v1 by R2 — the deep one).**
  The R1 bond authenticates only the peer's **MAC address**, while the mesh `DeviceId`
  was taken from an **advertised, in-the-clear** value (`DeviceAddressResolver` mapped
  MAC→DeviceId from a scanned peer's *claimed* id). An attacker could bond genuinely on
  its **own** MAC while advertising a **victim's** `DeviceId`, making
  `isBonded(victimId)` true and installing the attacker's key under the victim's
  identity — defeating R1 one layer below the bond (second review, internal + codex,
  BLOCKING). v1 now **binds the `DeviceId` to the key**: install requires
  `deviceId == H(publicKey)` (first 8 bytes of `SHA-256`, big-endian, of the P-256
  SubjectPublicKeyInfo; AC-31). An attacker cannot produce a `publicKey` that hashes to a specific victim's
  `DeviceId` (preimage resistance), so the advertised id is now self-authenticating and
  the vector is closed. Two supporting hardenings: bond facts are emitted **only on a
  real `BOND_BONDED`** (`onBonded` private; AC-32), and bonding requires **LE Secure
  Connections** (AC-33). The full install gate is **bonded AND P-256 AND
  `deviceId == H(publicKey)`**.
- **Curve confusion (CLOSED in v1 by R1).** Peer keys must be on secp256r1/P-256;
  other curves are rejected (AC-30, codex finding #2).
- **Residual / accepted (v1):** the `DeviceId` is a 64-bit truncation of the key hash;
  a *birthday* collision between two honest peers is ~2³² and is **not** an
  impersonation vector (a collision still requires holding a key that hashes to the id,
  which cannot be chosen). Widening the id space / adding a separate full-fingerprint
  field is future work and a FROZEN-contract change. Per-key OOB fingerprint
  confirmation remains future work once a UI exists.

---

## Recommended Implementation Tier

This is a **large, cross-layer, foundational build** touching all 7 packages with security, BLE, routing, serialization, and real-time audio all in scope simultaneously. Per the routing rules, multiple criteria push upward:

| Area | Recommended Tier | Rationale |
|---|---|---|
| `security` — keypair gen, sign/verify, pairing | **Lead** | Security-sensitive, correctness-critical, no prior precedent in this repo |
| `ble` — GATT lifecycle, reconnect, RSSI | **Lead** | High-risk Android platform integration; async/stateful; known BLE footguns |
| `routing` — distance-vector, TTL, expiry | **Lead** | Cross-layer protocol; state-machine correctness; must not introduce loops |
| `serialization` — binary wire format | **Lead** | Wire contract; affects all producers/consumers; binary precision required |
| `channel` — play/relay decision | **Mid → Lead** | Bounded logic but privacy-critical correctness; route to Lead given the private-channel risk |
| `connection` — peer tracking, auto-reconnect | **Mid** | Moderately complex; owned by one layer; depends on BLE callbacks from `ble` |
| `audio` — capture, compression interface, playback | **Mid** | Real-time constraints and permission risk; codec is TBD (interface only for v1) |
| **Architecture / layer-boundary decisions** | **Architect** | This is the foundational v1 establishing all layer contracts and the binary wire protocol; architect sign-off on boundary decisions is required before implementation begins |

**Overall build tier: Lead + Architect involvement for boundary/protocol decisions.**

---

## Recommended Reviewer Path

Implementation will be in **Claude Code**. Per `review-routing-rules.md`, the preferred review path is:

1. **Codex** (preferred alternative harness) — strong reasoning for stateful async code
2. **Gemini CLI** (second alternative)
3. **Fallback**: separate reviewer sub-agent using the `reviewer` role

### Per-Area Review Depth

| Area | Review Depth | Reason |
|---|---|---|
| `security` | Reviewer + Lead + Architect + **security-review** | Crypto correctness; no tolerance for subtle signing bugs |
| `ble` + `connection` | Reviewer + Lead + **security-review** | BLE pairing surface; async lifecycle correctness; platform risk |
| `routing` | Reviewer + Lead | State-machine correctness; TTL/loop-prevention; protocol contract |
| `serialization` | Reviewer + Lead + **security-review** | Wire contract; correctness of binary layout affects security layer inputs |
| `channel` | Reviewer + Lead | Private-channel relay-silent correctness is privacy-sensitive |
| `audio` | Reviewer + Mid | Real-time constraints; permission risk; codec interface stability |
| `connection` (reconnect logic alone) | Reviewer | Bounded scope if isolated from `ble` lifecycle |

**Security-review is mandatory for `security`, `ble`, `routing`, and `serialization`** — all four are high-risk or wire-contract surfaces.

---

## Notes and Open Questions

- **Audio codec**: Codec choice and target bitrate are explicitly deferred (see GOAL.md Out-of-Scope). The `audio` layer must expose a compression interface (`Codec` or similar) that can be satisfied by a stub for v1 testing and swapped later without contract changes.
- **Cross-session key persistence**: Out of scope for v1. Keys are in-memory only. If the app is killed and restarted, pairing must be redone. This is an accepted v1 limitation.
- **Group forwarding**: The plan acknowledges "controlled multicast vs limited flood" is unresolved for group channels. For v1, simple next-hop unicast forwarding per the routing table is sufficient; multicast optimization is future work.
- **Replay attack prevention**: Not in scope for v1 (no nonce/timestamp in the current message formats). The format should not structurally prevent adding this later (e.g., reserve a field or use sequence numbers already present in `RoutingAnnouncement`).
- **Android foreground service**: The combination of ongoing BLE scan/connect + mic capture will require a long-running foreground service. This must be designed before implementation of `ble` and `audio` to avoid a retrofit. Architect should confirm the service boundary before build-execute.
