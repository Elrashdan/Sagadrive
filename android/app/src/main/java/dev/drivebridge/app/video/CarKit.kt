package dev.drivebridge.app.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import dev.drivebridge.app.dashboard.AccentPreset
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.dashboard.Tokens
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.sin

/**
 * Shared building blocks for the car screens (Settings, Media, Browser, Notifications, overlays),
 * so every panel uses the same glass, type sizes, radii and accent.
 */
class CarKit(
    val context: Context,
    private val scaleProvider: () -> CarScreenGeometry.DashboardUiScale,
    val glass: GlassSource?,
    private val rootProvider: () -> View?,
) {
    fun dp(v: Float): Int = scaleProvider().rawDp(v)
    fun dpF(v: Float): Float = v * scaleProvider().dpScale

    val accent: Int get() = DashboardPrefs.current.accent.color
    val accentHex: String get() = DashboardPrefs.current.accent.hex
    val onAccent: Int get() = if (DashboardPrefs.current.accent == AccentPreset.CRIMSON) Color.WHITE else Color.parseColor("#0B0C0E")

    /** The live map blurred (set by the dashboard) and the card that holds it; null when the map is the raster fallback. */
    var mapGlass: GlassSource? = null
    var mapRoot: () -> View? = { null }

    /** Glass for cards on the map: the map itself shows through blurred, like the rest of the dashboard shows the wallpaper. */
    /** Dark enough that white text and icons read over the light day map too (owner photo 2026-12-03). */
    fun mapGlassBg(host: View, radiusDp: Float, tint: Int = Color.argb(178, 14, 16, 22), rim: Boolean = true): android.graphics.drawable.Drawable =
        if (teslaFlat()) flatPanel(radiusDp, Color.argb(238, 22, 23, 26)) else mapGlass?.let { GlassDrawable(host, it, mapRoot, dpF(radiusDp), tintProvider = { tint }, rim = rim) } ?: glassBg(host, radiusDp, strong = true)

    /** Glass over the wallpaper (dashboard), or dark translucent glass when there is none (over Android Auto). */
    /** [soft]: the dashboard's big cards (1.27.0, CarPlay-like): lighter, so the wallpaper's colour shows, and no rim. */
    fun glassBg(host: View, radiusDp: Float, strong: Boolean = false, soft: Boolean = false): android.graphics.drawable.Drawable {
        if (teslaFlat()) return flatPanel(radiusDp, when {
            soft -> Color.parseColor("#121316")
            strong -> Color.parseColor("#1D1F23")
            else -> Color.parseColor("#17181B")
        })
        val src = glass
        return if (src != null) {
            GlassDrawable(host, src, rootProvider, dpF(radiusDp), tintProvider = {
                val base = DashboardPrefs.current.glassTintAlpha
                // Soft (owner's 1.27.0 drawing): a lighter, slightly blue tint so the waves show through. 1.28.0 (owner:
                // "still not clear"): a bit more tint and the rim + top highlight back, so each card has a clear edge.
                if (soft) Color.argb((base * 0.62f).toInt().coerceIn(60, 160), 20, 26, 62)
                else Color.argb((base + if (strong) 40 else 0).coerceAtMost(240), 16, 18, 24)
            }, rim = true)
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(235, 34, 37, 44), Color.argb(235, 18, 20, 24)),
            ).apply {
                cornerRadius = dpF(radiusDp)
                setStroke(1, Color.argb(70, 255, 255, 255))
            }
        }
    }

    /**
     * Every search bar (map, apps, stations, contacts) looks the same (owner 1.27.0): the soft glass of the cards
     * with a faint white veil so it stands out inside a card too. Over the map it is the map's glass, a little bluer.
     */
    fun searchBg(host: View, radiusDp: Float, overMap: Boolean = false): android.graphics.drawable.Drawable {
        val base = if (overMap) mapGlassBg(host, radiusDp, tint = Color.argb(150, 22, 28, 60), rim = false) else glassBg(host, radiusDp, soft = true)
        return android.graphics.drawable.LayerDrawable(arrayOf(base, rounded(Color.argb(30, 255, 255, 255), radiusDp)))
    }

    /**
     * A search field with a mic at its end (owner 1.27.0: no search bar had one). The mic sits inside the pill,
     * [micDp] round, in the accent colour like the map's.
     */
    fun withMic(field: android.widget.EditText, label: String, micDp: Float = 34f, onMic: () -> Unit): android.widget.FrameLayout =
        android.widget.FrameLayout(context).apply {
            if (field.layoutDirection != View.LAYOUT_DIRECTION_INHERIT) layoutDirection = field.layoutDirection // the browser's LTR address box
            addView(field, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
            field.setPaddingRelative(field.paddingStart, field.paddingTop, dp(micDp + 12f), field.paddingBottom)
            addView(ImageView(context).apply {
                setImageResource(dev.drivebridge.app.R.drawable.ic_pd_mic)
                setColorFilter(Color.WHITE)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                background = rounded(accent, micDp / 2f)
                val p = dp(micDp * 0.22f)
                setPadding(p, p, p, p)
                contentDescription = label
                setOnClickListener { onMic() }
            }, android.widget.FrameLayout.LayoutParams(dp(micDp), dp(micDp), Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(5f) })
        }

    /**
     * Tesla-like style (owner 2026-12-07: "make it the same on every screen, not the iPhone look"): no glass, no rim,
     * no highlight; flat dark panels with a hairline edge, on the plain dark screen. Only on the dashboard (it has the
     * wallpaper glass); the bubbles over Android Auto keep their own look.
     */
    fun teslaFlat(): Boolean = glass != null && DashboardPrefs.current.dashStyle == 1

    fun flatPanel(radiusDp: Float, fill: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dpF(radiusDp)
        setColor(fill)
        setStroke(dp(1f).coerceAtLeast(1), Color.argb(22, 255, 255, 255))
    }

    fun rounded(color: Int, radiusDp: Float, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dpF(radiusDp)
        setColor(color)
        if (stroke != null) setStroke(dp(1f).coerceAtLeast(1), stroke)
    }

    fun text(value: CharSequence = "", sp: Float = 18f, color: Int = Color.parseColor(Tokens.TEXT), bold: Boolean = false, lines: Int = 1): TextView =
        CarText(context).apply {
                typeface = CarType.regular(context)
            text = value
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            typeface = if (bold) CarType.bold(context) else CarType.regular(context)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
        }

    /** A number that must never end in "…" (owner, phase 5: the speed showed "1…" at 100+): it shrinks to its box instead. */
    fun fitNumber(tv: TextView): TextView = tv.apply {
        ellipsize = null
        (this as? CarText)?.fitFrom = textSize
    }

    fun secondary(value: CharSequence, sp: Float = 16f, lines: Int = 2) = text(value, sp, Color.parseColor(Tokens.TEXT_2), lines = lines)

    /** Pill button. [filled] = accent fill (primary action), otherwise glass-grey. */
    fun pill(label: String, filled: Boolean = false, heightDp: Float = 48f, onClick: () -> Unit): TextView =
        text(label, 17f, if (filled) onAccent else Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18f), 0, dp(18f), 0)
            background = if (filled) rounded(accent, heightDp / 2f) else rounded(Color.argb(46, 255, 255, 255), heightDp / 2f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(heightDp))
            setOnClickListener { onClick() }
        }

    fun iconButton(res: Int, sizeDp: Float, tint: Int = Color.WHITE, fill: Int? = null, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(res)
            setColorFilter(tint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = if (fill != null) rounded(fill, sizeDp / 2f) else rounded(Color.argb(40, 255, 255, 255), sizeDp / 2f)
            val pad = dp(sizeDp * 0.25f)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            setOnClickListener { onClick() }
        }

    /** Row: title + optional subtitle on the start side, a switch drawn on the end side. */
    fun toggleRow(title: String, subtitle: String?, checked: () -> Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
        val sw = SwitchView(context, this)
        val row = settingRow(title, subtitle, sw)
        sw.checked = checked()
        row.setOnClickListener {
            val v = !sw.checked
            sw.checked = v
            onToggle(v)
        }
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Switch"
                info.isCheckable = true
                info.isChecked = sw.checked
            }
        }
        return row
    }

    fun settingRow(title: String, subtitle: String?, trailing: View?): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60f)
        setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title, 19f, bold = true, lines = 2))
        if (!subtitle.isNullOrBlank()) col.addView(secondary(subtitle, 16f, 4))
        addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) addView(trailing)
    }

    /** Grouped glass card holding rows, separated by hairlines (iOS-settings style). */
    fun group(vararg rows: View): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = glassBg(this, 22f, soft = true)
        rows.forEachIndexed { i, r ->
            if (i > 0) addView(View(context).apply { setBackgroundColor(Color.argb(30, 255, 255, 255)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(16f) })
            addView(r)
        }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(14f)
        }
    }

    fun sectionLabel(label: String): TextView = secondary(label, 16f, 1).apply {
        setPadding(dp(8f), dp(2f), dp(8f), dp(6f))
    }

    /** Segmented control: equal-width options, the selected one filled with the accent. */
    fun segmented(options: List<String>, selected: () -> Int, onSelect: (Int) -> Unit): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(Color.argb(40, 255, 255, 255), 20f)
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        }
        options.forEachIndexed { i, label ->
            bar.addView(text(label, 17f, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12f), 0, dp(12f), 0)
                setOnClickListener { onSelect(i); renderSegmented(bar, selected()) }
            }, LinearLayout.LayoutParams(0, dp(48f), 1f))
        }
        renderSegmented(bar, selected())
        return bar
    }

    fun renderSegmented(bar: LinearLayout, selected: Int) {
        for (i in 0 until bar.childCount) {
            val tv = bar.getChildAt(i) as TextView
            tv.background = if (i == selected) rounded(accent, 17f) else null
            tv.setTextColor(if (i == selected) onAccent else Color.WHITE)
        }
    }

    fun slider(value: Float, onChange: (Float) -> Unit): SeekBar = SeekBar(context).apply {
        max = 100
        progress = (value * 100).toInt()
        progressTintList = ColorStateList.valueOf(accent)
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = ColorStateList.valueOf(Color.argb(70, 255, 255, 255))
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p / 100f) }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }
}

/** iOS-style switch drawn in code (track + knob), coloured with the accent when on. */
class SwitchView(context: Context, private val kit: CarKit) : View(context) {
    var checked = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        layoutParams = LinearLayout.LayoutParams(kit.dp(52f), kit.dp(32f))
        isClickable = false
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val w = width.toFloat()
        p.color = if (checked) kit.accent else Color.argb(80, 255, 255, 255)
        canvas.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, p)
        p.color = Color.WHITE
        val r = h / 2 - kit.dpF(3f)
        canvas.drawCircle(if (checked) w - h / 2 else h / 2, h / 2, r, p)
    }
}

/** Animated equaliser bars (decorative: moves while audio is playing, rests when paused). */
class EqualizerBarsView(context: Context, private val bars: Int = 4) : View(context) {
    var playing = false
        set(v) { field = v; invalidate() }
    var color: Int = Color.WHITE
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val start = System.currentTimeMillis()

    override fun onDraw(canvas: Canvas) {
        p.color = color
        val gap = width / (bars * 3f)
        val bw = (width - gap * (bars - 1)) / bars
        val t = (System.currentTimeMillis() - start) / 1000.0
        for (i in 0 until bars) {
            val level = if (playing) (0.35 + 0.65 * (0.5 + 0.5 * sin(t * (5.0 + i * 1.7) + i * 1.3))).toFloat() else 0.22f
            val bh = height * level
            val x = i * (bw + gap)
            canvas.drawRoundRect(RectF(x, height - bh, x + bw, height.toFloat()), bw / 2, bw / 2, p)
        }
        if (playing) postInvalidateDelayed(70L)
    }
}

/** Small async loader for station logos / favicons, cached in memory. */
object LogoLoader {
    private val cache = LruCache<String, Bitmap>(64)
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun load(url: String, into: ImageView) {
        into.tag = url
        if (url.isBlank()) { into.setImageDrawable(null); return }
        cache.get(url)?.let { into.setImageBitmap(it); return }
        into.setImageDrawable(null)
        pool.execute {
            val bmp = runCatching {
                val c = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000; readTimeout = 7_000
                    setRequestProperty("User-Agent", "Dashvia/${dev.drivebridge.app.BuildConfig.VERSION_NAME}")
                }
                c.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (bmp != null) {
                cache.put(url, bmp)
                main.post { if (into.tag == url) into.setImageBitmap(bmp) }
            }
        }
    }
}

/**
 * A line of text that keeps to the screen's side (owner 2026-12-07: "names show up in random places"). A plain
 * TextView with START gravity lines a Latin name ("YT Music", "Total") up on the left even on the Arabic screen, apart
 * from its Arabic neighbours. Here START means the screen's start whatever the text's own language; centred (or
 * otherwise placed) text keeps its gravity.
 */
class CarText(context: Context) : TextView(context) {
    /** Set by [CarKit.fitNumber]: the largest text size (px); the text shrinks below it to fit the width it is given. */
    var fitFrom = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK
        val want = if (h == Gravity.START) View.TEXT_ALIGNMENT_VIEW_START else View.TEXT_ALIGNMENT_GRAVITY
        if (textAlignment != want) textAlignment = want
        if (fitFrom > 0f) {
            val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
            val probe = android.graphics.Paint(paint).apply { textSize = fitFrom }
            val need = probe.measureText(text.toString())
            val size = if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && room > 0 && need > room) fitFrom * room / need * 0.97f else fitFrom
            if (kotlin.math.abs(textSize - size) > 0.5f) setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
