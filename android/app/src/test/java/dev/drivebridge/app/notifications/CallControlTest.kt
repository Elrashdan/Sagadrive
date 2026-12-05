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
        // Samsung 2026-12-03: the notification looked answered while it rang; the phone's sound mode decides.
        assertTrue(CallControl.isRinging(callType = 2, timerRunning = true, hasAnswer = false, audioMode = 1)) // MODE_RINGTONE
        assertFalse(CallControl.isRinging(callType = 1, timerRunning = false, hasAnswer = true, audioMode = 2)) // MODE_IN_CALL
    }
}
