package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Small weather picture for the weather widget (owner 1.27.0), drawn here: the app has no weather icons.
 * [kind] is WeatherSnapshot.iconKey: SUN, MOON, PARTLY, CLOUD, FOG, RAIN, SNOW, STORM.
 */
class WeatherGlyphView(context: Context) : View(context) {
    var kind: String = "SUN"
        set(value) { if (field != value) { field = value; invalidate() } }

    private val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFD54A") }
    private val ray = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFD54A"); strokeCap = Paint.Cap.ROUND }
    private val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val drop = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#BFE3FF"); strokeCap = Paint.Cap.ROUND }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        if (s <= 0f) return
        val ox = (width - s) / 2f
        val oy = (height - s) / 2f
        fun x(f: Float) = ox + f * s
        fun y(f: Float) = oy + f * s
        val withSun = kind == "SUN" || kind == "PARTLY"
        if (withSun) {
            val cx = if (kind == "SUN") x(0.5f) else x(0.38f)
            val cy = if (kind == "SUN") y(0.5f) else y(0.36f)
            val r = s * (if (kind == "SUN") 0.2f else 0.16f)
            ray.strokeWidth = s * 0.05f
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                c.drawLine(cx + (r * 1.35f) * cos(a).toFloat(), cy + (r * 1.35f) * sin(a).toFloat(), cx + (r * 1.75f) * cos(a).toFloat(), cy + (r * 1.75f) * sin(a).toFloat(), ray)
            }
            c.drawCircle(cx, cy, r, sun)
        }
        if (kind == "MOON") {
            c.drawCircle(x(0.5f), y(0.5f), s * 0.24f, sun)
            val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
            val layer = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            c.drawCircle(x(0.5f), y(0.5f), s * 0.24f, sun)
            c.drawCircle(x(0.62f), y(0.4f), s * 0.2f, cut)
            c.restoreToCount(layer)
            return
        }
        if (kind == "SUN") return
        // Cloud: three circles on a rounded base.
        cloud.alpha = if (kind == "FOG") 200 else 255
        val baseTop = if (kind == "PARTLY" || kind == "CLOUD" || kind == "FOG") 0.62f else 0.5f
        c.drawRoundRect(RectF(x(0.16f), y(baseTop - 0.12f), x(0.86f), y(baseTop + 0.08f)), s * 0.1f, s * 0.1f, cloud)
        c.drawCircle(x(0.38f), y(baseTop - 0.12f), s * 0.14f, cloud)
        c.drawCircle(x(0.6f), y(baseTop - 0.17f), s * 0.18f, cloud)
        drop.strokeWidth = s * 0.055f
        when (kind) {
            "RAIN", "STORM" -> for (i in 0..2) {
                val dx = x(0.32f + i * 0.18f)
                c.drawLine(dx, y(baseTop + 0.18f), dx - s * 0.05f, y(baseTop + 0.32f), drop)
            }
            "SNOW" -> for (i in 0..2) c.drawCircle(x(0.32f + i * 0.18f), y(baseTop + 0.26f), s * 0.04f, cloud)
            "FOG" -> for (i in 0..1) c.drawLine(x(0.2f), y(baseTop + 0.18f + i * 0.12f), x(0.82f), y(baseTop + 0.18f + i * 0.12f), drop.apply { color = Color.WHITE })
        }
    }
}

/** Phone battery as a short bar with the number in it (owner 1.27.0 speed widget). */
class BatteryBarView(context: Context) : View(context) {
    var percent: Int = -1
        set(value) { if (field != value) { field = value; invalidate(); contentDescription = "$value%" } }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 255, 255, 255) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val box = RectF()

    override fun onDraw(c: Canvas) {
        if (percent < 0 || width == 0) return
        val r = height / 2f
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(box, r, r, track)
        fill.color = Color.parseColor(if (percent <= 15) "#FF453A" else if (percent <= 30) "#FFB020" else "#30C26B")
        box.right = maxOf(height.toFloat(), width * percent.coerceIn(0, 100) / 100f)
        c.drawRoundRect(box, r, r, fill)
        label.textSize = height * 0.72f
        c.drawText("$percent%", width / 2f, height / 2f - (label.descent() + label.ascent()) / 2f, label)
    }
}

/** Phone link signs for the status bubble under the clock (owner 1.27.0), drawn here in the bubble's dark ink. */
class LinkGlyphView(context: Context, private val bluetooth: Boolean, inkColor: Int = Color.parseColor("#1C1C1E")) : View(context) {
    /** Signal: 0..4 bars filled (-1 = no SIM: all faint). Bluetooth: 1 = connected, 0 = on, -1 = off (faintest). */
    var level: Int = 0
        set(value) { if (field != value) { field = value; invalidate() } }

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkColor; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        if (s <= 0f) return
        val ox = (width - s) / 2f
        val oy = (height - s) / 2f
        if (bluetooth) {
            ink.alpha = when { level > 0 -> 255; level == 0 -> 150; else -> 70 } // connected / on / off
            ink.style = Paint.Style.STROKE
            ink.strokeWidth = s * 0.1f
            val cx = ox + s * 0.5f
            val path = android.graphics.Path().apply {
                moveTo(ox + s * 0.25f, oy + s * 0.3f)
                lineTo(ox + s * 0.72f, oy + s * 0.68f)
                lineTo(cx, oy + s * 0.9f)
                lineTo(cx, oy + s * 0.1f)
                lineTo(ox + s * 0.72f, oy + s * 0.32f)
                lineTo(ox + s * 0.25f, oy + s * 0.7f)
            }
            c.drawPath(path, ink)
            return
        }
        ink.style = Paint.Style.FILL
        val bw = s * 0.16f
        val gap = s * 0.08f
        for (i in 0 until 4) {
            ink.alpha = if (i < level) 255 else 70
            val x = ox + i * (bw + gap) + s * 0.04f
            val top = oy + s * (0.72f - i * 0.2f)
            c.drawRoundRect(RectF(x, top, x + bw, oy + s * 0.92f), bw / 3f, bw / 3f, ink)
        }
    }
}
