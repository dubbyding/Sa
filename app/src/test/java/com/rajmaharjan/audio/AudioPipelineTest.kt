package com.rajmaharjan.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for the T6 audio pipeline (AC-20, AC-21, AC-22).
 *
 * All Android framework types are isolated behind the [AudioCapture]/[AudioPlayback]
 * seams, so the pipeline is fully exercisable off-device. The codec is the
 * [PassThroughCodec] stub (real codec is TBD).
 */
class AudioPipelineTest {

    /**
     * A scriptable capture fake modelling dropout/resume (AC-22): when [isCapturing] is
     * false it returns `null` from [readFrame] (a dropout), and resumes serving queued
     * frames once capture is restored — never throwing.
     */
    private class FakeCapture(frames: List<ByteArray> = emptyList()) : AudioCapture {
        private val queue = ArrayDeque(frames)
        override var isCapturing: Boolean = true

        override fun readFrame(): ByteArray? {
            if (!isCapturing) return null
            return queue.removeFirstOrNull()
        }
    }

    /** A playback spy recording every frame handed to it. */
    private class SpyPlayback : AudioPlayback {
        val played = mutableListOf<ByteArray>()
        override fun play(frame: ByteArray) {
            played += frame
        }
    }

    /** A codec spy that delegates to pass-through and counts decode calls. */
    private class CountingCodec(private val delegate: Codec = PassThroughCodec()) : Codec {
        var encodeCalls = 0
        var decodeCalls = 0
        override fun encode(frame: ByteArray): ByteArray {
            encodeCalls++
            return delegate.encode(frame)
        }

        override fun decode(bytes: ByteArray): ByteArray {
            decodeCalls++
            return delegate.decode(bytes)
        }
    }

    // AC-20: capture frame -> compressed (encoded) bytes via Codec.
    @Test
    fun captureAndEncode_producesEncodedFrameViaCodec() {
        val frame = byteArrayOf(1, 2, 3, 4)
        val codec = CountingCodec()
        val pipeline = AudioPipeline(
            capture = FakeCapture(listOf(frame)),
            playback = SpyPlayback(),
            codec = codec,
            gate = PlaybackGate { true },
        )

        val encoded = pipeline.captureAndEncode()

        assertEquals("codec.encode must run on the captured frame", 1, codec.encodeCalls)
        // Pass-through stub: encoded bytes equal the captured frame content.
        assertArrayEquals(frame, encoded)
    }

    // AC-21 (allow): decode + play when the gate approves.
    @Test
    fun receiveAndPlay_playsWhenGateAllows() {
        val codec = CountingCodec()
        val playback = SpyPlayback()
        val pipeline = AudioPipeline(
            capture = FakeCapture(),
            playback = playback,
            codec = codec,
            gate = PlaybackGate { true },
        )
        val payload = byteArrayOf(9, 8, 7)

        val played = pipeline.receiveAndPlay(payload, decision = Any())

        assertTrue("gate allowed -> should report played", played)
        assertEquals("frame must be decoded before playback", 1, codec.decodeCalls)
        assertEquals(1, playback.played.size)
        assertArrayEquals(payload, playback.played.single())
    }

    // AC-21 (deny): when the gate denies, playback is NEVER invoked (privacy invariant).
    @Test
    fun receiveAndPlay_doesNotPlayWhenGateDenies() {
        val codec = CountingCodec()
        val playback = SpyPlayback()
        val pipeline = AudioPipeline(
            capture = FakeCapture(),
            playback = playback,
            codec = codec,
            gate = PlaybackGate { false },
        )

        val played = pipeline.receiveAndPlay(byteArrayOf(1, 2, 3), decision = Any())

        assertFalse("gate denied -> should report not played", played)
        assertTrue("playback must NOT be invoked when gate denies", playback.played.isEmpty())
        assertEquals("must not even decode when gate denies", 0, codec.decodeCalls)
    }

    // AC-22: a capture dropout during reconnect does not crash; capture resumes when restored.
    @Test
    fun captureDropout_returnsNullWithoutCrash_andResumesWhenRestored() {
        val before = byteArrayOf(1, 1)
        val after = byteArrayOf(2, 2)
        val capture = FakeCapture(listOf(before, after))
        val pipeline = AudioPipeline(
            capture = capture,
            playback = SpyPlayback(),
            codec = PassThroughCodec(),
            gate = PlaybackGate { true },
        )

        // Normal capture before the dropout.
        assertArrayEquals(before, pipeline.captureAndEncode())

        // Dropout during reconnect: no frame, no crash.
        capture.isCapturing = false
        assertNull("dropout must yield null, not throw", pipeline.captureAndEncode())
        assertNull("repeated reads during dropout stay safe", pipeline.captureAndEncode())

        // Restored: capture resumes from where it left off.
        capture.isCapturing = true
        assertArrayEquals("capture must resume after restore", after, pipeline.captureAndEncode())
    }
}
