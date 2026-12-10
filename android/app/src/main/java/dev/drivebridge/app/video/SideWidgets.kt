package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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

/**
 * Phone battery as a ring with the number beside it (phase 5, owner: a circle, not a bar). The ring sits at the start
 * side and the number after it, both inside the view's own box, so it never runs into the text next to it.
 */
/**
 * One ring style for the charge circle and the music bubble's volume ring (owner 2026-12-09, items 14 and 33):
 * same width, no gap to what it surrounds.
 */
object RingStyle {
    const val STROKE_DP = 4f
    /** The empty part: white at 20 %. */
    val EMPTY: Int = Color.argb(51, 255, 255, 255)
    /** The volume arc (owner 2026-12-10: red only when the sound is very loud, else green). */
    val VOLUME: Int = Color.parseColor("#30D158")
    val VOLUME_LOUD: Int = Color.parseColor("#FF453A")
    /** From this share of the phone's media volume the arc turns red. */
    const val LOUD_FROM = 0.87f
    fun volumeColor(fraction: Float): Int = if (fraction >= LOUD_FROM) VOLUME_LOUD else VOLUME

    private val measure = android.graphics.PathMeasure()
    private val oval = RectF()

    /**
     * A ring that hugs a [w]x[h] capsule (a circle when square) from the outside edge inwards by [stroke]: the full
     * outline in [empty], then [fraction] of it in [fill], from the top centre clockwise.
     */
    fun drawCapsule(c: Canvas, w: Float, h: Float, stroke: Float, fraction: Float, empty: Paint, fill: Paint, path: Path, part: Path) {
        val inset = stroke / 2f
        val r = w / 2f - inset
        val cx = w / 2f
        val top = w / 2f
        val bottom = (h - w / 2f).coerceAtLeast(top)
        path.reset()
        path.moveTo(cx, inset)
        oval.set(cx - r, top - r, cx + r, top + r); path.arcTo(oval, 270f, 90f)
        path.lineTo(cx + r, bottom)
        oval.set(cx - r, bottom - r, cx + r, bottom + r); path.arcTo(oval, 0f, 180f)
        path.lineTo(cx - r, top)
        oval.set(cx - r, top - r, cx + r, top + r); path.arcTo(oval, 180f, 90f)
        empty.strokeWidth = stroke
        fill.strokeWidth = stroke
        c.drawPath(path, empty)
        if (fraction <= 0f) return
        measure.setPath(path, false)
        part.reset()
        measure.getSegment(0f, measure.length * fraction.coerceAtMost(1f), part, true)
        c.drawPath(part, fill)
    }
}

/**
 * Phone battery. [capsule] (Nayl home, owner round 4: it did not match the music bubble under it): drawn like that
 * bubble, a black capsule with the same rim, its edge the charge ring (same width and empty colour), % in the middle.
 */
class BatteryRingView(context: Context, private val capsule: Boolean = false) : View(context) {
    var percent: Int = -1
        set(value) { if (field != value) { field = value; invalidate(); contentDescription = "$value%" } }
    /** From the battery broadcast (owner 2026-12-09, item 33): a bolt inside the ring while charging. */
    var charging: Boolean = false
        set(value) { if (field != value) { field = value; invalidate() } }
    private val bolt = Path()

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true }
    private val box = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    private val fillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 255, 255, 255); style = Paint.Style.STROKE }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = RingStyle.EMPTY }
    private val ring = Path()
    private val ringPart = Path()

    override fun onDraw(c: Canvas) {
        if (percent < 0 || width == 0) return
        if (capsule) return drawCapsule(c)
        val d = height.toFloat()
        val stroke = RingStyle.STROKE_DP * resources.displayMetrics.density // same as the music bubble's ring
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val left = if (rtl) width - d else 0f
        box.set(left + stroke / 2, stroke / 2, left + d - stroke / 2, d - stroke / 2)
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        arc.color = Color.parseColor(if (percent <= 15) "#FF453A" else if (percent <= 30) "#FF9F0A" else "#30D158")
        c.drawOval(box, track)
        c.drawArc(box, -90f, 360f * percent.coerceIn(0, 100) / 100f, false, arc)
        if (charging) {
            // Centred, 45 % of the inner diameter, the number's colour, still.
            val s = (d - 2 * stroke) * 0.45f
            val x0 = box.centerX() - s / 2f
            val y0 = d / 2f - s / 2f
            bolt.reset()
            bolt.moveTo(x0 + s * 0.62f, y0)
            bolt.lineTo(x0 + s * 0.12f, y0 + s * 0.58f)
            bolt.lineTo(x0 + s * 0.48f, y0 + s * 0.58f)
            bolt.lineTo(x0 + s * 0.36f, y0 + s)
            bolt.lineTo(x0 + s * 0.88f, y0 + s * 0.40f)
            bolt.lineTo(x0 + s * 0.52f, y0 + s * 0.40f)
            bolt.close()
            c.drawPath(bolt, label)
        }
        label.textSize = d * 0.66f
        label.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val x = if (rtl) width - d - d * 0.25f else d + d * 0.25f
        c.drawText("$percent%", x, d / 2f - (label.descent() + label.ascent()) / 2f, label)
    }

    private fun drawCapsule(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density
        val stroke = RingStyle.STROKE_DP * density
        c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, fillBg)
        rim.strokeWidth = density
        c.drawRoundRect(density / 2, density / 2, w - density / 2, h - density / 2, h / 2, h / 2, rim)
        arc.color = Color.parseColor(if (percent <= 15) "#FF453A" else if (percent <= 30) "#FF9F0A" else "#30D158")
        // RingStyle draws upright capsules: turned a quarter, the charge starts at the left end and runs over the top.
        c.save()
        c.translate(0f, h)
        c.rotate(-90f)
        RingStyle.drawCapsule(c, h, w, stroke, percent.coerceIn(0, 100) / 100f, empty, arc, ring, ringPart)
        c.restore()
        label.textSize = h * 0.48f
        label.textAlign = Paint.Align.LEFT
        val text = "$percent%"
        val s = if (charging) label.textSize * 0.8f else 0f
        val gap = if (charging) s * 0.25f else 0f
        var x = (w - (label.measureText(text) + s + gap)) / 2f
        val base = h / 2f - (label.descent() + label.ascent()) / 2f
        if (charging) {
            val y0 = h / 2f - s / 2f
            bolt.reset()
            bolt.moveTo(x + s * 0.62f, y0)
            bolt.lineTo(x + s * 0.12f, y0 + s * 0.58f)
            bolt.lineTo(x + s * 0.48f, y0 + s * 0.58f)
            bolt.lineTo(x + s * 0.36f, y0 + s)
            bolt.lineTo(x + s * 0.88f, y0 + s * 0.40f)
            bolt.lineTo(x + s * 0.52f, y0 + s * 0.40f)
            bolt.close()
            c.drawPath(bolt, label)
            x += s + gap
        }
        c.drawText(text, x, base, label)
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
