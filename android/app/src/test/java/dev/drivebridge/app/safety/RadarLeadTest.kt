package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Test

class RadarLeadTest {
    @Test fun sixMetresPerKmhClamped() {
        assertEquals(300, RadarLead.forSpeed(0))
        assertEquals(300, RadarLead.forSpeed(40))
        assertEquals(360, RadarLead.forSpeed(60))
        assertEquals(600, RadarLead.forSpeed(100))
        assertEquals(1200, RadarLead.forSpeed(200))
        assertEquals(1200, RadarLead.forSpeed(250))
    }

    @Test fun secondWarningAtAThird() {
        assertEquals(100, RadarLead.second(300))
        assertEquals(200, RadarLead.second(600))
        assertEquals(400, RadarLead.second(1200))
    }

    @Test fun announcedCameraStaysPickedWhenSlowing() {
        // Announced at 120 km/h (720 m); the car slows to 60 (360 m) while the camera is still 500 m away.
        assertEquals(550, RadarLead.pickRange(60, 500.0))
        assertEquals(360, RadarLead.pickRange(60, 200.0))
        assertEquals(360, RadarLead.pickRange(60, null))
    }
}
