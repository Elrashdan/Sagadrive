package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Test

class CarAudioTest {
    @Test fun resampleKeepsLengthAndShape() {
        val ramp = ShortArray(441) { (it * 10).toShort() }
        val out = CarAudioKeepAlive.resample(ramp, 44_100, 24_000)
        assertEquals(240, out.size)
        assertEquals(0, out.first().toInt())
        assertEquals(10.0 * 440 * 239 / 240, out.last().toDouble(), 30.0) // same ramp, fewer samples
        assertEquals(ramp.toList(), CarAudioKeepAlive.resample(ramp, 24_000, 24_000).toList())
    }
}
