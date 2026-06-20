package com.rajmaharjan.connection

import com.rajmaharjan.serialization.DeviceId

/**
 * Abstract BLE-event source feeding the `connection` layer (T7).
 *
 * This is the **single seam** between the platform-free connection logic
 * ([PeerRegistry] / [ReconnectScheduler]) and the real Android BLE/GATT stack (T8).
 * The connection layer consumes [ConnectionEvent]s through this interface and never
 * imports an Android type — so the whole layer (peer tracking, RSSI→routing-cost,
 * auto-reconnect, and the authenticated-identity / bond signal) stays
 * JVM-unit-testable off-device. Tests emit fake events; T8 emits real ones.
 *
 * ## Why an explicit bond event (R1)
 *
 * The bond fact is the **authenticated-identity** signal that gates key install
 * (`security`/wiring → `PeerKeyStore.install`, AC-28/AC-29). It MUST flow through the
 * same trusted source as connect/disconnect/RSSI rather than be inferred, so the
 * connection layer can be the single, fail-closed owner of `isBonded`. `connection`
 * does **not** call Android bonding APIs — it only *receives* [ConnectionEvent.Bonded]
 * / [ConnectionEvent.BondRemoved] that T8 raises from the OS bond state.
 */
fun interface ConnectionEventSource {
    /**
     * Register a [listener] to receive [ConnectionEvent]s.
     *
     * @return a handle whose [Subscription.cancel] stops delivery. Implementations
     *   must make `cancel` idempotent.
     */
    fun subscribe(listener: ConnectionEventListener): Subscription

    /** Cancellable subscription handle returned by [ConnectionEventSource.subscribe]. */
    fun interface Subscription {
        /** Stop delivering events to the associated listener. Idempotent. */
        fun cancel()
    }
}

/** Sink for [ConnectionEvent]s. T8 (or a test) pushes; the connection layer reacts. */
fun interface ConnectionEventListener {
    /** Deliver one [event]. Called by the event source; must not block. */
    fun onEvent(event: ConnectionEvent)
}

/**
 * A BLE peer-lifecycle event observed by the transport (T8) and consumed by the
 * connection layer.
 *
 * Sealed so consumers handle every case via an exhaustive `when` (kotlin.md: sealed
 * result types). Every event is keyed by a stable [DeviceId] (FROZEN typealias).
 *
 * The bonded-address↔[DeviceId] mapping the bond is established against is resolved by
 * the emitter (T8) before it raises [Bonded] — the connection layer keys purely on
 * [DeviceId], so it never deals with raw BLE addresses.
 */
sealed interface ConnectionEvent {
    /** The id of the peer this event concerns. */
    val deviceId: DeviceId

    /**
     * A peer became (re)connected at the GATT level, optionally with a fresh [rssi]
     * reading. A connect does **not** by itself imply a bond — identity trust comes
     * only from [Bonded].
     *
     * @property rssi signal strength in dBm if known at connect time, else `null`.
     */
    data class Connected(
        override val deviceId: DeviceId,
        val rssi: Int? = null,
    ) : ConnectionEvent

    /**
     * A peer disconnected at the GATT level. Triggers reconnect scheduling
     * ([ReconnectScheduler], AC-2). A disconnect does **not** clear the bond — a known
     * peer returns without re-pairing (AC-3); bond removal is a separate explicit
     * [BondRemoved] event.
     */
    data class Disconnected(
        override val deviceId: DeviceId,
    ) : ConnectionEvent

    /**
     * A fresh RSSI reading for an already-known peer (AC-4). Lower-magnitude-negative
     * (closer to 0 dBm) means a stronger link.
     *
     * @property rssi signal strength in dBm.
     */
    data class RssiReading(
        override val deviceId: DeviceId,
        val rssi: Int,
    ) : ConnectionEvent

    /**
     * The OS established (or confirmed) a **bond** with this peer — the
     * authenticated-identity signal. Flips `isBonded(deviceId)` to `true`
     * ([PeerRegistry], AC-28). Raised by T8 from the platform bond state.
     */
    data class Bonded(
        override val deviceId: DeviceId,
    ) : ConnectionEvent

    /**
     * The OS removed/lost the bond with this peer (un-pair, key cleared). Flips
     * `isBonded(deviceId)` back to `false` ([PeerRegistry], AC-29) — fail-closed: the
     * peer is treated as unauthenticated until re-bonded.
     */
    data class BondRemoved(
        override val deviceId: DeviceId,
    ) : ConnectionEvent
}
