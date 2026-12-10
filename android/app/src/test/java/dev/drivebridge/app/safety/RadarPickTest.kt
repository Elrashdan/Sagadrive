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

    // Owner 2026-12-07: cameras on the side street or a street near the car were announced.
    private val dLng = 1 / (RoadMatcher.M_LAT * kotlin.math.cos(Math.toRadians(30.0))) // degrees of longitude per metre
    private val main1 = RoadWay(10, "primary", null, oneway = false, name = "Main", pts = doubleArrayOf(29.995, 31.0, 30.002, 31.0))
    private val main2 = RoadWay(11, "primary", null, oneway = false, name = "Main", pts = doubleArrayOf(30.002, 31.0, 30.01, 31.0))
    private val beside = RoadWay(12, "secondary", null, oneway = false, name = "Beside", pts = doubleArrayOf(29.995, 31.0 + 70 * dLng, 30.01, 31.0 + 70 * dLng))
    private val crossing = RoadWay(13, "residential", null, oneway = false, name = "Cross", pts = doubleArrayOf(30.002, 31.0, 30.002, 31.0 + 300 * dLng))
    private val town = listOf(main1, main2, beside, crossing)

    private fun pickOnRoad(cams: List<RadarPoint>): String? {
        val path = RadarPath.follow(main1, lat0, 31.0, 0.0, town, 600.0)
        return RadarPick.pick(cams, lat0, 31.0, 0.0, 500, null, path = path) { town }?.first?.id
    }

    @Test fun cameraOnTheStreetBesideIsNotAnnounced() {
        assertNull(pickOnRoad(listOf(cam("beside", 300.0, 31.0 + 68 * dLng))))
    }

    @Test fun cameraDownACrossingStreetIsNotAnnounced() {
        // The crossing street meets the road 222 m ahead; its camera stands 40 m down it.
        assertNull(pickOnRoad(listOf(RadarPoint("cross", 30.002, 31.0 + 40 * dLng, 50, user = false))))
    }

    @Test fun cameraOnTheRoadAheadPastAJunctionIsAnnounced() {
        // Main carries on straight after the junction (a new piece of the same road): its camera counts.
        assertEquals("ahead", pickOnRoad(listOf(cam("beside", 300.0, 31.0 + 68 * dLng), cam("ahead", 400.0, 31.0 + 8 * dLng))))
    }

    @Test fun whileNavigatingTheRouteDecides() {
        // The route turns into the crossing street: its camera is on the way, the one straight on is not.
        val route = RadarPath(doubleArrayOf(lat0, 31.0, 30.002, 31.0, 30.002, 31.0 + 400 * dLng), emptySet())
        val cams = listOf(RadarPoint("turn", 30.002, 31.0 + 150 * dLng, 50, user = false), cam("straight", 350.0, 31.0))
        assertEquals("turn", RadarPick.pick(cams, lat0, 31.0, 0.0, 500, null, path = route) { town }?.first?.id)
    }

    @Test fun nearerCameraAheadWinsThenTheNext() {
        val first = cam("first", 120.0, 31.0)
        val second = cam("second", 200.0, 31.0)
        assertEquals("first", pick(listOf(second, first), divided, held = second))
        val passed = cam("first", -10.0, 31.0)
        assertEquals("second", pick(listOf(passed, second), divided, held = passed))
    }

    @Test fun aCameraNearTheOwnCarriagewayIsNeverTheOtherDirection() {
        // Owner 2026-12-09: skip as "the other direction" only when it is more than 10 m from the car's carriageway.
        org.junit.Assert.assertFalse(RadarPick.onOtherSide(RadarPick.Sides(8.0, 2.0)))
        org.junit.Assert.assertTrue(RadarPick.onOtherSide(RadarPick.Sides(14.0, 2.0)))
        org.junit.Assert.assertFalse(RadarPick.onOtherSide(RadarPick.Sides(14.0, null)))
        org.junit.Assert.assertTrue(RadarPick.narrowAhead(30.0, 45.0)) // 50° allowed (was 35°)
        org.junit.Assert.assertFalse(RadarPick.narrowAhead(30.0, 55.0))
    }
}
