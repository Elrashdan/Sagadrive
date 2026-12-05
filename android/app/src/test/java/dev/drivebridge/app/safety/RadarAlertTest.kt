package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RadarAlertTest {
    @Test fun beepsStartNearAndGetLouder() {
        val standing = listOf(500, 400, 300, 200, 100, 0).map { RadarBeeper.closeness(it, 500, 0) }
        assertEquals(0f, standing.first())
        assertTrue("rises all the way, also standing still", standing.zipWithNext().all { (far, near) -> RadarBeeper.volume(near) > RadarBeeper.volume(far) && RadarBeeper.intervalMs(near) < RadarBeeper.intervalMs(far) })
        assertTrue("fast = nearer", RadarBeeper.closeness(400, 500, 120) > RadarBeeper.closeness(400, 500, 30))
        assertTrue("faint far, clearly louder near", RadarBeeper.volume(0f) < 0.3f && RadarBeeper.volume(1f) > 0.8f)
        assertTrue("one chime ends before the next", RadarBeeper.intervalMs(1f) > RadarBeeper.BEEP_MS)
    }

    @Test fun announcementSaysKindDistanceAndSlowDown() {
        fun say(kind: RadarKind, d: Int, limit: Int?, speed: Int) =
            radarAnnouncement(RadarAlert(RadarPoint("a", 30.0, 31.0, limit, false, kind), d, limit), speed, true)
        assertEquals("انتبه، رادار سرعة ثابت بعد 450 مترًا، السرعة القصوى 60، خفّف السرعة", say(RadarKind.FIXED, 480, 60, 80))
        assertEquals("انتبه، كاميرا إشارة مرور بعد 50 مترًا", say(RadarKind.SIGNAL, 20, null, 80))
    }

    @Test fun osmKinds() {
        assertEquals(RadarKind.FIXED, RadarKind.fromOsm(""))
        assertEquals(RadarKind.SIGNAL, RadarKind.fromOsm("traffic_signals"))
        assertEquals(RadarKind.SECTION, RadarKind.fromOsm("average_speed"))
    }

    @Test fun bundledCamerasAreAllInEgypt() {
        val all = parseCameras(File("src/main/assets/cameras_eg.csv").readLines().asSequence())
        assertTrue("${all.size}", all.size > 600)
        assertTrue(all.all { it.lat in 21.9..31.8 && it.lng in 24.6..37.0 })
        assertEquals(all.size, all.map { it.id }.toSet().size)
    }
}
