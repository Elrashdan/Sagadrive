package dev.drivebridge.app.video.keyboard

import dev.drivebridge.app.video.CarType

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.drivebridge.app.notifications.VoiceDictationHelper
import dev.drivebridge.app.video.CarScreenGeometry
import kotlin.math.roundToInt

/**
 * 7-inch automotive bilingual Arabic & English pop-up keyboard view rendered inside
 * `DashboardPresentation`'s content pane (respecting the persistent 68 dp side rail and
 * 10 dp bezel safe margins) and inside `CarPreviewActivity`.
 *
 * Uses pure Android Views & touch listeners (no Activity-scoped PopupWindow or system IME) so
 * every key press, long-press alternate, and hold-to-repeat Backspace works identically from
 * CarbitLink `tcp:10921` touch events and local phone touches.
 */
@SuppressLint("ClickableViewAccessibility")
class DashboardKeyboardPopupView(
    context: Context,
    private val controller: DashboardKeyboardController,
    private val voiceDictation: VoiceDictationHelper,
    private var uiScale: CarScreenGeometry.DashboardUiScale = CarScreenGeometry.computeDashboardUiScale(800, 480, 160, 1.0f),
) : FrameLayout(context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var scrimView: View
    private lateinit var sheetContainer: LinearLayout
    private lateinit var previewTextView: TextView
    private lateinit var btnVoice: TextView
    private lateinit var btnClear: TextView
    private lateinit var btnHide: TextView
    private lateinit var btnCursorLeft: TextView
    private lateinit var btnCursorRight: TextView

    private lateinit var safetyBannerView: TextView
    private lateinit var quickStripScroll: HorizontalScrollView
    private lateinit var quickStripRow: LinearLayout
    private lateinit var alternatesBar: LinearLayout
    private lateinit var keysGridContainer: LinearLayout

    private var lastRenderedLayoutKey: String = ""
    private var lastVisibleState: Boolean = false
    private var lastRenderSignature: Int = 0
    private var backspaceHeldSinceMs: Long = 0L
    private var backspaceHolding: Boolean = false

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (!backspaceHolding) return
            val heldMs = System.currentTimeMillis() - backspaceHeldSinceMs
            if (heldMs >= WORD_DELETE_HOLD_MS) {
                controller.backspaceWord()
                mainHandler.postDelayed(this, WORD_REPEAT_INTERVAL_MS)
            } else {
                controller.backspace()
                mainHandler.postDelayed(this, CHAR_REPEAT_INTERVAL_MS)
            }
        }
    }

    private val syncLoop = object : Runnable {
        override fun run() {
            renderState(controller.state.value)
            mainHandler.postDelayed(this, 60L)
        }
    }

    init {
        visibility = View.GONE
        // A keyboard has a physical layout (ض … د / q … p from left to right) in every language.
        // Never inherit RTL from an Arabic dashboard, or every key row comes out mirrored.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        buildViews()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.post(syncLoop)
    }

    override fun onDetachedFromWindow() {
        stopBackspaceRepeat()
        mainHandler.removeCallbacks(syncLoop)
        super.onDetachedFromWindow()
    }

    fun updateScale(scale: CarScreenGeometry.DashboardUiScale) {
        if (scale == uiScale) return
        uiScale = scale
        lastRenderedLayoutKey = ""
        applySheetHeightConstraint()
        renderState(controller.state.value, forceRebuild = true)
    }

    private fun buildViews() {
        // Translucent tap-outside scrim above the pop-up keyboard sheet
        scrimView = View(context).apply {
            setBackgroundColor(Color.parseColor("#59000000"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setOnClickListener {
                hideAlternatesBar()
                controller.hide()
            }
        }
        addView(scrimView)

        // Bottom-anchored keyboard sheet capped at 48–52% of viewport height
        sheetContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(COLOR_SHELL, dpF(14f), strokeColor = COLOR_BORDER, strokeWidthPx = 2)
            setPadding(dp(6f), dp(5f), dp(6f), dp(5f))
            isClickable = true
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            )
        }

        // 1. Top Input Preview & Action Strip (◀ ▶ cursor nudge, live preview, Clear ×, Voice 🎤, Hide ⌄)
        val previewStrip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(2f), dp(2f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val actionBtnSize = dp(38f).coerceAtLeast(36)
        btnCursorLeft = stripActionButton("◀", actionBtnSize) {
            val delta = if (controller.state.value.session.language == KeyboardLanguage.AR) 1 else -1
            controller.moveCursor(delta)
        }
        btnCursorRight = stripActionButton("▶", actionBtnSize) {
            val delta = if (controller.state.value.session.language == KeyboardLanguage.AR) -1 else 1
            controller.moveCursor(delta)
        }

        previewTextView = TextView(context).apply {
                typeface = CarType.regular(context)
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = CarType.bold(context)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable("#1B1E22", dpF(10f), strokeColor = "#2A2E34", strokeWidthPx = 1)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(0, actionBtnSize, 1f).apply {
                setMargins(dp(4f), 0, dp(4f), 0)
            }
        }

        btnClear = stripActionButton("×", actionBtnSize) { controller.clearText() }
        btnVoice = stripActionButton("🎤", actionBtnSize, accentFill = COLOR_FN, stroke = COLOR_FN) {
            controller.startVoiceDictation(voiceDictation)
        }
        btnHide = stripActionButton("⌄", actionBtnSize) {
            hideAlternatesBar()
            controller.hide()
        }

        previewStrip.addView(btnCursorLeft)
        previewStrip.addView(btnCursorRight)
        previewStrip.addView(previewTextView)
        previewStrip.addView(btnClear)
        previewStrip.addView(btnVoice)
        previewStrip.addView(btnHide)
        sheetContainer.addView(previewStrip)

        // 2. Safety Lock Banner (only shown when moving above configured threshold or voice error)
        safetyBannerView = TextView(context).apply {
                typeface = CarType.regular(context)
            visibility = View.GONE
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = CarType.bold(context)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = roundedDrawable("#33220A", dpF(8f), strokeColor = COLOR_AMBER, strokeWidthPx = 1)
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(4f)
            }
        }
        sheetContainer.addView(safetyBannerView)

        // 3. Context Strip: URL chips / Arabic hamza & punctuation chips / Driving Quick Replies
        quickStripScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(4f)
            }
        }
        quickStripRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        quickStripScroll.addView(quickStripRow)
        sheetContainer.addView(quickStripScroll)

        // 4. Long-press Alternates Picker Bar (inline, safe for VirtualDisplay raw touches)
        alternatesBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = roundedDrawable("#1B1E22", dpF(10f), strokeColor = COLOR_TEAL, strokeWidthPx = 2)
            setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(4f)
            }
        }
        sheetContainer.addView(alternatesBar)

        // 5. Dynamic 4-Row Key Grid
        keysGridContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        sheetContainer.addView(keysGridContainer)
        addView(sheetContainer)
        applySheetHeightConstraint()
    }

    private fun applySheetHeightConstraint() {
        val maxH = uiScale.keyboardMaxHeightPx.coerceAtLeast(180)
        sheetContainer.layoutParams = (sheetContainer.layoutParams as LayoutParams).apply {
            height = LayoutParams.WRAP_CONTENT
        }
        // Key heights adapt inside buildKeysGrid so the full sheet stays <= keyboardMaxHeightPx (~50% viewport).
        sheetContainer.minimumHeight = (maxH * 0.65f).roundToInt()
    }

    private fun renderState(state: DashboardKeyboardUiState, forceRebuild: Boolean = false) {
        if (state.isVisible != lastVisibleState) {
            lastVisibleState = state.isVisible
            if (state.isVisible) {
                visibility = View.VISIBLE
                sheetContainer.animate().cancel()
                sheetContainer.translationY = uiScale.keyboardMaxHeightPx.toFloat().coerceAtLeast(220f)
                sheetContainer.animate()
                    .translationY(0f)
                    .setDuration(170L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            } else {
                stopBackspaceRepeat()
                hideAlternatesBar()
                visibility = View.GONE
            }
        }
        if (!state.isVisible) return

        val sig = state.hashCode()
        if (!forceRebuild && sig == lastRenderSignature) return
        lastRenderSignature = sig

        val session = state.session
        // URLs and e-mail addresses are always left-to-right, even while typing on the Arabic layout
        // (otherwise "https://open.spotify.com/" is shown reordered as "/https://open.spotify.com").
        val ltrField = session.inputMode == KeyboardInputMode.URL || session.inputMode.name == "EMAIL"
        val isAr = session.language == KeyboardLanguage.AR && !ltrField

        // 1. Preview text with visible cursor marker (`|`) or live dictation partial
        previewTextView.gravity = Gravity.CENTER_VERTICAL or if (isAr) Gravity.END else Gravity.START
        previewTextView.textDirection = if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        val previewDisplay = when {
            state.isDictating && state.voicePartial.isNotBlank() -> "🎤 ${state.voicePartial}"
            state.isDictating -> if (isAr) "🎤 جارٍ الاستماع…" else "🎤 Listening…"
            session.text.isEmpty() -> state.hint.ifBlank {
                if (isAr) "اكتب هنا…" else "Type here…"
            }
            else -> {
                val pos = session.safeCursor
                session.text.substring(0, pos) + "│" + session.text.substring(pos)
            }
        }
        previewTextView.text = previewDisplay
        previewTextView.setTextColor(
            Color.parseColor(
                when {
                    state.isDictating -> COLOR_TEAL
                    session.text.isEmpty() -> COLOR_TEXT_MUTED
                    else -> COLOR_TEXT_PRIMARY
                },
            ),
        )

        // Voice button highlight
        btnVoice.background = roundedDrawable(
            fillHex = if (state.isDictating) COLOR_TEAL else COLOR_FN,
            radiusPx = dpF(10f),
            strokeColor = if (state.isDictating) COLOR_TEXT_PRIMARY else COLOR_FN,
            strokeWidthPx = 2,
        )
        btnVoice.setTextColor(Color.parseColor(if (state.isDictating) COLOR_ON_ACCENT else COLOR_TEXT_PRIMARY))

        // 2. Driving Safety Banner
        val bannerText = when {
            !state.safetyToastMessage.isNullOrBlank() -> state.safetyToastMessage
            state.isSpeedLocked -> if (isAr) {
                "سلامة القيادة: الكتابة مقفلة فوق ${state.speedThresholdKmh} كم/س — استخدم الصوت 🎤 أو الردود السريعة"
            } else {
                "Driving Safety: Typing locked above ${state.speedThresholdKmh} km/h — use Voice 🎤 or Quick Replies"
            }
            else -> null
        }
        if (bannerText != null) {
            safetyBannerView.visibility = View.VISIBLE
            safetyBannerView.text = bannerText
        } else {
            safetyBannerView.visibility = View.GONE
        }

        // 3. Rebuild key grid + context chips only when layout-affecting fields change
        val layoutKey = "${session.language}|${session.page}|${session.shiftState}|${session.inputMode}|" +
            "${session.actionKind}|${session.useArabicIndicDigits}|${state.isSpeedLocked}|${state.quickReplies.hashCode()}"
        if (forceRebuild || layoutKey != lastRenderedLayoutKey) {
            lastRenderedLayoutKey = layoutKey
            rebuildQuickStrip(state)
            rebuildKeyGrid(state)
        }
    }

    private fun rebuildQuickStrip(state: DashboardKeyboardUiState) {
        quickStripRow.removeAllViews()
        val chips: List<Pair<String, Boolean>> = if (state.isSpeedLocked && state.quickReplies.isNotEmpty()) {
            state.quickReplies.map { it to true }
        } else {
            KeyboardLayouts.quickChips(state.session).map { it to false }
        }

        if (chips.isEmpty()) {
            quickStripScroll.visibility = View.GONE
            return
        }
        quickStripScroll.visibility = View.VISIBLE
        val chipH = dp(32f).coerceAtLeast(30)
        chips.forEach { (label, isQuickReply) ->
            val chip = TextView(context).apply {
                typeface = CarType.regular(context)
                text = label
                setTextColor(Color.parseColor(if (isQuickReply) COLOR_TEAL else COLOR_TEXT_PRIMARY))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = CarType.bold(context)
                gravity = Gravity.CENTER
                background = roundedDrawable(
                    fillHex = if (isQuickReply) "#132D3F" else "#162438",
                    radiusPx = dpF(9f),
                    strokeColor = if (isQuickReply) COLOR_TEAL else "#273D5C",
                    strokeWidthPx = 1,
                )
                setPadding(dp(12f), 0, dp(12f), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    chipH,
                ).apply {
                    setMargins(dp(3f), 0, dp(3f), 0)
                }
                setOnClickListener {
                    hideAlternatesBar()
                    if (isQuickReply) {
                        controller.submitQuickReply(label)
                    } else {
                        controller.commitText(label)
                    }
                }
            }
            quickStripRow.addView(chip)
        }
    }

    private fun rebuildKeyGrid(state: DashboardKeyboardUiState) {
        keysGridContainer.removeAllViews()
        val session = state.session
        val rows = KeyboardLayouts.rowsFor(session)

        // Compute adaptive key height: targets 44–48 dp while capping entire keyboard to <= 52% viewport height
        val overheadPx = dp(48f) +
            (if (safetyBannerView.visibility == View.VISIBLE) dp(28f) else 0) +
            (if (quickStripScroll.visibility == View.VISIBLE) dp(36f) else 0)
        val availForRows = (uiScale.keyboardMaxHeightPx - overheadPx).coerceAtLeast(dp(140f))
        val rowGap = dp(4f).coerceAtLeast(3)
        val maxKeyH = ((availForRows - rowGap * (rows.size + 1)) / rows.size.coerceAtLeast(1))
        val keyHeightPx = minOf(uiScale.keyboardKeyHeightPx, maxKeyH).coerceAtLeast(dp(34f))
        val keyFontSp = when {
            session.page == KeyboardPage.NUMERIC -> 20f
            session.language == KeyboardLanguage.AR -> 17f
            else -> 16f
        }

        keysGridContainer.alpha = if (state.isSpeedLocked) 0.42f else 1.0f

        rows.forEachIndexed { rowIdx, rowKeys ->
            val rowView = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    keyHeightPx,
                ).apply {
                    if (rowIdx > 0) topMargin = rowGap
                }
            }

            rowKeys.forEach { spec ->
                val keyView = createKeyView(spec, session, keyFontSp)
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, spec.weight).apply {
                    val hMargin = dp(2f).coerceAtLeast(2)
                    setMargins(hMargin, 0, hMargin, 0)
                }
                rowView.addView(keyView, lp)
            }
            keysGridContainer.addView(rowView)
        }
    }

    private fun createKeyView(
        spec: KeySpec,
        session: KeyboardSessionState,
        fontSp: Float,
    ): TextView {
        val isAccentAction = spec.special == SpecialKey.ACTION
        val isCapsActive = spec.special == SpecialKey.SHIFT && session.shiftState == ShiftState.CAPS_LOCK
        val isShiftSingle = spec.special == SpecialKey.SHIFT && session.shiftState == ShiftState.SINGLE
        val isSpecial = spec.special != null && spec.special != SpecialKey.SPACE

        val normalFill = when {
            isAccentAction || isCapsActive -> COLOR_TEAL
            isShiftSingle -> "#3A3F47"
            isSpecial -> COLOR_FN
            else -> COLOR_KEY_BG
        }
        val pressedFill = if (isAccentAction || isCapsActive) COLOR_TEAL else COLOR_KEY_PRESSED
        val strokeHex = when {
            isShiftSingle -> COLOR_TEAL
            spec.special == SpecialKey.LANGUAGE_TOGGLE -> "#3A3F47"
            else -> "#30343B"
        }
        val textColorHex = if (isAccentAction || isCapsActive) COLOR_ON_ACCENT else COLOR_TEXT_PRIMARY
        val radius = dpF(8f)

        val tv = TextView(context).apply {
                typeface = CarType.regular(context)
            text = spec.label
            setTextColor(Color.parseColor(textColorHex))
            setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                when (spec.special) {
                    SpecialKey.LANGUAGE_TOGGLE, SpecialKey.SYMBOLS_TOGGLE, SpecialKey.ACTION -> 13.5f
                    SpecialKey.SPACE -> 13.5f
                    else -> fontSp
                },
            )
            typeface = CarType.bold(context)
            gravity = Gravity.CENTER
            maxLines = 1
            background = keyDrawable(normalFill, radius, strokeHex)
            setPadding(dp(2f), 0, dp(2f), 0)
        }

        if (spec.special == SpecialKey.BACKSPACE) {
            tv.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.background = keyDrawable(pressedFill, radius, COLOR_KEY_EDGE)
                        hideAlternatesBar()
                        startBackspaceRepeat()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = keyDrawable(normalFill, radius, strokeHex)
                        stopBackspaceRepeat()
                        true
                    }
                    else -> false
                }
            }
            return tv
        }

        // Standard keys, special keys, and long-press alternates
        var longPressTriggered = false
        val longPressRunnable = Runnable {
            if (spec.alternates.isNotEmpty() && !controller.state.value.isSpeedLocked) {
                longPressTriggered = true
                showAlternatesBar(spec.alternates)
            }
        }

        tv.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    longPressTriggered = false
                    v.background = keyDrawable(pressedFill, radius, COLOR_KEY_EDGE)
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    if (spec.special == null) showKeyPreview(v, spec.label)
                    if (spec.alternates.isNotEmpty()) {
                        mainHandler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    hideKeyPreview()
                    mainHandler.removeCallbacks(longPressRunnable)
                    v.background = keyDrawable(normalFill, radius, strokeHex)
                    if (!longPressTriggered) {
                        hideAlternatesBar()
                        handleKeyTap(spec)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    hideKeyPreview()
                    mainHandler.removeCallbacks(longPressRunnable)
                    v.background = keyDrawable(normalFill, radius, strokeHex)
                    true
                }
                else -> false
            }
        }
        return tv
    }

    private fun handleKeyTap(spec: KeySpec) {
        when (spec.special) {
            SpecialKey.SHIFT -> controller.onShiftTap()
            SpecialKey.BACKSPACE -> controller.backspace()
            SpecialKey.SYMBOLS_TOGGLE -> controller.toggleSymbolsPage()
            SpecialKey.LANGUAGE_TOGGLE -> controller.toggleLanguage()
            SpecialKey.SPACE -> controller.commitText(" ")
            SpecialKey.ACTION -> controller.submitAction()
            SpecialKey.HIDE -> controller.hide()
            null -> controller.commitText(spec.output)
        }
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        backspaceHolding = true
        backspaceHeldSinceMs = System.currentTimeMillis()
        controller.backspace()
        mainHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
    }

    private fun stopBackspaceRepeat() {
        backspaceHolding = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun showAlternatesBar(alternates: List<String>) {
        alternatesBar.removeAllViews()
        val btnSize = dp(38f).coerceAtLeast(36)
        alternates.forEach { alt ->
            val altView = TextView(context).apply {
                typeface = CarType.regular(context)
                text = alt
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                typeface = CarType.bold(context)
                gravity = Gravity.CENTER
                background = roundedDrawable(COLOR_KEY_BG, dpF(8f), strokeColor = COLOR_TEAL, strokeWidthPx = 1)
                layoutParams = LinearLayout.LayoutParams(btnSize + dp(8f), btnSize).apply {
                    setMargins(dp(4f), 0, dp(4f), 0)
                }
                setOnClickListener {
                    controller.commitText(alt)
                    hideAlternatesBar()
                }
            }
            alternatesBar.addView(altView)
        }
        val closeBtn = TextView(context).apply {
                typeface = CarType.regular(context)
            text = "✕"
            setTextColor(Color.parseColor(COLOR_TEXT_MUTED))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply {
                marginStart = dp(6f)
            }
            setOnClickListener { hideAlternatesBar() }
        }
        alternatesBar.addView(closeBtn)
        alternatesBar.visibility = View.VISIBLE
    }

    private fun hideAlternatesBar() {
        alternatesBar.visibility = View.GONE
        alternatesBar.removeAllViews()
    }

    private fun stripActionButton(
        label: String,
        sizePx: Int,
        accentFill: String = COLOR_FN,
        stroke: String = "#30343B",
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
                typeface = CarType.regular(context)
        text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = CarType.bold(context)
        gravity = Gravity.CENTER
        background = roundedDrawable(accentFill, dpF(10f), strokeColor = stroke, strokeWidthPx = 1)
        layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
            setMargins(dp(2f), 0, dp(2f), 0)
        }
        setOnClickListener { onClick() }
    }


    /** SwiftKey-style key: flat matte fill with a 1 dp lighter top edge. */
    private fun keyDrawable(fillHex: String, radiusPx: Float, edgeHex: String): android.graphics.drawable.Drawable {
        val edge = GradientDrawable().apply { cornerRadius = radiusPx; setColor(Color.parseColor(edgeHex)) }
        val face = GradientDrawable().apply { cornerRadius = radiusPx; setColor(Color.parseColor(fillHex)) }
        return android.graphics.drawable.LayerDrawable(arrayOf(edge, face)).apply {
            setLayerInset(1, 0, dp(1f).coerceAtLeast(1), 0, 0)
        }
    }

    private var keyPreview: TextView? = null

    /** Magnified bubble above the pressed key, so the driver sees which key was hit. */
    private fun showKeyPreview(key: View, label: String) {
        val bubble = keyPreview ?: TextView(context).apply {
                typeface = CarType.regular(context)
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            typeface = CarType.bold(context)
            gravity = Gravity.CENTER
            background = keyDrawable("#3A3F47", dpF(10f), "#4A4F58")
            elevation = dpF(8f)
            keyPreview = this
            this@DashboardKeyboardPopupView.addView(this, LayoutParams(0, 0))
        }
        val loc = IntArray(2)
        val me = IntArray(2)
        key.getLocationInWindow(loc)
        getLocationInWindow(me)
        val w = (key.width * 1.35f).roundToInt()
        val h = (key.height * 1.45f).roundToInt()
        bubble.text = label
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        bubble.layoutParams = LayoutParams(w, h)
        bubble.translationX = (loc[0] - me[0] + (key.width - w) / 2f).coerceAtLeast(0f)
        bubble.translationY = (loc[1] - me[1] - h - dp(4f)).toFloat()
        bubble.visibility = View.VISIBLE
        bubble.bringToFront()
    }

    private fun hideKeyPreview() {
        keyPreview?.visibility = View.GONE
    }

    private fun dp(value: Float): Int = uiScale.rawDp(value)
    private fun dpF(value: Float): Float = value * uiScale.dpScale

    private fun roundedDrawable(
        fillHex: String,
        radiusPx: Float,
        strokeColor: String? = null,
        strokeWidthPx: Int = 1,
    ): GradientDrawable = GradientDrawable().apply {
        cornerRadius = radiusPx
        setColor(Color.parseColor(fillHex))
        if (strokeColor != null) {
            setStroke(strokeWidthPx, Color.parseColor(strokeColor))
        }
    }

    companion object {
        private const val COLOR_SHELL = "#F7141619" // SwiftKey-style matte graphite deck
        private const val COLOR_KEY_BG = "#22252A"
        private const val COLOR_KEY_PRESSED = "#3A3F47"
        private const val COLOR_BORDER = "#24272C"
        private const val COLOR_FN = "#2E3238"
        private const val COLOR_KEY_EDGE = "#3A3E45"
        private val COLOR_TEAL: String get() = dev.drivebridge.app.dashboard.DashboardPrefs.current.accent.hex
        private val COLOR_ON_ACCENT: String get() =
            if (dev.drivebridge.app.dashboard.DashboardPrefs.current.accent == dev.drivebridge.app.dashboard.AccentPreset.CRIMSON) "#FFFFFF" else "#0B0C0E"
        private const val COLOR_AMBER = "#F59E0B"
        private const val COLOR_TEXT_PRIMARY = "#F3F4F6"
        private const val COLOR_TEXT_MUTED = "#9BA3AF"

        private const val LONG_PRESS_MS = 380L
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val CHAR_REPEAT_INTERVAL_MS = 95L
        private const val WORD_DELETE_HOLD_MS = 1000L
        private const val WORD_REPEAT_INTERVAL_MS = 180L
    }
}

/**
 * Jetpack Compose wrapper around [DashboardKeyboardPopupView] so any Compose-hosted screen inside
 * `DashboardPresentation` or `CarPreviewActivity` can render the exact same bilingual pop-up keyboard.
 */
@Composable
fun DashboardKeyboardOverlay(
    controller: DashboardKeyboardController,
    voiceDictation: VoiceDictationHelper,
    uiScale: CarScreenGeometry.DashboardUiScale,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { ctx ->
            DashboardKeyboardPopupView(
                context = ctx,
                controller = controller,
                voiceDictation = voiceDictation,
                uiScale = uiScale,
            )
        },
        update = { view ->
            view.updateScale(uiScale)
        },
        modifier = modifier,
    )
}
