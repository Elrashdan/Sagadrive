package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.safety.RoadSafetyEngine
import kotlin.math.abs
import kotlin.math.pow

/**
 * The car on its road for the Nayl home screen (owner 2026-12-07, second look: "the car must look real"). A small
 * 3D drawing, no pictures: a sedan seen from behind and above, built from stacked slices of its plan shape (so the back
 * shows as a solid, shaded face), a glass cabin and roof, red light bar, wheels and a soft shadow; lane lines in true
 * perspective that run past at the car's speed. The car is drawn once into a bitmap; only the road moves, and only
 * while driving.
 */
class CarSceneView(context: Context) : View(context) {
    // Camera behind and above the car, looking ahead (metres). The car's back is at z = 0.
    private val camH = 3.8f
    private val camD = 4.6f
    private var f = 1f
    private var cx = 0f
    private var horizon = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var car: Bitmap? = null
    private var offsetM = 0f
    private var lastMs = 0L
    /** How far back (metres) the tail-light trail reaches now; eases towards the speed's length. */
    private var trailM = 0f
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun sx(x: Float, z: Float) = cx + f * x / (z + camD)
    private fun sy(y: Float, z: Float) = horizon + f * (camH - y) / (z + camD)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cx = w / 2f
        horizon = h * 0.03f
        // The car's back touches the ground at 92% of the height...
        f = (h * 0.92f - horizon) * camD / camH
        // ...but is never wider than 40% of the view.
        f = minOf(f, w * 0.4f * camD / 1.9f)
        car?.recycle()
        car = if (w > 0 && h > 0) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { drawCar(Canvas(it)) } else null
    }

    override fun onDraw(c: Canvas) {
        if (width == 0) return
        val st = RoadSafetyEngine.state.value
        val kmh = st.speedKmh
        val first = lastMs == 0L
        val dt = if (first) 1_000f else (android.os.SystemClock.uptimeMillis() - lastMs).toFloat()
        // Phase 5: the car grows with speed (up to +25 % at 140 km/h) and the road glows red over the limit; both ease.
        carScale += (scaleFor(kmh) - carScale) * minOf(1f, dt / 500f)
        glow += ((if (st.overLimit) 1f else 0f) - glow) * minOf(1f, dt / 450f)
        rush += (rushFor(kmh) - rush) * minOf(1f, dt / 600f)
        drawRoad(c)
        drawGlow(c)
        drawSpeedLines(c, kmh, dt)
        c.save()
        c.scale(carScale, carScale, cx, height * 0.92f) // around where the car's back meets the road
        car?.let { c.drawBitmap(it, 0f, 0f, smooth) }
        drawTrail(c, kmh, first)
        c.restore()
        val settling = abs(carScale - scaleFor(kmh)) > 0.002f || (glow > 0.01f && glow < 0.99f) || abs(rush - rushFor(kmh)) > 0.01f
        if ((kmh > 0 || trailM > 0.05f || settling || st.overLimit) && isShown) postInvalidateDelayed(33L) else lastMs = 0L
    }

    private var carScale = 1f
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) // the car is scaled up: no jagged edges
    private var glow = 0f
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Red light on the road under and around the car, [glow] 0..1. */
    private fun drawGlow(c: Canvas) {
        if (glow < 0.01f) return
        val w = width.toFloat()
        val h = height.toFloat()
        val a = (glow * 150).toInt()
        glowPaint.shader = LinearGradient(0f, h, 0f, horizon + h * 0.15f, Color.argb(a, 255, 59, 48), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, horizon, w, h, glowPaint)
        glowPaint.shader = RadialGradient(cx, h * 0.85f, w * 0.45f, Color.argb((a * 0.8f).toInt(), 255, 69, 58), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, horizon, w, h, glowPaint)
        glowPaint.shader = null
    }

    /**
     * Owner 2026-12-10: "the tail light must react to speed (bigger, longer, more glow) and speed lines like in anime".
     * One eased 0..1 strength drives both: nothing below 20 km/h, full at 140.
     */
    private var rush = 0f

    private class Streak(var angle: Float, var r: Float, var len: Float, var width: Float)
    private val rnd = java.util.Random(7)
    private val streaks = ArrayList<Streak>()
    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }

    private fun newStreak(s: Streak? = null, anywhere: Boolean = false): Streak {
        // A fan from the vanishing point down both sides, never over the car and its lane (the middle of the fan).
        val side = if (rnd.nextBoolean()) 1 else -1
        val a = Math.toRadians((90.0 + side * (34.0 + rnd.nextDouble() * 52.0))).toFloat()
        val r = if (anywhere) 0.2f + rnd.nextFloat() * 1.0f else 0.15f + rnd.nextFloat() * 0.2f
        val len = 0.08f + rnd.nextFloat() * 0.16f
        val w = 1f + rnd.nextFloat() * 1.8f
        return s?.apply { angle = a; this.r = r; this.len = len; width = w } ?: Streak(a, r, len, w)
    }

    /** Thin white streaks rushing out of the vanishing point at the sides: more, longer and faster with speed. */
    private fun drawSpeedLines(c: Canvas, kmh: Int, dt: Float) {
        val want = (rush * 26f).toInt()
        while (streaks.size < want) streaks += newStreak(anywhere = true)
        if (rush < 0.02f) { streaks.clear(); return }
        val reach = kotlin.math.hypot(width.toFloat(), height.toFloat())
        val ox = cx
        val oy = horizon
        val speed = 0.35f + 1.6f * rush // view diagonals per second
        val step = speed * minOf(dt, 100f) / 1000f
        val it = streaks.iterator()
        var i = 0
        while (it.hasNext()) {
            val st = it.next()
            st.r += step * (0.6f + st.r) // faster further out, as if passing close by
            if (st.r > 1.25f) { if (i >= want) { it.remove(); continue } else newStreak(st) }
            val cosA = kotlin.math.cos(st.angle); val sinA = kotlin.math.sin(st.angle)
            val r0 = st.r * reach
            val r1 = (st.r + st.len * (0.6f + rush)) * reach
            // Faint near the middle, strongest towards the edges, like the lines drawn in anime.
            val a = (rush * 230f * (st.r / 1.0f).coerceIn(0f, 1f)).toInt().coerceIn(0, 220)
            streakPaint.strokeWidth = st.width * resources.displayMetrics.density * (0.6f + 0.6f * rush)
            streakPaint.shader = LinearGradient(ox + cosA * r0, oy + sinA * r0, ox + cosA * r1, oy + sinA * r1,
                Color.argb(0, 255, 255, 255), Color.argb(a, 235, 242, 255), Shader.TileMode.CLAMP)
            c.drawLine(ox + cosA * r0, oy + sinA * r0, ox + cosA * r1, oy + sinA * r1, streakPaint)
            i++
        }
        streakPaint.shader = null
    }

    companion object {
        /** Speed effects strength: 0 below 20 km/h, 1 from 140 km/h, smooth in between. */
        fun rushFor(kmh: Int): Float {
            val k = ((kmh - 20) / 120f).coerceIn(0f, 1f)
            return k * k * (3f - 2f * k)
        }

        /** 1.0 parked, 1.25 at 140 km/h and above, smooth in between. */
        fun scaleFor(kmh: Int): Float {
            val k = (kmh / 140f).coerceIn(0f, 1f)
            return 1f + 0.25f * k * k * (3f - 2f * k)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Wakes up once a second to start moving again when the car pulls away.
        post(object : Runnable {
            override fun run() {
                if (!isAttachedToWindow) return
                if (lastMs == 0L) invalidate()
                postDelayed(this, 1_000L)
            }
        })
    }

    override fun onDetachedFromWindow() {
        car?.recycle()
        car = null
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------ road

    private fun drawRoad(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        // Phase 7: transparent at the top, so the panel behind (and the speed above) read as one surface with no edge.
        fill.shader = LinearGradient(0f, 0f, 0f, h, Color.TRANSPARENT, Color.parseColor("#26282D"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        val now = android.os.SystemClock.uptimeMillis()
        val mps = RoadSafetyEngine.state.value.speedKmh / 3.6f
        if (lastMs != 0L) offsetM = (offsetM + mps * (now - lastMs) / 1_000f) % 12f
        lastMs = now

        // Our lane (3.6 m) and one each side: solid edges far out, dashed lines between lanes.
        val far = 90f
        for (x in listOf(-5.4f, 5.4f)) strip(c, x, -camD + 0.6f, far, 0.12f, 120)
        for (x in listOf(-1.8f, 1.8f)) {
            var z = -offsetM - 12f
            while (z < far) {
                val z1 = maxOf(z, -camD + 0.6f)
                val z2 = z + 4f
                if (z2 > z1) strip(c, x, z1, z2, 0.14f, 235)
                z += 12f
            }
        }
        // Darken towards the horizon, like a road fading into the night.
        fill.shader = LinearGradient(0f, horizon, 0f, horizon + h * 0.32f, Color.parseColor("#121316"), Color.TRANSPARENT, Shader.TileMode.CLAMP) // the panel colour
        c.drawRect(0f, 0f, w, horizon + h * 0.32f, fill)
        fill.shader = null
    }

    /** A painted line on the road from [z1] to [z2], [halfW] metres wide, fading with distance. */
    private fun strip(c: Canvas, x: Float, z1: Float, z2: Float, halfW: Float, alpha: Int) {
        val fade = (1f - (z1 + camD) / 100f).coerceIn(0f, 1f)
        line.color = Color.argb((alpha * fade).toInt(), 220, 226, 235)
        line.style = Paint.Style.FILL
        path.reset()
        path.moveTo(sx(x - halfW, z1), sy(0f, z1))
        path.lineTo(sx(x + halfW, z1), sy(0f, z1))
        path.lineTo(sx(x + halfW, z2), sy(0f, z2))
        path.lineTo(sx(x - halfW, z2), sy(0f, z2))
        path.close()
        c.drawPath(path, line)
    }

    /**
     * Owner 2026-12-07: "the red light should leave a red trail, like a photo taken with a long exposure". The light
     * bar's two ends draw bright streaks back along the road (towards us) with a faint red sheet between them; the
     * longer and stronger the faster the car goes (about a fifth of a second of travel), fading out when it stops.
     */
    private fun drawTrail(c: Canvas, kmh: Int, first: Boolean) {
        val ly = 0.79f
        val z0 = 0.05f
        // Never longer than the view: the streak's end stays a little above the bottom edge so its fade shows.
        val onScreen = f * (camH - ly) / (height * 0.97f - horizon) - camD
        // Longer with speed: 0.2 s of travel at town speed, up to 0.45 s fast (still never past the view).
        val target = (kmh / 3.6f * (0.2f + 0.25f * rush)).coerceIn(0f, (z0 - onScreen).coerceAtLeast(0f))
        trailM = if (first) target else trailM + (target - trailM) * 0.12f
        if (trailM < 0.05f) return
        val s = (trailM / 1.2f).coerceIn(0f, 1f) * (0.85f + 0.5f * rush) // short trails are faint, fast ones bright
        val wide = 1f + 1.1f * rush // and wider
        val z1 = z0 - trailM
        val xe = planHalf(z0 / length, 0.06f) * 0.96f * 0.9f
        trail.style = Paint.Style.FILL

        /** A streak [half] metres wide at the light, half that at its end, bright at the light and gone at the end. */
        fun streak(x: Float, halfIn: Float, a0In: Int, color: Int) {
            val half = halfIn * wide
            val a0 = a0In.coerceIn(0, 255)
            val h1 = half * 0.5f
            path.reset()
            path.moveTo(sx(x - half, z0), sy(ly, z0)); path.lineTo(sx(x + half, z0), sy(ly, z0))
            path.lineTo(sx(x + h1, z1), sy(ly, z1)); path.lineTo(sx(x - h1, z1), sy(ly, z1)); path.close()
            val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
            trail.shader = LinearGradient(0f, sy(ly, z0), 0f, sy(ly, z1),
                intArrayOf(Color.argb(a0, r, g, b), Color.argb(a0 * 2 / 5, r, g, b), Color.argb(0, r, g, b)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(path, trail)
        }
        for (side in listOf(-1f, 1f)) {
            val x = side * xe
            // Wide and faint outside, thin and hot inside: a soft glow without a blur filter.
            streak(x, 0.34f, (22 * s).toInt(), Color.rgb(255, 20, 20))
            streak(x, 0.20f, (40 * s).toInt(), Color.rgb(255, 25, 25))
            streak(x, 0.10f, (90 * s).toInt(), Color.rgb(255, 35, 35))
            streak(x, 0.045f, (200 * s).toInt(), Color.rgb(255, 50, 45))
            streak(x, 0.016f, (190 * s).toInt(), Color.rgb(255, 200, 190))
        }
        // The middle of the bar leaves a much fainter haze between the two streaks.
        streak(0f, xe * 0.8f, (26 * s).toInt(), Color.rgb(255, 30, 30))
        // A halo round each light that grows with speed.
        if (rush > 0.02f) for (side in listOf(-1f, 1f)) {
            val px = sx(side * xe, z0); val py = sy(ly, z0)
            val rad = f * (0.35f + 0.9f * rush) / (z0 + camD)
            trail.shader = RadialGradient(px, py, rad, Color.argb((150 * rush).toInt(), 255, 40, 35), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(px, py, rad, trail)
        }
        trail.shader = null
    }

    // ------------------------------------------------------------------ car

    private val length = 4.7f
    private val halfWidth = 0.93f

    /** Half the car's width at [t] (0 = back, 1 = front): squarish with round corners, a little narrower in front. */
    private fun planHalf(t: Float, inset: Float = 0f): Float {
        val v = (2f * t - 1f).coerceIn(-1f, 1f)
        val round = (1f - abs(v).pow(if (v < 0) 5f else 3.2f)).coerceAtLeast(0f).pow(0.25f)
        return (halfWidth - inset) * round * (1f - 0.07f * t)
    }

    /** The car's outline at height [y], from [z0] to [z1] (metres from the back), [inset] metres in from the sides. */
    private fun outline(y: Float, z0: Float, z1: Float, inset: Float): Path {
        val p = Path()
        val n = 40
        for (i in 0..n) { // left side, back to front
            val t = i / n.toFloat()
            val z = z0 + (z1 - z0) * t
            val x = -planHalf(z / length, inset)
            if (i == 0) p.moveTo(sx(x, z), sy(y, z)) else p.lineTo(sx(x, z), sy(y, z))
        }
        for (i in n downTo 0) { // right side, front to back
            val t = i / n.toFloat()
            val z = z0 + (z1 - z0) * t
            p.lineTo(sx(planHalf(z / length, inset), z), sy(y, z))
        }
        p.close()
        return p
    }

    private fun lerp(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt(),
        )
    }

    private fun drawCar(c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Soft shadow on the road
        val shX = cx
        val shY = sy(0f, length * 0.35f)
        val shR = (sx(halfWidth * 1.5f, 0f) - cx)
        p.shader = RadialGradient(shX, shY, shR, Color.argb(190, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.save()
        c.scale(1f, 0.55f, shX, shY)
        c.drawCircle(shX, shY, shR, p)
        c.restore()
        p.shader = null

        // Wheels (only their lower parts show under the body)
        p.color = Color.parseColor("#0A0A0B")
        for (z in listOf(0.85f, length - 1.0f)) for (side in listOf(-1f, 1f)) {
            val xo = side * (planHalf(z / length) + 0.03f)
            val xi = side * (planHalf(z / length) - 0.22f)
            path.reset()
            path.moveTo(sx(xo, z), sy(0.66f, z)); path.lineTo(sx(xi, z), sy(0.66f, z))
            path.lineTo(sx(xi, z), sy(0f, z)); path.lineTo(sx(xo, z), sy(0f, z)); path.close()
            c.drawPath(path, p)
        }

        // Body: slices from the sill to the shoulder; the lower ones show as the shaded back of the car.
        val bottom = 0.22f
        val shoulder = 0.86f
        val slices = 22
        for (i in 0..slices) {
            val k = i / slices.toFloat()
            val y = bottom + (shoulder - bottom) * k
            val tuck = 0.06f * (1f - k).pow(2f) + 0.03f * k.pow(6f) // rounded bumper below, rounded shoulder above
            p.color = when {
                k < 0.18f -> lerp(Color.parseColor("#141518"), Color.parseColor("#2A2D32"), k / 0.18f) // diffuser
                else -> lerp(Color.parseColor("#7D848D"), Color.parseColor("#DCE0E5"), (k - 0.18f) / 0.82f)
            }
            c.drawPath(outline(y, 0.02f + tuck, length - tuck, tuck), p)
        }
        // Deck (trunk lid, hood and the top of the doors), lit from above and behind
        val deck = outline(shoulder, 0.08f, length - 0.06f, 0.05f)
        p.shader = LinearGradient(0f, sy(shoulder, 0f), 0f, sy(shoulder, length), Color.parseColor("#F7F8FA"), Color.parseColor("#B9C0C8"), Shader.TileMode.CLAMP)
        c.drawPath(deck, p)
        p.shader = null

        // Red light bar across the back, with a soft glow
        val ly = 0.79f
        val lz = 0.05f
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        val x0 = -planHalf(lz / length, 0.06f) * 0.96f
        val x1 = -x0
        glow.color = Color.argb(70, 255, 40, 40)
        glow.strokeWidth = (sy(0.7f, lz) - sy(0.86f, lz))
        c.drawLine(sx(x0, lz), sy(ly, lz), sx(x1, lz), sy(ly, lz), glow)
        glow.color = Color.parseColor("#FF2D2D")
        glow.strokeWidth = (sy(0.76f, lz) - sy(0.82f, lz)).coerceAtLeast(2f)
        c.drawLine(sx(x0 * 0.98f, lz), sy(ly, lz), sx(x1 * 0.98f, lz), sy(ly, lz), glow)

        // Cabin: glass slices from the shoulder to the roof, narrower and shorter as they rise
        val roof = 1.44f
        val cab = 14
        for (i in 0..cab) {
            val k = i / cab.toFloat()
            val y = shoulder + (roof - shoulder) * k
            val z0 = 1.05f + 0.75f * k.pow(0.8f) // the back window slopes forward
            val z1 = 3.55f - 0.65f * k.pow(0.9f) // the windscreen slopes back
            val inset = 0.12f + 0.2f * k
            p.color = lerp(Color.parseColor("#2B3037"), Color.parseColor("#14171B"), k)
            c.drawPath(outline(y, z0, z1, inset), p)
        }
        // Glass roof with the sky's reflection
        val top = outline(roof, 1.8f, 2.9f, 0.32f)
        p.shader = LinearGradient(sx(-0.6f, 2f), 0f, sx(0.6f, 2f), 0f,
            intArrayOf(Color.parseColor("#1A1E24"), Color.parseColor("#4A5361"), Color.parseColor("#1A1E24")), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(top, p)
        p.shader = null
        // A thin light line along the shoulder
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f; color = Color.argb(110, 255, 255, 255) }
        c.drawPath(deck, edge)

        // Mirrors
        p.color = Color.parseColor("#C9CED5")
        for (side in listOf(-1f, 1f)) {
            val z = 3.25f
            val x = side * (planHalf(z / length) + 0.06f)
            c.drawOval(sx(x - 0.11f, z), sy(0.98f, z), sx(x + 0.11f, z), sy(0.86f, z), p)
        }
    }
}

/**
 * Top of the Nayl car panel: the speed large in the middle, the road's limit beside it, the drive line and the
 * phone battery above. Filled from the dashboard's own readings.
 */
@SuppressLint("ViewConstructor")
class NaylSpeedHeader(private val kit: CarKit, private val isAr: Boolean) : LinearLayout(kit.context) {
    private val status = kit.text("", 16f, Color.parseColor(Tokens.TEXT_2)).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
    private val battery = BatteryRingView(context, capsule = true)
    /** The road's limit: not in this header, the dashboard puts it in the panel's bottom-right corner (owner 2026-12-08). */
    val limitSign = SpeedLimitBadgeView(context)
    private val speed = kit.fitNumber(kit.text("0", 60f, Color.WHITE, bold = true)).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        textDirection = View.TEXT_DIRECTION_LTR
        fontFeatureSettings = "tnum"
    }
    private val unit = kit.text("", 15f, Color.parseColor(Tokens.TEXT_2)).apply { gravity = Gravity.CENTER }

    init {
        orientation = VERTICAL
        setPadding(kit.dp(14f), kit.dp(10f), kit.dp(16f), kit.dp(4f)) // 14 = the music bubble's edge below
        // Battery top-left in every language (owner 2026-12-08: battery, music bubble and limit sign keep fixed places);
        // the drive line beside it is right-aligned.
        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        // Same width and left edge as the music bubble under it, so the two read as one column (owner round 4).
        top.addView(battery, LayoutParams(kit.dp(BubbleView.SIZE_DP), kit.dp(30f)))
        top.addView(status.apply { gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = kit.dp(10f) })
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val mid = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        mid.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(speed)
            addView(unit)
        })
        addView(mid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        speed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 60f)
    }

    fun bind(kmh: Int, unitLabel: String, limit: Int?, over: Boolean, estimated: Boolean, line: CharSequence, batteryPct: Int, charging: Boolean = false) {
        val s = "$kmh"
        if (speed.text.toString() != s) speed.text = s
        speed.setTextColor(if (over) Color.parseColor(Tokens.DANGER) else Color.WHITE)
        // In Arabic the unit is Arabic too, as on every other speed card (it showed "km/h").
        val u = if (!isAr) unitLabel else if (unitLabel == "mph") "ميل/س" else "كم/س"
        if (unit.text.toString() != u) unit.text = u
        limitSign.visibility = View.VISIBLE // no data reads as a dash (owner 2026-12-09)
        limitSign.limitKmh = limit
        limitSign.overLimit = over
        limitSign.estimated = estimated
        if (status.text.toString() != line.toString()) status.text = line
        battery.percent = batteryPct
        battery.charging = charging
        battery.visibility = if (batteryPct >= 0) View.VISIBLE else View.INVISIBLE
        contentDescription = if (isAr) "السرعة $kmh $u" else "Speed $kmh $unitLabel"
    }
}
