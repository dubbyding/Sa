package com.rajmaharjan.channel

import com.rajmaharjan.serialization.ChannelId
import com.rajmaharjan.serialization.DeviceId
import java.util.concurrent.ConcurrentHashMap

/**
 * Channel kind — the closed group/private distinction that drives the play/relay
 * decision (T5, AC-13/AC-14).
 *
 * Modelled as a sealed hierarchy (not a bare enum) because a [Private] channel carries
 * an extra piece of state — its intended recipient [Private.destinationId] — that a
 * [Group] channel does not. Keeping the recipient *on the channel kind* (rather than
 * trusting only the packet's `destinationId`) lets [PlayRelayDecider] cross-check the
 * registry's view of a private channel against the packet, which is the privacy-critical
 * property of this layer.
 *
 * The hierarchy is `sealed` so consumers get an exhaustive `when` with no `else`.
 */
sealed interface ChannelKind {

    /**
     * A many-to-many group channel: every subscribed device both plays and relays
     * audio on it (AC-13). There is no single intended recipient.
     */
    data object Group : ChannelKind

    /**
     * A one-to-one private channel addressed to exactly one device, [destinationId].
     * Only that device may *play* packets on this channel; every other hop relays
     * silently (AC-14). The registry records the intended recipient so the decider can
     * enforce "recipient-only play" independently of any single packet's claims.
     *
     * @property destinationId the only device permitted to play audio on this channel.
     */
    data class Private(val destinationId: DeviceId) : ChannelKind
}

/**
 * Per-device channel subscription registry for the `channel` layer (T5).
 *
 * Records, for *this* device:
 * - **which channels it is subscribed to** ([isSubscribed]) — i.e. channels whose audio
 *   it wants to play, and
 * - **what kind each known channel is** ([kindOf]) — [ChannelKind.Group] vs
 *   [ChannelKind.Private] (with the private channel's intended recipient).
 *
 * Subscription and channel-kind are tracked separately on purpose: a device may *know*
 * a channel is private (and therefore must relay its packets) without being subscribed
 * to it, and the group/private kind is a property of the channel itself, independent of
 * whether this device subscribes.
 *
 * This class is pure Kotlin (no Android imports) so the play/relay logic stays
 * JVM-unit-testable off-device. It is backed by [ConcurrentHashMap]/concurrent set so
 * subscription updates and decision reads can run on different threads without external
 * locking; each individual read/write is safe.
 */
class ChannelRegistry {

    /** Channels this device is subscribed to (wants to play). */
    private val subscriptions: MutableSet<ChannelId> =
        ConcurrentHashMap.newKeySet()

    /** Known channel kinds, keyed by channel id (group vs private + recipient). */
    private val kinds = ConcurrentHashMap<ChannelId, ChannelKind>()

    /**
     * Records [channelId] as a group channel. Idempotent; overwrites any prior kind for
     * the same id (a channel's kind is expected to be stable, but re-declaring is safe).
     */
    fun declareGroup(channelId: ChannelId) {
        kinds[channelId] = ChannelKind.Group
    }

    /**
     * Records [channelId] as a private channel addressed to [destinationId] — the only
     * device permitted to play its packets. Idempotent; overwrites any prior kind.
     */
    fun declarePrivate(channelId: ChannelId, destinationId: DeviceId) {
        kinds[channelId] = ChannelKind.Private(destinationId)
    }

    /** Subscribes this device to [channelId] (so it will play that channel's audio). */
    fun subscribe(channelId: ChannelId) {
        subscriptions.add(channelId)
    }

    /** Removes this device's subscription to [channelId]. Idempotent. */
    fun unsubscribe(channelId: ChannelId) {
        subscriptions.remove(channelId)
    }

    /** True iff this device is subscribed to [channelId]. */
    fun isSubscribed(channelId: ChannelId): Boolean = subscriptions.contains(channelId)

    /**
     * The recorded [ChannelKind] for [channelId], or `null` if the channel is unknown to
     * this device. A `null` kind means the decider has no group/private information and
     * must fail safe (relay/drop, never play) — see [PlayRelayDecider].
     */
    fun kindOf(channelId: ChannelId): ChannelKind? = kinds[channelId]
}
