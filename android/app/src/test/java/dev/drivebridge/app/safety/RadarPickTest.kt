package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Owner, 1.25.1 drive: a camera on the carriageway coming back was announced; two cameras took turns. */
class RadarPickTest {
    private val lat0 = 30.0
    private val north = RoadWay(1, "trunk", 80, oneway = true, name = "N", pts = doubleArrayOf(29.99, 31.0, 30.01, 31.0))
    // The other carriageway, ~29 m east, drawn the way its cars go (south).
    private val south = RoadWay(2, "trunk", 80, oneway = true, name = "S", pts = doubleArrayOf(30.01, 31.0003, 29.99, 31.0003))
    private val divided = listOf(north, south)

    private fun cam(id: String, metresNorth: Double, lng: Double) = RadarPoint(id, lat0 + metresNorth / RoadMatcher.M_LAT, lng, 60, user = false)

    private fun pick(cams: List<RadarPoint>, ways: List<RoadWay>?, held: RadarPoint? = null, heading: Double = 0.0) =
        RadarPick.pick(cams, lat0, 31.0, heading, 500, held) { ways }?.first?.id

    @Test fun cameraOfTheCarriagewayComingBackIsSkipped() {
        assertNull(pick(listOf(cam("back", 300.0, 31.00028)), divided))
    }

    @Test fun cameraOnOwnCarriagewayIsKept() {
        assertEquals("mine", pick(listOf(cam("back", 200.0, 31.00028), cam("mine", 300.0, 31.00002)), divided))
    }

    @Test fun drivingTheOtherWayTheOtherCameraCounts() {
        val cams = listOf(cam("back", -300.0, 31.00028), cam("mine", -200.0, 31.00002))
        assertEquals("back", RadarPick.pick(cams, lat0, 31.0003, 180.0, 500, null) { divided }?.first?.id)
    }

    @Test fun twoWayRoadAndNoMapKeepTheCamera() {
        val twoWay = listOf(RoadWay(3, "primary", 60, oneway = false, name = "", pts = doubleArrayOf(29.99, 31.0, 30.01, 31.0)))
        assertEquals("c", pick(listOf(cam("c", 300.0, 31.0002)), twoWay))
        assertEquals("c", pick(listOf(cam("c", 300.0, 31.0002)), null))
    }

    @Test fun announcedCameraStaysThroughAHeadingWobble() {
        val c = cam("c", 100.0, 31.0)
        assertNull("50° off is outside the usual cone", pick(listOf(c), null, heading = 50.0))
        assertEquals("c", pick(listOf(c), null, held = c, heading = 50.0))
    }

    @Test fun nearerCameraAheadWinsThenTheNext() {
        val first = cam("first", 120.0, 31.0)
        val second = cam("second", 200.0, 31.0)
        assertEquals("first", pick(listOf(second, first), divided, held = second))
        val passed = cam("first", -10.0, 31.0)
        assertEquals("second", pick(listOf(passed, second), divided, held = passed))
    }
}
