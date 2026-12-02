package dev.drivebridge.app.notifications

/**
 * Message names and the sentence read aloud. WhatsApp groups gave "Group 🇲🇾 (2 messages) · Group 🇲🇾 (2 messages): Omar",
 * which the voice read as "… Malaysia two two messages …" twice (owner's 1.19.4 recording).
 */
internal object MessageSpeech {
    private val COUNT = Regex("""\s*\(\d+\s*(new\s+)?messages?\)|\s*\(\d+\s*(رسائل|رسالة)(\s*جديدة)?\)""", RegexOption.IGNORE_CASE)
    private val SYMBOLS = Regex("""[\p{So}\p{Sk}\x{FE0F}\x{200D}]+""")

    fun sender(convTitle: String?, title: String?): String {
        val conv = convTitle?.replace(COUNT, "")?.trim().orEmpty()
        val who = title?.replace(COUNT, "")?.trim().orEmpty()
        return when {
            conv.isNotEmpty() && who.isNotEmpty() && who.startsWith(conv) -> who
            conv.isNotEmpty() && who.isNotEmpty() && conv != who -> "$conv · $who"
            who.isNotEmpty() -> who
            else -> conv
        }
    }

    /** One sentence in one language: the message's. Emoji and flags are not read. */
    fun spoken(sender: String, message: String, arabic: Boolean): String {
        fun clean(s: String) = s.replace(COUNT, "").replace(SYMBOLS, " ").replace(Regex("""\s+"""), " ").replace(Regex("""\s+([:،,.!؟?])"""), "$1").trim()
        val who = clean(sender).replace(" · ", "، ").trimEnd(':', '،', ' ')
        val text = clean(message)
        return if (arabic) "رسالة من $who: $text" else "Message from $who: $text"
    }
}
