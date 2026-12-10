package dev.drivebridge.app.video

import dev.drivebridge.app.safety.RoadSafetyEngine
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.notifications.CallControl
import dev.drivebridge.app.notifications.CarCall
import dev.drivebridge.app.notifications.CarNotification
import dev.drivebridge.app.notifications.NotificationBridge
import kotlin.math.abs
import kotlin.math.exp

internal fun callClock(ms: Long): String = "%d:%02d".format(java.util.Locale.US, ms / 60_000, ms / 1000 % 60)

/** Red glow around the whole dashboard, beating like a heart while the car is over the limit. */
class OverspeedFrameView(context: Context) : View(context) {
    private val paint = Paint()
    private var startMs = 0L
    private var shaders: List<Pair<LinearGradient, FloatArray>> = emptyList()

    var active = false
        set(value) {
            if (field == value) return
            field = value
            startMs = System.currentTimeMillis()
            visibility = if (value) VISIBLE else GONE
            invalidate()
        }

    init {
        visibility = GONE
        isClickable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val d = h * 0.06f // thin: it must not wash out the warning text
        val on = Color.parseColor(Tokens.DANGER)
        val off = Color.argb(0, 255, 69, 58)
        fun g(x0: Float, y0: Float, x1: Float, y1: Float) = LinearGradient(x0, y0, x1, y1, on, off, Shader.TileMode.CLAMP)
        val fw = w.toFloat()
        val fh = h.toFloat()
        shaders = listOf(
            g(0f, 0f, 0f, d) to floatArrayOf(0f, 0f, fw, d),
            g(0f, fh, 0f, fh - d) to floatArrayOf(0f, fh - d, fw, fh),
            g(0f, 0f, d, 0f) to floatArrayOf(0f, 0f, d, fh),
            g(fw, 0f, fw - d, 0f) to floatArrayOf(fw - d, 0f, fw, fh),
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (!active) return
        paint.alpha = (255 * beat(((System.currentTimeMillis() - startMs) % PERIOD_MS) / PERIOD_MS.toFloat())).toInt()
        for ((shader, r) in shaders) {
            paint.shader = shader
            canvas.drawRect(r[0], r[1], r[2], r[3], paint)
        }
        postInvalidateDelayed(40L)
    }

    /** lub-dub: a strong pulse, a softer one right after, then rest. */
    private fun beat(t: Float): Float {
        fun pulse(at: Float, size: Float) = size * exp(-((t - at) * (t - at)) / 0.0045f)
        return (0.10f + pulse(0.12f, 0.9f) + pulse(0.36f, 0.6f)).coerceAtMost(1f)
    }

    private companion object {
        const val PERIOD_MS = 2_000L
    }
}

/** Liquid-glass surface shared by the floating cards (readable over the map and any wallpaper). */
internal fun CarKit.floatingGlass(host: View, radiusDp: Float): android.graphics.drawable.Drawable {
    val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(150, 24, 27, 34), Color.argb(185, 12, 14, 18))).apply {
        cornerRadius = dpF(radiusDp)
        setStroke(dp(1f), Color.argb(70, 255, 255, 255))
    }
    return LayerDrawable(arrayOf(glassBg(host, radiusDp, strong = true), sheen))
}

/** Sideways swipe to throw a card away; a short drag springs back, a tap calls [onTap]. */
@SuppressLint("ClickableViewAccessibility")
internal fun View.swipeToDismiss(onTap: () -> Unit = {}, onDismiss: () -> Unit) {
    var downX = 0f
    var moved = false
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; moved = false; true }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                if (abs(dx) > v.width * 0.03f) {
                    moved = true
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                v.translationX = if (moved) dx else 0f
                v.alpha = 1f - (abs(v.translationX) / v.width).coerceIn(0f, 0.7f)
                true
            }
            MotionEvent.ACTION_UP -> {
                when {
                    abs(v.translationX) > v.width * 0.25f ->
                        v.animate().translationX(if (v.translationX > 0) v.width.toFloat() else -v.width.toFloat()).alpha(0f).setDuration(160)
                            .withEndAction { v.translationX = 0f; v.alpha = 1f; onDismiss() }.start()
                    moved -> v.animate().translationX(0f).alpha(1f).setDuration(160).start()
                    else -> onTap()
                }
                true
            }
            MotionEvent.ACTION_CANCEL -> { v.animate().translationX(0f).alpha(1f).setDuration(160).start(); true }
            else -> false
        }
    }
}

/** A dictated reply: [text] is what was heard so far; once [sendAtMs] is set it waits there for Cancel. */
class ReplyState(val to: String, val text: String, val sendAtMs: Long = 0L, val waitMs: Long = 0L)

/** New message in the drive card's place: ten seconds, swipes away, replies by voice or typing, and shows the reply being sent. */
@SuppressLint("ViewConstructor")
class MessageHeadsUpView(
    private val kit: CarKit,
    private val isAr: Boolean,
    private val onVoiceReply: (CarNotification) -> Unit,
    private val onTypeReply: (CarNotification) -> Unit,
    private val onOpen: () -> Unit,
    private val onCancelReply: () -> Unit,
) : LinearLayout(kit.context) {
    private val icon = ImageView(context)
    private val sender = kit.text("", 20f, Color.WHITE, bold = true, lines = 2)
    private val body = kit.text("", 18f, Color.parseColor(Tokens.TEXT), lines = 4)
    private val left = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(50, 255, 255, 255))
    }
    private val actions = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val closeButton = kit.iconButton(R.drawable.ic_pd_close, 44f) { close() }.apply { contentDescription = if (isAr) "إغلاق" else "Close" }
    /** True = the wide bar at the bottom of other screens (owner 1.25.2), false = the card over the drive card. */
    var wide = false
        private set
    private var shownKey: String? = null
    private var renderedKey: String? = null
    private var hideAt = 0L
    private var pausedAt = 0L
    private var leaving = false

    init {
        orientation = VERTICAL
        visibility = View.GONE
        background = kit.floatingGlass(this, 24f)
        sender.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        body.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        arrange()
        swipeToDismiss(onTap = { if (renderedKey?.startsWith(REPLY) != true) { NotificationBridge.clearHeadsUp(); onOpen() } }) { visibility = View.GONE; close() } // thrown away: no slide back
    }

    fun setWide(on: Boolean) {
        if (on == wide) return
        wide = on
        arrange()
    }

    /**
     * Owner 2026-12-09 (items 32, 35): on other screens a message is a small island at the top, over the page (nothing
     * moves): picture, name (18 sp, the car font's semibold) over one line of text (16 sp), close; tap opens it. A reply
     * in progress keeps the bottom bar (its countdown and Cancel).
     */
    var island = false
        set(value) { if (field != value) { field = value; arrange() } }

    /** 44 dp with one line, 72 dp with the text under the name. */
    val islandHeightDp: Float get() = if (body.text.isNullOrBlank()) 44f else 72f

    /** Card: name row, text, time left, buttons. Bar: one row (picture, name over two lines of text, buttons, close), time left under it. */
    private fun arrange() {
        listOf(icon, sender, body, left, actions, closeButton).forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        removeAllViews()
        if (island) {
            setPadding(kit.dp(12f), kit.dp(6f), kit.dp(6f), kit.dp(6f))
            background = kit.rounded(Color.argb(235, 28, 28, 30), 22f) // 92 % surface
            sender.textSize = 18f
            body.textSize = 16f
            sender.maxLines = 1
            body.maxLines = 1
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(icon, LayoutParams(kit.dp(30f), kit.dp(30f)).apply { marginEnd = kit.dp(10f) })
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(sender, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    addView(body.apply { setPadding(0, 0, 0, 0) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(closeButton, LayoutParams(kit.dp(48f), kit.dp(48f)))
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            return
        }
        background = kit.floatingGlass(this, 24f)
        if (!wide) {
            setPadding(kit.dp(14f), kit.dp(12f), kit.dp(14f), kit.dp(12f))
            // Phase 7: the card has the whole car panel now; the text is big enough to read at a glance.
            sender.textSize = 22f
            body.textSize = 22f
            sender.maxLines = 2
            body.maxLines = 7
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(icon, LayoutParams(kit.dp(40f), kit.dp(40f)).apply { marginEnd = kit.dp(10f) })
                addView(sender, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(8f) })
                addView(closeButton)
            })
            addView(body.apply { setPadding(0, kit.dp(6f), 0, 0) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(left, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(4f)).apply { topMargin = kit.dp(6f); bottomMargin = kit.dp(8f) })
            addView(actions, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(64f)))
        } else {
            setPadding(kit.dp(14f), kit.dp(8f), kit.dp(10f), kit.dp(6f))
            sender.textSize = 20f
            body.textSize = 18f
            sender.maxLines = 1
            body.maxLines = 2
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(icon, LayoutParams(kit.dp(40f), kit.dp(40f)).apply { marginEnd = kit.dp(12f) })
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(sender, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    addView(body.apply { setPadding(0, kit.dp(2f), 0, 0) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(10f) })
                addView(actions, LayoutParams(kit.dp(216f), kit.dp(60f)))
                addView(closeButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(6f) })
            }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(left, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(3f)).apply { topMargin = kit.dp(4f) })
        }
    }

    private fun close() {
        if (renderedKey?.startsWith(REPLY) == true) onCancelReply()
        NotificationBridge.clearHeadsUp()
    }

    /** [reply] keeps the card up: the driver is dictating, or the reply is about to go. */
    fun bind(n: CarNotification?, reply: ReplyState?) {
        val now = System.currentTimeMillis()
        val key = n?.let { it.key + it.timestampMs }
        if (pausedAt > 0) hideAt += now - pausedAt
        pausedAt = 0L
        if (n != null && key != shownKey) {
            shownKey = key
            hideAt = now + SHOW_MS
            dev.drivebridge.app.safety.AlertBell.ring()
        }
        if (reply != null) {
            hideAt = 0L // the message has been dealt with
            val k = REPLY + reply.to + (reply.sendAtMs > 0)
            if (renderedKey != k) renderReply(reply, k)
            body.text = reply.text
            left.progress = if (reply.waitMs > 0) ((reply.sendAtMs - now) * 1000 / reply.waitMs).toInt().coerceIn(0, 1000) else 1000
            show()
            return
        }
        if (n != null && now >= hideAt) NotificationBridge.clearHeadsUp()
        if (n == null || now >= hideAt) {
            leave()
            return
        }
        if (renderedKey != key) renderMessage(n, key)
        left.progress = ((hideAt - now) * 1000 / SHOW_MS).toInt()
        show()
    }

    /** [keepTime]: covered for a moment; the message still gets its full ten seconds. */
    fun hide(keepTime: Boolean = false) {
        val now = System.currentTimeMillis()
        if (keepTime && visibility == View.VISIBLE) pausedAt = now
        if (!keepTime) pausedAt = 0L
        if (leaving) { animate().cancel(); leaving = false; translationX = 0f; alpha = 1f }
        visibility = View.GONE
        renderedKey = null
    }

    private fun show() {
        if (leaving) { animate().cancel(); leaving = false; translationX = 0f; alpha = 1f }
        if (visibility == View.VISIBLE) return
        visibility = View.VISIBLE
        translationX = 0f
        if (wide || !Motion.enabled) return // the bar slides in with the screen (InfotainmentDashboardView.showBar)
        // Phase 7: slides in from the left, over the car panel (which is on the driver's side, the left).
        translationX = -slide()
        alpha = 0f
        animate().translationX(0f).alpha(1f).setDuration(Motion.ARRIVE_MS).setInterpolator(Motion.easeOut).start()
    }

    /** Time is up or the message was cleared: slides back out to the left, then is gone. */
    private fun leave() {
        renderedKey = null
        if (visibility != View.VISIBLE || leaving) return
        if (wide || !Motion.enabled) { visibility = View.GONE; return }
        leaving = true
        animate().translationX(-slide()).alpha(0f).setDuration(Motion.LEAVE_MS).setInterpolator(Motion.easeIn).withEndAction {
            if (leaving) { leaving = false; visibility = View.GONE; translationX = 0f; alpha = 1f }
        }.start()
    }

    private fun slide() = maxOf(width, layoutParams?.width ?: 0, kit.dp(300f)).toFloat()

    private fun renderReply(r: ReplyState, key: String) {
        renderedKey = key
        icon.setImageResource(R.drawable.ic_pd_mic)
        icon.setColorFilter(kit.accent)
        val sending = r.sendAtMs > 0
        sender.text = when {
            sending -> if (isAr) "سيُرسل إلى ${r.to}" else "Sending to ${r.to}"
            else -> if (isAr) "تحدّث للرد على ${r.to}" else "Speak to reply to ${r.to}"
        }
        actions.removeAllViews()
        actions.addView(kit.pill(if (isAr) "إلغاء" else "Cancel", filled = true, heightDp = 64f) { onCancelReply() }.apply { textSize = 20f }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    private fun renderMessage(n: CarNotification, key: String?) {
        renderedKey = key
        if (n.appIcon != null) { icon.clearColorFilter(); icon.setImageBitmap(n.appIcon) } else {
            icon.setImageResource(R.drawable.ic_pd_message)
            icon.setColorFilter(Color.WHITE)
        }
        sender.text = n.sender
        body.text = n.message
        actions.removeAllViews()
        fun add(res: Int, label: String, tint: Int, fill: Int, onClick: () -> Unit) =
            actions.addView(kit.iconButton(res, 64f, tint, fill, onClick).apply { contentDescription = label }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                if (actions.childCount > 0) marginStart = kit.dp(8f)
            })
        if (n.canDirectReply) {
            add(R.drawable.ic_pd_mic, if (isAr) "رد صوتي" else "Voice reply", kit.onAccent, kit.accent) { onVoiceReply(n) }
            add(R.drawable.ic_pd_message, if (isAr) "رد بالكتابة" else "Type a reply", Color.WHITE, Color.argb(50, 255, 255, 255)) {
                NotificationBridge.clearHeadsUp()
                onTypeReply(n)
            }
        }
        add(R.drawable.ic_pd_speaker, if (isAr) "قراءة صوتية" else "Read aloud", Color.WHITE, Color.argb(50, 255, 255, 255)) {
            hideAt = System.currentTimeMillis() + SHOW_MS
            dev.drivebridge.app.notifications.MessageAudio.play(context, n)
        }
    }

    private companion object {
        const val SHOW_MS = 10_000L
        const val REPLY = "reply:"
    }
}

/** Phone call in the drive card's place: stays until answered or declined, with big buttons. */
@SuppressLint("ViewConstructor")
class CallCardView(private val kit: CarKit, private val isAr: Boolean, private val onBanner: (String) -> Unit) : LinearLayout(kit.context) {
    private val icon = ImageView(context)
    private val title = kit.text("", 24f, Color.WHITE, bold = true, lines = 2).apply { gravity = Gravity.CENTER }
    private val sub = kit.text("", 17f, Color.parseColor(Tokens.TEXT), lines = 2).apply { gravity = Gravity.CENTER }
    private val actions = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
    /** Answered call: volume and mic, a row above the End button. */
    private val extras = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
    private val names = LinearLayout(context).apply { orientation = VERTICAL }
    /** Keypad for menus during a call ("press 1"), pressed on the phone's call screen by the optional Accessibility switch. */
    private val pad = LinearLayout(context).apply { orientation = VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR; visibility = View.GONE }
    private val typed = kit.text("", 20f, Color.WHITE, bold = true).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.CENTER_VERTICAL }
    private var padOpen = false
    private var padFor: String? = null
    private var shown: CarCall? = null
    private var lit = false
    /** True = the wide bar at the bottom of other screens (owner 1.25.2). */
    var wide = false
        private set

    private fun t(ar: String, en: String) = if (isAr) ar else en

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        isClickable = true // touches on the card never reach what is under it
        background = kit.floatingGlass(this, 24f)
        sub.textDirection = if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        arrange()
    }

    fun setWide(on: Boolean) {
        if (on == wide) return
        wide = on
        shown = null // buttons are rebuilt in the new shape
        arrange()
    }

    /** Card: picture, name, number, buttons under each other. Bar: one row, name and number at the start, buttons at the end. */
    private fun arrange() {
        listOf(icon, title, sub, extras, actions, pad).forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        names.removeAllViews()
        removeAllViews()
        if (!wide) {
            orientation = VERTICAL
            setPadding(kit.dp(14f), kit.dp(10f), kit.dp(14f), kit.dp(10f))
            title.gravity = Gravity.CENTER
            sub.gravity = Gravity.CENTER
            title.maxLines = 2
            addView(icon, LayoutParams(kit.dp(36f), kit.dp(36f)))
            addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(sub, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(extras, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8f) })
            addView(actions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8f) })
            addView(pad, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(6f) })
        } else {
            orientation = HORIZONTAL
            setPadding(kit.dp(14f), kit.dp(8f), kit.dp(10f), kit.dp(8f))
            title.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            sub.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            title.maxLines = 1
            addView(icon, LayoutParams(kit.dp(40f), kit.dp(40f)).apply { marginEnd = kit.dp(12f) })
            names.addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            names.addView(sub, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(names, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(8f) })
            addView(extras, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(actions, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(pad, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        buildPad()
    }

    /** Card: the typed digits and close above two rows of six keys. Bar: one row of twelve keys and close. Never mirrored. */
    private fun buildPad() {
        (typed.parent as? android.view.ViewGroup)?.removeView(typed)
        pad.removeAllViews()
        val keys = "123456789*0#"
        fun key(d: Char) = kit.text(d.toString(), 22f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = kit.rounded(Color.parseColor("#5E5E63"), 14f)
            contentDescription = if (d == '*') t("نجمة", "Star") else if (d == '#') t("مربع", "Pound") else d.toString()
            setOnClickListener { press(d) }
        }
        val close = kit.iconButton(R.drawable.ic_pd_close, 46f, Color.WHITE, Color.argb(60, 255, 255, 255)) { showPad(false) }
            .apply { contentDescription = t("إغلاق لوحة الأرقام", "Close keypad") }
        if (wide) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            keys.forEach { row.addView(key(it), LayoutParams(0, kit.dp(54f), 1f).apply { setMargins(kit.dp(2f), 0, kit.dp(2f), 0) }) }
            row.addView(close, LayoutParams(kit.dp(46f), kit.dp(46f)).apply { marginStart = kit.dp(6f) })
            pad.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return
        }
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(typed, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = kit.dp(6f) })
        head.addView(close, LayoutParams(kit.dp(46f), kit.dp(46f)))
        pad.addView(head, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = kit.dp(4f) })
        keys.chunked(6).forEach { line ->
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            line.forEach { row.addView(key(it), LayoutParams(0, kit.dp(50f), 1f).apply { setMargins(kit.dp(3f), kit.dp(3f), kit.dp(3f), kit.dp(3f)) }) }
            pad.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun press(d: Char) {
        val call = shown ?: return
        if (!CallControl.pressDigit(context, call, d))
            return onBanner(t("لوحة الأرقام تحتاج «أزرار المكالمة» من إعدادات Dashvia على الهاتف ← المكالمات", "The keypad needs \u201cCall buttons\u201d in Dashvia's phone Settings \u2192 Calls"))
        typed.text = (typed.text.toString() + d).takeLast(16)
    }

    /** Pad open: the card's buttons (and in the bar the name) step aside; closing brings them back. */
    private fun showPad(open: Boolean) {
        padOpen = open
        pad.visibility = if (open) View.VISIBLE else View.GONE
        extras.visibility = if (open || shown?.ringing != false) View.GONE else View.VISIBLE
        actions.visibility = if (open) View.GONE else View.VISIBLE
        sub.visibility = if (open && !wide) View.GONE else View.VISIBLE
        names.visibility = if (open && wide) View.GONE else View.VISIBLE
        if (open && !wide) icon.visibility = View.GONE
    }

    fun bind(call: CarCall?) {
        if (call == null) {
            shown = null
            padFor = null
            typed.text = ""
            showPad(false)
            visibility = View.GONE
            return
        }
        if (padFor != call.key || call.ringing) { padFor = call.key; typed.text = ""; if (padOpen) showPad(false) }
        visibility = View.VISIBLE
        sub.text = listOf(
            call.number,
            if (call.ringing) t("مكالمة واردة", "Incoming call") else clock(System.currentTimeMillis() - call.sinceMs),
        ).filter { it.isNotBlank() }.joinToString("  ·  ") { "⁨$it⁩" }
        // Item 21: the speaker button follows the phone's real state, also when the speaker changed on the phone or by itself.
        if (!call.ringing && !CallControl.speakerBusy() && CallControl.speakerShown(context) != lit) shown = null
        if (shown?.key == call.key && shown?.ringing == call.ringing && shown?.name == call.name) return
        shown = call
        lit = CallControl.speakerShown(context)
        title.text = call.name
        if (call.icon != null) { icon.clearColorFilter(); icon.setImageBitmap(call.icon) } else {
            icon.setImageResource(R.drawable.ic_pd_phone)
            icon.setColorFilter(Color.parseColor(Tokens.OK))
        }
        actions.removeAllViews()
        extras.removeAllViews()
        extras.visibility = if (call.ringing) View.GONE else View.VISIBLE
        icon.visibility = if (call.ringing || wide) View.VISIBLE else View.GONE // room for the second row
        if (call.ringing) {
            button(R.drawable.ic_pd_phone, t("رد", "Answer"), "#16803C", 0f) { report(CallControl.answer(context, call)) }
            button(R.drawable.ic_pd_phone, t("رفض", "Decline"), "#D92D20", 135f) { report(CallControl.hangUp(context, call)) }
        } else {
            small(R.drawable.ic_pd_vol_down, t("خفض صوت المكالمة", "Call volume down")) { onBanner(t("صوت المكالمة ", "Call volume ") + CallControl.volume(context, false)) }
            small(R.drawable.ic_pd_vol_up, t("رفع صوت المكالمة", "Call volume up")) { onBanner(t("صوت المكالمة ", "Call volume ") + CallControl.volume(context, true)) }
            val loud = CallControl.speakerShown(context)
            small(R.drawable.ic_pd_loudspeaker, if (loud) t("سبيكر الهاتف (اضغط للسماعة)", "Phone speaker (tap for earpiece)") else t("سماعة الهاتف (اضغط للسبيكر)", "Earpiece (tap for speaker)"), if (loud) kit.accent else null) {
                if (CallControl.speakerBusy()) return@small // the last tap is still being carried out
                val want = !CallControl.speakerShown(context)
                val ok = CallControl.setSpeaker(context, call, want)
                (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Call", "speaker ${if (want) "on" else "off"}: ok=$ok, now ${CallControl.speakerOn(context)}")
                if (!ok) onBanner(t("فُتحت شاشة المكالمة على الهاتف: اضغط مكبر الصوت هناك", "The call screen is open on the phone: press Speaker there"))
                shown = null // rebuilt on the next bind: lit at once with the choice...
                postDelayed({ shown = null }, 4_200) // ...then with the phone's real state
            }
            val car = CallControl.carSpeakerOn()
            small(R.drawable.ic_pd_car, if (car) t("سماعات السيارة: تعمل", "Car speakers: on") else t("سماعات السيارة", "Car speakers"), if (car) kit.accent else null) {
                if (!CallControl.setCarSpeaker(!car)) onBanner(t("سماعات السيارة تحتاج Shizuku يعمل", "Car speakers need Shizuku running"))
                shown = null
            }
            small(R.drawable.ic_pd_dialpad, t("لوحة الأرقام", "Keypad")) { showPad(true) }
            button(R.drawable.ic_pd_phone, t("إنهاء", "End"), "#D92D20", 135f) { report(CallControl.hangUp(context, call)) }
        }
        showPad(padOpen && !call.ringing)
    }

    /** [lit] = fill for a switch that is on (accent); grey otherwise. */
    private fun small(res: Int, label: String, lit: Int? = null, onClick: () -> Unit) {
        extras.addView(kit.iconButton(res, 54f, if (lit != null) kit.onAccent else Color.WHITE, lit ?: Color.parseColor("#5E5E63"), onClick).apply {
            contentDescription = label
            if (!wide) setPadding(kit.dp(2f), paddingTop, kit.dp(2f), paddingBottom) // five share the card's width: keep the icon its size
        },
            if (wide) LayoutParams(kit.dp(54f), kit.dp(54f)).apply { setMargins(kit.dp(3f), 0, kit.dp(3f), 0) }
            else LayoutParams(0, kit.dp(54f), 1f).apply { setMargins(kit.dp(4f), 0, kit.dp(4f), 0) })
    }

    private fun report(ok: Boolean) {
        if (!ok) onBanner(t("تعذر تنفيذ الأمر. اسمح للتطبيق بالتحكم في المكالمات من إعدادات الهاتف.", "Couldn't do that. Allow the app to manage calls in phone settings."))
    }

    private fun clock(ms: Long): String = callClock(ms)

    private fun button(res: Int, label: String, color: String, rotationDeg: Float, onClick: () -> Unit) {
        // Picture and word in one wide pill: the whole pill is the target.
        actions.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            contentDescription = label
            background = kit.rounded(Color.parseColor(color), 32f)
            addView(ImageView(context).apply {
                setImageResource(res)
                setColorFilter(Color.WHITE)
                rotation = rotationDeg
            }, LayoutParams(kit.dp(30f), kit.dp(30f)).apply { marginEnd = kit.dp(8f) })
            addView(kit.text(label, 19f, Color.WHITE, bold = true))
            setOnClickListener { onClick() }
        }, if (wide) LayoutParams(kit.dp(132f), kit.dp(60f)).apply { setMargins(kit.dp(4f), 0, kit.dp(4f), 0) }
        else LayoutParams(0, kit.dp(64f), 1f).apply { setMargins(kit.dp(4f), 0, kit.dp(4f), 0) })
    }
}
