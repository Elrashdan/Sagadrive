package dev.drivebridge.app.nav

import dev.drivebridge.app.video.PoiKind

/** What the driver said to the dashboard microphone. Anything that is not a command is a place to look for. */
sealed interface VoiceCommand {
    data class Saved(val home: Boolean) : VoiceCommand
    data class Nearest(val kind: PoiKind) : VoiceCommand
    /** [station] is an index into the given names; null = the last station. */
    data class Radio(val station: Int?) : VoiceCommand
    data class Call(val name: String) : VoiceCommand
    data object RadarHere : VoiceCommand
    data object StopRoute : VoiceCommand
    data object AndroidAuto : VoiceCommand
    data class Search(val text: String) : VoiceCommand
}

object VoiceCommands {
    private val go = setOf("خدني", "خذني", "وديني", "روح", "اذهب", "اذهبي", "انتقل", "وصلني", "الي", "علي", "go", "take", "me", "navigate", "drive", "to")
    private val play = setOf("شغل", "شغلي", "افتح", "play", "open")
    private val radioWords = setOf("راديو", "الراديو", "اذاعه", "الاذاعه", "radio")
    private val home = setOf("البيت", "بيتي", "المنزل", "منزلي", "home")
    private val work = setOf("الشغل", "شغلي", "العمل", "عملي", "المكتب", "مكتبي", "work", "office")
    private val near = setOf("اقرب", "قريب", "قريبه", "nearest", "closest", "nearby")
    private val generic = setOf("محطه", "مركز", "station")
    private val kinds = listOf(
        PoiKind.FUEL to setOf("وقود", "الوقود", "بنزين", "بنزينه", "البنزين", "البنزينه", "fuel", "gas", "petrol"),
        PoiKind.SERVICE to setOf("صيانه", "الصيانه", "ورشه", "ميكانيكي", "garage", "mechanic", "service"),
        PoiKind.CAFE to setOf("مقهي", "كافيه", "قهوه", "كافي", "cafe", "café", "coffee"),
    )

    /** One spelling for letters people and recognisers mix up; no vowel marks or punctuation. */
    internal fun plain(s: String): String = s.lowercase().replace(Regex("[\\u064B-\\u0652\\u0640]"), "").map {
        when (it) {
            'أ', 'إ', 'آ' -> 'ا'
            'ى' -> 'ي'
            'ة' -> 'ه'
            else -> it
        }
    }.joinToString("").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun parse(said: String, stations: List<String>): VoiceCommand {
        val spoken = said.trim().split(Regex("\\s+"))
        val text = plain(said)
        val words = text.split(' ')
        fun any(set: Set<String>) = words.any { it in set }

        callName(spoken)?.let { return VoiceCommand.Call(it) }
        if ("اندرويد اوتو" in text || "android auto" in text) return VoiceCommand.AndroidAuto
        if (any(setOf("رادار", "الرادار", "كاميرا", "radar", "camera")) && any(setOf("هنا", "سجل", "احفظ", "ضيف", "اضف", "here", "save", "mark", "add"))) return VoiceCommand.RadarHere
        if (any(setOf("اوقف", "وقف", "الغ", "الغي", "الغاء", "انهاء", "انه", "stop", "cancel", "end")) &&
            any(setOf("الملاحه", "ملاحه", "الطريق", "التوجيه", "الرحله", "المسار", "navigation", "route"))) return VoiceCommand.StopRoute

        // A station's name needs "play" or "radio" with it: it can also be a place.
        val asksRadio = any(radioWords)
        if (asksRadio || words.first() in play) {
            fun bare(s: String) = plain(s).split(' ').filter { it !in radioWords }.joinToString(" ") { it.removePrefix("ال") }
            val rest = bare(words.filter { it !in play }.joinToString(" "))
            val i = if (rest.length < 3) -1 else stations.indexOfFirst { rest in bare(it) || bare(it) in rest }
            if (i >= 0) return VoiceCommand.Radio(i)
            if (asksRadio && rest.isEmpty()) return VoiceCommand.Radio(null)
        }

        val kind = kinds.firstOrNull { any(it.second) }
        if (kind != null && (any(near) || words.all { it in kind.second || it in generic })) return VoiceCommand.Nearest(kind.first)

        val skip = words.takeWhile { it in go }.size
        val target = words.drop(skip)
        if (target.size == 1 && target[0] in home) return VoiceCommand.Saved(true)
        if (target.size == 1 && target[0] in work) return VoiceCommand.Saved(false)
        // Punctuation can split words: only drop the verb when the two lists still line up.
        return VoiceCommand.Search(if (skip in 1 until spoken.size && spoken.size == words.size) spoken.drop(skip).joinToString(" ") else said.trim())
    }

    private fun callName(spoken: List<String>): String? {
        val rest = spoken.drop(1)
        val name = when (plain(spoken.first())) {
            "كلم", "كلمي", "call", "dial" -> rest
            "اتصل", "اتصلي", "اتصال" -> when {
                rest.firstOrNull() in setOf("ب", "بـ") -> rest.drop(1)
                rest.firstOrNull()?.let { it.startsWith("ب") && it.length > 2 } == true -> listOf(rest.first().drop(1)) + rest.drop(1)
                else -> rest
            }
            else -> return null
        }
        return name.joinToString(" ").ifBlank { null }
    }
}
