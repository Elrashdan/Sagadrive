package dev.drivebridge.app.calls

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneMicTest {
    @Test fun successOnlyWhenTheAudioServiceSaysZero() {
        assertTrue(PhoneMic.worked("ok 7=0 4=-1"))
        assertFalse(PhoneMic.worked("ok 7=SecurityException: no MODIFY_AUDIO_ROUTING 4=SecurityException: x"))
        assertFalse(PhoneMic.worked("error ClassNotFoundException: android.media.IAudioService\$Stub"))
        assertFalse(PhoneMic.worked("ok 7=-1 4=-1"))
    }
}
