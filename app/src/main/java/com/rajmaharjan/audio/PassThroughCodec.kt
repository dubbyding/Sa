package com.rajmaharjan.audio

/**
 * Pass-through [Codec] stub (T6, AC-20).
 *
 * A trivial identity codec used as the placeholder while the real codec is an open
 * question (codec TBD — see [Codec] and TASKS.md T6). It returns a **defensive copy**
 * of its input so the pipeline can treat encoded/decoded arrays as independent,
 * immutable values (honouring the `AudioPacket` read-only-payload contract) without
 * accidentally sharing the caller's buffer.
 *
 * Swapping this for a real codec later is non-breaking: only this file is replaced; the
 * pipeline and its tests depend on the [Codec] seam, not on this concrete type.
 */
class PassThroughCodec : Codec {
    /** Identity encode — returns a defensive copy of [frame]. */
    override fun encode(frame: ByteArray): ByteArray = frame.copyOf()

    /** Identity decode — returns a defensive copy of [bytes]. */
    override fun decode(bytes: ByteArray): ByteArray = bytes.copyOf()
}
