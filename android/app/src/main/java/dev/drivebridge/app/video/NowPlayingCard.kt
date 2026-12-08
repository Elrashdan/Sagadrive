package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.Tokens

/**
 * Compact media widget: art and text on one row, a thin progress line, and one row of five tall targets
 * (volume down, previous, play, next, volume up; holding a volume key repeats). A sideways swipe on the card
 * switches phone and radio: no button for it (owner's decision), two dots show which one is on. With nothing
 * playing, the row becomes shortcuts to the music apps.
 */
@SuppressLint("ViewConstructor")
class NowPlayingCard(
    private val kit: CarKit,
    private val isAr: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    private val onVolume: (raise: Boolean) -> Unit,
    private val volumeText: () -> String,
    onOpen: () -> Unit,
    onNextSource: () -> Unit,
    private val onSwipe: () -> Unit,
    launchers: List<Launcher>,
    /** One row (picture, title, previous / play / next) for the Nayl home, under the map (phase 8). */
    private val compact: Boolean = false,
) : LinearLayout(kit.context) {

    class Launcher(val icon: Drawable?, val label: String, val onClick: () -> Unit)

    /** [art] or [logoUrl] fills the picture; [progress] null = live or unknown length; [idle] = nothing playing. */
    data class Content(
        val title: String,
        val subtitle: String,
        val source: String,
        val playing: Boolean,
        val art: Bitmap? = null,
        val logoUrl: String = "",
        val radio: Boolean = false,
        val progress: Float? = null,
        val idle: Boolean = false,
    )

    private val glyph = ImageView(context)
    private val art = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val title = kit.text("", 22f, Color.WHITE, bold = true, lines = 1)
    /** Artist · app; also shows the volume level for a moment, and a tap moves to the next playing app. */
    private val detail = kit.text("", 18f, Color.parseColor("#C4CBD6"))
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
        layoutDirection = View.LAYOUT_DIRECTION_LTR // playback progress never mirrors
    }
    private val transport = row()
    private val shortcuts = row()
    private val play: ImageView
    private var shown: Content? = null
    private var volumeShownUntil = 0L
    private val dots = row().apply { gravity = Gravity.CENTER }
    private var downX = 0f
    private var downY = 0f

    private fun row() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR // transport order is the same in every language
    }

    init {
        orientation = if (compact) HORIZONTAL else VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        background = kit.glassBg(this, 28f, soft = true)
        if (compact) setPadding(kit.dp(14f), kit.dp(8f), kit.dp(8f), kit.dp(8f)) else setPadding(kit.dp(5f), kit.dp(10f), kit.dp(5f), kit.dp(6f))

        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(FrameLayout(context).apply {
            background = kit.rounded(Color.argb(46, 255, 255, 255), 16f)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            contentDescription = if (isAr) "فتح الوسائط" else "Open media"
            addView(glyph, FrameLayout.LayoutParams(kit.dp(30f), kit.dp(30f), Gravity.CENTER))
            addView(art, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            setOnClickListener { onOpen() }
        }, LayoutParams(kit.dp(48f), kit.dp(48f)).apply { marginEnd = kit.dp(12f) })
        top.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            listOf(title, detail).forEach {
                it.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = kit.dp(2f) })
            }
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        detail.setOnClickListener { onNextSource() }
        if (compact) addView(top, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        else addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(kit.dp(9f), 0, kit.dp(9f), 0) })

        if (!compact) addView(progress, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(5f)).apply { setMargins(kit.dp(9f), kit.dp(6f), kit.dp(9f), 0) })

        // The whole cell is the target, not only the picture in it.
        fun cell(parent: LinearLayout, v: View, w: Float, label: String, onClick: () -> Unit) =
            parent.addView(FrameLayout(context).apply {
                v.isClickable = false
                addView(v, FrameLayout.LayoutParams(kit.dp(w), kit.dp(w), Gravity.CENTER))
                contentDescription = label
                setOnClickListener { onClick() }
            }, if (compact) LayoutParams(kit.dp(64f), LayoutParams.MATCH_PARENT) else LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        fun picture(res: Int, w: Float, tint: Int = Color.WHITE, fill: Int = Color.TRANSPARENT) = kit.iconButton(res, w, tint, fill) { }.apply { setOnClickListener(null); isClickable = false }
        fun volumeKey(res: Int, label: String, raise: Boolean) = transport.addView(FrameLayout(context).apply {
            addView(ImageView(context).apply { setImageResource(res); setColorFilter(Color.parseColor("#C4CBD6")) }, FrameLayout.LayoutParams(kit.dp(28f), kit.dp(28f), Gravity.CENTER))
            contentDescription = label
            repeatWhileHeld { volume(raise) }
        }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        if (!compact) volumeKey(R.drawable.ic_pd_vol_down, if (isAr) "خفض الصوت" else "Volume down", false) // the Nayl bar has its own
        cell(transport, picture(R.drawable.ic_pd_prev, 48f).bigIcon(), 48f, if (isAr) "السابق" else "Previous", onPrevious)
        play = picture(R.drawable.ic_pd_play, 50f, Color.BLACK, Color.parseColor("#E8ECF2"))
        cell(transport, play, 50f, if (isAr) "تشغيل أو إيقاف" else "Play or pause", onPlayPause)
        cell(transport, picture(R.drawable.ic_pd_next, 48f).bigIcon(), 48f, if (isAr) "التالي" else "Next", onNext)
        if (!compact) volumeKey(R.drawable.ic_pd_vol_up, if (isAr) "رفع الصوت" else "Volume up", true)
        if (compact) {
            addView(transport, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { marginStart = kit.dp(8f) })
            repeat(2) { dots.addView(View(context)) } // bind() colours them; not shown in one row
        } else {
            addView(transport, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(62f)).apply { topMargin = kit.dp(4f) })

            launchers.forEach { l ->
                cell(shortcuts, ImageView(context).apply {
                    setImageDrawable(l.icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, 50f, l.label) { l.onClick() }
            }
            addView(shortcuts, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(62f)).apply { topMargin = kit.dp(4f) })
            repeat(2) { dots.addView(View(context), LayoutParams(kit.dp(8f), kit.dp(8f)).apply { setMargins(kit.dp(4f), 0, kit.dp(4f), 0) }) }
            addView(dots, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(14f)))
        }
    }

    /** A sideways swipe anywhere on the card changes the source; the button under the finger is let go. */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            downX = e.x
            downY = e.y
        }
        val dx = kotlin.math.abs(e.x - downX)
        val swiped = e.actionMasked == android.view.MotionEvent.ACTION_UP && dx > kit.dp(44f) && dx > 2 * kotlin.math.abs(e.y - downY)
        if (swiped) e.action = android.view.MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(e)
        if (swiped) onSwipe()
        return true
    }

    /** A tap acts once, holding repeats. A swipe that starts here changes the source, not the volume. */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.repeatWhileHeld(action: () -> Unit) {
        var held = false
        var startX = 0f
        val again = object : Runnable {
            override fun run() {
                held = true
                action()
                postDelayed(this, 150L)
            }
        }
        setOnClickListener { action() } // for accessibility services
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { held = false; startX = e.rawX; v.alpha = 0.5f; v.postDelayed(again, 450L) }
                android.view.MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(e.rawX - startX) > kit.dp(24f)) { held = true; v.removeCallbacks(again) }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 1f
                    v.removeCallbacks(again)
                    if (e.actionMasked == android.view.MotionEvent.ACTION_UP && !held) action()
                }
            }
            true
        }
    }

    private fun ImageView.bigIcon() = apply { val p = kit.dp(6f); setPadding(p, p, p, p) }

    private fun volume(raise: Boolean) {
        onVolume(raise)
        volumeShownUntil = System.currentTimeMillis() + 1_500L
        detail.text = (if (isAr) "الصوت " else "Volume ") + volumeText()
        detail.setTextColor(kit.accent)
        detail.visibility = View.VISIBLE
    }

    fun bind(c: Content) {
        if (System.currentTimeMillis() >= volumeShownUntil) {
            val line = listOf(c.subtitle, c.source).filter { it.isNotBlank() }.joinToString(" · ")
            if (detail.text.toString() != line) {
                detail.text = line
                detail.setTextColor(if (c.radio) kit.accent else Color.parseColor("#C4CBD6"))
                detail.visibility = if (line.isBlank()) View.GONE else View.VISIBLE
            }
        }
        c.progress?.let { progress.progress = (it * 1000).toInt().coerceIn(0, 1000) }
        val old = shown
        if (old != null && old.copy(progress = c.progress) == c && (old.progress == null) == (c.progress == null)) {
            shown = c
            return
        }
        shown = c
        title.text = c.title
        for (i in 0..1) dots.getChildAt(i).background = kit.rounded(if ((i == 1) == c.radio) kit.accent else Color.argb(90, 255, 255, 255), 4f)
        progress.visibility = if (c.progress == null) View.GONE else View.VISIBLE
        transport.visibility = if (c.idle) View.GONE else View.VISIBLE
        shortcuts.visibility = if (c.idle) View.VISIBLE else View.GONE
        play.setImageResource(if (c.playing) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
        glyph.setImageResource(if (c.radio) R.drawable.ic_pd_radio else R.drawable.ic_pd_music)
        glyph.setColorFilter(if (c.idle) Color.parseColor(Tokens.TEXT_2) else kit.accent)
        if (c.radio) {
            if (art.tag != c.logoUrl) LogoLoader.load(c.logoUrl, art)
        } else if (art.tag !== c.art || c.art == null) {
            art.tag = c.art
            art.setImageBitmap(c.art)
        }
    }
}
