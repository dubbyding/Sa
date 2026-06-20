package com.rajmaharjan.audio

/**
 * Audio pipeline (T6) — pure-Kotlin, JVM-testable wiring of the capture/encode and
 * decode/playback paths, with all Android framework types isolated behind seams.
 *
 * The Android `AudioRecord`/`AudioTrack`-backed implementations are intentionally **not**
 * written here (they are device-only and instrumented later); this file defines only the
 * seams ([AudioCapture], [AudioPlayback]) and the codec/play-gate collaborators so the
 * pipeline logic can be unit-tested off-device (kotlin.md "isolate Android framework
 * types behind interfaces").
 *
 * Two paths:
 * - **Outbound:** [captureAndEncode] reads one frame from [AudioCapture] and runs it
 *   through [Codec.encode], returning the encoded bytes for the caller (T2/T9) to wrap
 *   in an `AudioPacket`. The packet is intentionally *not* built here.
 * - **Inbound:** [receiveAndPlay] decodes received payload bytes and plays them
 *   **only when** the [PlaybackGate] approves — modelling the T5 play/relay decision via
 *   a tiny boolean seam, never T5's concrete decider type (T5 runs in parallel; the real
 *   decider is wired in at T9).
 */
class AudioPipeline(
    private val capture: AudioCapture,
    private val playback: AudioPlayback,
    private val codec: Codec,
    private val gate: PlaybackGate,
) {
    /**
     * Outbound path (AC-20): read one captured frame and compress it.
     *
     * Returns the encoded bytes ready to become an `AudioPacket.payload`, or `null` when
     * capture is currently unavailable (e.g. a dropout during BLE reconnect — AC-22).
     * A dropout is a normal, non-fatal condition: the caller simply gets no frame this
     * tick and continues; capture resumes automatically once [AudioCapture.isCapturing]
     * is restored.
     */
    fun captureAndEncode(): ByteArray? {
        val frame = capture.readFrame() ?: return null
        return codec.encode(frame)
    }

    /**
     * Inbound path (AC-21): decode received [payload] and play it **only if** [gate]
     * approves for the given [decision] context.
     *
     * The privacy-sensitive invariant (mirrored from T5/AC-12..14): when the gate denies,
     * playback is **not** invoked at all — we never decode-then-discard into the speaker.
     *
     * @return `true` if the frame was played, `false` if the gate denied it.
     */
    fun receiveAndPlay(payload: ByteArray, decision: Any? = null): Boolean {
        if (!gate.shouldPlay(decision)) return false
        val frame = codec.decode(payload)
        playback.play(frame)
        return true
    }
}

/**
 * Capture seam (T6) — the Android `AudioRecord`-backed implementation is added later.
 *
 * Models graceful dropout (AC-22): [readFrame] returns `null` when capture is not
 * currently active (e.g. during a BLE reconnect or before [isCapturing] is true) instead
 * of throwing, so a dropout never crashes the pipeline. Once the underlying source is
 * restored ([isCapturing] becomes true again) [readFrame] resumes returning frames with
 * no pipeline change required.
 */
interface AudioCapture {
    /** Whether capture is currently active. False during a dropout/reconnect. */
    val isCapturing: Boolean

    /**
     * Read the next captured PCM frame, or `null` if capture is not currently available
     * (dropout). Must not throw on a dropout — returning `null` is the resume-safe signal.
     */
    fun readFrame(): ByteArray?
}

/**
 * Playback seam (T6) — the Android `AudioTrack`-backed implementation is added later.
 *
 * [play] is invoked by [AudioPipeline.receiveAndPlay] **only** after the [PlaybackGate]
 * approves, so a denied frame never reaches the speaker.
 */
interface AudioPlayback {
    /** Render a decoded PCM [frame] to the output device. */
    fun play(frame: ByteArray)
}

/**
 * Play-gate seam (T6) — the boolean "should this frame play?" abstraction.
 *
 * This is T6's **own** decoupling seam, deliberately *not* a dependency on T5's concrete
 * channel decider (T5 runs in parallel). [decision] is an opaque context the caller
 * supplies (`Any?`); at wiring time (T9) a real adapter forwards the T5 decider's verdict
 * through this gate. Keeping the gate free of any T5 type means T6 compiles and is fully
 * unit-testable without T5 on the classpath. The `fun interface` allows a plain lambda
 * seam in tests (e.g. `PlaybackGate { true }`).
 */
fun interface PlaybackGate {
    /** Return `true` to allow playback of a frame for the given [decision] context. */
    fun shouldPlay(decision: Any?): Boolean
}
