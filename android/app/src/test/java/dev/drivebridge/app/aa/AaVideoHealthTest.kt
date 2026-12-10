package dev.drivebridge.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AaVideoHealthTest {

    private fun nal(type: Int, long: Boolean = true) =
        (if (long) byteArrayOf(0, 0, 0, 1) else byteArrayOf(0, 0, 1)) + byteArrayOf(type.toByte(), 0x11, 0x22)

    @Test
    fun findsIdrBehindSpsAndPps() {
        val keyframe = nal(0x67) + nal(0x68, long = false) + nal(0x65)
        assertEquals(listOf(7, 8, 5), H264Nal.types(keyframe))
        assertTrue(H264Nal.hasIdr(keyframe))
    }

    @Test
    fun ordinaryFrameIsNotAKeyframe() {
        assertFalse(H264Nal.hasIdr(nal(0x41)))
        assertFalse(H264Nal.hasIdr(nal(0x01)))
        assertFalse(H264Nal.hasIdr(byteArrayOf(0, 0)))
    }

    @Test
    fun healthyStreamFeedsEverything() {
        val gate = KeyframeGate()
        assertEquals(KeyframeGate.Decision.Feed(), gate.onFrame(isIdr = false, nowMs = 0))
        assertFalse(gate.waiting)
    }

    @Test
    fun afterALossFramesAreHeldUntilAKeyframe() {
        val gate = KeyframeGate(requestEveryMs = 1_000, giveUpMs = 3_500)
        assertTrue("first loss asks for a keyframe", gate.onLost(1_000))
        assertFalse("a second loss right after does not ask again", gate.onLost(1_100))
        assertEquals(KeyframeGate.Decision.Hold(requestKeyframe = false), gate.onFrame(false, 1_500))
        assertEquals(KeyframeGate.Decision.Hold(requestKeyframe = true), gate.onFrame(false, 2_100))
        assertEquals(KeyframeGate.Decision.Feed(repairedAfterMs = 1_400), gate.onFrame(true, 2_400))
        assertFalse(gate.waiting)
        assertEquals(KeyframeGate.Decision.Feed(), gate.onFrame(false, 2_450))
    }

    @Test
    fun withoutAKeyframeTheStreamResumesAfterTheLimit() {
        val gate = KeyframeGate(giveUpMs = 3_500)
        gate.onLost(0)
        assertTrue(gate.onFrame(false, 3_000) is KeyframeGate.Decision.Hold)
        assertEquals(KeyframeGate.Decision.Feed(repairedAfterMs = 3_500, gaveUp = true), gate.onFrame(false, 3_500))
        assertFalse(gate.waiting)
    }

    @Test
    fun aFreshDecoderWaitsWithoutAskingTwice() {
        val gate = KeyframeGate(requestEveryMs = 1_000)
        assertFalse(gate.onLost(0, alreadyRequested = true))
        assertEquals(KeyframeGate.Decision.Hold(requestKeyframe = false), gate.onFrame(false, 500))
        assertEquals(KeyframeGate.Decision.Hold(requestKeyframe = true), gate.onFrame(false, 1_000))
    }

    @Test
    fun decoderIsBehindWhenMoreThanOneInTenFramesFindItBusy() {
        val stats = VideoStats()
        stats.received = 100; stats.busyDrops = 10
        assertFalse(stats.decoderBehind)
        stats.busyDrops = 11
        assertTrue(stats.decoderBehind)
        stats.clear()
        assertFalse(stats.decoderBehind)
        assertTrue(stats.line(5).startsWith("AaVideo 5s: in=0"))
    }

    @Test
    fun audioLossCountsRefusedBytesAndNewGaps() {
        val loss = AudioLoss(AudioLoss.bytesPerMs(48_000, 2)) // 192 bytes per ms
        assertEquals(192, AudioLoss.bytesPerMs(48_000, 2))
        loss.onWrite(asked = 3_840, written = 3_840)
        assertFalse(loss.hasNews)
        loss.onWrite(asked = 3_840, written = 1_920)
        assertEquals(10L, loss.droppedMs)
        loss.onWrite(asked = 100, written = -3) // an error is logged apart, not counted as dropped sound
        assertEquals(1_920L, loss.droppedBytes)
        loss.onUnderrunCount(2)
        loss.onUnderrunCount(2)
        loss.onUnderrunCount(5)
        assertEquals(5, loss.newUnderruns)
        loss.clear()
        assertFalse(loss.hasNews)
        loss.onUnderrunCount(6)
        assertEquals(1, loss.newUnderruns)
    }
}
