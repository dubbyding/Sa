# Mesh Intercom — Critical Review Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the 5 CRITICAL findings from the branch review: signed-audio replay, missing packet id, mesh loop amplification, ignored GATT status code, and the foreground-service `startForeground` crash path.

**Architecture:** Add an authenticated `packetId` to `AudioPacket` (inside the signed `canonicalBytes`), then a single bounded post-verify seen-cache in `MeshNode` drops both replays and topological loops with one mechanism. Two independent, isolated hardening edits fix the BLE GATT status gate and the FGS promotion path.

**Tech Stack:** Kotlin, Android (`app` Gradle module), JUnit4 JVM unit tests, `java.nio.ByteBuffer` big-endian codec, ECDSA P-256 (JCA) signing.

## Global Constraints

- Wire format is big-endian, length-prefixed; all scalar widths pinned (DeviceId/PacketId = 8 bytes BE, ChannelId = 4 BE, ttl = 1 unsigned byte). — verbatim from `BinaryCodec` header.
- `canonicalBytes` is the signed region and **excludes** `signature` and the mutable `ttl` (relays decrement ttl + pass signature through unchanged, AC-19). Any new signed field must live in `canonicalBytes`.
- `AudioPacket.payload`/`signature` are immutable-by-contract ByteArrays; relay uses `copy(ttl = ttl - 1)` sharing the same arrays. Do not mutate in place.
- Verify-before-side-effect (inbound audio) ordering must be preserved: signature verify happens before any play/relay/dedup-cache mutation.
- Layer ownership intact: codec changes in `serialization`, dedup/id-generation in `MeshNode`, GATT fix in `ble`, FGS fix in the app shell.
- Build/verify with `./gradlew :app:testDebugUnitTest` (JVM) and `./gradlew :app:assembleDebug`. Instrumented (`androidTest`) edits are compile-checked only off-device.
- Commits subject-only, no body, no trailers, no AI attribution (repo `git.md`). Branch `feature/ble-mesh-intercom` (not forbidden).

---

## File Structure

| File | Responsibility | Change |
|------|----------------|--------|
| `serialization/Messages.kt` | `AudioPacket` wire model | Add `packetId: PacketId` field + equals/hashCode + doc |
| `serialization/BinaryCodec.kt` | encode/decode/canonicalBytes | Thread `packetId` through AUDIO frame + canonical region + header doc |
| `MeshNode.kt` | integration seam | Outbound `packetId` generation; inbound post-verify replay/loop dedup; new `DropReason.REPLAY` |
| `MeshAssembly.kt` | object-graph wiring | Pass a seeded `nextPacketId` source into `MeshNode` |
| `ble/AndroidBleTransport.kt` | GATT callbacks | Gate `onConnectionStateChange` on `status == GATT_SUCCESS` |
| `MeshForegroundService.kt` | FGS host | Permission re-check + explicit FGS type before `startForeground` |
| `.claude/context/data-models/wire-format.md` | wire spec | Document the new AUDIO layout + canonical region |
| test files (serialization, MeshNode, security, channel, routing) | coverage | Update `audioPacket(...)` helpers + positional ctors; add replay/loop/golden tests |

---

### Task 1: Add authenticated `packetId` to the audio wire format

Closes CRIT #2 (no packet id) and is the enabler for CRIT #1/#3.

**Files:**
- Modify: `app/src/main/java/com/rajmaharjan/serialization/Messages.kt:116-144`
- Modify: `app/src/main/java/com/rajmaharjan/serialization/BinaryCodec.kt` (encode `:127-144`, canonicalBytes `:181-190`, decode `:246-254`, header doc `:50-66`)
- Modify: `.claude/context/data-models/wire-format.md` (AUDIO + canonical sections)
- Test: `app/src/test/java/com/rajmaharjan/serialization/BinaryCodecTest.kt`, `MessagesTest.kt`

**Interfaces:**
- Produces: `AudioPacket(sourceId: Long, destinationId: Long, channelId: Int, packetId: Long, payload: ByteArray, signature: ByteArray, ttl: Int)` — `packetId` inserted **after `channelId`, before `payload`**.
- Produces frame AUDIO body: `sourceId(8) | destinationId(8) | channelId(4) | packetId(8) | ttl(1) | payloadLen(2) | payload | signatureLen(2) | signature`.
- Produces `canonicalBytes`: `sourceId(8) | destinationId(8) | channelId(4) | packetId(8) | payloadLen(2) | payload`.

- [ ] **Step 1: Write the failing test** — `BinaryCodecTest.kt`, add:

```kotlin
@Test
fun `audio round-trips with packetId`() {
    val packet = AudioPacket(
        sourceId = 1L, destinationId = 2L, channelId = 7,
        packetId = 0x1122334455667788L,
        payload = byteArrayOf(1, 2, 3), signature = byteArrayOf(9, 8), ttl = 5,
    )
    val decoded = BinaryCodec.decode(BinaryCodec.encode(packet)) as AudioPacket
    assertEquals(packet, decoded)
    assertEquals(0x1122334455667788L, decoded.packetId)
}

@Test
fun `canonicalBytes includes packetId`() {
    val base = AudioPacket(1L, 2L, 7, 100L, byteArrayOf(1, 2, 3), byteArrayOf(), 5)
    val baseBytes = BinaryCodec.canonicalBytes(base)
    assertFalse(baseBytes.contentEquals(BinaryCodec.canonicalBytes(base.copy(packetId = 999L))))
    // packetId is in the signed region; size grew by 8 vs the pre-packetId layout
    assertEquals(8 + 8 + 4 + 8 + 2 + 3, baseBytes.size)
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*BinaryCodecTest*"`
Expected: FAIL — `AudioPacket` has no `packetId` parameter (compile error).

- [ ] **Step 3: Add the field to `Messages.kt`**

In `data class AudioPacket(` insert after `channelId`:

```kotlin
data class AudioPacket(
    val sourceId: DeviceId,
    val destinationId: DeviceId,
    val channelId: ChannelId,
    val packetId: PacketId,
    val payload: ByteArray,
    val signature: ByteArray,
    val ttl: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioPacket) return false
        return sourceId == other.sourceId &&
            destinationId == other.destinationId &&
            channelId == other.channelId &&
            packetId == other.packetId &&
            payload.contentEquals(other.payload) &&
            signature.contentEquals(other.signature) &&
            ttl == other.ttl
    }

    override fun hashCode(): Int {
        var result = sourceId.hashCode()
        result = 31 * result + destinationId.hashCode()
        result = 31 * result + channelId
        result = 31 * result + packetId.hashCode()
        result = 31 * result + payload.contentHashCode()
        result = 31 * result + signature.contentHashCode()
        result = 31 * result + ttl
        return result
    }
}
```

Update the KDoc above the class: add a line documenting `packetId` as the per-packet unique id included in the signed canonical region for replay/loop suppression.

- [ ] **Step 4: Thread `packetId` through `BinaryCodec.kt`**

In `encode(msg: AudioPacket)` (`:127`): bump size and write the id after channelId:

```kotlin
    fun encode(msg: AudioPacket): ByteArray {
        requireTtlInRange(msg.ttl)
        requireBlobLength(msg.payload.size, "payload")
        requireBlobLength(msg.signature.size, "signature")
        val size = 1 + 8 + 8 + 4 + 8 + 1 +
            LENGTH_PREFIX_WIDTH + msg.payload.size +
            LENGTH_PREFIX_WIDTH + msg.signature.size
        val buf = newBuffer(size)
        buf.put(TAG_AUDIO)
        buf.putLong(msg.sourceId)
        buf.putLong(msg.destinationId)
        buf.putInt(msg.channelId)
        buf.putLong(msg.packetId)
        buf.put(msg.ttl.toByte())
        putBlob(buf, msg.payload)
        putBlob(buf, msg.signature)
        return buf.array()
    }
```

In `canonicalBytes(audio: AudioPacket)` (`:181`):

```kotlin
    fun canonicalBytes(audio: AudioPacket): ByteArray {
        requireBlobLength(audio.payload.size, "payload")
        val size = 8 + 8 + 4 + 8 + LENGTH_PREFIX_WIDTH + audio.payload.size
        val buf = newBuffer(size)
        buf.putLong(audio.sourceId)
        buf.putLong(audio.destinationId)
        buf.putInt(audio.channelId)
        buf.putLong(audio.packetId)
        putBlob(buf, audio.payload)
        return buf.array()
    }
```

In `decodeAudio(buf)` (`:246`):

```kotlin
    private fun decodeAudio(buf: ByteBuffer): AudioPacket = wrap {
        val sourceId = buf.long
        val destinationId = buf.long
        val channelId = buf.int
        val packetId = buf.long
        val ttl = buf.get().toInt() and 0xFF
        val payload = getBlob(buf, "payload")
        val signature = getBlob(buf, "signature")
        AudioPacket(sourceId, destinationId, channelId, packetId, payload, signature, ttl)
    }
```

Update the header doc tables (`:50-66`): AUDIO body line → `sourceId(8) | destinationId(8) | channelId(4) | packetId(8) | ttl(1) | payloadLen(2) | payload | signatureLen(2) | signature`; canonical line → `sourceId(8) | destinationId(8) | channelId(4) | packetId(8) | payloadLen(2) | payload`.

- [ ] **Step 5: Fix the positional constructor + existing fixed-size assertions**

`MessagesTest.kt` / `BinaryCodecTest.kt`: any positional `AudioPacket(a, b, c, payload, sig, ttl)` now needs the id arg. Find them:

Run: `grep -rn "AudioPacket(" app/src/test --include="*.kt"`

For each positional call insert a `packetId` (use a distinct literal per logically-distinct packet so dedupe tests stay meaningful). For named-arg calls add `packetId = <n>`. Update any `expectedSize` constant for the AUDIO frame by `+8` and the canonical-size assertion at `BinaryCodecTest.kt:150` (now `8+8+4+8+2+payload`).

- [ ] **Step 6: Run the serialization tests**

Run: `./gradlew :app:testDebugUnitTest --tests "*serialization*"`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/com/rajmaharjan/serialization/Messages.kt \
        app/src/main/java/com/rajmaharjan/serialization/BinaryCodec.kt \
        app/src/test/java/com/rajmaharjan/serialization/ \
        .claude/context/data-models/wire-format.md
git commit -m "feat(serialization): add authenticated packetId to audio wire format"
```

---

### Task 2: Replay + loop suppression in `MeshNode`

Closes CRIT #1 (replay) and CRIT #3 (mesh loop) with one bounded post-verify seen-cache, plus outbound `packetId` generation.

**Files:**
- Modify: `app/src/main/java/com/rajmaharjan/MeshNode.kt` (ctor, `DropReason`, `onInboundAudio` `:233-253`, `captureAndSend` `:322-342`)
- Modify: `app/src/main/java/com/rajmaharjan/MeshAssembly.kt` (MeshNode construction — pass `nextPacketId`)
- Test: `app/src/test/java/com/rajmaharjan/MeshNodeTest.kt`

**Interfaces:**
- Consumes: `AudioPacket(... packetId ...)` and `canonicalBytes` including packetId (Task 1).
- Produces: `MeshNode` ctor gains `nextPacketId: () -> PacketId = AtomicLong(1).let { c -> { c.getAndIncrement() } }` and `seenWindow: Int = 2048`.
- Produces: new `DropReason.REPLAY` enum constant.

- [ ] **Step 1: Write the failing tests** — `MeshNodeTest.kt`:

```kotlin
@Test
fun `duplicate audio packet is dropped after first delivery`() {
    val drops = mutableListOf<MeshNode.DropEvent>()
    val node = newNode(onDrop = { drops += it }) // existing test factory; see helpers below
    val packet = signedAudioPacket(packetId = 42L) // helper builds a validly-signed packet
    node.onInbound(BinaryCodec.encode(packet))
    node.onInbound(BinaryCodec.encode(packet)) // replay / loop-back
    assertEquals(1, drops.count { it.reason == MeshNode.DropReason.REPLAY })
}

@Test
fun `distinct packetIds from same source both deliver`() {
    val played = mutableListOf<ByteArray>()
    val node = newNode(onPlay = { played += it })
    node.onInbound(BinaryCodec.encode(signedAudioPacket(packetId = 1L)))
    node.onInbound(BinaryCodec.encode(signedAudioPacket(packetId = 2L)))
    assertEquals(2, played.size)
}
```

Mirror the existing `MeshNodeTest` construction style (it already builds a signed packet via `BinaryCodec.canonicalBytes` + a real `PacketSigner` at `:162`). Add a `signedAudioPacket(packetId)` helper there if one is not already present, threading `packetId` into the `AudioPacket`.

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :app:testDebugUnitTest --tests "*MeshNodeTest*"`
Expected: FAIL — `DropReason.REPLAY` undefined / duplicates currently both deliver.

- [ ] **Step 3: Add the seen-cache + DropReason + ctor params**

Add to the `MeshNode` constructor (after `onDrop`):

```kotlin
    private val nextPacketId: () -> PacketId = AtomicLong(1L).let { counter -> { counter.getAndIncrement() } },
    private val seenWindow: Int = DEFAULT_SEEN_WINDOW,
```

Add import `import java.util.concurrent.atomic.AtomicLong` and `import com.rajmaharjan.serialization.PacketId`.

Add the bounded FIFO seen-set (insertion-order eviction — MeshNode is single-threaded by the service contract, so a plain `LinkedHashSet` is sufficient):

```kotlin
    /**
     * Bounded replay/loop guard: the set of recently-seen (sourceId, packetId) keys, both
     * inside the SIGNED canonical region (Task 1) so an attacker cannot mutate the id to evade
     * it. Eldest key evicted past [seenWindow]. Checked only AFTER signature verify, so
     * unsigned junk can never pollute it.
     */
    private val seenAudio = LinkedHashSet<Long>()

    /** Folds the two 64-bit ids into one stable key; collisions are astronomically unlikely. */
    private fun firstSeenAudio(sourceId: DeviceId, packetId: PacketId): Boolean {
        val key = sourceId * 31L + packetId
        if (!seenAudio.add(key)) return false
        if (seenAudio.size > seenWindow) {
            val eldest = seenAudio.iterator()
            eldest.next(); eldest.remove()
        }
        return true
    }
```

> Note: `sourceId * 31L + packetId` can collide in principle. If the team wants zero collision risk, store `LinkedHashSet<Pair<Long, Long>>` instead; the FIFO eviction logic is identical. Chosen the long-key form for allocation-free hot path; documented as a deliberate trade-off.

Add to `enum class DropReason`:

```kotlin
        /**
         * An [AudioPacket] whose (sourceId, packetId) was already seen within the replay window:
         * a replay of a captured frame OR a topological loop-back. Dropped after verify, before
         * any play/relay side effect (CRIT replay/loop fix).
         */
        REPLAY,
```

Add a companion constant:

```kotlin
        /** Default number of (sourceId, packetId) keys retained by the replay/loop guard. */
        const val DEFAULT_SEEN_WINDOW = 2048
```

- [ ] **Step 4: Enforce dedup in `onInboundAudio` (after verify, before side effects)**

```kotlin
    private fun onInboundAudio(packet: AudioPacket) {
        // (1) VERIFY-BEFORE-SIDE-EFFECT.
        val canonical = BinaryCodec.canonicalBytes(packet)
        if (!packetSigner.verify(packet.sourceId, canonical, packet.signature)) {
            onDrop(DropEvent(DropReason.BAD_SIGNATURE, "sourceId=${packet.sourceId}"))
            return
        }

        // (2) REPLAY / LOOP GUARD. The id is inside the signed region, so this is authenticated.
        //     A replayed capture or a packet that looped back is dropped before play/relay.
        if (!firstSeenAudio(packet.sourceId, packet.packetId)) {
            onDrop(DropEvent(DropReason.REPLAY, "sourceId=${packet.sourceId} packetId=${packet.packetId}"))
            return
        }

        // (3) Channel decision (privacy-critical): who plays, who relays.
        when (playRelayDecider.decide(packet, selfId)) {
            PlayRelayDecision.Play -> play(packet)
            PlayRelayDecision.Relay -> relay(packet)
            PlayRelayDecision.PlayAndRelay -> {
                play(packet)
                relay(packet)
            }
            PlayRelayDecision.Drop ->
                onDrop(DropEvent(DropReason.CHANNEL_DROP, "channelId=${packet.channelId}"))
        }
    }
```

- [ ] **Step 5: Generate a `packetId` on the outbound path**

In `captureAndSend` (`:327`), set the id on the unsigned packet so it is covered by the signature:

```kotlin
        val unsigned = AudioPacket(
            sourceId = selfId,
            destinationId = destinationId,
            channelId = channelId,
            packetId = nextPacketId(),
            payload = payload,
            signature = EMPTY_SIGNATURE,
            ttl = ttl,
        )
```

- [ ] **Step 6: Pass a seeded id source from `MeshAssembly`**

In `MeshAssembly.kt` where `MeshNode(...)` is constructed, add (find the ctor call; seed off the injected clock so ids do not reset to a low collision-prone range across restarts):

```kotlin
            nextPacketId = AtomicLong(routingClock.now()).let { c -> { c.getAndIncrement() } },
```

Use whatever monotonic/clock value the assembly already holds (it has `routingClock`/`reconnectClock`). Add `import java.util.concurrent.atomic.AtomicLong` if absent. If the assembly already passes most args positionally, add this as a named arg.

- [ ] **Step 7: Run the MeshNode tests**

Run: `./gradlew :app:testDebugUnitTest --tests "*MeshNodeTest*"`
Expected: PASS.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/com/rajmaharjan/MeshNode.kt \
        app/src/main/java/com/rajmaharjan/MeshAssembly.kt \
        app/src/test/java/com/rajmaharjan/MeshNodeTest.kt
git commit -m "feat(app): drop replayed and looped audio packets via signed packetId guard"
```

---

### Task 3: Gate GATT `onConnectionStateChange` on status (CRIT #4)

**Files:**
- Modify: `app/src/main/java/com/rajmaharjan/ble/AndroidBleTransport.kt:293-302`
- Test: `app/src/test/java/com/rajmaharjan/ble/` (JVM) if a seam exists; otherwise compile-only — the callback is `@SuppressLint`-gated platform code. Document the manual-verification note.

**Interfaces:**
- Consumes: existing `gatt.onGattConnected(address)`, `gatt.onGattDisconnected(address)`, `resolver.resolve(address)`, `gattConnections` map.
- Produces: a connect delivered with a non-`GATT_SUCCESS` status is routed to the disconnect/cleanup path (so the reconnect scheduler can back off) instead of a spurious `Connected`.

- [ ] **Step 1: Implement the status gate**

```kotlin
    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            // A non-success status (e.g. GATT_ERROR / 133) can arrive with newState=CONNECTED;
            // treating it as a real connection is the CRIT bug. Route any failure to the
            // disconnect/cleanup path so the upper layers can back off rather than churn.
            if (status != BluetoothGatt.GATT_SUCCESS) {
                gatt.onGattDisconnected(g.device.address)
                resolver.resolve(g.device.address)?.let { gattConnections.remove(it) }
                runCatching { g.close() }
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> gatt.onGattConnected(g.device.address)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    gatt.onGattDisconnected(g.device.address)
                    resolver.resolve(g.device.address)?.let { gattConnections.remove(it) }
                    runCatching { g.close() }
                }
            }
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) gatt.onRssiRead(g.device.address, rssi)
        }
    }
```

- [ ] **Step 2: Compile + run BLE unit tests**

Run: `./gradlew :app:testDebugUnitTest --tests "*ble*"`
Expected: PASS (no JVM seam regresses; instrumented tests are device-gated).

- [ ] **Step 3: Verify the whole module still assembles**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/rajmaharjan/ble/AndroidBleTransport.kt
git commit -m "fix(ble): treat non-success GATT status as a failed connection"
```

---

### Task 4: Safe foreground-service promotion (CRIT #5)

**Files:**
- Modify: `app/src/main/java/com/rajmaharjan/MeshForegroundService.kt:101-115`
- Test: instrumented `MeshForegroundServiceInstrumentedTest.kt` (device-gated). Add a JVM-level note; the promotion path itself needs a real `Service` so it stays an instrumented assertion.

**Interfaces:**
- Consumes: existing `PermissionGate`, `buildNotification()`, `NOTIFICATION_ID`, `startMesh()`.
- Produces: `startForeground` is only called when all required permissions are held, and always with an explicit `connectedDevice|microphone` type; otherwise the service stops itself instead of crashing.

- [ ] **Step 1: Add imports**

```kotlin
import android.content.pm.ServiceInfo
import androidx.core.app.ServiceCompat
```

- [ ] **Step 2: Re-check permissions and pass the explicit FGS type**

```kotlin
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val permissions = PermissionGate(
            isGranted = { perm ->
                ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
            },
        )
        // A microphone|connectedDevice FGS throws SecurityException on API 34+ if a required
        // grant is missing at promotion time (e.g. OS-restarted sticky service after the user
        // revoked the mic permission). Fail safe: do not promote, stop instead of crashing.
        if (!permissions.hasAllRequiredPermissions()) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
        startMesh()
        return START_STICKY
    }
```

- [ ] **Step 3: Confirm `androidx.core` is on the classpath**

`ServiceCompat` ships in `androidx.core:core`. It is already used (`ContextCompat` import at `:17`), so no dependency change. If `assembleDebug` cannot resolve `ServiceCompat`, that is the only gap — verify in Step 4.

- [ ] **Step 4: Build**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/rajmaharjan/MeshForegroundService.kt
git commit -m "fix(app): re-check permissions and set explicit type before startForeground"
```

---

### Task 5: Full verification sweep

- [ ] **Step 1: Run the entire JVM unit suite**

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS — all serialization, MeshNode, security (PacketSigner round-trip with the new canonical region), channel, routing tests green. The security tests sign over `canonicalBytes`, so they exercise the new packetId region transitively; if any positional `AudioPacket(...)` in a security/channel/routing test failed to compile, fix it the same way as Task 1 Step 5.

- [ ] **Step 2: Lint**

Run: `./gradlew :app:lintDebug`
Expected: no new errors. (`startForeground` typed-promotion lint and the mic-permission lint should now be satisfied.)

- [ ] **Step 3: Build the APK**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Confirm impact stayed scoped**

Run: `node .gitnexus/run.cjs analyze` (refresh index), then confirm `AudioPacket` callers all updated and no unexpected symbols changed.

---

## Out of scope (tracked, not fixed here)

These review findings are **not** addressed by this plan (HIGH/MEDIUM, separate work):
- `connect()` insert-after-return leak race + double-close idempotency (`AndroidBleTransport`).
- Missing CCCD `onDescriptorWriteRequest` / `notifyCharacteristicChanged` server-push path (`MeshGattDataPlane`).
- Main-thread `AudioRecord`/`AudioTrack`/GATT construction ANR, `AudioTrack` leak, missing wakelock (`MeshForegroundService`/`MeshAssembly`).
- `destinationId = selfId` self-send (outbound voice never leaves) — **verify separately**; if real, voice transmit is broken regardless of these fixes.
- `SecureBondPolicy` default `{ false }` probe (bonding inert if wiring omits a real probe).
- Unsynchronized `RoutingTable`/`ReconnectScheduler` maps + `pump()` mutate-during-iteration.

## Self-Review

- **Spec coverage:** CRIT #1 replay → Task 2 Step 4; CRIT #2 packetId → Task 1; CRIT #3 loop → Task 2 Step 4 (same guard); CRIT #4 GATT status → Task 3; CRIT #5 FGS → Task 4. All five mapped.
- **Type consistency:** `packetId: PacketId` (= `Long`) used identically in Messages, BinaryCodec, MeshNode, MeshAssembly; `DropReason.REPLAY`, `nextPacketId: () -> PacketId`, `firstSeenAudio(sourceId, packetId)`, `DEFAULT_SEEN_WINDOW` consistent across Task 2 steps.
- **Placeholder scan:** all code steps carry concrete code; the only judgement call (long-key vs Pair key for the seen-set) is documented with the exact alternative.
