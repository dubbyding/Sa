package com.rajmaharjan.audio

/**
 * Audio codec seam (T6, AC-20/AC-21).
 *
 * Compresses a captured PCM audio [frame] into wire bytes ([encode]) and reverses the
 * transform on receipt ([decode]). This interface deliberately says **nothing** about
 * which concrete codec is used: choosing a real codec (e.g. Opus) is an open question
 * (PLAN — codec TBD), so the audio pipeline depends only on this seam and never on a
 * concrete codec type.
 *
 * The encoded bytes produced by [encode] are what get carried as the
 * [com.rajmaharjan.serialization.AudioPacket.payload]; [decode] turns a received
 * payload back into a playable PCM frame. Building/parsing the actual `AudioPacket` is
 * the serialization layer's concern (T2) — this seam only does the audio transform.
 *
 * ## Contract
 *
 * - [encode] and [decode] are pure with respect to their input: they must not mutate
 *   the supplied array in place (the `AudioPacket` payload contract treats payload
 *   bytes as immutable once constructed — see `Messages.kt`).
 * - Implementations should be allocation-disciplined for the real-time path, but that
 *   is a quality concern, not part of the type contract.
 * - A correct codec round-trips: `decode(encode(frame))` reproduces the original frame
 *   for the stub, and is a near-lossless reconstruction for a real lossy codec.
 *
 * The swappable-stub design makes replacing the implementation non-breaking
 * (rollback_notes, TASKS.md T6).
 */
interface Codec {
    /** Compress a captured PCM [frame] into wire bytes for an `AudioPacket` payload. */
    fun encode(frame: ByteArray): ByteArray

    /** Decompress received payload [bytes] back into a playable PCM frame. */
    fun decode(bytes: ByteArray): ByteArray
}
