package dev.drivebridge.app.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallControlTest {
    @Test
    fun ringingComesFromTheCallNotTheButtonNames() {
        assertTrue(CallControl.isRinging(callType = 1, timerRunning = false, hasAnswer = false)) // Arabic button not recognised
        assertFalse(CallControl.isRinging(callType = 2, timerRunning = true, hasAnswer = true))
        assertTrue(CallControl.isRinging(callType = 0, timerRunning = false, hasAnswer = false)) // old app, still ringing
        assertFalse(CallControl.isRinging(callType = 0, timerRunning = true, hasAnswer = false)) // answered: timer runs
    }
}
