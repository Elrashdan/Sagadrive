package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.telemetry.ForecastDay
import dev.drivebridge.app.telemetry.ForecastHour
import dev.drivebridge.app.telemetry.WeatherForecast
import dev.drivebridge.app.telemetry.WeatherForecastClient
import dev.drivebridge.app.telemetry.WeatherSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The weather "app" the weather widget opens (owner 2026-12-07): now in big type, the next 12 hours and the week.
 * Sky behind it by day or night. Close (or Home) goes back.
 */
@SuppressLint("ViewConstructor")
class CarWeatherPanel(private val kit: CarKit, private val isAr: Boolean, private val onClose: () -> Unit) : FrameLayout(kit.context) {
    private val glyph = WeatherGlyphView(context)
    private val temp = kit.text("--°", 64f, Color.WHITE, bold = true).apply { includeFontPadding = false; textDirection = View.TEXT_DIRECTION_LTR }
    private val condition = kit.text("", 22f, Color.WHITE, bold = true)
    private val details = kit.text("", 16f, Color.WHITE, lines = 3)
    private val sun = kit.text("", 16f, Color.WHITE, lines = 2)
    private val status = kit.secondary("", 16f, 2).apply { setTextColor(Color.argb(220, 255, 255, 255)) }
    private val hoursRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val daysCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var job: Job? = null
    private var day: Boolean? = null

    init {
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        background = sky(true)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(kit.dp(24f), kit.dp(18f), kit.dp(24f), kit.dp(18f)) }

        // Now
        val now = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(kit.iconButton(R.drawable.ic_pd_close, 44f, Color.WHITE, Color.argb(70, 0, 0, 0)) { onClose() }.apply {
            contentDescription = if (isAr) "إغلاق" else "Close"
        }, LinearLayout.LayoutParams(kit.dp(44f), kit.dp(44f)).apply { marginEnd = kit.dp(10f) })
        top.addView(kit.text(if (isAr) "الطقس" else "Weather", 18f, Color.argb(220, 255, 255, 255)))
        now.addView(top)
        val big = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        big.addView(glyph, LinearLayout.LayoutParams(kit.dp(92f), kit.dp(92f)).apply { marginEnd = kit.dp(10f) })
        big.addView(temp)
        now.addView(big)
        now.addView(condition)
        now.addView(details, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8f) })
        now.addView(sun, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8f) })
        now.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8f) })
        row.addView(now, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.9f).apply { marginEnd = kit.dp(18f) })

        // Hours, then the week
        val right = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        right.addView(glassBox(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(hoursRow)
        }), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        right.addView(glassBox(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(daysCol)
        }), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = kit.dp(10f) })
        row.addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.3f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

    }

    private fun glassBox(child: View) = FrameLayout(context).apply {
        background = GradientDrawable().apply { cornerRadius = kit.dpF(22f); setColor(Color.argb(56, 0, 0, 0)); setStroke(1, Color.argb(50, 255, 255, 255)) }
        setPadding(kit.dp(10f), kit.dp(10f), kit.dp(10f), kit.dp(10f))
        addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun sky(isDay: Boolean) = if (kit.teslaFlat()) kit.flatPanel(28f, Color.parseColor("#121316")) else GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        if (isDay) intArrayOf(Color.parseColor("#4F9BE0"), Color.parseColor("#2C6DB4")) else intArrayOf(Color.parseColor("#1E2D57"), Color.parseColor("#0C1330")),
    ).apply { cornerRadius = kit.dpF(28f) }

    /** Called when the screen opens: shows the widget's reading at once, then the full forecast. */
    fun open(snapshot: WeatherSnapshot?) {
        if (snapshot != null) showNow(snapshot.temperatureC, if (isAr) snapshot.conditionAr else snapshot.conditionEn, snapshot.iconKey, snapshot.isDay)
        WeatherForecastClient.cached()?.let { showForecast(it) }
        if (snapshot == null) {
            status.text = if (isAr) "لا توجد قراءة للطقس بعد. يحتاج الموقع والإنترنت." else "No weather reading yet. Needs location and internet."
            return
        }
        status.text = if (WeatherForecastClient.cached() == null) (if (isAr) "جارٍ تحميل التوقعات…" else "Loading the forecast…") else ""
        job?.cancel()
        job = runCatching { CoroutineScope(Dispatchers.Main) }.getOrNull()?.launch {
            val f = WeatherForecastClient.load(snapshot.latitude, snapshot.longitude)
            if (f == null) status.text = if (isAr) "تعذر تحميل التوقعات الآن." else "Could not load the forecast now."
            else { status.text = ""; showForecast(f) }
        }
    }

    override fun onDetachedFromWindow() {
        job?.cancel()
        super.onDetachedFromWindow()
    }

    private fun showNow(tempC: Double, cond: String, icon: String, isDay: Boolean) {
        temp.text = "${tempC.roundToInt()}°"
        condition.text = cond
        glyph.kind = icon
        if (day != isDay) { day = isDay; background = sky(isDay) }
    }

    private fun showForecast(f: WeatherForecast) {
        val c = WeatherSnapshot.mapWmoCode(f.code, f.isDay)
        showNow(f.tempC, if (isAr) c.ar else c.en, c.iconKey, f.isDay)
        details.text = if (isAr) {
            "الإحساس ${f.feelsC.roundToInt()}°" + (if (f.humidityPct >= 0) " · الرطوبة ${f.humidityPct}%" else "") + "\nالرياح ${f.windKmh.roundToInt()} كم/س"
        } else {
            "Feels ${f.feelsC.roundToInt()}°" + (if (f.humidityPct >= 0) " · Humidity ${f.humidityPct}%" else "") + "\nWind ${f.windKmh.roundToInt()} km/h"
        }
        f.days.firstOrNull()?.let { d ->
            sun.text = if (isAr) "الشروق ${clock(d.sunrise)} · الغروب ${clock(d.sunset)}" else "Sunrise ${clock(d.sunrise)} · Sunset ${clock(d.sunset)}"
        }
        hoursRow.removeAllViews()
        f.hours.forEachIndexed { i, h -> hoursRow.addView(hourCell(h, i == 0), LinearLayout.LayoutParams(kit.dp(74f), LinearLayout.LayoutParams.WRAP_CONTENT)) }
        daysCol.removeAllViews()
        val lo = f.days.minOfOrNull { it.minC } ?: 0.0
        val hi = f.days.maxOfOrNull { it.maxC } ?: 1.0
        f.days.forEachIndexed { i, d -> daysCol.addView(dayRow(d, i, lo, hi), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, kit.dp(44f))) }
    }

    private fun hourCell(h: ForecastHour, first: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(kit.text(if (first) (if (isAr) "الآن" else "Now") else clock(h.time), 15f, Color.WHITE, bold = first).apply { gravity = Gravity.CENTER })
        addView(WeatherGlyphView(context).apply { kind = h.iconKey }, LinearLayout.LayoutParams(kit.dp(34f), kit.dp(34f)).apply { setMargins(0, kit.dp(4f), 0, kit.dp(2f)) })
        addView(kit.text("${h.tempC.roundToInt()}°", 18f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR })
        addView(kit.text(if (h.rainPct > 0) "${h.rainPct}%" else " ", 14f, Color.parseColor("#BFE3FF")).apply { gravity = Gravity.CENTER })
    }

    private fun dayRow(d: ForecastDay, index: Int, lo: Double, hi: Double) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(kit.dp(6f), 0, kit.dp(6f), 0)
        addView(kit.text(dayName(d.date, index), 17f, Color.WHITE, bold = index == 0), LinearLayout.LayoutParams(kit.dp(96f), LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(WeatherGlyphView(context).apply { kind = d.iconKey }, LinearLayout.LayoutParams(kit.dp(30f), kit.dp(30f)))
        addView(kit.text(if (d.rainPct > 0) "${d.rainPct}%" else "", 14f, Color.parseColor("#BFE3FF")).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(kit.dp(48f), LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(kit.text("${d.minC.roundToInt()}°", 17f, Color.argb(200, 255, 255, 255)).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }, LinearLayout.LayoutParams(kit.dp(44f), LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(RangeBar(d.minC, d.maxC, lo, hi), LinearLayout.LayoutParams(0, kit.dp(8f), 1f).apply { setMargins(kit.dp(6f), 0, kit.dp(6f), 0) })
        addView(kit.text("${d.maxC.roundToInt()}°", 17f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }, LinearLayout.LayoutParams(kit.dp(44f), LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /** The day's range on the week's scale, like a phone's weather app. */
    private inner class RangeBar(val min: Double, val max: Double, val lo: Double, val hi: Double) : View(context) {
        private val track = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) }
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: android.graphics.Canvas) {
            val r = height / 2f
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, track)
            val span = (hi - lo).takeIf { it > 0.1 } ?: 1.0
            var a = ((min - lo) / span * width).toFloat()
            var b = ((max - lo) / span * width).toFloat().coerceAtLeast(a + height)
            if (layoutDirection == View.LAYOUT_DIRECTION_RTL) { val na = width - b; b = width - a; a = na }
            fill.shader = android.graphics.LinearGradient(a, 0f, b, 0f, Color.parseColor("#7DD3FC"), Color.parseColor("#FDBA74"), android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(a, 0f, b, height.toFloat(), r, r, fill)
        }
    }

    private fun dayName(date: String, index: Int): String {
        if (index == 0) return if (isAr) "اليوم" else "Today"
        return runCatching {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date) ?: return date
            SimpleDateFormat("EEEE", if (isAr) Locale("ar") else Locale.ENGLISH).format(d)
        }.getOrDefault(date)
    }

    /** "14:00" in the clock style the owner chose (12 h: "2:00 م"). */
    private fun clock(hhmm: String): String {
        if (DashboardPrefs.current.clock24h) return hhmm
        val h = hhmm.substringBefore(':').toIntOrNull() ?: return hhmm
        val m = hhmm.substringAfter(':', "00")
        val h12 = if (h % 12 == 0) 12 else h % 12
        val pm = h >= 12
        return "$h12:$m " + if (isAr) (if (pm) "م" else "ص") else (if (pm) "PM" else "AM")
    }

}
