package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.nav.NavPhase
import dev.drivebridge.app.nav.NavState
import dev.drivebridge.app.nav.NavStep
import dev.drivebridge.app.nav.NavText
import dev.drivebridge.app.safety.RoadSafetyEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Turn arrow drawn from the manoeuvre (no icon set needed). */
class ManeuverView(context: Context) : View(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()

    var step: NavStep? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    override fun onDraw(canvas: Canvas) {
        val s = step ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val u = minOf(w, h)
        line.strokeWidth = u * 0.12f
        val cx = w / 2
        if (s.type == "arrive") {
            canvas.drawCircle(cx, h * 0.42f, u * 0.24f, line)
            canvas.drawCircle(cx, h * 0.42f, u * 0.09f, fill)
            canvas.drawLine(cx, h * 0.68f, cx, h * 0.92f, line)
            return
        }
        val side = NavText.side(s.modifier)
        val round = s.type.startsWith("roundabout") || s.type.startsWith("rotary")
        val degrees = when {
            s.modifier == "uturn" -> 180.0
            side == 0 -> 0.0
            s.modifier.startsWith("slight") || s.type == "fork" || s.type == "merge" -> 40.0
            s.modifier.startsWith("sharp") -> 130.0
            else -> 88.0
        } * if (s.modifier == "uturn") -1 else side
        val bendY = h * if (round) 0.50f else 0.52f
        val startX = cx - if (round) 0f else side * u * 0.14f + if (s.modifier == "uturn") -u * 0.16f else 0f
        val rad = Math.toRadians(degrees)
        val len = u * if (s.modifier == "uturn") 0.30f else 0.36f
        path.reset()
        if (s.modifier == "uturn") {
            path.moveTo(cx + u * 0.18f, h * 0.9f)
            path.lineTo(cx + u * 0.18f, h * 0.42f)
            path.cubicTo(cx + u * 0.18f, h * 0.12f, cx - u * 0.18f, h * 0.12f, cx - u * 0.18f, h * 0.42f)
            path.lineTo(cx - u * 0.18f, h * 0.62f)
            canvas.drawPath(path, line)
            head(canvas, cx - u * 0.18f, h * 0.70f, 180.0, u)
            return
        }
        path.moveTo(startX, h * 0.92f)
        if (round) {
            path.lineTo(startX, bendY + u * 0.2f)
            canvas.drawPath(path, line)
            line.strokeWidth = u * 0.09f
            canvas.drawCircle(cx, bendY, u * 0.2f, line)
            line.strokeWidth = u * 0.12f
            val ex = cx + (sin(rad) * u * 0.2f).toFloat()
            val ey = bendY - (cos(rad) * u * 0.2f).toFloat()
            val tx = cx + (sin(rad) * u * 0.38f).toFloat()
            val ty = bendY - (cos(rad) * u * 0.38f).toFloat()
            canvas.drawLine(ex, ey, tx, ty, line)
            head(canvas, tx, ty, degrees, u)
            return
        }
        val tx = startX + (sin(rad) * len).toFloat()
        val ty = bendY - (cos(rad) * len).toFloat()
        path.lineTo(startX, bendY + u * 0.06f)
        path.quadTo(startX, bendY, startX + (sin(rad) * u * 0.08f).toFloat(), bendY - (cos(rad) * u * 0.08f).toFloat())
        path.lineTo(tx, ty)
        canvas.drawPath(path, line)
        head(canvas, tx, ty, degrees, u)
    }

    private fun head(canvas: Canvas, x: Float, y: Float, degrees: Double, u: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(degrees.toFloat())
        path.reset()
        path.moveTo(0f, -u * 0.2f)
        path.lineTo(u * 0.18f, u * 0.06f)
        path.lineTo(-u * 0.18f, u * 0.06f)
        path.close()
        canvas.drawPath(path, fill)
        canvas.restore()
    }
}

/** Next turn, over the top of the map. */
@SuppressLint("ViewConstructor")
class NavBannerView(private val kit: CarKit, private val isAr: Boolean) : LinearLayout(kit.context) {
    private val arrow = ManeuverView(context)
    private val distance = kit.text("", 28f, Color.WHITE, bold = true).apply { includeFontPadding = false; textDirection = (if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR) }
    private val text = kit.text("", 18f, Color.WHITE, lines = 2)

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR // the map card itself is always left-to-right
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        isClickable = true
        background = kit.rounded(Color.parseColor("#F20B5E3C"), 24f, Color.argb(90, 255, 255, 255))
        elevation = kit.dpF(10f)
        setPadding(kit.dp(12f), kit.dp(6f), kit.dp(14f), kit.dp(6f))
        addView(arrow, LayoutParams(kit.dp(46f), kit.dp(46f)).apply { marginEnd = kit.dp(10f) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            listOf(distance, text).forEach { it.textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
            addView(distance)
            addView(text)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
    }

    fun bind(s: NavState) {
        val step = s.step
        visibility = if (s.phase == NavPhase.DRIVING && step != null) View.VISIBLE else View.GONE
        if (step == null) return
        arrow.step = step
        val d = if (s.rerouting) (if (isAr) "جارٍ إعادة حساب المسار…" else "Rerouting…") else NavText.distance(s.toStepM, isAr)
        if (distance.text.toString() != d) distance.text = d
        val t = NavText.instruction(step, isAr)
        if (text.text.toString() != t) text.text = t
    }
}

/** Trip bar along the bottom of the map: route preview (start / cancel), then arrival time and distance left. */
@SuppressLint("ViewConstructor")
class NavBarView(private val kit: CarKit, private val isAr: Boolean, private val onStart: () -> Unit, private val onStop: () -> Unit) : LinearLayout(kit.context) {
    private val big = kit.text("", 20f, Color.WHITE, bold = true)
    private val small = kit.text("", 16f, Color.parseColor("#C4CBD6"))
    private val start = kit.pill(if (isAr) "ابدأ" else "Start", filled = true, heightDp = 52f) { onStart() }
    private val stop = kit.pill("", heightDp = 52f) { onStop() }

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR // the map card itself is always left-to-right
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        isClickable = true
        background = kit.floatingGlass(this, 32f) // a capsule, like the floating buttons over Android Auto
        elevation = kit.dpF(10f)
        setPadding(kit.dp(18f), kit.dp(5f), kit.dp(5f), kit.dp(5f))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            listOf(big, small).forEach { it.textAlignment = View.TEXT_ALIGNMENT_VIEW_START; it.textDirection = (if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR); addView(it) }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(12f) }) // weight: only the text shrinks when the bar is full, never the buttons
        addView(start, LayoutParams(LayoutParams.WRAP_CONTENT, kit.dp(52f)).apply { marginEnd = kit.dp(6f) })
        listOf(start, stop).forEach { it.minWidth = kit.dp(76f) }
        addView(stop)
    }

    fun bind(s: NavState) {
        visibility = if (s.phase == NavPhase.IDLE) View.GONE else View.VISIBLE
        val min = (s.remainingS / 60).roundToInt().coerceAtLeast(1)
        val time = if (min < 60) "$min ${if (isAr) "د" else "min"}" else "${min / 60} ${if (isAr) "س" else "h"} ${min % 60} ${if (isAr) "د" else "min"}"
        val km = NavText.distance(s.remainingM, isAr)
        val eta = SimpleDateFormat(DashboardPrefs.clockPattern, Locale.US).format(Date(System.currentTimeMillis() + (s.remainingS * 1000).toLong()))
        val trip = "$time · $km · ${if (isAr) "الوصول" else "Arrive"} $eta"
        val (top, bottom) = when (s.phase) {
            NavPhase.LOADING -> s.destination to if (isAr) "جارٍ حساب المسار…" else "Finding the route…"
            NavPhase.FAILED -> s.destination to if (isAr) "تعذر حساب المسار، تحقق من الإنترنت وإشارة GPS" else "No route: check internet and GPS"
            NavPhase.PREVIEW -> s.destination to trip
            else -> trip to "" // driving: one line
        }
        if (big.text.toString() != top) big.text = top
        if (small.text.toString() != bottom) small.text = bottom
        small.visibility = if (bottom.isEmpty()) View.GONE else View.VISIBLE
        start.visibility = if (s.phase == NavPhase.PREVIEW) View.VISIBLE else View.GONE
        val label = if (s.phase == NavPhase.DRIVING) (if (isAr) "إنهاء" else "End") else (if (isAr) "إلغاء" else "Cancel")
        if (stop.text.toString() != label) stop.text = label
    }
}

/** Search / nearby results over the map; tap one to get a route to it. */
@SuppressLint("ViewConstructor")
class PlacesListView(private val kit: CarKit, private val isAr: Boolean, private val onPick: (Poi) -> Unit, private val onClose: () -> Unit) : LinearLayout(kit.context) {
    private val title = kit.text("", 19f, Color.WHITE, bold = true)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR // the map card itself is always left-to-right
        orientation = VERTICAL
        visibility = View.GONE
        isClickable = true
        background = kit.floatingGlass(this, 24f)
        elevation = kit.dpF(12f)
        setPadding(kit.dp(14f), kit.dp(8f), kit.dp(10f), kit.dp(8f))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(kit.iconButton(R.drawable.ic_pd_close, 44f) { onClose() }.apply { contentDescription = if (isAr) "إغلاق" else "Close" })
        })
        addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(rows) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun hide() { visibility = View.GONE }

    fun show(heading: String, list: List<Poi>, fromLat: Double?, fromLng: Double?) {
        title.text = heading
        rows.removeAllViews()
        list.forEach { p ->
            rows.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = kit.dp(60f)
                setPadding(kit.dp(4f), kit.dp(6f), kit.dp(8f), kit.dp(6f))
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(kit.text(p.name, 18f, Color.WHITE, bold = true).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                    if (p.area.isNotBlank()) addView(kit.text(p.area, 15f, Color.parseColor(Tokens.TEXT_2)).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                if (fromLat != null && fromLng != null) {
                    addView(kit.text(NavText.distance(RoadSafetyEngine.haversine(fromLat, fromLng, p.lat, p.lng), isAr), 17f, kit.accent, bold = true).apply {
                        textDirection = (if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR)
                        setPadding(kit.dp(10f), 0, 0, 0)
                    })
                }
                setOnClickListener { hide(); onPick(p) }
            })
            rows.addView(View(context).apply { setBackgroundColor(Color.argb(30, 255, 255, 255)) }, LayoutParams(LayoutParams.MATCH_PARENT, 1))
        }
        visibility = View.VISIBLE
    }
}
