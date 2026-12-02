package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RadarAlertTest {
    @Test fun beepsStartNearAndGetLouder() {
        assertEquals(150, RadarBeeper.beepFromM(50, 500))
        assertEquals(266, RadarBeeper.beepFromM(120, 500))
        assertEquals(300, RadarBeeper.beepFromM(160, 300))
        val steps = listOf(150, 100, 50, 0).map { RadarBeeper.closeness(it, 150) }
        assertTrue(steps.zipWithNext().all { (far, near) -> RadarBeeper.volume(near) > RadarBeeper.volume(far) && RadarBeeper.intervalMs(near) < RadarBeeper.intervalMs(far) })
        assertTrue("never loud", RadarBeeper.volume(1f) <= 0.6f && RadarBeeper.volume(0f) < 0.15f)
        assertTrue(RadarBeeper.intervalMs(1f) > 220) // longer than one beep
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
