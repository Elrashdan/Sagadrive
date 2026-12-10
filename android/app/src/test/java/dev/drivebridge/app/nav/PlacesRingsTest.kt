package dev.drivebridge.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesRingsTest {
    @Test
    fun languageComesFromTheQuery() {
        assertTrue(Places.queryArabic("بابلو اند عبده"))
        assertFalse(Places.queryArabic("Pablo and Abdo"))
    }

    @Test
    fun ringsWidenOutToTheWorld() {
        assertEquals(listOf(10_000.0, 80_000.0, 800_000.0, null), Places.RINGS)
        // 10 km around (30, 31): about 0.09 deg of latitude, a little more of longitude.
        assertEquals("30.8963,29.9102,31.1037,30.0898", Places.bbox(30.0, 31.0, 10_000.0))
    }
}
