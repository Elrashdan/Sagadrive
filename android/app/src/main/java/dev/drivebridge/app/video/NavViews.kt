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
import dev.drivebridge.app.nav.NavFailure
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
    private val distance = kit.text("", 22f, Color.WHITE, bold = true).apply { includeFontPadding = false; textDirection = (if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR) }
    private val text = kit.text("", 16f, Color.WHITE, lines = 2)

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR // the map card itself is always left-to-right
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        isClickable = true
        background = kit.mapGlassBg(this, 18f, tint = Color.argb(175, 11, 94, 60)) // green glass: the map shows through
        elevation = kit.dpF(10f)
        setPaddingRelative(kit.dp(10f), kit.dp(4f), kit.dp(12f), kit.dp(4f))
        addView(arrow, LayoutParams(kit.dp(34f), kit.dp(34f)).apply { marginEnd = kit.dp(10f) })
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
        val d = when {
            s.rerouteFailed -> if (isAr) "لا يوجد اتصال" else "No connection" // short: this is the big distance line; the old route stays drawn
            s.rerouting -> if (isAr) "جارٍ إعادة حساب المسار…" else "Rerouting…"
            else -> NavText.distance(s.toStepM, isAr)
        }
        if (distance.text.toString() != d) distance.text = d
        val t = NavText.instruction(step, isAr)
        if (text.text.toString() != t) text.text = t
    }
}

/** Trip bar along the bottom of the map: route preview (start / cancel), then arrival time and distance left. */
@SuppressLint("ViewConstructor")
class NavBarView(private val kit: CarKit, private val isAr: Boolean, private val onStart: () -> Unit, private val onStop: () -> Unit, private val onRetry: () -> Unit = {}) : LinearLayout(kit.context) {
    private val big = kit.text("", 20f, Color.WHITE, bold = true)
    private val small = kit.text("", 16f, Color.parseColor("#C4CBD6"))
    private var phase = NavPhase.IDLE
    // One button: Start on a preview, Try again after a failure.
    private val start = kit.pill(if (isAr) "ابدأ" else "Start", filled = true, heightDp = 52f) { if (phase == NavPhase.FAILED) onRetry() else onStart() }
    private val stop = kit.pill("", heightDp = 52f) { onStop() }

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR // the map card itself is always left-to-right
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        isClickable = true
        background = kit.mapGlassBg(this, 32f) // a capsule, like the floating buttons over Android Auto
        elevation = kit.dpF(10f)
        setPaddingRelative(kit.dp(18f), kit.dp(5f), kit.dp(5f), kit.dp(5f)) // relative: in Arabic the text side is the right one
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            listOf(big, small).forEach { it.textAlignment = View.TEXT_ALIGNMENT_VIEW_START; it.textDirection = (if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR); addView(it) }
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(12f) }) // the bar is as wide as the map: text gets all the room the buttons leave
        addView(start, LayoutParams(LayoutParams.WRAP_CONTENT, kit.dp(52f)).apply { marginEnd = kit.dp(6f) })
        listOf(start, stop).forEach { it.minWidth = kit.dp(76f) }
        addView(stop, LayoutParams(LayoutParams.WRAP_CONTENT, kit.dp(52f)))
    }

    private var shownLevel: Int? = null

    fun bind(s: NavState) {
        phase = s.phase
        visibility = if (s.phase == NavPhase.IDLE) View.GONE else View.VISIBLE
        val time = NavText.duration(s.remainingS, isAr, short = true)
        val km = NavText.distance(s.remainingM, isAr)
        val eta = SimpleDateFormat(DashboardPrefs.clockPattern, Locale.US).format(Date(System.currentTimeMillis() + (s.remainingS * 1000).toLong()))
        val trip = "$time · $km · ${if (isAr) "الوصول" else "Arrive"} $eta"
        val (top, bottom) = when (s.phase) {
            NavPhase.LOADING -> s.destination to if (isAr) "جارٍ حساب المسار…" else "Finding the route…"
            NavPhase.FAILED -> s.destination to when (s.failure) {
                NavFailure.NO_GPS -> if (isAr) "لا توجد إشارة GPS بعد" else "No GPS signal yet"
                NavFailure.OFFLINE -> if (isAr) "لا يوجد اتصال بالإنترنت" else "No internet connection"
                NavFailure.NO_ROUTE -> if (isAr) "لا يوجد طريق بالسيارة إلى هذا المكان" else "No driving route to this place"
                else -> if (isAr) "خدمة المسارات لا ترد، أعد المحاولة" else "The route service did not answer, try again"
            }
            // With route buttons above, time and distance are on them: only the arrival here, so it fits beside two buttons.
            NavPhase.PREVIEW -> s.destination to if (s.routes.size > 1) "${if (isAr) "الوصول" else "Arrive"} $eta" else trip
            else -> trip to "" // driving: one line
        }
        // The time takes the traffic colour (normal / slower / heavy) only when the route carries traffic data.
        val level = s.route?.trafficLevel
        fun timed(t: String): CharSequence = if (level == null || !t.startsWith(time)) t else android.text.SpannableString(t).apply {
            setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(arrayOf("#30D158", "#FF9F0A", "#FF453A")[level])), 0, time.length, 0)
        }
        if (big.text.toString() != top || level != shownLevel) big.text = timed(top)
        if (small.text.toString() != bottom || level != shownLevel) small.text = timed(bottom)
        shownLevel = level
        small.visibility = if (bottom.isEmpty()) View.GONE else View.VISIBLE
        start.visibility = if (s.phase == NavPhase.PREVIEW || s.phase == NavPhase.FAILED) View.VISIBLE else View.GONE
        val go = if (s.phase == NavPhase.FAILED) (if (isAr) "أعد المحاولة" else "Try again") else (if (isAr) "ابدأ" else "Start")
        if (start.text.toString() != go) start.text = go
        val label = if (s.phase == NavPhase.DRIVING) (if (isAr) "إنهاء" else "End") else (if (isAr) "إلغاء" else "Cancel")
        if (stop.text.toString() != label) stop.text = label
    }
}

/** Route choices on the preview: one button per route (time, distance, fastest/shortest), the chosen one filled. */
@SuppressLint("ViewConstructor")
class RouteChoicesView(private val kit: CarKit, private val isAr: Boolean, private val onPick: (Int) -> Unit) : LinearLayout(kit.context) {
    private var shown: List<Any> = emptyList()

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        orientation = HORIZONTAL
        visibility = View.GONE
        isClickable = true
        background = kit.mapGlassBg(this, 22f)
        elevation = kit.dpF(10f)
        setPadding(kit.dp(4f), kit.dp(4f), kit.dp(4f), kit.dp(4f))
    }

    fun bind(s: NavState) {
        val routes = if (s.phase == NavPhase.PREVIEW && s.routes.size > 1) s.routes else emptyList()
        visibility = if (routes.isEmpty()) View.GONE else View.VISIBLE
        val key = routes + listOfNotNull(s.route)
        if (key == shown) return
        shown = key
        removeAllViews()
        val fastest = routes.indices.minByOrNull { routes[it].seconds }
        val shortest = routes.indices.minByOrNull { routes[it].meters }
        routes.forEachIndexed { i, r ->
            val on = r === s.route
            val color = if (on) kit.onAccent else Color.WHITE
            val tag = when {
                i == fastest && i == shortest -> if (isAr) "الأسرع والأقصر" else "Fastest, shortest"
                i == fastest -> if (isAr) "الأسرع" else "Fastest"
                i == shortest -> if (isAr) "الأقصر" else "Shortest"
                else -> if (isAr) "بديل" else "Other"
            }
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                background = if (on) kit.rounded(kit.accent, 18f) else kit.rounded(Color.argb(40, 255, 255, 255), 18f)
                setPadding(kit.dp(6f), kit.dp(5f), kit.dp(6f), kit.dp(5f))
                addView(kit.text("${NavText.duration(r.seconds, isAr, short = true)} · ${NavText.distance(r.meters, isAr)}", 17f, color, bold = true).apply { textDirection = if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR })
                addView(kit.text(tag, 14f, color))
                contentDescription = "$tag ${NavText.duration(r.seconds, isAr)} ${NavText.distance(r.meters, isAr)}"
                setOnClickListener { onPick(i) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(kit.dp(2f), 0, kit.dp(2f), 0) })
        }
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
        background = kit.mapGlassBg(this, 24f)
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
