package dev.drivebridge.app.video.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import dev.drivebridge.app.notifications.VoiceDictationHelper
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.UUID

/**
 * Abstraction for any focused text input on the projected car dashboard — whether a
 * Jetpack Compose `TextField`/`BasicTextField` (`InputConnection`), an Android `EditText`,
 * an HTML `<input>`/`<textarea>` inside a `WebView`, or a callback-driven overlay field.
 */
interface DashboardTextTarget {
    val id: String
    val inputMode: KeyboardInputMode
    val actionKind: KeyboardActionKind
    val hint: String

    fun readTextAndCursor(): Pair<String, Int>
    fun onStateApplied(state: KeyboardSessionState, insertedChunk: String? = null, deletedCount: Int = 0)
    fun onSubmit(finalText: String): Boolean
    fun onDismissed() {}
}

data class DashboardKeyboardUiState(
    val isVisible: Boolean = false,
    val session: KeyboardSessionState = KeyboardSessionState(),
    val hint: String = "",
    val isDictating: Boolean = false,
    val voicePartial: String = "",
    val isSpeedLocked: Boolean = false,
    val speedThresholdKmh: Int = 5,
    val quickReplies: List<String> = emptyList(),
    val safetyToastMessage: String? = null,
)

/**
 * Centralized pop-up keyboard controller for DriveBridge's VirtualDisplay (`DashboardPresentation`)
 * and `CarPreviewActivity`. Completely suppresses Android's system phone IME and routes all
 * Compose, View (`EditText`), and `WebView` text edits through our in-display Arabic/English keyboard.
 */
class DashboardKeyboardController(
    defaultLanguage: KeyboardLanguage = KeyboardLanguage.AR,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(
        DashboardKeyboardUiState(
            session = KeyboardSessionState(language = defaultLanguage),
        ),
    )
    val state: StateFlow<DashboardKeyboardUiState> = _state.asStateFlow()

    @Volatile
    private var activeTarget: DashboardTextTarget? = null

    /** Set by the dashboard: the mic in a search field speaks through it. */
    var voiceHelper: VoiceDictationHelper? = null

    /** Each attached field's target, so its mic can open it. */
    private val editTargets = java.util.WeakHashMap<EditText, DashboardTextTarget>()

    /**
     * After Enter the keyboard went down and came straight back (owner 1.27.0): giving up focus can hand it back to
     * the same field, and some pages focus their box again after a search. A focus within this time does not reopen
     * it; a tap on the field still does.
     */
    private var closedTargetId: String? = null
    private var closedAtMs = 0L

    @Volatile
    private var preferredLanguage: KeyboardLanguage = defaultLanguage

    @Volatile
    private var useArabicIndicDigits: Boolean = false

    fun updatePreferences(
        defaultLanguage: KeyboardLanguage,
        arabicIndicDigits: Boolean,
    ) {
        preferredLanguage = defaultLanguage
        useArabicIndicDigits = arabicIndicDigits
        _state.update { cur ->
            cur.copy(session = cur.session.copy(useArabicIndicDigits = arabicIndicDigits))
        }
    }

    fun updateDrivingState(
        speedKmh: Int,
        lockEnabled: Boolean,
        thresholdKmh: Int,
        passengerOverride: Boolean,
        quickReplies: List<String>,
    ) {
        val locked = lockEnabled && !passengerOverride && speedKmh >= thresholdKmh
        _state.update { cur ->
            if (cur.isSpeedLocked == locked &&
                cur.speedThresholdKmh == thresholdKmh &&
                cur.quickReplies == quickReplies
            ) {
                cur
            } else {
                cur.copy(
                    isSpeedLocked = locked,
                    speedThresholdKmh = thresholdKmh,
                    quickReplies = quickReplies,
                )
            }
        }
    }

    /** Opened by a field getting focus (not a tap): skipped right after that field was closed by Enter. */
    private fun openOnFocus(target: DashboardTextTarget) {
        if (target.id == closedTargetId && System.currentTimeMillis() - closedAtMs < REOPEN_GUARD_MS) return
        openForTarget(target)
    }

    /** The mic in a search field: opens that field and listens; what is said is searched at once. */
    fun dictateInto(editText: EditText) {
        val helper = voiceHelper ?: return
        val target = editTargets[editText] ?: return
        if (!editText.hasFocus()) editText.requestFocus()
        openForTarget(target)
        startVoiceDictation(helper, submitWhenDone = true)
    }

    fun openForTarget(target: DashboardTextTarget) {
        closedTargetId = null
        activeTarget = target
        val (initialText, initialCursor) = target.readTextAndCursor()
        _state.update { cur ->
            val base = cur.session
                .copy(
                    language = if (cur.isVisible) cur.session.language else preferredLanguage,
                    useArabicIndicDigits = useArabicIndicDigits,
                )
                .configureForInputMode(target.inputMode, target.actionKind)
                .syncFromTarget(initialText, initialCursor)
            cur.copy(
                isVisible = true,
                session = base,
                hint = target.hint,
                safetyToastMessage = null,
            )
        }
    }

    /**
     * Convenience helper for custom Views (e.g., notification reply, quick search) that don't use
     * a native `EditText` or Compose `TextField`.
     */
    fun openCallbackSession(
        initialText: String = "",
        hint: String = "",
        inputMode: KeyboardInputMode = KeyboardInputMode.TEXT,
        actionKind: KeyboardActionKind = KeyboardSessionState.defaultActionForMode(inputMode),
        onTextChanged: (String) -> Unit = {},
        onSubmit: (String) -> Unit,
        onDismiss: () -> Unit = {},
    ) {
        var current = initialText
        var cursor = initialText.length
        openForTarget(
            object : DashboardTextTarget {
                override val id: String = "cb-${UUID.randomUUID()}"
                override val inputMode: KeyboardInputMode = inputMode
                override val actionKind: KeyboardActionKind = actionKind
                override val hint: String = hint

                override fun readTextAndCursor(): Pair<String, Int> = current to cursor

                override fun onStateApplied(
                    state: KeyboardSessionState,
                    insertedChunk: String?,
                    deletedCount: Int,
                ) {
                    current = state.text
                    cursor = state.safeCursor
                    onTextChanged(current)
                }

                override fun onSubmit(finalText: String): Boolean {
                    onSubmit(finalText)
                    return true
                }

                override fun onDismissed() {
                    onDismiss()
                }
            },
        )
    }

    fun detachIfCurrent(targetId: String) {
        if (activeTarget?.id == targetId) {
            hide()
        }
    }

    fun hide() {
        val prev = activeTarget
        activeTarget = null
        _state.update { it.copy(isVisible = false, isDictating = false, voicePartial = "", safetyToastMessage = null) }
        prev?.onDismissed()
    }

    /** Commits a key or quick-insert chip (e.g., `.com`, `لا`, `أ`) at the current cursor. */
    fun commitText(chunk: String, bypassSpeedLock: Boolean = false) {
        if (chunk.isEmpty()) return
        val cur = _state.value
        if (cur.isSpeedLocked && !bypassSpeedLock) {
            emitSpeedLockNotice()
            return
        }
        val next = cur.session.insertText(chunk)
        applySessionUpdate(next, insertedChunk = chunk)
    }

    fun backspace(bypassSpeedLock: Boolean = false) {
        val cur = _state.value
        if (cur.isSpeedLocked && !bypassSpeedLock) {
            emitSpeedLockNotice()
            return
        }
        val prevLen = cur.session.text.length
        val next = cur.session.backspace()
        val deleted = (prevLen - next.text.length).coerceAtLeast(0)
        if (deleted > 0) {
            applySessionUpdate(next, deletedCount = deleted)
        }
    }

    fun backspaceWord(bypassSpeedLock: Boolean = false) {
        val cur = _state.value
        if (cur.isSpeedLocked && !bypassSpeedLock) {
            emitSpeedLockNotice()
            return
        }
        val prevLen = cur.session.text.length
        val next = cur.session.backspaceWord()
        val deleted = (prevLen - next.text.length).coerceAtLeast(0)
        if (deleted > 0) {
            applySessionUpdate(next, deletedCount = deleted)
        }
    }

    fun moveCursor(delta: Int) {
        val next = _state.value.session.moveCursor(delta)
        applySessionUpdate(next)
    }

    fun clearText() {
        val prevLen = _state.value.session.text.length
        val next = _state.value.session.clear()
        applySessionUpdate(next, deletedCount = prevLen)
    }

    fun onShiftTap(nowMs: Long = System.currentTimeMillis()) {
        _state.update { it.copy(session = it.session.onShiftTap(nowMs)) }
    }

    fun toggleLanguage() {
        _state.update { cur ->
            val next = cur.session.toggleLanguage()
            preferredLanguage = next.language
            cur.copy(session = next)
        }
        // Pressing AR/EN on purpose also picks the dictation language (remembered for every mic in the app).
        voiceHelper?.rememberSpeechArabic(_state.value.session.language == KeyboardLanguage.AR)
    }

    fun toggleSymbolsPage() {
        _state.update { it.copy(session = it.session.toggleSymbolsPage()) }
    }

    fun submitQuickReply(replyText: String) {
        val next = _state.value.session.syncFromTarget(replyText, replyText.length)
        applySessionUpdate(next, insertedChunk = replyText)
        submitAction()
    }

    fun submitAction() {
        val target = activeTarget
        val text = _state.value.session.text
        val handled = target?.onSubmit(text) ?: true
        if (handled) {
            closedTargetId = target?.id
            closedAtMs = System.currentTimeMillis()
            hide()
        }
    }

    fun startVoiceDictation(voiceHelper: VoiceDictationHelper, submitWhenDone: Boolean = false) {
        val isArabic = _state.value.session.language == KeyboardLanguage.AR
        voiceHelper.startListening(
            arabicLocale = isArabic,
            // Owner 2026-12-10: every search mic heard English while the app was in English, so Egyptian Arabic was
            // not understood (only message replies worked). The keyboard opens in the app's language, which said
            // nothing about the speech: now the remembered dictation language (Arabic first, English words still
            // caught), changed only by pressing the AR/EN key on purpose.
            speechArabic = null,
            onListeningChanged = { listening ->
                _state.update { it.copy(isDictating = listening) }
            },
            onPartialResult = { partial ->
                _state.update { it.copy(voicePartial = partial) }
            },
            onFinalResult = { spoken ->
                _state.update { it.copy(isDictating = false, voicePartial = "") }
                val prefixSpace = _state.value.session.let { s ->
                    s.safeCursor > 0 && !s.text[s.safeCursor - 1].isWhitespace()
                }
                commitText(if (prefixSpace) " $spoken" else spoken, bypassSpeedLock = true)
                if (submitWhenDone && spoken.isNotBlank()) mainHandler.post { submitAction() }
            },
            onError = { err ->
                _state.update { it.copy(isDictating = false, voicePartial = "", safetyToastMessage = err) }
            },
        )
    }

    private fun emitSpeedLockNotice() {
        val cur = _state.value
        val isAr = cur.session.language == KeyboardLanguage.AR
        val msg = if (isAr) {
            "الكتابة اليدوية متوقفة فوق ${cur.speedThresholdKmh} كم/س للسلامة — استخدم الإملاء الصوتي 🎤"
        } else {
            "Manual typing locked above ${cur.speedThresholdKmh} km/h — use Voice Dictation 🎤"
        }
        _state.update { it.copy(safetyToastMessage = msg) }
    }

    private fun applySessionUpdate(
        next: KeyboardSessionState,
        insertedChunk: String? = null,
        deletedCount: Int = 0,
    ) {
        _state.update { it.copy(session = next, safetyToastMessage = null) }
        activeTarget?.onStateApplied(next, insertedChunk = insertedChunk, deletedCount = deletedCount)
    }

    /**
     * Binds any native Android [EditText] on the dashboard to this controller, disabling the
     * system phone IME (`showSoftInputOnFocus = false`) and keeping text + cursor in sync.
     */
    fun attachEditText(
        editText: EditText,
        inputMode: KeyboardInputMode = inferModeFromInputType(editText.inputType, editText.imeOptions),
        actionKind: KeyboardActionKind = inferActionFromImeOptions(editText.imeOptions, inputMode),
        hint: String = editText.hint?.toString().orEmpty(),
        onSubmit: ((String) -> Unit)? = null,
    ) {
        editText.showSoftInputOnFocus = false
        var suppressWatcher = false

        val target = object : DashboardTextTarget {
            override val id: String = "edittext-${System.identityHashCode(editText)}"
            override val inputMode: KeyboardInputMode = inputMode
            override val actionKind: KeyboardActionKind = actionKind
            override val hint: String = hint

            override fun readTextAndCursor(): Pair<String, Int> {
                val txt = editText.text?.toString().orEmpty()
                val sel = editText.selectionStart.takeIf { it >= 0 } ?: txt.length
                return txt to sel.coerceIn(0, txt.length)
            }

            override fun onStateApplied(
                state: KeyboardSessionState,
                insertedChunk: String?,
                deletedCount: Int,
            ) {
                mainHandler.post {
                    suppressWatcher = true
                    if (editText.text?.toString() != state.text) {
                        editText.setText(state.text)
                    }
                    editText.setSelection(state.safeCursor.coerceIn(0, editText.text?.length ?: 0))
                    suppressWatcher = false
                }
            }

            override fun onSubmit(finalText: String): Boolean {
                onSubmit?.invoke(finalText)
                return true
            }

            override fun onDismissed() {
                mainHandler.post { editText.clearFocus() }
            }
        }

        val hideSystemIme = {
            val imm = editText.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(editText.windowToken, 0)
        }

        editTargets[editText] = target
        editText.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                hideSystemIme()
                openOnFocus(target)
            } else if (activeTarget?.id == target.id) {
                hide()
            }
        }
        editText.setOnClickListener {
            hideSystemIme()
            if (!editText.hasFocus()) editText.requestFocus()
            openForTarget(target)
        }
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatcher || activeTarget?.id != target.id) return
                val txt = s?.toString().orEmpty()
                val sel = editText.selectionStart.takeIf { it >= 0 } ?: txt.length
                _state.update { it.copy(session = it.session.syncFromTarget(txt, sel)) }
            }
        })
    }

    /**
     * Attaches the JavaScript DOM input bridge to a dashboard [WebView] so tapping any `<input>`
     * or `<textarea>` on a web page opens the in-display Arabic/English pop-up keyboard and commits
     * characters safely back into the active DOM element.
     */
    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    fun attachWebView(webView: WebView) {
        webView.settings.javaScriptEnabled = true
        val bridge = WebViewKeyboardJsBridge(webView, this, mainHandler)
        webView.addJavascriptInterface(bridge, JS_BRIDGE_NAME)
    }

    /**
     * Injects focusin/focusout/click listeners into the loaded WebView page.
     * Call from `WebViewClient.onPageFinished(...)`.
     */
    fun injectWebViewInputBridge(webView: WebView) {
        webView.evaluateJavascript(WEBVIEW_FOCUS_BRIDGE_JS, null)
    }

    internal fun openForWebViewElement(
        webView: WebView,
        value: String,
        cursor: Int,
        rawType: String,
        placeholder: String,
    ) {
        val mode = when (rawType.lowercase()) {
            "url" -> KeyboardInputMode.URL
            "search" -> KeyboardInputMode.SEARCH
            "number", "tel" -> KeyboardInputMode.NUMERIC
            else -> KeyboardInputMode.TEXT
        }
        val action = when (mode) {
            KeyboardInputMode.URL -> KeyboardActionKind.GO
            KeyboardInputMode.SEARCH -> KeyboardActionKind.SEARCH
            else -> KeyboardActionKind.DONE
        }
        val target = object : DashboardTextTarget {
            override val id: String = "webview-${System.identityHashCode(webView)}"
            override val inputMode: KeyboardInputMode = mode
            override val actionKind: KeyboardActionKind = action
            override val hint: String = placeholder

            override fun readTextAndCursor(): Pair<String, Int> = value to cursor.coerceIn(0, value.length)

            override fun onStateApplied(
                state: KeyboardSessionState,
                insertedChunk: String?,
                deletedCount: Int,
            ) {
                val quoted = JSONObject.quote(state.text)
                val pos = state.safeCursor
                val js = """
                    (function(){
                      var el = window.__dbActiveInput || document.activeElement;
                      if (!el) return;
                      var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                      var setter = Object.getOwnPropertyDescriptor(proto, 'value');
                      if (setter && setter.set) { setter.set.call(el, $quoted); } else { el.value = $quoted; }
                      try { el.setSelectionRange($pos, $pos); } catch(e) {}
                      el.dispatchEvent(new Event('input', { bubbles: true }));
                      el.dispatchEvent(new Event('change', { bubbles: true }));
                    })();
                """.trimIndent()
                mainHandler.post { webView.evaluateJavascript(js, null) }
            }

            override fun onSubmit(finalText: String): Boolean {
                val js = """
                    (function(){
                      var el = window.__dbActiveInput || document.activeElement;
                      if (!el) return;
                      el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                      el.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                      if (el.form) {
                        if (typeof el.form.requestSubmit === 'function') { el.form.requestSubmit(); }
                        else { el.form.submit(); }
                      }
                    })();
                """.trimIndent()
                mainHandler.post { webView.evaluateJavascript(js, null) }
                return true
            }

            override fun onDismissed() {
                val js = "if (window.__dbActiveInput) { window.__dbActiveInput.blur(); window.__dbActiveInput = null; }"
                mainHandler.post { webView.evaluateJavascript(js, null) }
            }
        }
        mainHandler.post { openOnFocus(target) }
    }

    internal fun blurWebViewElement(webView: WebView) {
        val targetId = "webview-${System.identityHashCode(webView)}"
        mainHandler.post { detachIfCurrent(targetId) }
    }

    companion object {
        private const val REOPEN_GUARD_MS = 1_500L
        const val JS_BRIDGE_NAME = "DriveBridgeKb"

        fun inferModeFromInputType(inputType: Int, imeOptions: Int): KeyboardInputMode {
            val clazz = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            val action = imeOptions and EditorInfo.IME_MASK_ACTION
            return when {
                clazz == InputType.TYPE_CLASS_NUMBER || clazz == InputType.TYPE_CLASS_PHONE -> KeyboardInputMode.NUMERIC
                clazz == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_URI -> KeyboardInputMode.URL
                action == EditorInfo.IME_ACTION_SEARCH -> KeyboardInputMode.SEARCH
                action == EditorInfo.IME_ACTION_GO -> KeyboardInputMode.URL
                else -> KeyboardInputMode.TEXT
            }
        }

        fun inferActionFromImeOptions(imeOptions: Int, mode: KeyboardInputMode): KeyboardActionKind {
            return when (imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_GO -> KeyboardActionKind.GO
                EditorInfo.IME_ACTION_SEARCH -> KeyboardActionKind.SEARCH
                EditorInfo.IME_ACTION_SEND -> KeyboardActionKind.SEND
                EditorInfo.IME_ACTION_DONE -> KeyboardActionKind.DONE
                else -> KeyboardSessionState.defaultActionForMode(mode)
            }
        }

        private val WEBVIEW_FOCUS_BRIDGE_JS = """
            (function() {
              if (window.__driveBridgeKbInstalled) return;
              window.__driveBridgeKbInstalled = true;
              function isEditable(el) {
                if (!el) return false;
                var tag = (el.tagName || '').toUpperCase();
                if (tag === 'TEXTAREA') return !el.readOnly && !el.disabled;
                if (tag === 'INPUT') {
                  var t = (el.type || 'text').toLowerCase();
                  var blocked = ['button','submit','reset','checkbox','radio','file','image','hidden','range','color'];
                  return blocked.indexOf(t) === -1 && !el.readOnly && !el.disabled;
                }
                return false;
              }
              function notifyFocus(el) {
                if (!isEditable(el) || !window.$JS_BRIDGE_NAME) return;
                window.__dbActiveInput = el;
                var origType = (el.getAttribute('data-db-type') || el.type || 'text').toLowerCase();
                el.setAttribute('data-db-type', origType);
                el.setAttribute('inputmode', 'none');
                var val = el.value || '';
                var sel = (typeof el.selectionStart === 'number') ? el.selectionStart : val.length;
                var hint = el.placeholder || el.getAttribute('aria-label') || '';
                window.$JS_BRIDGE_NAME.onInputFocused(val, sel, origType, hint);
              }
              document.addEventListener('focusin', function(e) { notifyFocus(e.target); }, true);
              document.addEventListener('click', function(e) {
                if (isEditable(e.target)) notifyFocus(e.target);
              }, true);
            })();
        """.trimIndent()
    }
}

private class WebViewKeyboardJsBridge(
    private val webView: WebView,
    private val controller: DashboardKeyboardController,
    private val mainHandler: Handler,
) {
    @JavascriptInterface
    fun onInputFocused(value: String?, cursor: Int, rawType: String?, placeholder: String?) {
        controller.openForWebViewElement(
            webView = webView,
            value = value.orEmpty(),
            cursor = cursor,
            rawType = rawType.orEmpty().ifBlank { "text" },
            placeholder = placeholder.orEmpty(),
        )
    }

    @JavascriptInterface
    fun onInputBlurred() {
        mainHandler.post { controller.blurWebViewElement(webView) }
    }
}

/**
 * Custom [WebView] subclass for DriveBridge's VirtualDisplay browser that prevents Android's
 * system phone IME from ever attaching when tapping web inputs, delegating all typing to
 * [DashboardKeyboardController] via JS bridge.
 */
class CarDashboardWebView(context: Context) : WebView(context) {
    override fun onCheckIsTextEditor(): Boolean = false
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? = null
}

/**
 * CompositionLocal exposing the active [DashboardKeyboardController] across Compose subtrees
 * inside `DashboardPresentation` and `CarPreviewActivity`.
 */
val LocalDashboardKeyboardController = compositionLocalOf<DashboardKeyboardController?> { null }

/**
 * Wraps any Jetpack Compose dashboard subtree with Compose's [InterceptPlatformTextInput] so
 * tapping ANY `TextField` / `BasicTextField` / `OutlinedTextField` suppresses the phone's system
 * keyboard and binds directly to [controller].
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ProvideDashboardKeyboard(
    controller: DashboardKeyboardController,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalDashboardKeyboardController provides controller) {
        InterceptPlatformTextInput(
            interceptor = PlatformTextInputInterceptor { request, _ ->
                val editorInfo = EditorInfo()
                val ic = request.createInputConnection(editorInfo)
                val mode = DashboardKeyboardController.inferModeFromInputType(
                    editorInfo.inputType,
                    editorInfo.imeOptions,
                )
                val action = DashboardKeyboardController.inferActionFromImeOptions(
                    editorInfo.imeOptions,
                    mode,
                )
                val targetId = "compose-${UUID.randomUUID()}"
                val imeActionId = editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION

                val target = object : DashboardTextTarget {
                    override val id: String = targetId
                    override val inputMode: KeyboardInputMode = mode
                    override val actionKind: KeyboardActionKind = action
                    override val hint: String = editorInfo.hintText?.toString().orEmpty()

                    override fun readTextAndCursor(): Pair<String, Int> {
                        val extracted = runCatching {
                            ic.getExtractedText(ExtractedTextRequest(), 0)
                        }.getOrNull()
                        if (extracted != null) {
                            val txt = extracted.text?.toString().orEmpty()
                            val sel = extracted.selectionStart.takeIf { it >= 0 } ?: txt.length
                            return txt to sel.coerceIn(0, txt.length)
                        }
                        val before = runCatching { ic.getTextBeforeCursor(4096, 0)?.toString().orEmpty() }.getOrDefault("")
                        val after = runCatching { ic.getTextAfterCursor(4096, 0)?.toString().orEmpty() }.getOrDefault("")
                        return (before + after) to before.length
                    }

                    override fun onStateApplied(
                        state: KeyboardSessionState,
                        insertedChunk: String?,
                        deletedCount: Int,
                    ) {
                        val applyBlock = {
                            runCatching {
                                ic.beginBatchEdit()
                                val before = ic.getTextBeforeCursor(4096, 0)?.length ?: 0
                                val after = ic.getTextAfterCursor(4096, 0)?.length ?: 0
                                ic.deleteSurroundingText(before, after)
                                ic.commitText(state.text, 1)
                                ic.setSelection(state.safeCursor, state.safeCursor)
                                ic.endBatchEdit()
                            }
                        }
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            applyBlock()
                        } else {
                            Handler(Looper.getMainLooper()).post { applyBlock() }
                        }
                    }

                    override fun onSubmit(finalText: String): Boolean {
                        val code = if (imeActionId != EditorInfo.IME_ACTION_NONE && imeActionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
                            imeActionId
                        } else {
                            when (action) {
                                KeyboardActionKind.GO -> EditorInfo.IME_ACTION_GO
                                KeyboardActionKind.SEARCH -> EditorInfo.IME_ACTION_SEARCH
                                KeyboardActionKind.SEND -> EditorInfo.IME_ACTION_SEND
                                KeyboardActionKind.DONE -> EditorInfo.IME_ACTION_DONE
                            }
                        }
                        val submitBlock = { runCatching { ic.performEditorAction(code) } }
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            submitBlock()
                        } else {
                            Handler(Looper.getMainLooper()).post { submitBlock() }
                        }
                        return true
                    }
                }

                controller.openForTarget(target)
                try {
                    awaitCancellation()
                } finally {
                    controller.detachIfCurrent(targetId)
                }
            },
            content = content,
        )
    }
}
