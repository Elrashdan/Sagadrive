package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.notifications.NotificationBridge
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.radio.RadioState
import dev.drivebridge.app.safety.RoadSafetyState
import kotlin.math.sin

/**
 * Radarbot-style camera warning: radar icon, live distance countdown, the road's limit sign and
 * the car's speed (pulsing red when over the limit). Used on the dashboard and over Android Auto.
 */
@SuppressLint("ViewConstructor")
class RadarBannerView(private val kit: CarKit, private val isAr: Boolean) : LinearLayout(kit.context) {
    private val distance = kit.text("", 26f, Color.WHITE, bold = true).apply { textDirection = View.TEXT_DIRECTION_LOCALE }
    private val label = kit.text(if (isAr) "رادار ثابت" else "Speed camera", 13f, Color.parseColor("#FFD7D4"), bold = true)
    private val sign = SpeedLimitBadgeView(context)
    private val speed = kit.text("", 26f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }
    private val start = System.currentTimeMillis()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.argb(240, 120, 14, 18), Color.argb(235, 40, 10, 12)),
        ).apply { cornerRadius = kit.dpF(22f); setStroke(kit.dp(2f), Color.parseColor(Tokens.DANGER)) }
        elevation = kit.dpF(10f)
        setPadding(kit.dp(14f), kit.dp(8f), kit.dp(16f), kit.dp(8f))
        addView(FrameLayout(context).apply {
            background = kit.rounded(Color.parseColor(Tokens.DANGER), 22f)
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_camera); setColorFilter(Color.WHITE) },
                FrameLayout.LayoutParams(kit.dp(24f), kit.dp(24f), Gravity.CENTER))
        }, LayoutParams(kit.dp(44f), kit.dp(44f)).apply { marginEnd = kit.dp(12f) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label)
            addView(distance)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(sign, LayoutParams(kit.dp(48f), kit.dp(48f)).apply { marginEnd = kit.dp(12f) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(speed)
            addView(kit.text(if (isAr) "كم/س" else "km/h", 11f, Color.parseColor("#FFD7D4")).apply { gravity = Gravity.CENTER })
        }, LayoutParams(kit.dp(64f), LayoutParams.WRAP_CONTENT))
    }

    fun bind(s: RoadSafetyState) {
        val r = s.radar
        if (r == null) { visibility = View.GONE; return }
        visibility = View.VISIBLE
        val d = (r.distanceM / 10) * 10
        distance.text = if (isAr) "بعد $d م" else "$d m"
        sign.limitKmh = r.limitKmh ?: s.limitKmh
        val over = (r.limitKmh ?: s.limitKmh)?.let { s.speedKmh > it + 3 } ?: false
        sign.overLimit = over
        speed.text = "${s.speedKmh}"
        if (over) {
            val phase = (0.5 + 0.5 * sin((System.currentTimeMillis() - start) / 160.0)).toFloat()
            speed.setTextColor(Color.rgb(255, (80 + 175 * (1 - phase)).toInt(), (80 + 175 * (1 - phase)).toInt()))
        } else speed.setTextColor(Color.WHITE)
    }
}

/**
 * Dynamic-Island-style radio capsule shown over Android Auto: equaliser + station, previous,
 * play/pause, next, minimise. Drag it by the station name to move it off the turn-by-turn card.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class RadioCapsuleView(private val kit: CarKit, private val isAr: Boolean, private val onMoved: () -> Unit) : LinearLayout(kit.context) {
    private val eq = EqualizerBarsView(context)
    private val title = kit.text("", 14f, Color.WHITE, bold = true)
    private val play: ImageView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = kit.rounded(Color.argb(242, 10, 10, 12), 26f, Color.argb(60, 255, 255, 255))
        elevation = kit.dpF(12f)
        setPadding(kit.dp(14f), kit.dp(4f), kit.dp(6f), kit.dp(4f))
        val handle = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(eq, LayoutParams(kit.dp(22f), kit.dp(18f)).apply { marginEnd = kit.dp(10f) })
            addView(title.apply { gravity = Gravity.LEFT; maxWidth = kit.dp(170f) }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(10f) })
        }
        addView(handle)
        addView(kit.iconButton(R.drawable.ic_pd_prev, 44f) { RadioEngine.previous() })
        play = kit.iconButton(R.drawable.ic_pd_play, 44f, Color.BLACK, Color.WHITE) { RadioEngine.togglePlay() }
        addView(play, LayoutParams(kit.dp(44f), kit.dp(44f)).apply { setMargins(kit.dp(4f), 0, kit.dp(4f), 0) })
        addView(kit.iconButton(R.drawable.ic_pd_next, 44f) { RadioEngine.next() })
        addView(kit.iconButton(R.drawable.ic_pd_close, 36f, Color.parseColor(Tokens.TEXT_2)) { RadioEngine.close() }.apply {
            (layoutParams as LayoutParams).marginStart = kit.dp(4f)
        })

        // Drag by the equaliser/title area.
        var dx = 0f
        var dy = 0f
        handle.setOnTouchListener { _, e ->
            val parentView = parent as? View ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX - translationX; dy = e.rawY - translationY; true }
                MotionEvent.ACTION_MOVE -> {
                    translationX = (e.rawX - dx).coerceIn(0f, (parentView.width - width).toFloat().coerceAtLeast(0f))
                    translationY = (e.rawY - dy).coerceIn(0f, (parentView.height - height).toFloat().coerceAtLeast(0f))
                    onMoved()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val fx = translationX / (parentView.width - width).coerceAtLeast(1)
                    val fy = translationY / (parentView.height - height).coerceAtLeast(1)
                    DashboardPrefs.update { it.copy(capsuleX = fx, capsuleY = fy) }
                    onMoved()
                    true
                }
                else -> false
            }
        }
    }

    fun bind(s: RadioState) {
        title.text = s.station?.name ?: (if (isAr) "الراديو" else "Radio")
        eq.color = kit.accent
        eq.playing = s.isPlaying
        play.setImageResource(if (s.isPlaying) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
    }

    /** Places the capsule at the saved fraction of the free area (top-centre by default). */
    fun place(parentW: Int, parentH: Int, topInset: Int) {
        if (width == 0) return
        val p = DashboardPrefs.current
        translationX = p.capsuleX * (parentW - width).coerceAtLeast(0)
        translationY = (topInset + p.capsuleY * (parentH - height - topInset).coerceAtLeast(0))
    }
}

/**
 * Everything drawn on top of the Android Auto video: radio capsule, radar warning and a short
 * notification pill. Touches are routed here ONLY when they land inside one of these views
 * ([hitTest]); every other touch still goes to Android Auto.
 */
class AaOverlayLayer(context: Context, isAr: Boolean, scale: CarScreenGeometry.DashboardUiScale) : FrameLayout(context) {
    private val kit = CarKit(context, { scale }, null, { this })
    private val main = Handler(Looper.getMainLooper())
    private val capsule = RadioCapsuleView(kit, isAr) { updateRects() }
    private val radar = RadarBannerView(kit, isAr)
    private val toast = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = kit.rounded(Color.argb(238, 22, 24, 28), 24f, Color.argb(70, 255, 255, 255))
        elevation = kit.dpF(10f)
        setPadding(kit.dp(10f), kit.dp(6f), kit.dp(16f), kit.dp(6f))
        visibility = View.GONE
    }
    private val toastIcon = ImageView(context)
    private val toastText = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 14f
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private var toastKey: String? = null
    private var toastUntil = 0L
    private var placedCapsule = false

    @Volatile private var rects: List<Rect> = emptyList()

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        capsule.visibility = View.GONE
        addView(capsule, LayoutParams(LayoutParams.WRAP_CONTENT, kit.dp(52f), Gravity.TOP or Gravity.LEFT))
        addView(radar, LayoutParams(kit.dp(440f), LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = kit.dp(14f)
        })
        toast.addView(toastIcon, LinearLayout.LayoutParams(kit.dp(28f), kit.dp(28f)).apply { marginEnd = kit.dp(10f) })
        toast.addView(toastText, LinearLayout.LayoutParams(kit.dp(380f), LinearLayout.LayoutParams.WRAP_CONTENT))
        toast.setOnClickListener { NotificationBridge.clearHeadsUp(); toast.visibility = View.GONE; updateRects() }
        addView(toast, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = kit.dp(64f)
        })
    }

    private val tick = object : Runnable {
        override fun run() {
            sync()
            main.postDelayed(this, 250L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        main.post(tick)
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(tick)
        rects = emptyList()
        super.onDetachedFromWindow()
    }

    private fun sync() {
        val r = RadioEngine.state.value
        val showCapsule = r.sessionActive
        if (showCapsule != (capsule.visibility == View.VISIBLE)) {
            capsule.visibility = if (showCapsule) View.VISIBLE else View.GONE
            placedCapsule = false
        }
        if (showCapsule) {
            capsule.bind(r)
            if (!placedCapsule && capsule.width > 0) { capsule.place(width, height, kit.dp(8f)); placedCapsule = true }
        }

        radar.bind(dev.drivebridge.app.safety.RoadSafetyEngine.state.value)

        val hu = NotificationBridge.latestHeadsUp.value
        val now = System.currentTimeMillis()
        if (hu != null && hu.key != toastKey) {
            toastKey = hu.key
            toastUntil = now + 5_000L
            toastText.text = "${hu.sender}: ${hu.message}"
            if (hu.appIcon != null) toastIcon.setImageBitmap(hu.appIcon) else toastIcon.setImageResource(R.drawable.ic_pd_message)
        }
        toast.visibility = if (hu != null && now < toastUntil) View.VISIBLE else View.GONE
        updateRects()
    }

    private fun updateRects() {
        val list = ArrayList<Rect>(3)
        listOf<View>(capsule, radar, toast).forEach { v ->
            if (v.visibility == View.VISIBLE && v.width > 0) {
                // Explicit layout + translation (getHitRect may ignore the drag translation).
                val l = (v.left + v.translationX).toInt()
                val t = (v.top + v.translationY).toInt()
                list += Rect(l, t, l + v.width, t + v.height)
            }
        }
        rects = list
    }

    /** True when a car touch at display pixel ([x], [y]) belongs to an overlay, not to Android Auto. */
    fun hitTest(x: Int, y: Int): Boolean = rects.any { it.contains(x, y) }
}
