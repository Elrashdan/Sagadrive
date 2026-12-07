package dev.drivebridge.app.safety

import dev.drivebridge.app.notifications.NotificationBridge
import dev.drivebridge.app.telemetry.SpeedEstimator
import dev.drivebridge.app.video.CarScreenGeometry
import dev.drivebridge.app.video.CarTouchFilter
import dev.drivebridge.app.video.CarTouchOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingLogicTest {

    // ------------------------------------------------------------ speed

    @Test
    fun speedKeepsUpWhileAccelerating() {
        val e = SpeedEstimator()
        // 2 m/s² from 36 km/h, one fix a second: just before the next fix the dial must already be close.
        for (s in 0..5) e.onFix(10f + 2f * s, 1_000L + s * 1_000L)
        val trueKmh = (10f + 2f * 5.9f) * 3.6f
        assertEquals(trueKmh, e.kmhAt(1_000L + 5_900L), 2.0f)
    }

    @Test
    fun speedStopsAtZeroAndFadesInTunnel() {
        val e = SpeedEstimator()
        e.onFix(20f, 1_000L)
        assertEquals(72f, e.kmhAt(1_000L), 0.1f)
        assertTrue(e.isDeadReckoning(5_000L))
        assertEquals(72f, e.kmhAt(5_000L), 0.5f)
        assertTrue(e.kmhAt(30_000L) < 2f)
        e.onFix(0.2f, 31_000L)
        assertEquals(0f, e.kmhAt(31_500L), 0f)
        assertFalse(e.isDeadReckoning(31_500L))
    }

    // ------------------------------------------------------------ road matching

    /** North-south motorway, a side street 25 m east of it, and a road crossing both. */
    private val motorway = RoadWay(1, "motorway", null, true, "محور", doubleArrayOf(30.00, 31.0, 30.02, 31.0))
    private val opposite = RoadWay(2, "motorway", 60, true, "", doubleArrayOf(30.02, 30.9998, 30.00, 30.9998))
    private val side = RoadWay(3, "tertiary", 40, false, "", doubleArrayOf(30.00, 31.00026, 30.02, 31.00026))
    private val crossing = RoadWay(4, "secondary", 60, false, "", doubleArrayOf(30.01, 30.99, 30.01, 31.01))
    private val all = listOf(opposite, side, crossing, motorway)

    private fun at(lat: Double, lng: Double, bearing: Double, speed: Int) = RoadTracker().update(all, lat, lng, bearing, speed, 10f)?.way

    @Test
    fun fastCarIsOnTheMotorwayNotTheSideStreet() {
        // GPS drifted 15 m towards the side street, right on the crossing.
        assertEquals(1L, at(30.01, 31.00016, 2.0, 110)?.id)
    }

    @Test
    fun oppositeCarriagewayAndFarRoadsNeverMatch() {
        assertEquals(1L, at(30.012, 30.9999, 0.0, 90)?.id)
        assertEquals(2L, at(30.012, 30.9999, 180.0, 90)?.id)
        assertNull(at(30.012, 31.005, 0.0, 90))
    }

    @Test
    fun slowCarOnTheSideStreetKeepsItsOwnLimit() {
        assertEquals(3L, at(30.005, 31.00024, 0.0, 30)?.id)
    }

    /** A street going north, a bridge exactly above it, and the ramp joining them at 30.004. */
    private val street = RoadWay(10, "trunk", 60, true, "الكورنيش", doubleArrayOf(30.0, 31.0, 30.004, 31.0, 30.03, 31.0))
    private val ramp = RoadWay(11, "motorway_link", null, true, "", doubleArrayOf(30.004, 31.0, 30.006, 31.0003, 30.008, 31.0))
    private val bridge = RoadWay(12, "motorway", null, true, "كوبري", doubleArrayOf(29.99, 31.0, 30.008, 31.0, 30.03, 31.0))

    /** Drives north at 60 km/h (about 17 m a fix) with [eastM] metres of sideways GPS error; returns the road each second. */
    private fun drive(from: Double, to: Double, path: (Double) -> Double): List<RoadTracker.Match> {
        val t = RoadTracker()
        val out = ArrayList<RoadTracker.Match>()
        var lat = from
        var n = 0
        while (lat < to) {
            t.update(listOf(bridge, street, ramp), lat, path(lat) + (if (n++ % 4 < 2) 8 else -8) / 96_000.0, 0.0, 60, 10f)?.let { out += it }
            lat += 17 / 111_320.0
        }
        return out
    }

    @Test
    fun carUnderTheBridgeStaysUnderIt() {
        val seen = drive(30.001, 30.028) { if (it in 30.004..30.008) 30.9999 else 31.0 } // keeps to the street past the ramp
        // Before the bridge and the street part, nothing can tell them apart: both stay possible and no alarm is raised.
        assertTrue(seen.first().plausible.size > 1)
        assertTrue(seen.drop(seen.size / 2).all { it.way.id == seen.last().way.id })
    }

    @Test
    fun takingTheRampMeansBeingOnTheBridge() {
        val seen = drive(30.001, 30.028) { lat ->
            when {
                lat < 30.004 || lat > 30.008 -> 31.0
                lat < 30.006 -> 31.0 + (lat - 30.004) / 0.002 * 0.0003
                else -> 31.0003 - (lat - 30.006) / 0.002 * 0.0003
            }
        }
        assertEquals(12L, seen.last().way.id)
        assertTrue("drawn on the road's line", seen.all { it.offM < 45 } && kotlin.math.abs(seen.last().lng - 31.0) < 1e-6)
    }

    @Test
    fun cityBridgeIsNotA120Road() {
        val homes = (0 until 20).map { RoadWay(100L + it, "residential", null, false, "", doubleArrayOf(30.0 + it * 1e-4, 31.001, 30.001, 31.002)) }
        assertTrue(RoadMatcher.inCity(homes, 30.0, 31.0))
        assertFalse(RoadMatcher.inCity(homes, 30.1, 31.0))
    }

    @Test
    fun onlyCamerasNearTheCarsLine() {
        assertTrue(cameraAhead(450.0, 8.0))
        assertFalse("the next street", cameraAhead(450.0, 30.0))
        assertTrue(cameraAhead(60.0, 40.0))
        assertFalse("passed", cameraAhead(30.0, 100.0))
    }

    @Test
    fun maxSpeedTags() {
        assertEquals(90, RoadMatcher.parseMaxSpeed("90"))
        assertEquals(88, RoadMatcher.parseMaxSpeed("55 mph"))
        assertNull(RoadMatcher.parseMaxSpeed("EG:urban"))
        assertNull(RoadMatcher.estimate("residential"))
    }

    @Test
    fun untaggedPieceTakesTheLimitOfTheSameRoad() {
        // Owner 2026-12-07: Ring Road pieces without a tag showed 60 although 90 is posted.
        fun way(id: Long, hw: String, max: Int?, name: String) = RoadWay(id, hw, max, oneway = true, name = name, pts = doubleArrayOf(30.0, 31.0, 30.001, 31.0))
        val bare = way(1, "trunk", null, "Ring")
        val around = listOf(bare, way(2, "trunk", 90, "Ring"), way(3, "trunk", 90, "Ring"), way(4, "trunk", 80, "Ring"), way(5, "primary", 50, "Other"))
        assertEquals(90, RoadMatcher.limitFromSameRoad(bare, around))
        assertNull("unnamed roads are not joined", RoadMatcher.limitFromSameRoad(way(6, "trunk", null, ""), around))
        assertNull("streets keep their own guess", RoadMatcher.limitFromSameRoad(way(7, "residential", null, "Ring"), around))
        assertEquals("city highways are not cut to 60", 90, RoadMatcher.cityLimit("trunk"))
        assertEquals(60, RoadMatcher.cityLimit("primary"))
    }

    // ------------------------------------------------------------ alerts

    @Test
    fun bellIsSoftAndHasNoClicks() {
        // Owner 2026-12-07: each alert its own sound (bell = message, siren = camera, beeps = over the limit).
        val all = AlertBell.Kind.values().map { AlertBell.pcm(it) }
        for (pcm in all) {
            assertEquals(0, pcm.first().toInt())
            assertEquals(0, pcm.last().toInt())
            val peak = pcm.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("audible but not clipped: $peak", peak in 9_000..32_000)
            assertTrue("it rings off", pcm.takeLast(2_000).maxOf { kotlin.math.abs(it.toInt()) } < peak / 5)
        }
        assertEquals("three different sounds", 3, all.map { it.size }.toSet().size)
    }

    // ------------------------------------------------------------ touch

    @Test
    fun jitteryTapStaysATap() {
        val f = CarTouchFilter(18)
        assertEquals(CarScreenGeometry.Point(500, 300), f.accept(0, 500, 300))
        assertNull(f.accept(2, 510, 306))
        assertNull(f.accept(2, 489, 312))
        assertEquals(CarScreenGeometry.Point(500, 300), f.accept(1, 512, 309))
    }

    @Test
    fun slidingTapInAndroidAutoIsStillATap() {
        val f = CarTouchFilter(18)
        f.accept(0, 500, 300, 30)
        assertNull(f.accept(2, 526, 300, 30))
        assertEquals(CarScreenGeometry.Point(500, 300), f.accept(1, 527, 301, 30))
    }

    @Test
    fun firstTapAfterComingBackFromTheDashboardIsNotEaten() {
        val o = CarTouchOwner()
        // The switch button: its UP arrives when the dashboard is already showing.
        assertEquals(CarTouchOwner.Owner.SWITCH, o.of(0) { CarTouchOwner.Owner.SWITCH })
        assertEquals(CarTouchOwner.Owner.SWITCH, o.of(1) { CarTouchOwner.Owner.DASHBOARD })
        assertEquals(CarTouchOwner.Owner.ANDROID_AUTO, o.of(0) { CarTouchOwner.Owner.ANDROID_AUTO })
        assertEquals(CarTouchOwner.Owner.ANDROID_AUTO, o.of(1) { CarTouchOwner.Owner.DASHBOARD })
    }

    @Test
    fun realDragPassesThrough() {
        val f = CarTouchFilter(18)
        f.accept(0, 500, 300)
        assertNull(f.accept(2, 500, 310))
        assertEquals(CarScreenGeometry.Point(500, 330), f.accept(2, 500, 330))
        assertEquals("stays a drag after coming back", CarScreenGeometry.Point(500, 301), f.accept(2, 500, 301))
        assertEquals(CarScreenGeometry.Point(501, 302), f.accept(1, 501, 302))
    }

    // ------------------------------------------------------------ messages

    @Test
    fun sensitiveOtpFilterCatchesEnglishAndArabicCodesOnly() {
        assertTrue(NotificationBridge.isSensitiveOtpContent("Bank Alert", "Your OTP verification code is 482910"))
        assertTrue(NotificationBridge.isSensitiveOtpContent("رسالة بنكية", "رمز التحقق الخاص بك هو 654321"))
        assertFalse(NotificationBridge.isSensitiveOtpContent("Ahmed", "See you at the coffee shop at 7"))
        assertFalse(NotificationBridge.isSensitiveOtpContent("محمد", "أنا وصلت البيت الحمد لله"))
    }
}
