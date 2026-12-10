package dev.drivebridge.app.calls

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPressTest {
    @Test fun findsTheSpeakerButtonNotBluetooth() {
        assertTrue(CallPressService.isSpeaker("speakerButton"))
        assertTrue(CallPressService.isSpeaker(" | مكبر الصوت"))
        assertTrue(CallPressService.isSpeaker("fourth_button | Off, Speaker, Button"))
        assertFalse(CallPressService.isSpeaker("Bluetooth speaker"))
        assertFalse(CallPressService.isSpeaker("mute | كتم"))
    }

    @Test fun findsTheKeypadButton() {
        assertTrue(CallPressService.isKeypad("dialpad_button | Keypad"))
        assertTrue(CallPressService.isKeypad(" | لوحة المفاتيح"))
        assertFalse(CallPressService.isKeypad("hide_dialpad | Hide keypad"))
        assertFalse(CallPressService.isKeypad("end_call | إنهاء"))
    }

    @Test fun findsDigitsButNotTimesOrOtherKeys() {
        assertTrue(CallPressService.isDigit("one | 1", '1'))
        assertTrue(CallPressService.isDigit(" | 2, ABC", '2'))
        assertTrue(CallPressService.isDigit("dialpad_key_5 | ", '5'))
        assertTrue(CallPressService.isDigit("star | *", '*'))
        assertTrue(CallPressService.isDigit("pound | ", '#'))
        assertTrue(CallPressService.isDigit(" | 0 +", '0'))
        assertFalse(CallPressService.isDigit(" | 00:01", '1'))
        assertFalse(CallPressService.isDigit("eleven | 11", '1'))
        assertFalse(CallPressService.isDigit("two | 2", '1'))
        assertFalse(CallPressService.isDigit(" | 1 new message", '1'))
    }
}
