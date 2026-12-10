package dev.drivebridge.app.video

import dev.drivebridge.app.settings.FillMode
import dev.drivebridge.app.telemetry.WeatherForecastClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AaStripTest {
    @After
    fun off() {
        AaStrip.stripPx = 0
        AaStrip.marginW = 0
        AaStrip.wantPx = 0
    }

    @Test
    fun androidAutoFillsTheRoomLeftOfTheStrip() {
        // 1024x600 car screen, 1280x720 Android Auto, strip on the right.
        val strip = AaStrip.stripWidth(1024)
        val margin = AaStrip.marginFor(1280, 720, 1024, 600, strip)
        assertEquals(0, margin % 2)
        AaStrip.stripPx = strip
        AaStrip.marginW = margin
        val box = CarScreenGeometry.videoBox(1024, 600, 1280, 720, FillMode.FILL)
        // Full height, and the drawn part (without the phone's black sides) ends where the strip starts.
        assertEquals(0, box.top)
        assertEquals(600, box.bottom)
        val scale = box.width / 1280f
        val drawnLeft = box.left + margin / 2f * scale
        val drawnRight = box.right - margin / 2f * scale
        assertEquals(0f, drawnLeft, 2f)
        assertEquals((1024 - strip).toFloat(), drawnRight, 2f)
        // A tap at the room's left edge and right edge reaches Android Auto's drawn part, not its black sides.
        val l = CarScreenGeometry.displayToVideo(1, 300, 1024, 600, 1280, 720, FillMode.FILL)
        val r = CarScreenGeometry.displayToVideo(1024 - strip - 2, 300, 1024, 600, 1280, 720, FillMode.FILL)
        assertTrue(l.x >= margin / 2 - 2)
        assertTrue(r.x <= 1280 - margin / 2 + 2)
    }

    @Test
    fun noStripNoChange() {
        assertEquals(0, AaStrip.marginFor(1280, 720, 1024, 600, 0))
        assertEquals(CarScreenGeometry.Box(0, 0, 1024, 600), CarScreenGeometry.videoBox(1024, 600, 1280, 720, FillMode.FILL))
    }

    @Test
    fun phoneIgnoringTheMarginStillFitsBesideTheStrip() {
        AaStrip.stripPx = AaStrip.stripWidth(1024)
        AaStrip.marginW = 0
        val box = CarScreenGeometry.videoBox(1024, 600, 1280, 720, FillMode.FILL)
        assertTrue(box.left >= 0 && box.right <= 1024 - AaStrip.stripPx)
    }

    @Test
    fun forecastStartsAtTheCurrentHour() {
        val hours = listOf("2026-12-07T12:00", "2026-12-07T13:00", "2026-12-07T14:00", "2026-12-07T15:00")
        assertEquals(2, WeatherForecastClient.firstHourIndex(hours, "2026-12-07T14:15"))
        assertEquals(0, WeatherForecastClient.firstHourIndex(hours, ""))
    }
}
