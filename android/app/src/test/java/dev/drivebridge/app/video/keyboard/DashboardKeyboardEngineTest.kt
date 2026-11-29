package dev.drivebridge.app.video.keyboard

import dev.drivebridge.app.video.CarScreenGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardKeyboardEngineTest {

    @Test
    fun englishShiftSingleAutoReleasesAndDoubleTapEnablesCapsLock() {
        var state = KeyboardSessionState(language = KeyboardLanguage.EN)

        // Single Shift tap -> SINGLE -> auto-releases after one letter
        state = state.onShiftTap(nowMs = 1_000L)
        assertEquals(ShiftState.SINGLE, state.shiftState)

        val rowsSingle = KeyboardLayouts.rowsFor(state)
        assertEquals("Q", rowsSingle[0][0].output)
        state = state.insertText(rowsSingle[0][0].output)
        assertEquals("Q", state.text)
        assertEquals(ShiftState.OFF, state.shiftState)

        val rowsLower = KeyboardLayouts.rowsFor(state)
        assertEquals("a", rowsLower[1][0].output)
        state = state.insertText(rowsLower[1][0].output)
        assertEquals("Qa", state.text)

        // Double-tap Shift within 400ms -> CAPS_LOCK persists across multiple letters
        state = state.onShiftTap(nowMs = 2_000L)
        assertEquals(ShiftState.SINGLE, state.shiftState)
        state = state.onShiftTap(nowMs = 2_250L)
        assertEquals(ShiftState.CAPS_LOCK, state.shiftState)

        val rowsCaps = KeyboardLayouts.rowsFor(state)
        state = state.insertText(rowsCaps[0][1].output) // W
        assertEquals(ShiftState.CAPS_LOCK, state.shiftState)
        state = state.insertText(rowsCaps[0][2].output) // E
        assertEquals("QaWE", state.text)
        assertEquals(ShiftState.CAPS_LOCK, state.shiftState)

        // Tap again -> OFF
        state = state.onShiftTap(nowMs = 3_000L)
        assertEquals(ShiftState.OFF, state.shiftState)

        // Slow second tap (> 400ms) -> OFF rather than CAPS_LOCK
        state = state.onShiftTap(nowMs = 4_000L)
        assertEquals(ShiftState.SINGLE, state.shiftState)
        state = state.onShiftTap(nowMs = 4_600L)
        assertEquals(ShiftState.OFF, state.shiftState)
    }

    @Test
    fun arabicLayoutCommitsLigatureHamzaAlternatesAndRtlBackspace() {
        var state = KeyboardSessionState(language = KeyboardLanguage.AR)
        val rows = KeyboardLayouts.rowsFor(state)

        // Verify Arabic 3-row letters + bottom row, including `لا` ligature
        assertEquals(4, rows.size)
        assertEquals("ض", rows[0][0].output)
        assertTrue(rows[2].any { it.output == "لا" })

        // Verify hamza & Arabic punctuation alternates + quick-access bar
        val alifKey = rows[1].first { it.output == "ا" }
        assertTrue(alifKey.alternates.containsAll(listOf("أ", "إ", "آ")))
        val chips = KeyboardLayouts.quickChips(state)
        assertTrue(chips.containsAll(listOf("أ", "إ", "آ", "؟", "،", "؛")))

        // Commit Arabic word using `لا` ligature: "س" + "لا" + "م" -> "سلام"
        state = state.insertText("س")
        state = state.insertText("لا")
        state = state.insertText("م")
        assertEquals("سلام", state.text)
        assertEquals(4, state.safeCursor)

        // Backspace removes characters in reverse logical order (RTL end-of-string)
        state = state.backspace()
        assertEquals("سلا", state.text)
        assertEquals(3, state.safeCursor)

        state = state.backspace()
        assertEquals("سل", state.text)
        assertEquals(2, state.safeCursor)
    }

    @Test
    fun arabicIndicDigitsApplyOnlyToArabicTextAndNeverUrlOrNumeric() {
        val arIndicText = KeyboardSessionState(
            language = KeyboardLanguage.AR,
            inputMode = KeyboardInputMode.TEXT,
            useArabicIndicDigits = true,
        )
        assertEquals("٠", arIndicText.formatDigit('0'))
        assertEquals("٥", arIndicText.formatDigit('5'))
        assertEquals("٩", arIndicText.formatDigit('9'))

        // URL mode enforces Western digits even if Arabic-Indic preference is true
        val urlState = arIndicText.configureForInputMode(KeyboardInputMode.URL)
        assertEquals("0", urlState.formatDigit('0'))
        assertEquals("9", urlState.formatDigit('9'))

        // NUMERIC mode enforces Western digits for ports/pins/phone numbers
        val numericState = arIndicText.configureForInputMode(KeyboardInputMode.NUMERIC)
        assertEquals(KeyboardPage.NUMERIC, numericState.page)
        assertEquals("1", numericState.formatDigit('1'))
        assertEquals("7", numericState.formatDigit('7'))

        // Symbols page in Arabic with Arabic-Indic enabled shows Arabic-Indic row
        val symbolsState = arIndicText.toggleSymbolsPage()
        assertEquals(KeyboardPage.SYMBOLS, symbolsState.page)
        val digitRow = KeyboardLayouts.rowsFor(symbolsState)[0].map { it.output }
        assertEquals(listOf("١", "٢", "٣", "٤", "٥", "٦", "٧", "٨", "٩", "٠"), digitRow)
    }

    @Test
    fun midStringCursorEditingAndAcceleratedWordBackspace() {
        var state = KeyboardSessionState(language = KeyboardLanguage.EN)
            .syncFromTarget("hello world", 11)

        // Nudge cursor left 6 steps -> right before "world" (index 5, right after "hello")
        state = state.moveCursor(-6)
        assertEquals(5, state.safeCursor)

        // Insert mid-string
        state = state.insertText(" car")
        assertEquals("hello car world", state.text)
        assertEquals(9, state.safeCursor)

        // Mid-string backspace deletes 'r' in "car"
        state = state.backspace()
        assertEquals("hello ca world", state.text)
        assertEquals(8, state.safeCursor)

        // Clamping beyond bounds never crashes or overflows
        state = state.moveCursor(-100)
        assertEquals(0, state.safeCursor)
        state = state.moveCursor(500)
        assertEquals("hello ca world".length, state.safeCursor)

        // Accelerated word deletion removes last word
        state = state.backspaceWord()
        assertEquals("hello ca ", state.text)
        state = state.backspaceWord()
        assertEquals("hello ", state.text)
    }

    @Test
    fun urlQuickChipsInputModesAndInstantLanguageTogglePreserveTextAndCursor() {
        var state = KeyboardSessionState(language = KeyboardLanguage.AR)
            .configureForInputMode(KeyboardInputMode.URL)

        assertEquals(KeyboardInputMode.URL, state.inputMode)
        assertEquals(KeyboardActionKind.GO, state.actionKind)
        assertEquals(KeyboardLanguage.EN, state.language)
        assertEquals(listOf("https://", "www.", ".com", "/", "."), KeyboardLayouts.quickChips(state))

        // Insert URL quick chips + domain
        state = state.insertText("https://")
        state = state.insertText("maps")
        state = state.insertText(".com")
        state = state.insertText("/")
        assertEquals("https://maps.com/", state.text)

        // Move cursor mid-string and toggle EN <-> AR: text & cursor remain untouched
        state = state.moveCursor(-5) // before ".com/"
        val cursorBefore = state.safeCursor
        state = state.toggleLanguage()
        assertEquals(KeyboardLanguage.AR, state.language)
        assertEquals("العربية", KeyboardLayouts.spacebarLabel(state))
        assertEquals("https://maps.com/", state.text)
        assertEquals(cursorBefore, state.safeCursor)

        state = state.toggleLanguage()
        assertEquals(KeyboardLanguage.EN, state.language)
        assertEquals("English", KeyboardLayouts.spacebarLabel(state))
        assertEquals("https://maps.com/", state.text)
        assertEquals(cursorBefore, state.safeCursor)

        // Switch to SEARCH mode
        val searchState = state.configureForInputMode(KeyboardInputMode.SEARCH)
        assertEquals(KeyboardActionKind.SEARCH, searchState.actionKind)
        assertEquals("Search", KeyboardLayouts.actionLabel(searchState))
        assertFalse(KeyboardLayouts.quickChips(searchState).contains("https://"))
    }

    @Test
    fun sevenInchAutomotiveGeometryCapsKeyboardHeightBetween48And52Percent() {
        val presets = listOf(
            Triple(800, 480, 160),
            Triple(1024, 600, 200),
            Triple(1280, 720, 240),
        )
        presets.forEach { (w, h, expectedDpi) ->
            assertEquals(expectedDpi, CarScreenGeometry.recommendedDensityDpi(w, h))
            val scale = CarScreenGeometry.computeDashboardUiScale(w, h, expectedDpi, 1.0f)
            val ratio = scale.keyboardMaxHeightPx.toFloat() / h.toFloat()
            assertTrue("Expected 48–52% height cap at ${w}x${h}, got $ratio", ratio in 0.48f..0.525f)
            assertTrue(
                "Expected key height >= 44 dp at ${w}x${h}",
                scale.keyboardKeyHeightPx >= (44f * scale.dpScale).toInt(),
            )
        }
    }
}
