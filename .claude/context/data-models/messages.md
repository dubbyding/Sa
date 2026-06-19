# Wire Message Formats

The mesh uses a compact **binary** wire format (fixed-width fields, length-prefixed
variable data) — not JSON — to fit BLE bandwidth. These message layouts are the app's
internal contract and live behind the `serialization` layer. A change to any field
shape must update the serializer and every producer/consumer of that message.

Source of truth: [`plan.md`](../../../plan.md) §"Message Formats & Data Structures".

## 1. Routing Announcement

Broadcast periodically to advertise neighbours and costs.

| Field | Description | Lifecycle / rules |
| --- | --- | --- |
| `senderId` | ID of the announcing device | identity of the announcer |
| `sequenceNumber` | detects/discards stale announcements | monotonic per sender |
| `neighbourCount` | number of neighbour entries | bounds the variable section |
| `neighbours[]` | for each: `neighbourId` + `cost` | length-prefixed list |

## 2. Audio Packet

Carries audio plus routing/security metadata.

| Field | Description | Lifecycle / rules |
| --- | --- | --- |
| `sourceId` | originating device | set once at source |
| `destinationId` | target device or group marker | drives next-hop lookup |
| `channelId` | group or private channel | decides play vs relay |
| `payload` | (optionally encrypted) audio data | variable length |
| `signature` | sender's signature | relays pass through untouched; final recipient verifies |
| `ttl` | decrements each hop | discarded at 0 to prevent loops |

## 3. Acknowledgment Packet

Critical control messages only — not audio.

| Field | Description |
| --- | --- |
| `senderId` | device sending the ack |
| `packetId` | the packet being acknowledged |
| `status` | success / failure |

## 4. Pairing Packet

Exchanged when two devices first connect.

| Field | Description |
| --- | --- |
| `deviceId` | identity of the device |
| `publicKey` | public key for future signature verification |

## Invariants

- TTL must decrement on every relay; a packet at TTL 0 is dropped, never forwarded.
- Signatures are computed by the source and verified only by the final recipient.
- Stale routing announcements (lower/older `sequenceNumber`) are discarded.
- Audio is forgiving: dropped audio packets are acceptable; acks are reserved for
  control messages.
