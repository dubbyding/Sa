# Bluetooth Mesh Audio Intercom — Design Document

## Overview

An Android (Kotlin) app that creates a **Bluetooth Low Energy (BLE) mesh network** for group voice communication, primarily aimed at riders (e.g. motorcyclists/cyclists travelling together). Each rider has an earpiece connected over Bluetooth to their phone, and phones relay audio to one another, forming a self-healing mesh.

### Core use cases
- **Two riders**: simple point-to-point intercom with auto-reconnect when back in range.
- **Group (3–20+ riders)**: audio broadcast to everyone on a shared group channel.
- **Private channel**: talk to one specific rider; intermediate devices relay the audio but do **not** play it.
- **Out-of-range relay**: if A and C can't reach each other directly, audio hops through B.

## Design Goals & Constraints

- **Low energy consumption** → BLE, not Bluetooth Classic. Keep control traffic light.
- **Secure** → standard Bluetooth can be eavesdropped; layer our own crypto on top.
- **Self-healing mesh** → routes update automatically as devices join/leave/move.
- **Auto-reconnect** → known peers re-pair seamlessly when back in range.
- **Scalable** → must work for ~20 devices without choking the network.

## Networking Approach

### Why distance-vector (not flooding)
Flooding every packet does not scale. With ~20 bikes, flooding control + audio would saturate BLE bandwidth and drain batteries. A **distance-vector routing protocol** (RIP-style) is used instead:

- Each device periodically broadcasts its routing table: *"I can reach A at cost 2, B at cost 1, …"*.
- Neighbours update their own tables from these announcements and rebroadcast.
- Announcements are **infrequent and compact**, leaving most BLE bandwidth for audio.

### How routes are built
1. When two devices connect, both advertise the new neighbour link.
2. Devices propagate reachability: B tells C *"I'm connected to A"*, so C learns *"reach A via B"*.
3. Each device maintains a **routing table** mapping destination → next hop + cost.
4. To send to a target, look up the next hop and forward.

### Handling dropped links / stale routes
- **TTL (time-to-live)** on every packet: decrements each hop; discarded at zero so packets never loop forever.
- **Route expiry**: routing entries time out if announcements stop arriving.
- **Race condition** (packet arrives at B for A, but A just dropped): B attempts forward, fails, then discards the packet (optionally notifies sender).
- **Audio is forgiving**: losing a packet or two during a disconnect just causes a brief dropout — acceptable. Acknowledgments are reserved for critical control messages, not audio.

## Channel System

Every transmission is tagged with a **channel ID**. Devices only **play** audio for channels they're subscribed to, but may **relay** audio for channels they're not playing.

- **Group channel**: everyone relays *and* plays.
- **Private channel**: only the intended recipient plays; intermediate hops relay silently.

## Security

### Per-device keypair
- Each device generates its own **public/private keypair** (e.g. elliptic curve / ECDSA) at setup.
- Public keys are exchanged during the **pairing handshake**.

### Signing (authentication + integrity)
- Sender signs each packet with its **private key**.
- Recipient verifies using the sender's **public key**.
- Relays pass the signature through untouched; the **final recipient** verifies.
- Invalid signature → drop the packet (tamper detection).

### Encryption (privacy) — optional layer
> Note: signing alone proves *who* sent it and that it wasn't altered, but does **not** hide the content. For confidentiality, also encrypt the audio payload — e.g. a shared session key derived at pairing, or encrypting with the recipient's public key. Current decision: **signing is sufficient** for the first version; encryption can be added later.

## Message Formats & Data Structures

A compact **binary format** is preferred over JSON given BLE bandwidth constraints (fixed-width fields, length-prefixed variable data).

### 1. Routing Announcement
Broadcast periodically to advertise neighbours and costs.

| Field | Description |
|---|---|
| `senderId` | ID of the announcing device |
| `sequenceNumber` | Detects/discards stale announcements |
| `neighbourCount` | Number of neighbour entries |
| `neighbours[]` | For each: `neighbourId` + `cost` |

### 2. Audio Packet
Carries audio data plus routing/security metadata.

| Field | Description |
|---|---|
| `sourceId` | Originating device |
| `destinationId` | Target device (or group marker) |
| `channelId` | Group or private channel |
| `payload` | (Encrypted) audio data |
| `signature` | Sender's signature for verification |
| `ttl` | Decrements each hop; discarded at 0 |

### 3. Acknowledgment Packet
For critical control messages only.

| Field | Description |
|---|---|
| `senderId` | Device sending the ack |
| `packetId` | The packet being acknowledged |
| `status` | Success / failure |

### 4. Pairing Packet
Exchanged when two devices first connect.

| Field | Description |
|---|---|
| `deviceId` | Identity of the device |
| `publicKey` | Public key for future signature verification |

## Audio Pipeline

- **Capture**: grab microphone input.
- **Compress**: heavy compression / low-bitrate codec to fit BLE bandwidth.
- **Transmit**: serialize into an Audio Packet and send over BLE.
- **Receive**: deserialize, verify signature, (decrypt), decompress.
- **Playback**: only if subscribed to the packet's channel; otherwise relay only.

## Connection Management

- Track currently connected peers and **signal strength (RSSI)**.
- **Auto-reconnect** to known/paired devices without re-pairing.
- Detect drops; **pause/buffer** audio gracefully; resume cleanly on reconnect.

## Suggested Implementation Layers (Kotlin)

1. **BLE Communication Layer** — wraps `BluetoothAdapter` / `BluetoothGatt`; handles discovery, pairing, connect/disconnect.
2. **Connection Manager** — tracks connected peers + RSSI; auto-reconnect logic.
3. **Routing Engine** — distance-vector tables, periodic announcements, TTL, route expiry.
4. **Channel Manager** — subscriptions; decides play vs relay vs both.
5. **Security Layer** — keypair generation, key exchange, signing/verification (+ optional encryption).
6. **Audio Handler** — capture, compression, playback.
7. **Serialization** — binary encode/decode for all message types.

## Open Questions / Future Work

- Final choice of audio codec and target bitrate for BLE.
- Whether/when to add payload encryption on top of signing.
- Group-channel forwarding strategy (controlled multicast vs limited flood).
- Persistence of paired-device identities and keys across sessions.
