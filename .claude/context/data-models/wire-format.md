# Binary Wire Format

The exact on-the-wire byte layout of the four BLE mesh messages, as implemented by
`com.rajmaharjan.serialization.BinaryCodec` (T2) over the models in `Messages.kt` (T1).
This is the frozen contract; a change here must change `BinaryCodec` and every
producer/consumer in lockstep.

- **Conceptual model + invariants:** [messages.md](./messages.md) (field meanings,
  lifecycle rules).
- **This doc:** the precise byte layout (offsets, widths, endianness, prefixes,
  canonical signed bytes) — the source of truth for anyone parsing or fuzzing the wire.
- **Code:** `app/src/main/java/com/rajmaharjan/serialization/BinaryCodec.kt`.

## Frame shape

Every encoded message is one self-describing frame:

```
[ 1-byte type tag ][ type-specific body ]
```

`decode(bytes)` reads the tag first and dispatches to the matching body decoder. After a
body is decoded, **any trailing bytes are an error** — a frame must consume exactly its
buffer (`SerializationException` "trailing N byte(s)").

## Endianness & scalar widths (pinned)

All multi-byte scalars are **big-endian (BE)**.

| Field            | Kotlin type | Wire width                       |
| ---------------- | ----------- | -------------------------------- |
| `DeviceId`       | `Long`      | 8 bytes BE (= first 8 bytes of `SHA-256(publicKey)`, big-endian) |
| `ChannelId`      | `Int`       | 4 bytes BE                       |
| `PacketId`       | `Long`      | 8 bytes BE                       |
| `sequenceNumber` | `Int`       | 4 bytes BE                       |
| `cost`           | `Int`       | 4 bytes BE                       |
| `ttl`            | `Int`       | **1 byte, unsigned 0..255**      |
| `AckStatus`      | enum        | 1 byte (explicit, not `.ordinal`)|
| message type tag | —           | 1 byte (explicit)                |
| length / count   | —           | **2 bytes, unsigned BE 0..65535**|

### `ttl` — single unsigned byte

`ttl` is exactly **one unsigned byte (0..255)**. On decode it is read as
`buf.get().toInt() and 0xFF`. On encode/decode an out-of-range `ttl` (`< 0` or `> 255`)
throws `SerializationException`. Hop counts are tiny, so one byte is ample and keeps audio
frames compact.

### Variable-length fields — 2-byte length/count prefix

Every byte blob (`payload`, `signature`, `publicKey`) and the neighbour list carries an
explicit **2-byte unsigned big-endian length/count prefix (0..65535)**, encoded before the
data. On decode the prefix is validated against the bytes **actually remaining** in the
buffer (and, for neighbours, against `MAX_NEIGHBOURS = 0xFFFF`) **before** any allocation:
a truncated, negative, or over-long prefix throws `SerializationException` rather than
allocating attacker-controlled memory (AC-27 / DoS guard). Caps:
`MAX_BLOB_LENGTH = 0xFFFF`, `MAX_NEIGHBOURS = 0xFFFF`.

## Message type tags (pinned wire constants)

Encoded explicitly — **never** via `enum.ordinal`.

| Message               | Tag value |
| --------------------- | --------- |
| `RoutingAnnouncement` | `1`       |
| `AudioPacket`         | `2`       |
| `AckPacket`           | `3`       |
| `PairingPacket`       | `4`       |

An unknown tag → `SerializationException("unknown message type tag: N")`.

## Per-type body layout

Notation: `field(width)`. All offsets are within the frame body, i.e. **after** the
leading 1-byte tag.

### 1. RoutingAnnouncement — tag `1`

```
senderId(8) | sequenceNumber(4) | neighbourCount(2) | neighbourCount × { neighbourId(8) | cost(4) }
```

| Offset (incl. tag) | Field            | Width            |
| ------------------ | ---------------- | ---------------- |
| 0                  | tag = 1          | 1                |
| 1                  | senderId         | 8 BE             |
| 9                  | sequenceNumber   | 4 BE             |
| 13                 | neighbourCount   | 2 BE (unsigned)  |
| 15                 | neighbours[]     | count × 12       |

Each neighbour entry: `neighbourId(8 BE) | cost(4 BE)` = 12 bytes. The decoder verifies
`count × 12` bytes remain before allocating the list.

### 2. AudioPacket — tag `2`

```
sourceId(8) | destinationId(8) | channelId(4) | packetId(8) | ttl(1) | payloadLen(2) | payload | signatureLen(2) | signature
```

| Offset (incl. tag) | Field          | Width            |
| ------------------ | -------------- | ---------------- |
| 0                  | tag = 2        | 1                |
| 1                  | sourceId       | 8 BE             |
| 9                  | destinationId  | 8 BE             |
| 17                 | channelId      | 4 BE             |
| 21                 | packetId       | 8 BE             |
| 29                 | ttl            | 1 (unsigned)     |
| 30                 | payloadLen     | 2 BE (unsigned)  |
| 32                 | payload        | payloadLen       |
| 32+payloadLen      | signatureLen   | 2 BE (unsigned)  |
| 34+payloadLen      | signature      | signatureLen     |

`packetId` is a per-packet unique identifier in the **fixed header** (before `ttl`).
It is included in the **signed canonical region** so it cannot be altered by a relay
without invalidating the source's signature (AC-19). It enables replay and loop
suppression: a receiver can detect and drop a `(sourceId, packetId)` pair it has
already processed.

`ttl` sits **between** the `packetId` and the length-prefixed blobs, and is the **only**
mutable field on the wire (decremented per relay hop).

### 3. AckPacket — tag `3`

```
senderId(8) | packetId(8) | status(1)
```

| Offset (incl. tag) | Field    | Width |
| ------------------ | -------- | ----- |
| 0                  | tag = 3  | 1     |
| 1                  | senderId | 8 BE  |
| 9                  | packetId | 8 BE  |
| 17                 | status   | 1     |

Fixed length: 18 bytes total. `status` is the `AckStatus` wire byte (below).

### 4. PairingPacket — tag `4`

```
deviceId(8) | publicKeyLen(2) | publicKey
```

| Offset (incl. tag) | Field        | Width            |
| ------------------ | ------------ | ---------------- |
| 0                  | tag = 4      | 1                |
| 1                  | deviceId     | 8 BE             |
| 9                  | publicKeyLen | 2 BE (unsigned)  |
| 11                 | publicKey    | publicKeyLen     |

`publicKey` is the X.509 SubjectPublicKeyInfo DER encoding of the peer's EC (P-256) public
key (`KeyManager.publicKeyEncoded`). The authenticated binding `deviceId == H(publicKey)`
(T12) is enforced upstream, not by the codec.

### DeviceId derivation (`H(publicKey)`)

The `deviceId` carried here is **not** free-chosen: it is the canonical hash of the key, so
an advertised id cannot be paired with someone else's key (the T12 binding). The derivation
is the **first 8 bytes of `SHA-256(publicKey)`, interpreted big-endian** into the 8-byte
`DeviceId` `Long`:

```
digest   = SHA-256(publicKeyEncoded)            // 32 bytes
deviceId = big-endian Long of digest[0..7]      // first 8 bytes, MSB-first
```

This is exactly the derivation `com.rajmaharjan.security.DeviceIdAuthenticator.deviceIdFor`
implements, and the same derivation an honest peer uses to compute its own id at
identity-creation time. The byte order is pinned: the originator and the verifier must agree
exactly, or an honest peer would be rejected (or — worse — a mismatched key could install.)

## AckStatus wire bytes (pinned)

Encoded/decoded **explicitly** (not by `.ordinal`):

| `AckStatus` | Wire byte |
| ----------- | --------- |
| `ACCEPTED`  | `0`       |
| `REJECTED`  | `1`       |

An unknown status byte → `SerializationException("unknown AckStatus byte: N")`. New
statuses must be **appended** (preserve existing wire values).

## Canonical signed bytes (binding — security-load-bearing)

`canonicalBytes(audio: AudioPacket)` is the byte sequence T3 **signs and verifies**. It is
**not** a transmittable frame (it carries no type tag); it is an input to signing only.

```
sourceId(8) | destinationId(8) | channelId(4) | packetId(8) | payloadLen(2) | payload
```

Deliberately **excludes** two fields present on the wire `AudioPacket`:

- the **`signature`** field itself (you cannot sign over the signature), and
- the **mutable `ttl`** — relays decrement `ttl` per hop and pass the signature through
  unchanged, so `ttl` must be outside the signed region or every relay hop would
  invalidate the source's signature (AC-19).

`packetId` **is** included in the canonical region, so a relay cannot alter it without
invalidating the signature. This binds the packet identity to the signature and enables
authenticated replay/loop suppression.

`canonicalBytes` reads `payload` without mutating it (the read-only `ByteArray` contract on
`AudioPacket`: once constructed, `payload`/`signature` are immutable; the relay path relies
on `copy(ttl = ttl - 1)` sharing the same arrays).

## Malformed-input contract (AC-27)

`decode` never leaks a raw runtime exception. Every failure path —  missing tag, truncated
body, length/count prefix exceeding remaining bytes, count over `MAX_NEIGHBOURS`,
out-of-range `ttl`, unknown tag, unknown `AckStatus`, trailing bytes — surfaces as a typed
`SerializationException`. Low-level `BufferUnderflowException` / `IndexOutOfBoundsException`
during decode are caught and re-wrapped as `SerializationException` ("truncated message:
…"). No crash, no partial object.
