package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyLogTest {
    private val lines = ArrayList<String>()
    private val log = SafetyLog { lines += it }
    private val road = RoadWay(7, "primary", 60, false, "شارع التحرير", doubleArrayOf(30.0, 31.0, 30.001, 31.0))
    private val cam = RadarPoint("c1", 30.0, 31.0, 60, user = false)

    @Test
    fun cameraAlertFromFirstWarningToPassing() {
        log.step(1_000, 72, road, 60, LimitSource.ROAD, false, RadarAlert(cam, 400, 60), emptyList())
        log.step(11_000, 66, road, 60, LimitSource.ROAD, false, RadarAlert(cam, 30, 60), emptyList())
        log.step(13_000, 66, road, 60, LimitSource.ROAD, false, null, emptyList())
        assertTrue(lines[0], lines[0].startsWith("Limit: road \"شارع التحرير\" (primary, osm 7) limit 60 from road"))
        assertTrue(lines[1], lines[1].startsWith("Radar: alert fixed c1 at 400 m, 72 km/h, limit 60 (20 s away)"))
        assertEquals("Radar: passed c1, warned 12 s / 400 m before, closest 30 m at 66 km/h, limit 60, OVER at camera", lines[2])
    }

    @Test
    fun cameraPassedWithoutAlertIsReportedOnce() {
        val near = listOf(SafetyLog.Near(cam, 20.0, 170.0))
        log.step(1_000, 50, null, null, LimitSource.UNKNOWN, false, null, near)
        log.step(2_000, 50, null, null, LimitSource.UNKNOWN, false, null, near)
        assertEquals(1, lines.count { it.startsWith("Radar: MISSED fixed c1 passed 20 m away at 50 km/h, 170°") })
    }

    @Test
    fun overSpeedEpisodeAndSummary() {
        var t = 1_000L
        log.step(t, 80, road, 60, LimitSource.ROAD, true, null, emptyList())
        log.step(5_000, 85, road, 60, LimitSource.ROAD, true, null, emptyList())
        log.step(7_000, 58, road, 60, LimitSource.ROAD, false, null, emptyList())
        t = 7_000
        repeat(130) { t += 5_000; log.step(t, 60, road, 60, LimitSource.ROAD, false, null, emptyList()) }
        assertTrue(lines.contains("Overspeed: end after 6 s, top 85 km/h, limit 60"))
        val summary = lines.single { it.startsWith("Safety summary:") }
        assertTrue(summary, summary.contains("limit posted 100%") && summary.contains("over-speed 1"))
    }
}
