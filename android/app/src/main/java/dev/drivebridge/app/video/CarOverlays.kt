package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.safety.RoadSafetyState
import kotlin.math.sin

/** A light that runs around a rounded border and breathes about once a second. */
internal class EdgeGlow(private val stroke: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val turn = Matrix()
    private val box = RectF()
    private var shader: SweepGradient? = null
    private var cx = 0f
    private var cy = 0f

    /** [inset] = room for the glow outside the border. */
    fun draw(canvas: Canvas, w: Int, h: Int, inset: Float, radius: Float) {
        if (shader == null || cx != w / 2f || cy != h / 2f) {
            cx = w / 2f
            cy = h / 2f
            val red = Color.parseColor(Tokens.DANGER)
            shader = SweepGradient(cx, cy, intArrayOf(red, Color.parseColor("#FFD60A"), red, Color.argb(70, 255, 69, 58), red), null)
        }
        val t = System.currentTimeMillis() % 4_000L / 1_000f
        turn.setRotate(t * 180f, cx, cy)
        shader?.setLocalMatrix(turn)
        paint.shader = shader
        val breath = 0.6f + 0.4f * (0.5f + 0.5f * sin(t * 2 * Math.PI)).toFloat()
        box.set(inset, inset, w - inset, h - inset)
        for (i in 3 downTo 0) {
            paint.strokeWidth = stroke * (1 + i * 1.6f)
            paint.alpha = ((if (i == 0) 255 else 80 - i * 18) * breath).toInt()
            canvas.drawRoundRect(box, radius, radius, paint)
        }
    }
}

/** Speed camera on the dashboard, in the drive card's place: what it is, how far, its limit and the car's speed. */
@SuppressLint("ViewConstructor")
class RadarCardView(private val kit: CarKit, private val isAr: Boolean) : LinearLayout(kit.context) {
    private val label = kit.text("", 22f, Color.WHITE, bold = true, lines = 2).apply { gravity = Gravity.CENTER }
    private val distance = kit.text("", 46f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        textDirection = if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
    }
    private val sign = SpeedLimitBadgeView(context)
    private val speed = kit.fitNumber(kit.text("", 34f, Color.WHITE, bold = true)).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }
    private val glow = EdgeGlow(kit.dpF(3f))
    private val head = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_camera); setColorFilter(Color.parseColor(Tokens.DANGER)) },
            LayoutParams(kit.dp(30f), kit.dp(30f)).apply { marginEnd = kit.dp(8f) })
    }
    private val unit = kit.text(if (isAr) "كم/س" else "km/h", 15f, Color.parseColor(Tokens.TEXT_2)).apply { gravity = Gravity.CENTER; includeFontPadding = false }
    /** Your speed, with its unit under it. */
    private val speedCol = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER }
    private val now = LinearLayout(context).apply { gravity = Gravity.CENTER }
    /** Home card: kind over distance, both on the start side. */
    private val left = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL or Gravity.START }
    private val divider = View(context).apply { setBackgroundColor(Color.argb(60, 255, 255, 255)) }

    /** True = the wide bar at the bottom of other screens (owner 1.25.2). */
    var wide = false
        private set

    init {
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = kit.floatingGlass(this, 24f)
        head.addView(label)
        listOf(distance, speed).forEach { it.includeFontPadding = false }
        speedCol.addView(speed)
        speedCol.addView(unit)
        arrange()
    }

    fun setWide(on: Boolean) {
        if (on == wide) return
        wide = on
        arrange()
    }

    /**
     * Card over the speed widget (owner 2026-12-07, "not organised"): the camera's sign and, beside it, what it is
     * and how far, all lined up on the start side; a thin line; then your own speed at the end. Bar: one row.
     */
    private fun arrange() {
        listOf(head, distance, now, sign, speedCol, divider, left).forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        left.removeAllViews()
        now.removeAllViews()
        removeAllViews()
        if (!wide) {
            orientation = HORIZONTAL
            setPadding(kit.dp(12f), kit.dp(6f), kit.dp(10f), kit.dp(6f))
            distance.textSize = 30f
            label.textSize = 16f
            label.maxLines = 1
            label.setTextColor(Color.parseColor(Tokens.TEXT_2))
            label.gravity = Gravity.START
            distance.gravity = Gravity.START
            head.getChildAt(0)?.visibility = View.GONE // the glowing red edge already says "camera"
            head.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            speed.textSize = 26f
            addView(sign, LayoutParams(kit.dp(50f), kit.dp(50f)).apply { marginEnd = kit.dp(10f) })
            left.addView(head, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            left.addView(distance, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(2f) })
            addView(left, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(divider, LayoutParams(kit.dp(1f), kit.dp(44f)).apply { marginStart = kit.dp(6f); marginEnd = kit.dp(8f) })
            addView(speedCol, LayoutParams(kit.dp(52f), LayoutParams.WRAP_CONTENT))
        } else {
            orientation = HORIZONTAL
            setPadding(kit.dp(18f), kit.dp(6f), kit.dp(18f), kit.dp(6f))
            distance.textSize = 38f
            label.textSize = 22f
            label.maxLines = 2
            label.setTextColor(Color.WHITE)
            label.gravity = Gravity.CENTER
            distance.gravity = Gravity.CENTER
            head.getChildAt(0)?.visibility = View.VISIBLE
            speed.textSize = 34f
            head.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            now.addView(sign, LayoutParams(kit.dp(66f), kit.dp(66f)).apply { marginEnd = kit.dp(20f) })
            now.addView(speedCol)
            addView(head, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(distance, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(24f) })
            addView(now, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        glow.draw(canvas, width, height, kit.dpF(3f), kit.dpF(22f))
        if (visibility == View.VISIBLE) postInvalidateDelayed(50L)
    }

    /** Null = nothing to warn about. */
    fun bind(s: RoadSafetyState?) {
        val r = s?.radar?.takeIf { s.radarShown }
        if (r == null) {
            visibility = View.GONE
            return
        }
        visibility = View.VISIBLE
        label.text = if (isAr) r.point.kind.ar else r.point.kind.en
        val d = (r.distanceM / 10) * 10
        distance.text = if (isAr) "$d م" else "$d m"
        sign.visibility = if (r.limitKmh == null) View.GONE else View.VISIBLE
        sign.limitKmh = r.limitKmh
        sign.overLimit = r.limitKmh != null && s.speedKmh > r.limitKmh + 3
        speed.text = "${s.speedKmh}"
        speed.setTextColor(if (sign.overLimit) Color.parseColor("#FF6961") else Color.WHITE)
    }
}

/**
 * Everything drawn on top of the Android Auto video: two bubbles at the top right, over the media card's picture,
 * that open downwards (media beside the dashboard button, speed camera under it). Messages, calls and the rest are
 * left to Android Auto itself. Only touches on a bubble are routed here ([hitTest]).
 */
class AaOverlayLayer(context: Context, isAr: Boolean, scale: CarScreenGeometry.DashboardUiScale) : FrameLayout(context) {
    private val kit = CarKit(context, { scale }, null, { this })
    private val main = Handler(Looper.getMainLooper())
    private val app = context.applicationContext as? dev.drivebridge.app.DriveBridgeApp
    private val media: MediaBubbleView = MediaBubbleView(kit, isAr, app?.mediaController) { updateRects() }
    private val radar: RadarBubbleView = RadarBubbleView(kit, isAr) { updateRects() }
    private val call: CallBubbleView = CallBubbleView(kit, isAr) { updateRects() }

    // Fixed column under the dashboard button: speed, the road's limit, then the camera bubble.
    private val speed = kit.fitNumber(kit.text("0", 24f, Color.WHITE, bold = true)).apply {
        gravity = Gravity.CENTER
        textDirection = View.TEXT_DIRECTION_LTR
        background = kit.rounded(Color.BLACK, BubbleView.SIZE_DP / 2, Color.argb(70, 255, 255, 255))
        elevation = kit.dpF(12f)
    }
    private val limitSign = SpeedLimitBadgeView(context)
    /** The sign inside a black bubble like the others: drawn bare it filled the whole circle and looked bigger (owner 2026-12-03). */
    private val limit = FrameLayout(context).apply {
        background = kit.rounded(Color.BLACK, BubbleView.SIZE_DP / 2, Color.argb(70, 255, 255, 255))
        elevation = kit.dpF(12f)
        addView(limitSign, LayoutParams(kit.dp(50f), kit.dp(50f), Gravity.CENTER))
    }
    private val isArabic = isAr
    private val step = radar.size + kit.dp(8f)

    @Volatile private var rects: List<Rect> = emptyList()

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        addView(media, LayoutParams(media.size, media.size, Gravity.TOP or Gravity.LEFT))
        addView(call, LayoutParams(call.size, call.size, Gravity.TOP or Gravity.LEFT)) // the media bubble's spot; media hides during a call
        // Under the dashboard button: the middle top is Android Auto's search and next turn.
        // Camera first: its open card must end above Android Auto's media buttons.
        addView(speed, LayoutParams(radar.size, radar.size, Gravity.TOP or Gravity.RIGHT).apply { setMargins(0, kit.dp(66f) + step, kit.dp(3f), 0) })
        addView(limit, LayoutParams(radar.size, radar.size, Gravity.TOP or Gravity.RIGHT).apply { setMargins(0, kit.dp(66f) + 2 * step, kit.dp(3f), 0) })
        addView(radar, LayoutParams(radar.size, radar.size, Gravity.TOP or Gravity.RIGHT).apply { setMargins(0, kit.dp(66f), kit.dp(3f), 0) })
    }

    private val tick = object : Runnable {
        override fun run() {
            if (isShown) sync()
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
        val c = dev.drivebridge.app.notifications.NotificationBridge.call.value
        if (c != null) media.visibility = View.GONE else media.bind(RadioEngine.state.value, app?.mediaController?.state?.value)
        call.bind(c)
        val s = dev.drivebridge.app.safety.RoadSafetyEngine.state.value
        radar.bind(s)
        speed.text = "${s.speedKmh}"
        speed.setTextColor(if (s.overLimit) Color.parseColor(Tokens.DANGER) else Color.WHITE)
        speed.contentDescription = if (isArabic) "السرعة ${s.speedKmh} كم/س" else "Speed ${s.speedKmh} km/h"
        limit.visibility = if (s.limitKmh == null) View.GONE else View.VISIBLE
        limitSign.limitKmh = s.limitKmh
        limitSign.estimated = s.limitSource == dev.drivebridge.app.safety.LimitSource.ESTIMATE
        limitSign.overLimit = s.overLimit
        limitSign.invalidate()
        // No camera: close the gap. Camera card open: it covers this column and shows the camera's own limit.
        val lift = if (radar.stage == RadarBubbleView.Stage.HIDDEN) -step.toFloat() else 0f
        val covered = radar.stage == RadarBubbleView.Stage.OPEN
        speed.translationY = lift
        limit.translationY = lift
        speed.visibility = if (covered) View.INVISIBLE else View.VISIBLE
        if (covered) limit.visibility = View.INVISIBLE
        dev.drivebridge.app.notifications.NotificationBridge.clearHeadsUp() // Android Auto shows messages itself
                updateRects()
    }

    private fun updateRects() {
        rects = listOfNotNull(media.bounds(), call.bounds(), radar.bounds())
    }

    /** True when a car touch at display pixel ([x], [y]) belongs to an overlay, not to Android Auto. */
    fun hitTest(x: Int, y: Int): Boolean = rects.any { it.contains(x, y) }
}
