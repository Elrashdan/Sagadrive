package dev.drivebridge.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomBandsTest {
    @Test
    fun bandsChangeOnlyPastTheDeadZone() {
        val z = ZoomBands()
        assertFalse(z.update(20.0, null))
        assertEquals(17.8, z.zoom, 0.01)
        assertFalse(z.update(33.0, null)) // within 4 km/h of 30: no change
        assertTrue(z.update(35.0, null))
        assertEquals(17.0, z.zoom, 0.01)
        assertFalse(z.update(27.0, null)) // back down needs under 26
        assertTrue(z.update(120.0, null)) // a jump crosses two bands at once
        assertEquals(16.2, z.zoom, 0.01)
        // A steady 100 km/h with a 2 km/h wobble: no change at all.
        var changes = 0
        repeat(200) { i -> if (z.update(100.0 + (if (i % 2 == 0) 2 else -2), null)) changes++ }
        assertEquals(0, changes)
    }

    @Test
    fun widensNearTheTurnWithoutFlicker() {
        val z = ZoomBands()
        z.update(50.0, 800.0)
        assertTrue(z.update(50.0, 290.0))
        assertEquals(16.4, z.zoom, 0.01)
        assertFalse(z.update(50.0, 320.0)) // still near until 350 m
        assertTrue(z.update(50.0, 900.0)) // next step after the turn
        assertEquals(17.0, z.zoom, 0.01)
    }
}
