package dev.drivebridge.app.video.keyboard

/**
 * Pure-Kotlin bilingual Arabic & English keyboard state machine and layout definitions.
 * Free of Android framework imports so Shift/Caps Lock, Arabic ligatures (`لا`), RTL backspace,
 * mid-string cursor editing, URL quick chips, and input-mode switching can be unit-tested on JVM.
 */
enum class KeyboardLanguage {
    AR,
    EN,
}

enum class KeyboardPage {
    LETTERS,
    SYMBOLS,
    NUMERIC,
}

enum class ShiftState {
    OFF,
    SINGLE,
    CAPS_LOCK,
}

enum class KeyboardInputMode {
    TEXT,
    URL,
    SEARCH,
    NUMERIC,
}

enum class KeyboardActionKind {
    DONE,
    GO,
    SEARCH,
    SEND,
}

enum class SpecialKey {
    SHIFT,
    BACKSPACE,
    SYMBOLS_TOGGLE,
    LANGUAGE_TOGGLE,
    SPACE,
    ACTION,
    HIDE,
}

data class KeySpec(
    val label: String,
    val output: String = label,
    val alternates: List<String> = emptyList(),
    val weight: Float = 1f,
    val special: SpecialKey? = null,
)

data class KeyboardSessionState(
    val text: String = "",
    val cursor: Int = 0,
    val language: KeyboardLanguage = KeyboardLanguage.AR,
    val page: KeyboardPage = KeyboardPage.LETTERS,
    val shiftState: ShiftState = ShiftState.OFF,
    val inputMode: KeyboardInputMode = KeyboardInputMode.TEXT,
    val actionKind: KeyboardActionKind = KeyboardActionKind.DONE,
    val useArabicIndicDigits: Boolean = false,
    val lastShiftTapMs: Long = 0L,
) {
    val safeCursor: Int
        get() = cursor.coerceIn(0, text.length)

    /**
     * Inserts [chunk] at [safeCursor], advances cursor by `chunk.length`, and auto-releases
     * single-character English Shift while preserving Caps Lock.
     */
    fun insertText(chunk: String): KeyboardSessionState {
        if (chunk.isEmpty()) return this
        val pos = safeCursor
        val nextText = text.substring(0, pos) + chunk + text.substring(pos)
        val nextShift = if (
            language == KeyboardLanguage.EN &&
            page == KeyboardPage.LETTERS &&
            shiftState == ShiftState.SINGLE &&
            chunk.any { it.isLetter() }
        ) {
            ShiftState.OFF
        } else {
            shiftState
        }
        return copy(
            text = nextText,
            cursor = pos + chunk.length,
            shiftState = nextShift,
        )
    }

    /**
     * Deletes one character immediately before [safeCursor].
     * Works identically for LTR English and RTL Arabic mid-string or end-of-string cursors.
     */
    fun backspace(): KeyboardSessionState {
        val pos = safeCursor
        if (pos <= 0 || text.isEmpty()) return this
        val deleteCount = if (pos >= 2 && Character.isLowSurrogate(text[pos - 1]) && Character.isHighSurrogate(text[pos - 2])) {
            2
        } else {
            1
        }
        val nextPos = (pos - deleteCount).coerceAtLeast(0)
        val nextText = text.substring(0, nextPos) + text.substring(pos)
        return copy(text = nextText, cursor = nextPos)
    }

    /**
     * Accelerated word deletion used when the user holds Backspace for > 1 second.
     * Deletes any trailing spaces before [safeCursor] and the preceding word/token.
     */
    fun backspaceWord(): KeyboardSessionState {
        val pos = safeCursor
        if (pos <= 0 || text.isEmpty()) return this
        var start = pos
        while (start > 0 && text[start - 1].isWhitespace()) {
            start--
        }
        while (start > 0 && !text[start - 1].isWhitespace() && text[start - 1] != '/' && text[start - 1] != '.') {
            start--
        }
        if (start == pos && start > 0) {
            start--
        }
        val nextText = text.substring(0, start) + text.substring(pos)
        return copy(text = nextText, cursor = start)
    }

    /** Moves cursor by [delta] clamped to `[0, text.length]`. */
    fun moveCursor(delta: Int): KeyboardSessionState =
        copy(cursor = (safeCursor + delta).coerceIn(0, text.length))

    /** Replaces text and cursor directly (e.g., when syncing from EditText/Compose/WebView). */
    fun syncFromTarget(newText: String, newCursor: Int = newText.length): KeyboardSessionState =
        copy(text = newText, cursor = newCursor.coerceIn(0, newText.length))

    fun clear(): KeyboardSessionState = copy(text = "", cursor = 0)

    /**
     * Shift state machine:
     * - `OFF` -> `SINGLE`
     * - `SINGLE` within [DOUBLE_TAP_CAPS_WINDOW_MS] -> `CAPS_LOCK`
     * - `SINGLE` after window -> `OFF`
     * - `CAPS_LOCK` -> `OFF`
     */
    fun onShiftTap(nowMs: Long): KeyboardSessionState {
        val next = when (shiftState) {
            ShiftState.OFF -> ShiftState.SINGLE
            ShiftState.SINGLE -> if (nowMs - lastShiftTapMs in 0..DOUBLE_TAP_CAPS_WINDOW_MS) {
                ShiftState.CAPS_LOCK
            } else {
                ShiftState.OFF
            }
            ShiftState.CAPS_LOCK -> ShiftState.OFF
        }
        return copy(shiftState = next, lastShiftTapMs = nowMs)
    }

    /** Instant Arabic ↔ English toggle preserving text, cursor, and numeric page if active. */
    fun toggleLanguage(): KeyboardSessionState {
        val nextLang = if (language == KeyboardLanguage.AR) KeyboardLanguage.EN else KeyboardLanguage.AR
        return copy(
            language = nextLang,
            shiftState = ShiftState.OFF,
        )
    }

    /** Toggles between Letters and Symbols (or leaves Numeric back to Letters). */
    fun toggleSymbolsPage(): KeyboardSessionState {
        val nextPage = when (page) {
            KeyboardPage.LETTERS -> KeyboardPage.SYMBOLS
            KeyboardPage.SYMBOLS -> KeyboardPage.LETTERS
            KeyboardPage.NUMERIC -> KeyboardPage.LETTERS
        }
        return copy(page = nextPage)
    }

    /** Adapts active keyboard page and action button for a newly focused text input. */
    fun configureForInputMode(
        mode: KeyboardInputMode,
        action: KeyboardActionKind = defaultActionForMode(mode),
    ): KeyboardSessionState {
        val nextPage = if (mode == KeyboardInputMode.NUMERIC) KeyboardPage.NUMERIC else KeyboardPage.LETTERS
        val nextLang = if (mode == KeyboardInputMode.URL) KeyboardLanguage.EN else language
        return copy(
            inputMode = mode,
            actionKind = action,
            page = nextPage,
            language = nextLang,
            shiftState = ShiftState.OFF,
        )
    }

    /**
     * Converts a Western digit `'0'..'9'` to Arabic-Indic `'٠'..'٩'` only when Arabic layout
     * and the Arabic-Indic digits preference are active AND input mode is neither URL nor NUMERIC.
     */
    fun formatDigit(westernDigit: Char): String {
        val shouldUseArabicIndic =
            language == KeyboardLanguage.AR &&
                useArabicIndicDigits &&
                inputMode != KeyboardInputMode.URL &&
                inputMode != KeyboardInputMode.NUMERIC
        if (!shouldUseArabicIndic || westernDigit !in '0'..'9') {
            return westernDigit.toString()
        }
        return ('\u0660' + (westernDigit - '0')).toString()
    }

    companion object {
        const val DOUBLE_TAP_CAPS_WINDOW_MS = 400L

        fun defaultActionForMode(mode: KeyboardInputMode): KeyboardActionKind = when (mode) {
            KeyboardInputMode.URL -> KeyboardActionKind.GO
            KeyboardInputMode.SEARCH -> KeyboardActionKind.SEARCH
            KeyboardInputMode.TEXT -> KeyboardActionKind.DONE
            KeyboardInputMode.NUMERIC -> KeyboardActionKind.DONE
        }
    }
}

/**
 * Complete bilingual Arabic + English + Symbols + Numeric layout generator.
 */
object KeyboardLayouts {

    val URL_QUICK_CHIPS: List<String> = listOf("https://", "www.", ".com", "/", ".")
    val ARABIC_QUICK_ALTERNATES: List<String> = listOf("أ", "إ", "آ", "؟", "،", "؛")

    private val EN_ROW_1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val EN_ROW_2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    private val EN_ROW_3 = listOf("z", "x", "c", "v", "b", "n", "m")

    // Standard mobile Arabic layout covering all 36 standard keys + `لا` ligature
    private val AR_ROW_1 = listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج", "د")
    private val AR_ROW_2 = listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط")
    private val AR_ROW_3 = listOf("ئ", "ء", "ؤ", "ر", "لا", "ى", "ة", "و", "ز", "ظ", "ذ")

    private val AR_ALTERNATES: Map<String, List<String>> = mapOf(
        "ا" to listOf("أ", "إ", "آ", "ى"),
        "ء" to listOf("أ", "إ", "آ", "ؤ", "ئ"),
        "ه" to listOf("ة"),
        "ت" to listOf("ة"),
        "ي" to listOf("ى", "ئ"),
        "و" to listOf("ؤ"),
        "ل" to listOf("لا", "لأ", "لإ", "لآ"),
        "لا" to listOf("لأ", "لإ", "لآ"),
        "،" to listOf("؟", "؛", ".", "!"),
    )

    private val EN_ALTERNATES: Map<String, List<String>> = mapOf(
        "a" to listOf("@"),
        "e" to listOf("3"),
        "." to listOf(".com", ".org", ".net", "/", "?"),
    )

    fun quickChips(state: KeyboardSessionState): List<String> = when {
        state.inputMode == KeyboardInputMode.URL -> URL_QUICK_CHIPS
        state.language == KeyboardLanguage.AR && state.page == KeyboardPage.LETTERS && state.inputMode != KeyboardInputMode.NUMERIC ->
            ARABIC_QUICK_ALTERNATES
        else -> emptyList()
    }

    fun actionLabel(state: KeyboardSessionState): String {
        val isAr = state.language == KeyboardLanguage.AR
        return when (state.actionKind) {
            KeyboardActionKind.GO -> if (isAr) "ذهاب" else "Go"
            KeyboardActionKind.SEARCH -> if (isAr) "بحث" else "Search"
            KeyboardActionKind.SEND -> if (isAr) "إرسال" else "Send"
            KeyboardActionKind.DONE -> if (isAr) "تم" else "Done"
        }
    }

    fun spacebarLabel(state: KeyboardSessionState): String =
        if (state.language == KeyboardLanguage.AR) "العربية" else "English"

    fun rowsFor(state: KeyboardSessionState): List<List<KeySpec>> = when (state.page) {
        KeyboardPage.NUMERIC -> buildNumericRows(state)
        KeyboardPage.SYMBOLS -> buildSymbolsRows(state)
        KeyboardPage.LETTERS -> if (state.language == KeyboardLanguage.AR) {
            buildArabicRows(state)
        } else {
            buildEnglishRows(state)
        }
    }

    private fun buildEnglishRows(state: KeyboardSessionState): List<List<KeySpec>> {
        val upper = state.shiftState != ShiftState.OFF
        val shiftLabel = when (state.shiftState) {
            ShiftState.OFF -> "⇧"
            ShiftState.SINGLE -> "⬆"
            ShiftState.CAPS_LOCK -> "⇪"
        }
        val row1 = EN_ROW_1.map { ch ->
            val out = if (upper) ch.uppercase() else ch
            KeySpec(label = out, output = out, alternates = EN_ALTERNATES[ch].orEmpty())
        }
        val row2 = EN_ROW_2.map { ch ->
            val out = if (upper) ch.uppercase() else ch
            KeySpec(label = out, output = out, alternates = EN_ALTERNATES[ch].orEmpty())
        }
        val row3 = buildList {
            add(KeySpec(label = shiftLabel, output = "", weight = 1.45f, special = SpecialKey.SHIFT))
            EN_ROW_3.forEach { ch ->
                val out = if (upper) ch.uppercase() else ch
                add(KeySpec(label = out, output = out))
            }
            add(KeySpec(label = "⌫", output = "", weight = 1.45f, special = SpecialKey.BACKSPACE))
        }
        val row4 = buildBottomRow(state, primaryPunctuation = if (state.inputMode == KeyboardInputMode.URL) "/" else ".")
        return listOf(row1, row2, row3, row4)
    }

    private fun buildArabicRows(state: KeyboardSessionState): List<List<KeySpec>> {
        val row1 = AR_ROW_1.map { ch ->
            KeySpec(label = ch, output = ch, alternates = AR_ALTERNATES[ch].orEmpty())
        }
        val row2 = AR_ROW_2.map { ch ->
            KeySpec(label = ch, output = ch, alternates = AR_ALTERNATES[ch].orEmpty())
        }
        val row3 = buildList {
            AR_ROW_3.forEach { ch ->
                add(KeySpec(label = ch, output = ch, alternates = AR_ALTERNATES[ch].orEmpty()))
            }
            add(KeySpec(label = "⌫", output = "", weight = 1.45f, special = SpecialKey.BACKSPACE))
        }
        val row4 = buildBottomRow(
            state = state,
            primaryPunctuation = if (state.inputMode == KeyboardInputMode.URL) "/" else "،",
            punctuationAlts = if (state.inputMode == KeyboardInputMode.URL) listOf(".", "?", "&") else listOf("؟", "؛", ".", "!"),
        )
        return listOf(row1, row2, row3, row4)
    }

    private fun buildSymbolsRows(state: KeyboardSessionState): List<List<KeySpec>> {
        val digits = ('1'..'9').toList() + '0'
        val row1 = digits.map { d ->
            val out = state.formatDigit(d)
            KeySpec(label = out, output = out)
        }
        val row2 = listOf(":", "/", ".", "?", "&", "=", "@", "-", "_", "#").map { s ->
            KeySpec(label = s, output = s)
        }
        val row3Symbols = if (state.language == KeyboardLanguage.AR) {
            listOf("%", "+", "(", ")", "؟", "،", "؛", "'", "\"")
        } else {
            listOf("%", "+", "(", ")", "!", ",", ";", "'", "\"")
        }
        val row3 = buildList {
            row3Symbols.forEach { s -> add(KeySpec(label = s, output = s)) }
            add(KeySpec(label = "⌫", output = "", weight = 1.5f, special = SpecialKey.BACKSPACE))
        }
        val row4 = buildBottomRow(state, primaryPunctuation = "/")
        return listOf(row1, row2, row3, row4)
    }

    private fun buildNumericRows(state: KeyboardSessionState): List<List<KeySpec>> {
        fun d(ch: Char): KeySpec {
            val s = state.formatDigit(ch)
            return KeySpec(label = s, output = s, weight = 1f)
        }
        val row1 = listOf(d('1'), d('2'), d('3'), KeySpec(label = "-", output = "-", weight = 1f))
        val row2 = listOf(d('4'), d('5'), d('6'), KeySpec(label = ":", output = ":", weight = 1f))
        val row3 = listOf(d('7'), d('8'), d('9'), KeySpec(label = "⌫", output = "", weight = 1f, special = SpecialKey.BACKSPACE))
        val row4 = listOf(
            KeySpec(label = ".", output = ".", weight = 1f),
            d('0'),
            KeySpec(label = if (state.language == KeyboardLanguage.AR) "أ ب" else "ABC", output = "", weight = 1f, special = SpecialKey.SYMBOLS_TOGGLE),
            KeySpec(label = actionLabel(state), output = "", weight = 1.2f, special = SpecialKey.ACTION),
        )
        return listOf(row1, row2, row3, row4)
    }

    private fun buildBottomRow(
        state: KeyboardSessionState,
        primaryPunctuation: String,
        punctuationAlts: List<String> = listOf("?", "!", "/", "@"),
    ): List<KeySpec> {
        val toggleLabel = when (state.page) {
            KeyboardPage.LETTERS -> if (state.language == KeyboardLanguage.AR && state.useArabicIndicDigits) "١٢٣" else "123"
            KeyboardPage.SYMBOLS -> if (state.language == KeyboardLanguage.AR) "أ ب" else "ABC"
            KeyboardPage.NUMERIC -> if (state.language == KeyboardLanguage.AR) "أ ب" else "ABC"
        }
        return listOf(
            KeySpec(label = toggleLabel, output = "", weight = 1.35f, special = SpecialKey.SYMBOLS_TOGGLE),
            KeySpec(label = "ع / EN", output = "", weight = 1.45f, special = SpecialKey.LANGUAGE_TOGGLE),
            KeySpec(label = spacebarLabel(state), output = " ", weight = 3.8f, special = SpecialKey.SPACE),
            KeySpec(label = primaryPunctuation, output = primaryPunctuation, alternates = punctuationAlts, weight = 1.0f),
            KeySpec(label = actionLabel(state), output = "", weight = 1.85f, special = SpecialKey.ACTION),
        )
    }
}
