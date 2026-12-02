package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Test

class RoadHoldTest {
    private val main = RoadWay(1, "primary", null, false, "مصطفى النحاس", DoubleArray(0))
    private val side = RoadWay(2, "residential", null, false, "", DoubleArray(0))

    @Test
    fun aSideStreetFlickerNearAJunctionIsIgnored() {
        val h = RoadHold()
        // The 1.19.1 log: side street for 1–2 s, then back to the main road, again and again.
        assertEquals(main, h.pick(main, side, 30.0, 31.0, 0, 0))
        assertEquals(main, h.pick(main, main, 30.0, 31.0, 0, 1_000))
        assertEquals(main, h.pick(main, side, 30.0, 31.0, 0, 2_000))
        assertEquals("stopped: time alone never switches", main, h.pick(main, side, 30.00005, 31.0, 0, 60_000))
    }

    @Test
    fun aRealTurnSwitchesAfterThreeSecondsOrTwentyFiveMeters() {
        val h = RoadHold()
        assertEquals(main, h.pick(main, side, 30.0, 31.0, 30, 0))
        assertEquals(main, h.pick(main, side, 30.0001, 31.0, 30, 2_000))
        assertEquals(side, h.pick(main, side, 30.0002, 31.0, 30, 3_000))
        val g = RoadHold()
        g.pick(main, side, 30.0, 31.0, 5, 0)
        assertEquals("crawling but 33 m on", side, g.pick(main, side, 30.0003, 31.0, 5, 1_000))
    }
}

class CameraBeepTest {
    @Test
    fun beepsOnlyWhenTooFastForTheCamera() {
        assertEquals(false, beepsFor(58, 60))
        assertEquals(false, beepsFor(63, 60))
        assertEquals(true, beepsFor(64, 60))
        assertEquals("limit unknown: keep beeping", true, beepsFor(40, null))
    }
}
