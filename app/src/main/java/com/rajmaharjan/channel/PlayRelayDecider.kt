package com.rajmaharjan.channel

import com.rajmaharjan.serialization.AudioPacket
import com.rajmaharjan.serialization.DeviceId

/**
 * The outcome of [PlayRelayDecider.decide] for one incoming [AudioPacket] on *this*
 * device (T5, AC-11..AC-14).
 *
 * Sealed so every consumer (the W4 audio/relay wiring) must handle each case with an
 * **exhaustive `when` and no `else`** — a new variant becomes a compile error, which is
 * the property we want for privacy-sensitive routing: no silent default that might play
 * a packet it should not.
 *
 * The four variants are mutually exclusive:
 * - [Play] — play locally only; do **not** relay onward.
 * - [Relay] — relay onward only; do **not** play (the silent-relay case for a
 *   private-channel hop that is not the recipient — AC-14).
 * - [PlayAndRelay] — play locally **and** relay onward (a subscribed group member —
 *   AC-13).
 * - [Drop] — neither play nor relay (e.g. unknown channel kind, or the packet cannot
 *   travel further).
 */
sealed interface PlayRelayDecision {

    /** Play this packet locally; do not relay it onward. */
    data object Play : PlayRelayDecision

    /**
     * Relay this packet onward; do **not** play it. This is the silent-relay outcome
     * for a non-recipient hop on a private channel (AC-14) and for an unsubscribed
     * device on a group channel (AC-12).
     */
    data object Relay : PlayRelayDecision

    /** Play this packet locally **and** relay it onward (subscribed group member, AC-13). */
    data object PlayAndRelay : PlayRelayDecision

    /** Neither play nor relay (unknown channel, or no remaining hops). */
    data object Drop : PlayRelayDecision
}

/**
 * Decides whether *this* device should play, relay, both, or drop an incoming audio
 * packet, from the local [ChannelRegistry]'s view of the channel (T5).
 *
 * ## Rules
 *
 * - **Group channel** (AC-13): if this device is subscribed → [PlayRelayDecision.PlayAndRelay]
 *   (play *and* relay); if not subscribed → [PlayRelayDecision.Relay] (relay-only, AC-12) so
 *   the mesh keeps carrying the audio to subscribers further out.
 * - **Private channel** (AC-14): **only** the channel's intended recipient plays. The
 *   recipient is the device whose id equals the packet's [AudioPacket.destinationId]; every
 *   other hop relays **silently** ([PlayRelayDecision.Relay]) and never plays. This is the
 *   privacy invariant of the whole layer.
 * - **Unknown channel** (no kind recorded in the registry): fail safe — [PlayRelayDecision.Drop]
 *   (never play a packet whose channel we cannot classify).
 *
 * ## Relay vs Drop on remaining hops
 *
 * A packet can only be relayed onward if it has at least one hop of TTL left. When a packet
 * would otherwise be relayed-only but its [AudioPacket.ttl] is already exhausted (`<= 1`,
 * i.e. no hop remains after this one), there is nothing to relay and the result collapses to
 * [PlayRelayDecision.Drop]. The play decision is independent of TTL — a recipient still plays
 * a packet that has reached the end of its TTL.
 *
 * ## Privacy invariant (binding)
 *
 * For a [ChannelKind.Private] channel, [decide] returns a play-bearing variant
 * ([PlayRelayDecision.Play] / [PlayRelayDecision.PlayAndRelay]) **iff**
 * `selfDeviceId == packet.destinationId`. Every other device receives
 * [PlayRelayDecision.Relay] or [PlayRelayDecision.Drop] — it never plays. The recipient is
 * cross-checked against the packet's `destinationId`, so a non-recipient cannot play even a
 * private packet on a channel it happens to be subscribed to.
 *
 * Pure Kotlin (no Android imports); JVM-unit-testable.
 *
 * @property registry this device's subscription / channel-kind registry.
 */
class PlayRelayDecider(private val registry: ChannelRegistry) {

    /**
     * Decides the play/relay outcome for [packet] on the device identified by [selfDeviceId].
     *
     * @param packet the incoming audio packet.
     * @param selfDeviceId the id of the device making the decision (this node).
     * @return the [PlayRelayDecision]; for a private channel a play-bearing result is returned
     *   **only** when [selfDeviceId] equals [AudioPacket.destinationId] (privacy invariant).
     */
    fun decide(packet: AudioPacket, selfDeviceId: DeviceId): PlayRelayDecision =
        when (val kind = registry.kindOf(packet.channelId)) {
            // Unknown channel: fail safe, never play.
            null -> PlayRelayDecision.Drop

            // Group channel: subscribers play AND relay; non-subscribers relay only.
            ChannelKind.Group ->
                if (registry.isSubscribed(packet.channelId)) {
                    relayAware(packet, ifRelayable = PlayRelayDecision.PlayAndRelay, ifTerminal = PlayRelayDecision.Play)
                } else {
                    relayAware(packet, ifRelayable = PlayRelayDecision.Relay, ifTerminal = PlayRelayDecision.Drop)
                }

            // Private channel: ONLY the intended recipient plays; everyone else relays silently.
            is ChannelKind.Private ->
                if (isRecipient(kind, packet, selfDeviceId)) {
                    relayAware(packet, ifRelayable = PlayRelayDecision.PlayAndRelay, ifTerminal = PlayRelayDecision.Play)
                } else {
                    relayAware(packet, ifRelayable = PlayRelayDecision.Relay, ifTerminal = PlayRelayDecision.Drop)
                }
        }

    /**
     * True iff [selfDeviceId] is the legitimate recipient of a private-channel [packet].
     *
     * Requires agreement between the registry's recorded recipient ([ChannelKind.Private.destinationId])
     * **and** the packet's [AudioPacket.destinationId], and that this device is that recipient.
     * Demanding both closes the gap where a packet's `destinationId` is forged to a non-recipient
     * or where the registry and packet disagree: any mismatch means "not the recipient", so the
     * device falls through to silent relay/drop and never plays (AC-14, privacy invariant).
     */
    private fun isRecipient(
        kind: ChannelKind.Private,
        packet: AudioPacket,
        selfDeviceId: DeviceId,
    ): Boolean =
        selfDeviceId == packet.destinationId && selfDeviceId == kind.destinationId

    /**
     * Picks [ifRelayable] when [packet] still has a hop of TTL to travel onward, else
     * [ifTerminal] (the result with the relay component stripped). Keeps the play component
     * independent of TTL: a terminal packet is still played by a recipient/subscriber.
     */
    private fun relayAware(
        packet: AudioPacket,
        ifRelayable: PlayRelayDecision,
        ifTerminal: PlayRelayDecision,
    ): PlayRelayDecision =
        if (packet.ttl > 1) ifRelayable else ifTerminal
}
