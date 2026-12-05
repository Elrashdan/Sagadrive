package dev.drivebridge.app.calls

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerPressTest {
    @Test fun findsTheSpeakerButtonNotBluetooth() {
        assertTrue(SpeakerPressService.isSpeaker("speakerButton"))
        assertTrue(SpeakerPressService.isSpeaker(" | مكبر الصوت"))
        assertTrue(SpeakerPressService.isSpeaker("Speaker | Speaker, off"))
        assertFalse(SpeakerPressService.isSpeaker("Bluetooth speaker"))
        assertFalse(SpeakerPressService.isSpeaker("mute | كتم"))
    }
}
