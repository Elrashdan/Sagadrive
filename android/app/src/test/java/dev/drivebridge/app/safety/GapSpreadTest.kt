package dev.drivebridge.app.safety

import org.junit.Assert.assertEquals
import org.junit.Test

class GapSpreadTest {
    @Test
    fun gapsAreSummedUpShortestMedianLongest() {
        assertEquals("no gaps", AlertDucking.gapSpread(emptyList()))
        assertEquals("3 gaps, shortest 0.4 s, median 6.9 s, longest 7.2 s", AlertDucking.gapSpread(listOf(7_200L, 400L, 6_900L)))
    }
}
