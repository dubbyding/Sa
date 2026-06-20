package com.rajmaharjan.channel

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [PlayRelayDecider] and [ChannelRegistry] (T5, AC-11..AC-14).
 *
 * Privacy-critical focus (AC-14): the tests assert not only that the intended recipient of a
 * private channel plays, but — crucially — that *non-recipient* hops are returned a
 * non-play decision ([PlayRelayDecision.Relay]/[PlayRelayDecision.Drop]), including a device
 * that is subscribed to some *other* channel. A non-recipient must never play a private-channel
 * packet.
 */
class PlayRelayDeciderTest {

    private companion object {
        const val SELF: DeviceId = 0x0000_0000_0000_00AAL
        const val RECIPIENT: DeviceId = 0x0000_0000_0000_00BBL
        const val SOURCE: DeviceId = 0x0000_0000_0000_00CCL
        const val OTHER: DeviceId = 0x0000_0000_0000_00DDL

        const val GROUP_CHANNEL: ChannelId = 1
        const val PRIVATE_CHANNEL: ChannelId = 2
        const val OTHER_CHANNEL: ChannelId = 3

        val EMPTY: ByteArray = ByteArray(0)

        /** Builds an [AudioPacket] with [ttl] high enough to relay onward unless overridden. */
        fun packet(
            channelId: ChannelId,
            destinationId: DeviceId,
            sourceId: DeviceId = SOURCE,
            ttl: Int = 5,
        ): AudioPacket =
            AudioPacket(
                sourceId = sourceId,
                destinationId = destinationId,
                channelId = channelId,
                packetId = 0L,
                payload = EMPTY,
                signature = EMPTY,
                ttl = ttl,
            )

        /** True iff [decision] would cause local playback. */
        fun playsAudio(decision: PlayRelayDecision): Boolean =
            when (decision) {
                PlayRelayDecision.Play -> true
                PlayRelayDecision.PlayAndRelay -> true
                PlayRelayDecision.Relay -> false
                PlayRelayDecision.Drop -> false
            }
    }

    // AC-11 — a subscribed device plays.
    @Test
    fun ac11_subscribedDevicePlays() {
        val registry = ChannelRegistry().apply {
            declareGroup(GROUP_CHANNEL)
            subscribe(GROUP_CHANNEL)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(GROUP_CHANNEL, destinationId = OTHER), SELF)

        assertTrue("subscribed device must play", playsAudio(decision))
    }

    // AC-12 — an unsubscribed device relays and does NOT play.
    @Test
    fun ac12_unsubscribedDeviceRelaysDoesNotPlay() {
        val registry = ChannelRegistry().apply {
            declareGroup(GROUP_CHANNEL)
            // not subscribed
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(GROUP_CHANNEL, destinationId = OTHER), SELF)

        assertEquals(PlayRelayDecision.Relay, decision)
        assertFalse("unsubscribed device must not play", playsAudio(decision))
    }

    // AC-13 — group channel: a subscribed device relays AND plays (PlayAndRelay).
    @Test
    fun ac13_groupChannelSubscribedRelaysAndPlays() {
        val registry = ChannelRegistry().apply {
            declareGroup(GROUP_CHANNEL)
            subscribe(GROUP_CHANNEL)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(GROUP_CHANNEL, destinationId = OTHER), SELF)

        assertEquals(PlayRelayDecision.PlayAndRelay, decision)
    }

    // AC-14a — private channel: ONLY the destinationId device plays.
    @Test
    fun ac14_privateChannelRecipientPlays() {
        // The deciding device IS the recipient.
        val registry = ChannelRegistry().apply {
            declarePrivate(PRIVATE_CHANNEL, destinationId = RECIPIENT)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(PRIVATE_CHANNEL, destinationId = RECIPIENT), RECIPIENT)

        assertTrue("private-channel recipient must play", playsAudio(decision))
    }

    // AC-14b — private channel: a non-recipient hop relays silently and never plays.
    @Test
    fun ac14_privateChannelNonRecipientRelaysSilently() {
        // SELF is not the recipient; packet is addressed to RECIPIENT.
        val registry = ChannelRegistry().apply {
            declarePrivate(PRIVATE_CHANNEL, destinationId = RECIPIENT)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(PRIVATE_CHANNEL, destinationId = RECIPIENT), SELF)

        assertEquals(PlayRelayDecision.Relay, decision)
        assertFalse("non-recipient must NEVER play a private packet", playsAudio(decision))
    }

    // AC-14c — privacy regression: a device subscribed to a DIFFERENT channel still does
    // not play a private packet addressed elsewhere.
    @Test
    fun ac14_subscribedElsewhereStillDoesNotPlayPrivatePacketAddressedElsewhere() {
        val registry = ChannelRegistry().apply {
            // SELF subscribes to (and knows) some other channel...
            declareGroup(OTHER_CHANNEL)
            subscribe(OTHER_CHANNEL)
            // ...but the private channel is addressed to RECIPIENT, not SELF.
            declarePrivate(PRIVATE_CHANNEL, destinationId = RECIPIENT)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(PRIVATE_CHANNEL, destinationId = RECIPIENT), SELF)

        assertFalse(
            "a device subscribed elsewhere must never play a private packet addressed to another device",
            playsAudio(decision),
        )
        assertEquals(PlayRelayDecision.Relay, decision)
    }

    // AC-14d — privacy regression: even if SELF subscribed to the private channel itself,
    // it must not play unless it is the destinationId.
    @Test
    fun ac14_subscribedToPrivateChannelButNotRecipientDoesNotPlay() {
        val registry = ChannelRegistry().apply {
            declarePrivate(PRIVATE_CHANNEL, destinationId = RECIPIENT)
            subscribe(PRIVATE_CHANNEL) // subscribing is irrelevant for private channels
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(PRIVATE_CHANNEL, destinationId = RECIPIENT), SELF)

        assertFalse("subscription must not override private recipient-only play", playsAudio(decision))
    }

    // Defence-in-depth: registry/packet destination disagreement => not the recipient => no play.
    @Test
    fun privateChannelPacketDestinationMismatchDoesNotPlay() {
        // Registry says the channel is addressed to RECIPIENT, but the packet claims SELF.
        val registry = ChannelRegistry().apply {
            declarePrivate(PRIVATE_CHANNEL, destinationId = RECIPIENT)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(PRIVATE_CHANNEL, destinationId = SELF), SELF)

        assertFalse("registry/packet destination mismatch must not play", playsAudio(decision))
    }

    // Unknown channel kind fails safe: never play, drop.
    @Test
    fun unknownChannelDrops() {
        val decider = PlayRelayDecider(ChannelRegistry())

        val decision = decider.decide(packet(GROUP_CHANNEL, destinationId = OTHER), SELF)

        assertEquals(PlayRelayDecision.Drop, decision)
        assertFalse(playsAudio(decision))
    }

    // TTL exhausted: relay-only outcomes collapse to Drop (nothing left to forward)...
    @Test
    fun unsubscribedGroupAtTerminalTtlDrops() {
        val registry = ChannelRegistry().apply { declareGroup(GROUP_CHANNEL) }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(GROUP_CHANNEL, destinationId = OTHER, ttl = 1), SELF)

        assertEquals(PlayRelayDecision.Drop, decision)
    }

    // ...but a subscriber at terminal TTL still PLAYS (just cannot relay further).
    @Test
    fun subscribedGroupAtTerminalTtlPlaysOnly() {
        val registry = ChannelRegistry().apply {
            declareGroup(GROUP_CHANNEL)
            subscribe(GROUP_CHANNEL)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(GROUP_CHANNEL, destinationId = OTHER, ttl = 1), SELF)

        assertEquals(PlayRelayDecision.Play, decision)
        assertTrue(playsAudio(decision))
    }

    // Private recipient at terminal TTL still plays.
    @Test
    fun privateRecipientAtTerminalTtlPlaysOnly() {
        val registry = ChannelRegistry().apply {
            declarePrivate(PRIVATE_CHANNEL, destinationId = RECIPIENT)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(PRIVATE_CHANNEL, destinationId = RECIPIENT, ttl = 1), RECIPIENT)

        assertEquals(PlayRelayDecision.Play, decision)
    }

    // AC-14e — private channel: a non-recipient at terminal TTL drops (relay stripped, never plays).
    @Test
    fun ac14_privateChannelNonRecipientAtTerminalTtl_drops() {
        // SELF is not the recipient and no hop remains: relay-only collapses to Drop, never plays.
        val registry = ChannelRegistry().apply {
            declarePrivate(PRIVATE_CHANNEL, destinationId = RECIPIENT)
        }
        val decider = PlayRelayDecider(registry)

        val decision = decider.decide(packet(PRIVATE_CHANNEL, destinationId = RECIPIENT, ttl = 1), SELF)

        assertEquals(PlayRelayDecision.Drop, decision)
        assertFalse("non-recipient at terminal TTL must NEVER play a private packet", playsAudio(decision))
    }

    // ---- Fix 8: ChannelRegistry.kinds cap at MAX_CHANNELS ----

    @Test
    fun channelRegistry_existingKeyUpdatePastCapSucceeds() {
        val registry = ChannelRegistry()
        // Fill to exactly MAX_CHANNELS
        for (i in 0 until ChannelRegistry.MAX_CHANNELS) {
            registry.declareGroup(i)
        }
        assertEquals(0L, registry.rejectedForCapacityCount())

        // New key beyond cap must be rejected
        registry.declareGroup(ChannelRegistry.MAX_CHANNELS)
        assertEquals(1L, registry.rejectedForCapacityCount())
        org.junit.Assert.assertNull(registry.kindOf(ChannelRegistry.MAX_CHANNELS))

        // Re-declaring an EXISTING key with a different kind must succeed regardless of cap
        registry.declarePrivate(0, destinationId = RECIPIENT)
        assertEquals(ChannelKind.Private(RECIPIENT), registry.kindOf(0))
        // Rejection counter must not increase for an existing-key update
        assertEquals(1L, registry.rejectedForCapacityCount())
    }

    @Test
    fun channelRegistry_cap_blocksNewChannelsWhenFull() {
        val registry = ChannelRegistry()
        // Fill to MAX_CHANNELS
        for (i in 0 until ChannelRegistry.MAX_CHANNELS) {
            registry.declareGroup(i)
        }
        assertEquals(0L, registry.rejectedForCapacityCount())

        // New channel beyond cap is rejected
        registry.declareGroup(ChannelRegistry.MAX_CHANNELS)
        assertEquals(1L, registry.rejectedForCapacityCount())
        org.junit.Assert.assertNull(registry.kindOf(ChannelRegistry.MAX_CHANNELS))

        // Existing channel can still be updated (update does not count as rejected)
        registry.declarePrivate(0, destinationId = RECIPIENT)
        assertEquals(ChannelKind.Private(RECIPIENT), registry.kindOf(0))
        assertEquals(1L, registry.rejectedForCapacityCount()) // count didn't go up for update
    }
}
