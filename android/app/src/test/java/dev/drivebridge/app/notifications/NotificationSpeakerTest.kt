package dev.drivebridge.app.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSpeakerTest {
    @Test fun findsTheSpeakerButtonNotBluetooth() {
        assertTrue(NotificationSpeaker.isSpeaker("speakerButton"))
        assertTrue(NotificationSpeaker.isSpeaker(" | مكبر الصوت"))
        assertTrue(NotificationSpeaker.isSpeaker("fourth_button | Off, Speaker, Button"))
        assertFalse(NotificationSpeaker.isSpeaker("Bluetooth speaker"))
        assertFalse(NotificationSpeaker.isSpeaker("mute | كتم"))
    }
}
