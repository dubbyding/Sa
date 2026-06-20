package com.rajmaharjan

import com.rajmaharjan.audio.AudioCapture
import com.rajmaharjan.audio.AudioPipeline
import com.rajmaharjan.audio.AudioPlayback
import com.rajmaharjan.audio.PassThroughCodec
import com.rajmaharjan.audio.PlaybackGate
import com.rajmaharjan.MeshAssembly
import com.rajmaharjan.channel.ChannelRegistry
import com.rajmaharjan.channel.PlayRelayDecider
import com.rajmaharjan.routing.Clock
import com.rajmaharjan.routing.RoutingEngine
import com.rajmaharjan.routing.RoutingTable
import com.rajmaharjan.routing.RssiCostSource
import com.rajmaharjan.security.AuthenticatedPairingManager
import com.rajmaharjan.security.BondStatusProvider
import com.rajmaharjan.security.DeviceIdAuthenticator
import com.rajmaharjan.security.IdentityBoundPairingAuthority
import com.rajmaharjan.security.KeyManager
import com.rajmaharjan.security.PacketSigner
import com.rajmaharjan.security.PeerKeyStore
import com.rajmaharjan.serialization.AckPacket
import com.rajmaharjan.serialization.AckStatus
import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.BinaryCodec
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.serialization.PairingPacket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * JVM unit tests for the T9 integration seam ([MeshNode]).
 *
 * Uses **real** pure-Kotlin layers where practical (serialization, security, routing,
 * channel, audio) and fakes only for the I/O seams ([MeshNode.PacketLink], [AudioCapture],
 * [AudioPlayback]) and the connection bond signal ([BondStatusProvider]).
 *
 * Coverage:
 * - inbound signed audio: valid signature → channel-decided play/relay with TTL decrement;
 *   invalid signature → dropped before any side effect (AC-17/AC-18).
 * - TTL decrement on the wire + forward-fail discard (AC-8/AC-10).
 * - channel decision applied inbound: private recipient-only play vs non-recipient relay
 *   (AC-11..14).
 * - the impersonation integration test: unbonded OR id-mismatched PairingPacket installs
 *   nothing, and a forged audio packet under that identity does not verify; bonded +
 *   matching installs (AC-28/AC-29/AC-31).
 * - outbound: capture → sign → serialize → route → a signed frame whose signature verifies.
 * - replay/loop guard: duplicate (sourceId, packetId) dropped as REPLAY after first delivery
 *   (CRIT #1/#3 fix).
 */
class MeshNodeTest {

    // ---- Test fakes for the wiring-level seams ----

    /** Records frames sent to the link, keyed by next-hop, in order. */
    private class FakeLink : MeshNode.PacketLink {
        val sent = CopyOnWriteArrayList<Pair<DeviceId, ByteArray>>()
        override fun send(nextHop: DeviceId, frame: ByteArray) {
            sent.add(nextHop to frame)
        }
    }

    /** Capture seam that yields a fixed frame, or `null` to model a dropout. */
    private class FakeCapture(var frame: ByteArray?) : AudioCapture {
        override val isCapturing: Boolean get() = frame != null
        override fun readFrame(): ByteArray? = frame
    }

    /** Playback seam that records every played frame. */
    private class FakePlayback : AudioPlayback {
        val played = CopyOnWriteArrayList<ByteArray>()
        override fun play(frame: ByteArray) {
            played.add(frame)
        }
    }

    /** Mutable bond signal: bonded ids are the set this provider currently holds. */
    private class FakeBondProvider(private val bonded: MutableSet<DeviceId>) : BondStatusProvider {
        override fun isBonded(deviceId: DeviceId): Boolean = bonded.contains(deviceId)
    }

    private val zeroCost = RssiCostSource { 0 }
    private val fixedClock = Clock { 0L }

    // ---- Identities ----
    private val selfId: DeviceId = 0x5E1FL
    private val authenticator = DeviceIdAuthenticator()

    /** A node's full crypto identity: keypair, hash-derived deviceId, signer over a shared store. */
    private class Identity(val keyManager: KeyManager, val deviceId: DeviceId)

    private fun identity(): Identity {
        val km = KeyManager.generate()
        val id = authenticator.deviceIdFor(km.publicKeyEncoded)
        return Identity(km, id)
    }

    /** Build the `security`-owned full install gate authority for a store + bond set. */
    private fun authority(peerStore: PeerKeyStore, bonded: MutableSet<DeviceId>): IdentityBoundPairingAuthority =
        IdentityBoundPairingAuthority(
            authenticator,
            AuthenticatedPairingManager(peerStore, FakeBondProvider(bonded)),
        )

    /** Build a [MeshNode] graph; returns the node plus the collaborators tests assert on. */
    private fun buildNode(
        channel: ChannelRegistry,
        peerStore: PeerKeyStore,
        bonded: MutableSet<DeviceId>,
        link: FakeLink,
        playback: FakePlayback,
        capture: FakeCapture = FakeCapture(null),
        pairingResults: MutableList<MeshNode.PairingOutcome> = CopyOnWriteArrayList(),
        drops: MutableList<MeshNode.DropEvent> = CopyOnWriteArrayList(),
        nodeSelfId: DeviceId = selfId,
        costSource: RssiCostSource = zeroCost,
    ): MeshNode {
        val keyManager = KeyManager.generate() // this node's own signing identity (outbound)
        val signer = PacketSigner(keyManager, peerStore)
        val table = RoutingTable(fixedClock)
        val engine = RoutingEngine(nodeSelfId, table, costSource)
        val decider = PlayRelayDecider(channel)
        val pipeline = AudioPipeline(
            capture = capture,
            playback = playback,
            codec = PassThroughCodec(),
            gate = PlaybackGate { it == true },
        )
        val node = MeshNode(
            selfId = nodeSelfId,
            packetSigner = signer,
            routingEngine = engine,
            routingTable = table,
            playRelayDecider = decider,
            audioPipeline = pipeline,
            pairingAuthority = authority(peerStore, bonded),
            link = link,
            onPairingResult = { pairingResults.add(it) },
            onDrop = { drops.add(it) },
        )
        routeTables[node] = table
        routeEngines[node] = engine
        return node
    }

    /** Install [src]'s public key into [store] (authenticated), so its signatures verify. */
    private fun installKey(store: PeerKeyStore, src: Identity) {
        store.install(PairingPacket(src.deviceId, src.keyManager.publicKeyEncoded)) { true }
    }

    /** Build a signed [AudioPacket] from [src] over [payload] for [dest]/[channel]/[ttl]. */
    private fun signedAudio(
        src: Identity,
        dest: DeviceId,
        channel: ChannelId,
        ttl: Int,
        payload: ByteArray,
        packetId: Long = 0L,
    ): AudioPacket {
        val unsigned = AudioPacket(src.deviceId, dest, channel, packetId, payload, ByteArray(0), ttl)
        val sig = PacketSigner(src.keyManager, PeerKeyStore()).sign(BinaryCodec.canonicalBytes(unsigned))
        return unsigned.copy(signature = sig)
    }

    // ---- Replay / loop guard helpers ----

    /**
     * Stable source identity for replay/loop guard tests — shared across [signedAudioPacket]
     * and [newNode] so the key is already installed in [replayStore].
     */
    private val replaySrc: Identity by lazy { identity() }

    /** Key store with [replaySrc]'s public key installed; shared by replay-guard tests. */
    private val replayStore: PeerKeyStore by lazy {
        PeerKeyStore().also { installKey(it, replaySrc) }
    }

    /**
     * Build a validly-signed [AudioPacket] with an explicit [packetId], addressed to [selfId]
     * on group channel 7. The packet is signed by [replaySrc] whose key is in [replayStore].
     * Delivering the SAME returned object twice is a true replay (identical bytes, same id).
     */
    private fun signedAudioPacket(packetId: Long): AudioPacket =
        signedAudio(replaySrc, dest = selfId, channel = 7, ttl = 5, payload = byteArrayOf(1, 2, 3), packetId = packetId)

    /**
     * Build a [MeshNode] wired to arbitrary [onPlay] and [onDrop] sinks, with a subscribed
     * group channel 7 and [replayStore] as its key store. Used by replay/loop guard tests.
     */
    private fun newNode(
        onPlay: (ByteArray) -> Unit = {},
        onDrop: (MeshNode.DropEvent) -> Unit = {},
    ): MeshNode {
        val channel = ChannelRegistry().apply { declareGroup(7); subscribe(7) }
        val recordingPlayback = object : AudioPlayback {
            override fun play(frame: ByteArray) = onPlay(frame)
        }
        val link = FakeLink()
        val keyManager = KeyManager.generate()
        val signer = PacketSigner(keyManager, replayStore)
        val table = RoutingTable(fixedClock)
        val engine = RoutingEngine(selfId, table, zeroCost)
        val pipeline = AudioPipeline(
            capture = FakeCapture(null),
            playback = recordingPlayback,
            codec = PassThroughCodec(),
            gate = PlaybackGate { it == true },
        )
        return MeshNode(
            selfId = selfId,
            packetSigner = signer,
            routingEngine = engine,
            routingTable = table,
            playRelayDecider = PlayRelayDecider(channel),
            audioPipeline = pipeline,
            pairingAuthority = authority(replayStore, mutableSetOf()),
            link = link,
            onDrop = onDrop,
        )
    }

    // =====================================================================
    // REPLAY / LOOP GUARD — CRIT #1 (replay) + CRIT #3 (mesh loop)
    // =====================================================================

    @Test
    fun `duplicate audio packet is dropped after first delivery`() {
        val drops = mutableListOf<MeshNode.DropEvent>()
        val node = newNode(onDrop = { drops += it })
        val packet = signedAudioPacket(packetId = 42L)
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

    // =====================================================================
    // AC-17 / AC-18 — inbound signature verify + drop
    // =====================================================================

    @Test
    fun `AC18 inbound audio with invalid signature is dropped before any side effect`() {
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        val channel = ChannelRegistry().apply { declareGroup(7); subscribe(7) }
        val link = FakeLink()
        val playback = FakePlayback()
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val node = buildNode(channel, store, mutableSetOf(), link, playback, drops = drops)

        // A packet whose signature does not match (tampered: valid packet with a wrong sig).
        val good = signedAudio(src, selfId, channel = 7, ttl = 5, payload = byteArrayOf(1, 2, 3))
        val forged = good.copy(signature = ByteArray(good.signature.size) { 0 })

        node.onInbound(BinaryCodec.encode(forged))

        assertTrue("invalid signature → no playback", playback.played.isEmpty())
        assertTrue("invalid signature → no relay send", link.sent.isEmpty())
        assertEquals(1, drops.count { it.reason == MeshNode.DropReason.BAD_SIGNATURE })
    }

    @Test
    fun `AC17 inbound audio with valid signature for subscribed group plays and relays`() {
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        // Group channel, this node subscribed → PlayAndRelay; install a route so relay forwards.
        val channel = ChannelRegistry().apply { declareGroup(7); subscribe(7) }
        val link = FakeLink()
        val playback = FakePlayback()
        val node = buildNode(channel, store, mutableSetOf(), link, playback)

        val dest: DeviceId = 0xDE57L
        installRouteVia(node, dest, nextHop = 0x4209L) // give the relay a next-hop
        val pkt = signedAudio(src, dest, channel = 7, ttl = 5, payload = byteArrayOf(9, 8, 7))

        node.onInbound(BinaryCodec.encode(pkt))

        assertEquals("subscribed group member plays", 1, playback.played.size)
        assertEquals("and relays one hop", 1, link.sent.size)
    }

    // =====================================================================
    // AC-8 / AC-10 — TTL decrement + forward-fail discard in the relay path
    // =====================================================================

    @Test
    fun `AC8 relayed packet is sent with TTL decremented by exactly one`() {
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        // Unsubscribed group member → Relay only (no play).
        val channel = ChannelRegistry().apply { declareGroup(7) }
        val link = FakeLink()
        val playback = FakePlayback()
        val node = buildNode(channel, store, mutableSetOf(), link, playback)

        val dest: DeviceId = 0xDE57L
        val nextHop: DeviceId = 0x4209L
        installRouteVia(node, dest, nextHop)
        val pkt = signedAudio(src, dest, channel = 7, ttl = 5, payload = byteArrayOf(1))

        node.onInbound(BinaryCodec.encode(pkt))

        assertTrue("unsubscribed → no play", playback.played.isEmpty())
        assertEquals(1, link.sent.size)
        val (hop, frame) = link.sent.single()
        assertEquals(nextHop, hop)
        val relayed = BinaryCodec.decode(frame) as AudioPacket
        assertEquals("ttl decremented by one on the wire", 4, relayed.ttl)
        assertEquals("signature passed through unchanged (no re-sign)", pkt, relayed.copy(ttl = 5))
    }

    @Test
    fun `AC10 forward-fail discard when no route to destination`() {
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        val channel = ChannelRegistry().apply { declareGroup(7) } // unsubscribed → relay-only
        val link = FakeLink()
        val playback = FakePlayback()
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val node = buildNode(channel, store, mutableSetOf(), link, playback, drops = drops)

        // No route installed for dest → relay must drop, never send (no loop/re-queue).
        val pkt = signedAudio(src, dest = 0xABCDL, channel = 7, ttl = 5, payload = byteArrayOf(1))

        node.onInbound(BinaryCodec.encode(pkt))

        assertTrue("no route → nothing sent", link.sent.isEmpty())
        assertEquals(1, drops.count { it.reason == MeshNode.DropReason.RELAY_DROP })
    }

    @Test
    fun `AC8 ttl-exhausted packet is dropped not forwarded`() {
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        val channel = ChannelRegistry().apply { declareGroup(7) } // unsubscribed → relay-only
        val link = FakeLink()
        val playback = FakePlayback()
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val node = buildNode(channel, store, mutableSetOf(), link, playback, drops = drops)

        val dest: DeviceId = 0xDE57L
        installRouteVia(node, dest, nextHop = 0x4209L)
        // ttl == 1: cannot survive another hop → dropped.
        val pkt = signedAudio(src, dest, channel = 7, ttl = 1, payload = byteArrayOf(1))

        node.onInbound(BinaryCodec.encode(pkt))

        assertTrue("ttl exhausted → nothing sent", link.sent.isEmpty())
        assertEquals(1, drops.count { it.reason == MeshNode.DropReason.RELAY_DROP || it.reason == MeshNode.DropReason.CHANNEL_DROP })
    }

    // =====================================================================
    // AC-11..14 — channel decision applied inbound (private recipient-only vs relay)
    // =====================================================================

    @Test
    fun `AC14 private channel only the recipient plays`() {
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        // Private channel addressed to THIS node → recipient plays.
        val channel = ChannelRegistry().apply { declarePrivate(42, selfId) }
        val link = FakeLink()
        val playback = FakePlayback()
        val node = buildNode(channel, store, mutableSetOf(), link, playback)

        // destination == selfId, ttl == 1 so it is terminal (play only, no relay).
        val pkt = signedAudio(src, dest = selfId, channel = 42, ttl = 1, payload = byteArrayOf(5, 5))

        node.onInbound(BinaryCodec.encode(pkt))

        assertEquals("recipient plays the private packet", 1, playback.played.size)
        assertTrue("terminal packet not relayed", link.sent.isEmpty())
    }

    @Test
    fun `AC14 private channel a non-recipient relays silently never plays`() {
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        val otherRecipient: DeviceId = 0x9999L
        // Private channel addressed to someone else → this node must NOT play; relays.
        val channel = ChannelRegistry().apply { declarePrivate(42, otherRecipient) }
        val link = FakeLink()
        val playback = FakePlayback()
        val node = buildNode(channel, store, mutableSetOf(), link, playback)

        installRouteVia(node, otherRecipient, nextHop = 0x4209L)
        val pkt = signedAudio(src, dest = otherRecipient, channel = 42, ttl = 5, payload = byteArrayOf(7))

        node.onInbound(BinaryCodec.encode(pkt))

        assertTrue("non-recipient never plays a private packet", playback.played.isEmpty())
        assertEquals("non-recipient relays it onward", 1, link.sent.size)
    }

    // =====================================================================
    // AC-28 / AC-29 / AC-31 / AC-38 — THE IMPERSONATION INTEGRATION TEST
    // (pairing now routed through IdentityBoundPairingAuthority — the security
    //  authority owns the bonded AND deviceId==H(publicKey) AND P-256 gate)
    // =====================================================================

    @Test
    fun `AC28_29_31_38 impersonation via authority - unbonded or id-mismatched pairing installs nothing and forged audio does not verify`() {
        val victim = identity()
        val attacker = identity()
        val store = PeerKeyStore()
        val bonded = mutableSetOf<DeviceId>()
        val channel = ChannelRegistry().apply { declareGroup(7); subscribe(7) }
        val link = FakeLink()
        val playback = FakePlayback()
        val pairing = CopyOnWriteArrayList<MeshNode.PairingOutcome>()
        val node = buildNode(channel, store, bonded, link, playback, pairingResults = pairing)

        // (a) UNBONDED honest pairing: deviceId == H(publicKey) but not bonded → no install.
        node.onInbound(BinaryCodec.encode(PairingPacket(victim.deviceId, victim.keyManager.publicKeyEncoded)))
        assertFalse("unbonded → key NOT installed", store.contains(victim.deviceId))
        assertTrue(pairing.last() is MeshNode.PairingOutcome.RejectedNotBonded)

        // (b) BONDED but ID-MISMATCHED: attacker's key advertised under the VICTIM's deviceId.
        //     Even though the attacker's own MAC is bonded under the victim id, the id does not
        //     hash to the attacker key → install gate (matches()) rejects it (AC-31).
        bonded.add(victim.deviceId) // attacker bonded on its own link but claiming victim id
        val forgedPairing = PairingPacket(victim.deviceId, attacker.keyManager.publicKeyEncoded)
        node.onInbound(BinaryCodec.encode(forgedPairing))
        assertFalse("id-mismatched → key NOT installed (AC-31)", store.contains(victim.deviceId))
        assertTrue(pairing.last() is MeshNode.PairingOutcome.RejectedIdMismatch)

        // Consequence: a forged audio packet sent AS the victim (signed with the attacker's key)
        // does not verify — no key was ever bound to the victim id, so playback never happens.
        val forgedAudio = signedAudio(attacker, dest = selfId, channel = 7, ttl = 5, payload = byteArrayOf(1, 2))
            .copy(sourceId = victim.deviceId) // claim to be the victim
        node.onInbound(BinaryCodec.encode(forgedAudio))
        assertTrue("forged audio under victim identity must not play", playback.played.isEmpty())

        // (c) BONDED + MATCHING (honest victim) → installs.
        node.onInbound(BinaryCodec.encode(PairingPacket(victim.deviceId, victim.keyManager.publicKeyEncoded)))
        assertTrue("bonded + id-matching honest pairing installs", store.contains(victim.deviceId))
        assertTrue(pairing.last() is MeshNode.PairingOutcome.Installed)
    }

    // =====================================================================
    // AC-17 — outbound: capture → sign → serialize → route → verifiable frame
    // =====================================================================

    @Test
    fun `AC17 outbound capture-sign-route produces a signed frame whose signature verifies`() {
        // This node's own signing identity must be the one whose key we install for verification,
        // so build the node explicitly and capture its KeyManager.
        val ownKeyManager = KeyManager.generate()
        val store = PeerKeyStore()
        store.install(PairingPacket(selfId, ownKeyManager.publicKeyEncoded)) { true } // verify uses sourceId=selfId

        val signer = PacketSigner(ownKeyManager, store)
        val table = RoutingTable(fixedClock)
        val engine = RoutingEngine(selfId, table, zeroCost)
        val channel = ChannelRegistry()
        val link = FakeLink()
        val capture = FakeCapture(byteArrayOf(11, 22, 33))
        val pipeline = AudioPipeline(capture, FakePlayback(), PassThroughCodec(), PlaybackGate { it == true })
        val node = MeshNode(
            selfId = selfId,
            packetSigner = signer,
            routingEngine = engine,
            routingTable = table,
            playRelayDecider = PlayRelayDecider(channel),
            audioPipeline = pipeline,
            pairingAuthority = authority(store, mutableSetOf()),
            link = link,
        )

        val dest: DeviceId = 0xDE57L
        val nextHop: DeviceId = 0x4209L
        table.upsert(dest, nextHop, 1)

        val sent = node.captureAndSend(dest, channelId = 7, ttl = 5)

        assertTrue("a frame was captured and sent", sent)
        assertEquals(1, link.sent.size)
        val (hop, frame) = link.sent.single()
        assertEquals(nextHop, hop)
        val outgoing = BinaryCodec.decode(frame) as AudioPacket
        assertEquals(selfId, outgoing.sourceId)
        // The signature verifies against this node's installed public key over canonical bytes.
        assertTrue(
            "outbound signature verifies",
            signer.verify(outgoing.sourceId, BinaryCodec.canonicalBytes(outgoing), outgoing.signature),
        )
    }

    @Test
    fun `outbound returns false on capture dropout (AC-22 non-fatal)`() {
        val store = PeerKeyStore()
        val channel = ChannelRegistry()
        val link = FakeLink()
        val node = buildNode(
            channel, store, mutableSetOf(), link, FakePlayback(),
            capture = FakeCapture(null), // dropout
        )
        val sent = node.captureAndSend(0xDE57L, channelId = 7, ttl = 5)
        assertFalse("dropout → no frame, no send", sent)
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun `malformed inbound frame is dropped observably and never throws`() {
        val store = PeerKeyStore()
        val channel = ChannelRegistry()
        val link = FakeLink()
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val node = buildNode(channel, store, mutableSetOf(), link, FakePlayback(), drops = drops)

        node.onInbound(byteArrayOf(99, 1, 2, 3)) // unknown tag / garbage

        assertEquals(1, drops.count { it.reason == MeshNode.DropReason.MALFORMED })
    }

    // =====================================================================
    // AC-36 — inbound RoutingAnnouncement applied via applyAnnouncement over the
    //         REAL packet path (two MeshNodes): A's announcement installs a route
    //         in B; a later audio packet relays via the learned next-hop.
    // =====================================================================

    @Test
    fun `AC36 inbound routing announcement installs a route over the real packet path and a later audio packet relays via the learned next-hop`() {
        // Two distinct nodes. B is the unit under test; A is the announcing neighbour.
        val nodeAId: DeviceId = 0xAAAAL
        val nodeBId: DeviceId = 0xBBBBL
        val destC: DeviceId = 0xCCCCL // a destination A advertises (A's neighbour)

        // ---- Build node B (unsubscribed group member → relay-only on inbound audio) ----
        val src = identity()
        val storeB = PeerKeyStore().also { installKey(it, src) }
        val channelB = ChannelRegistry().apply { declareGroup(7) } // unsubscribed → relay only
        val linkB = FakeLink()
        val playbackB = FakePlayback()
        val nodeB = buildNode(
            channelB, storeB, mutableSetOf(), linkB, playbackB,
            nodeSelfId = nodeBId,
        )

        // ---- A builds a real RoutingAnnouncement advertising neighbour C ----
        // (built directly from a RoutingEngine for A, the way the T14 service emission pump would).
        val engineA = RoutingEngine(nodeAId, RoutingTable(fixedClock), zeroCost)
        // Seed A's neighbour set by building the announcement over [C]; buildAnnouncement prices
        // each neighbour via the cost source (zeroCost → 0) and stamps a sequence number.
        val announcementFromA = engineA.buildAnnouncement(listOf(destC))
        assertEquals("A announces exactly its one neighbour C", 1, announcementFromA.neighbours.size)

        // ---- B receives A's announcement THROUGH onInbound (the real packet path) ----
        // Before: B has no route to C → a relay toward C would forward-fail.
        assertNull("B has no route to C before the announcement", routeTables[nodeB]!!.nextHop(destC))
        nodeB.onInbound(BinaryCodec.encode(announcementFromA))

        // After applyAnnouncement: dest C is reachable via next-hop A (the sender).
        assertEquals("B learned a route to C via A from the inbound announcement", nodeAId, routeTables[nodeB]!!.nextHop(destC))
        assertEquals("B also learned a direct route to the sender A", nodeAId, routeTables[nodeB]!!.nextHop(nodeAId))

        // ---- A later audio packet destined for C now relays via the learned next-hop A ----
        val pkt = signedAudio(src, dest = destC, channel = 7, ttl = 5, payload = byteArrayOf(4, 2))
        nodeB.onInbound(BinaryCodec.encode(pkt))

        assertEquals("the audio packet relays over the route learned from the real announcement", 1, linkB.sent.size)
        val (hop, frame) = linkB.sent.single()
        assertEquals("relayed via the next-hop installed by the inbound announcement", nodeAId, hop)
        val relayed = BinaryCodec.decode(frame) as AudioPacket
        assertEquals("ttl decremented by one on relay", 4, relayed.ttl)
        assertTrue("relay only (unsubscribed) → no playback", playbackB.played.isEmpty())
    }

    // =====================================================================
    // AC-39 — inbound AckPacket → observable drop (UNSUPPORTED_ACK), nothing else;
    //         the inbound dispatch is exhaustive (no silent swallow).
    // =====================================================================

    @Test
    fun `AC39 inbound ack packet is dropped observably as UNSUPPORTED_ACK and nothing else happens`() {
        val store = PeerKeyStore()
        val channel = ChannelRegistry()
        val link = FakeLink()
        val playback = FakePlayback()
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val pairing = CopyOnWriteArrayList<MeshNode.PairingOutcome>()
        val node = buildNode(
            channel, store, mutableSetOf(), link, playback,
            drops = drops, pairingResults = pairing,
        )

        node.onInbound(BinaryCodec.encode(AckPacket(senderId = 0xACE5L, packetId = 0x1234L, status = AckStatus.ACCEPTED)))

        assertEquals("ack → exactly one observable drop", 1, drops.size)
        assertEquals(MeshNode.DropReason.UNSUPPORTED_ACK, drops.single().reason)
        assertTrue("ack must not play", playback.played.isEmpty())
        assertTrue("ack must not send/relay", link.sent.isEmpty())
        assertTrue("ack must not produce a pairing verdict", pairing.isEmpty())
    }

    // =====================================================================
    // BROADCAST FLOOD — BROADCAST_DEVICE_ID sentinel
    // =====================================================================

    @Test
    fun `broadcastCapture_sendsToEachConnectedPeer`() {
        // Build a node with a fixed capture frame so captureAndSend always produces a packet.
        val store = PeerKeyStore()
        val channel = ChannelRegistry()
        val link = FakeLink()
        val node = buildNode(
            channel, store, mutableSetOf(), link, FakePlayback(),
            capture = FakeCapture(byteArrayOf(1, 2, 3)),
        )

        val peerA: DeviceId = 0xAAAAL
        val peerB: DeviceId = 0xBBBBL
        val peerC: DeviceId = 0xCCCCL

        val sent = node.captureAndSend(
            destinationId = MeshNode.BROADCAST_DEVICE_ID,
            channelId = 1,
            ttl = 5,
            connectedPeers = listOf(peerA, peerB, peerC, selfId), // selfId excluded
        )

        assertTrue("broadcast with connected peers must return true", sent)
        // One frame should be sent to each peer (excluding selfId).
        val hops = link.sent.map { it.first }
        assertTrue("frame sent to peer A", hops.contains(peerA))
        assertTrue("frame sent to peer B", hops.contains(peerB))
        assertTrue("frame sent to peer C", hops.contains(peerC))
        assertFalse("selfId must not receive its own broadcast", hops.contains(selfId))
        assertEquals("exactly 3 frames sent (one per non-self peer)", 3, link.sent.size)
    }

    @Test
    fun `broadcastCapture_receiverDedupsViaPacketId`() {
        // Verify that a broadcast packet arriving on two different links (loop-back scenario)
        // is played only once — the replay guard deduplicates by (sourceId, packetId).
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        // Subscribed group channel so the node plays (not just relays).
        val channel = ChannelRegistry().apply { declareGroup(1); subscribe(1) }
        val link = FakeLink()
        val playback = FakePlayback()
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val node = buildNode(channel, store, mutableSetOf(), link, playback, drops = drops)

        // A broadcast packet (destinationId == BROADCAST_DEVICE_ID) signed by src.
        val pkt = signedAudio(
            src,
            dest = MeshNode.BROADCAST_DEVICE_ID,
            channel = 1,
            ttl = 5,
            payload = byteArrayOf(7, 8, 9),
            packetId = 99L,
        )
        val frame = BinaryCodec.encode(pkt)

        // Deliver the same frame twice (simulating two link paths delivering the same flood).
        node.onInbound(frame)
        node.onInbound(frame)

        assertEquals("broadcast packet played exactly once (dedup by packetId)", 1, playback.played.size)
        assertEquals(1, drops.count { it.reason == MeshNode.DropReason.REPLAY })
    }

    // =====================================================================
    // I1 PLAY-PATH — subscription is required for received broadcast audio to play
    //
    // Root cause: MeshAssembly.start() previously called declareGroup(MeshAssembly.DEFAULT_CHANNEL_ID) but
    // NOT subscribe(MeshAssembly.DEFAULT_CHANNEL_ID). PlayRelayDecider.decide() returns Relay-only for a
    // group channel the node is not subscribed to, so every inbound group packet was
    // silently relayed (or dropped when there was no relay route) and never played locally.
    // Fix: MeshAssembly.start() now calls both declareGroup AND subscribe.
    //
    // This pair of tests proves subscription is required AND is now sufficient:
    // (a) declareGroup-only → DOES NOT play;
    // (b) declareGroup + subscribe → DOES play.
    // =====================================================================

    @Test
    fun `I1 group channel without subscribe does NOT play received broadcast audio`() {
        // Reproduce the pre-fix wiring: declareGroup but NO subscribe.
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        val channel = ChannelRegistry().apply { declareGroup(MeshAssembly.DEFAULT_CHANNEL_ID) } // subscribe() NOT called
        val link = FakeLink()
        val playback = FakePlayback()
        val drops = CopyOnWriteArrayList<MeshNode.DropEvent>()
        val node = buildNode(channel, store, mutableSetOf(), link, playback, drops = drops)

        // A broadcast group packet on the default channel — the kind the capture pump sends.
        val pkt = signedAudio(
            src,
            dest = MeshNode.BROADCAST_DEVICE_ID,
            channel = MeshAssembly.DEFAULT_CHANNEL_ID,
            ttl = 5,
            payload = byteArrayOf(1, 2, 3),
            packetId = 1001L,
        )
        node.onInbound(BinaryCodec.encode(pkt))

        // Without subscribe the decider returns Relay-only (or Drop); it must never play.
        assertTrue(
            "a node that only declareGroup (no subscribe) must NOT play received group audio",
            playback.played.isEmpty(),
        )
    }

    @Test
    fun `I1 group channel with declareGroup AND subscribe PLAYS received broadcast audio`() {
        // Reproduce the post-fix wiring: declareGroup + subscribe (what MeshAssembly now does).
        val src = identity()
        val store = PeerKeyStore().also { installKey(it, src) }
        val channel = ChannelRegistry().apply { declareGroup(MeshAssembly.DEFAULT_CHANNEL_ID); subscribe(MeshAssembly.DEFAULT_CHANNEL_ID) }
        val link = FakeLink()
        val playback = FakePlayback()
        val node = buildNode(channel, store, mutableSetOf(), link, playback)

        // Same broadcast group packet.
        val pkt = signedAudio(
            src,
            dest = MeshNode.BROADCAST_DEVICE_ID,
            channel = MeshAssembly.DEFAULT_CHANNEL_ID,
            ttl = 5,
            payload = byteArrayOf(4, 5, 6),
            packetId = 1002L,
        )
        node.onInbound(BinaryCodec.encode(pkt))

        assertEquals(
            "a node that declareGroup + subscribe MUST play received group audio",
            1,
            playback.played.size,
        )
    }

    // ---- helper: install a route the node will use for relay/outbound ----

    /**
     * Install a route to [dest] via [nextHop] on the same [RoutingTable] the node was built
     * with (captured in [routeTables] by [buildNode]). The node's [RoutingEngine] and its
     * outbound next-hop lookup both read this exact table instance, so a relay/outbound send
     * resolves the next-hop. Uses only the frozen public [RoutingTable.upsert] API.
     */
    private fun installRouteVia(node: MeshNode, dest: DeviceId, nextHop: DeviceId) {
        val table = routeTables[node] ?: error("node was not built via buildNode")
        table.upsert(dest, nextHop, 1)
    }

    /** Per-node table handle so relay tests can install routes through the same instance. */
    private val routeTables = HashMap<MeshNode, RoutingTable>()

    /** Per-node engine handle so tests can build announcements from the node's own engine. */
    private val routeEngines = HashMap<MeshNode, RoutingEngine>()
}
