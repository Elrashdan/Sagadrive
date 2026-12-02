package dev.drivebridge.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageSpeechTest {
    private val group = "قطع غيار بروتون 🇲🇾 (2 messages)"

    @Test
    fun groupNameIsSaidOnceWithoutCountOrFlag() {
        val sender = MessageSpeech.sender(group, "$group: عمر حسن")
        assertEquals("قطع غيار بروتون 🇲🇾: عمر حسن", sender)
        assertEquals("رسالة من قطع غيار بروتون: عمر حسن: موجود جهاز", MessageSpeech.spoken(sender, "موجود جهاز 🔋", arabic = true))
    }

    @Test
    fun separateConversationAndPersonStayBoth() {
        assertEquals("Family · Mona", MessageSpeech.sender("Family (3 new messages)", "Mona"))
        assertEquals("Message from Family، Mona: hi", MessageSpeech.spoken("Family · Mona", "hi 👋", arabic = false))
        assertEquals("Ali", MessageSpeech.sender(null, "Ali"))
    }
}
