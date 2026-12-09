package dev.drivebridge.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceNotesTest {
    @Test fun voiceTextInAnyLanguageAndDigits() {
        assertTrue(VoiceNotes.looksLikeVoice("com.whatsapp", "🎤 Voice message (0:12)"))
        assertTrue(VoiceNotes.looksLikeVoice("com.whatsapp", "🎤 رسالة صوتية (٠:١٢)"))
        assertTrue(VoiceNotes.looksLikeVoice("com.whatsapp.w4b", "🎤 (1:05)"))
        assertFalse(VoiceNotes.looksLikeVoice("org.telegram.messenger", "🎤 Voice message (0:12)"))
        assertFalse(VoiceNotes.looksLikeVoice("com.whatsapp", "Hello, how are you?"))
    }

    @Test fun picksTheNoteClosestToTheMessage() {
        val sent = 1_000_000_000L
        val files = listOf("old" to sent - 120_000L, "near" to sent + 4_000L, "later" to sent + 60_000L)
        assertEquals("near", VoiceNotes.pick(files, sent))
        assertNull(VoiceNotes.pick(listOf("old" to sent - 120_000L, "far" to sent + 20 * 60_000L), sent))
    }
}
