package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import java.io.File

/**
 * Dashboard wallpaper, chosen on the phone (like Android Auto's wallpaper picker):
 * one of the built-in Proton wallpapers, a photo from the gallery, or the phone wallpaper.
 */
object DashboardWallpaper {
    private const val PREFS = "dashboard_wallpaper"
    private const val KEY = "choice"
    const val CUSTOM = "custom"
    /** The owner's 1.27.0 drawing: blue and violet waves with a teal band. Earlier choices stay as they were. */
    const val DEFAULT = "waves"
    const val CUSTOM_FILE = "dashboard_wallpaper.jpg"

    data class BuiltIn(val id: String, val nameAr: String, val nameEn: String)

    val builtIns = listOf(
        BuiltIn("waves", "موجات", "Waves"),
        BuiltIn("night", "ليل", "Night"),
        BuiltIn("dusk", "غروب", "Dusk"),
        BuiltIn("graphite", "جرافيت", "Graphite"),
        BuiltIn("aurora", "شفق", "Aurora"),
        BuiltIn("sapphire", "ياقوت الليل", "Sapphire"),
        BuiltIn("carbon", "كربون غير لامع", "Matte Carbon"),
        BuiltIn("mesh", "تدرّج شبكي", "Mesh"),
        BuiltIn("oled", "أسود OLED", "OLED Black"),
    )

    fun choice(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, DEFAULT) ?: DEFAULT

    fun setChoice(context: Context, id: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, id).apply()
    }

    fun customFile(context: Context) = File(context.filesDir, CUSTOM_FILE)

    /** Listens for wallpaper changes made on the phone while the dashboard is on the car screen. */
    fun listen(context: Context, onChange: () -> Unit): () -> Unit {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onChange() }
        prefs.registerOnSharedPreferenceChangeListener(l)
        return { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    /** The wallpaper, centre-cropped to exactly [w]x[h]. */
    fun load(context: Context, w: Int, h: Int): Bitmap {
        val id = choice(context)
        if (id == CUSTOM) {
            val f = customFile(context)
            val bmp = runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            if (bmp != null) return centerCrop(bmp, w, h)
        }
        return generate(id, w, h)
    }

    /** Built-in wallpapers are painted in code: soft light blobs on a deep base (no image files). */
    fun generate(id: String, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(2), h.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (id == "oled") {
            c.drawColor(Color.BLACK)
            return bmp
        }
        if (id == "carbon") {
            drawCarbon(c, w, h)
            return bmp
        }
        if (id == "waves") {
            drawWaves(c, w, h)
            return bmp
        }
        val (base, blobs) = when (id) {
            "sapphire" -> "#030817" to listOf(
                Blob(0.3f, 0.15f, 0.7f, "#0F2A6B"), Blob(0.8f, 0.7f, 0.75f, "#152E7A"), Blob(0.5f, 1.0f, 0.5f, "#0A1A45"),
            )
            "mesh" -> "#0B0B14" to listOf(
                Blob(0.05f, 0.1f, 0.6f, "#3B1D6E"), Blob(0.95f, 0.15f, 0.55f, "#0E5A73"),
                Blob(0.1f, 0.95f, 0.55f, "#0D4F3C"), Blob(0.9f, 0.9f, 0.6f, "#6B1E3A"),
            )
            "dusk" -> "#140B1F" to listOf(
                Blob(0.18f, 0.25f, 0.75f, "#B4366B"), Blob(0.85f, 0.85f, 0.8f, "#F28A3B"), Blob(0.6f, 0.15f, 0.5f, "#5B2A86"),
            )
            "graphite" -> "#0E1012" to listOf(
                Blob(0.25f, 0.2f, 0.8f, "#4A5560"), Blob(0.85f, 0.9f, 0.7f, "#2A3038"), Blob(0.7f, 0.3f, 0.45f, "#8A96A3"),
            )
            "aurora" -> "#06131A" to listOf(
                Blob(0.2f, 0.75f, 0.8f, "#0E9F8A"), Blob(0.75f, 0.2f, 0.75f, "#2B6CD9"), Blob(0.55f, 0.55f, 0.45f, "#6CE3B5"),
            )
            else -> "#070B16" to listOf(
                Blob(0.15f, 0.2f, 0.8f, "#1E4FD9"), Blob(0.9f, 0.85f, 0.85f, "#0B8FA8"), Blob(0.65f, 0.25f, 0.45f, "#5B3FD1"),
            )
        }
        c.drawColor(Color.parseColor(base))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val diag = Math.hypot(w.toDouble(), h.toDouble()).toFloat()
        blobs.forEach { b ->
            val col = Color.parseColor(b.color)
            p.shader = RadialGradient(
                b.x * w, b.y * h, b.r * diag * 0.55f,
                intArrayOf(Color.argb(200, Color.red(col), Color.green(col), Color.blue(col)), Color.argb(0, Color.red(col), Color.green(col), Color.blue(col))),
                null, Shader.TileMode.CLAMP,
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        return bmp
    }

    /** Matte carbon-fibre weave: small alternating twill tiles with a soft top-down vignette. */
    private fun drawCarbon(c: Canvas, w: Int, h: Int) {
        c.drawColor(Color.parseColor("#0C0D0F"))
        val cell = (minOf(w, h) / 60).coerceAtLeast(6)
        val light = Paint().apply { color = Color.parseColor("#17191C") }
        val dark = Paint().apply { color = Color.parseColor("#0F1012") }
        var y = 0
        var row = 0
        while (y < h) {
            var x = 0
            var col = 0
            while (x < w) {
                val p = if ((row + col) % 2 == 0) light else dark
                // Two half-cells per tile, offset per row, read as a twill weave.
                c.drawRect(x.toFloat(), y.toFloat(), (x + cell).toFloat(), (y + cell / 2).toFloat(), p)
                c.drawRect(x.toFloat(), (y + cell / 2).toFloat(), (x + cell).toFloat(), (y + cell).toFloat(), if (p === light) dark else light)
                x += cell
                col++
            }
            y += cell
            row++
        }
        val v = Paint(Paint.ANTI_ALIAS_FLAG)
        v.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.argb(40, 255, 255, 255), Color.argb(160, 0, 0, 0), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), v)
    }

    /** Deep blue base, soft light from the top left, then three wide waves: violet, blue, teal. */
    private fun drawWaves(c: Canvas, w: Int, h: Int) {
        val fw = w.toFloat()
        val fh = h.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, fw, fh, intArrayOf(Color.parseColor("#1B2A8C"), Color.parseColor("#1A1F6E"), Color.parseColor("#0E2A5E")), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, fw, fh, p)
        // One wave: a band whose top edge is a smooth S-curve across the screen, filled down to the bottom.
        fun wave(y0: Float, y1: Float, y2: Float, y3: Float, top: String, bottom: String) {
            val path = android.graphics.Path().apply {
                moveTo(0f, y0 * fh)
                cubicTo(fw * 0.3f, y1 * fh, fw * 0.6f, y2 * fh, fw, y3 * fh)
                lineTo(fw, fh)
                lineTo(0f, fh)
                close()
            }
            p.shader = LinearGradient(0f, minOf(y0, y1, y2, y3) * fh, 0f, fh, Color.parseColor(top), Color.parseColor(bottom), Shader.TileMode.CLAMP)
            c.drawPath(path, p)
        }
        wave(0.30f, 0.05f, 0.55f, 0.10f, "#C05A4FD6", "#C0233A9E")
        wave(0.62f, 0.38f, 0.82f, 0.30f, "#D02D6FD0", "#D0163A86")
        wave(0.85f, 0.62f, 0.95f, 0.55f, "#D01FA3A8", "#D0105E7A")
        p.shader = RadialGradient(fw * 0.15f, fh * 0.1f, fw * 0.6f, Color.argb(70, 160, 170, 255), Color.argb(0, 160, 170, 255), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, fw, fh, p)
    }

    private data class Blob(val x: Float, val y: Float, val r: Float, val color: String)

    fun centerCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val sw = (w / scale).toInt().coerceAtMost(src.width)
        val sh = (h / scale).toInt().coerceAtMost(src.height)
        val sx = (src.width - sw) / 2
        val sy = (src.height - sh) / 2
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}

/** Holds the sharp wallpaper and a heavily blurred copy used by every glass surface. */
class GlassSource {
    var sharp: Bitmap? = null
        private set
    var blurred: Bitmap? = null
        private set
    var width = 0
        private set
    var height = 0
        private set

    fun prepare(wallpaper: Bitmap) {
        sharp = wallpaper
        width = wallpaper.width
        height = wallpaper.height
        // Downscale 1/10, box-blur three passes: a cheap, very soft frosted blur.
        val sw = (width / 10).coerceAtLeast(8)
        val sh = (height / 10).coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(wallpaper, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        repeat(3) { boxBlur(px, sw, sh, 3) }
        small.setPixels(px, 0, sw, 0, 0, sw, sh)
        blurred = small
    }

    /** A small grab of the live map ([small], about 1/10 size) blurred, standing for a [fullWidth]×[fullHeight] view. */
    fun prepareSmall(small: Bitmap, fullWidth: Int, fullHeight: Int) {
        val b = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        repeat(2) { boxBlur(px, b.width, b.height, 2) }
        b.setPixels(px, 0, b.width, 0, 0, b.width, b.height)
        width = fullWidth
        height = fullHeight
        blurred = b
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        for (pass in 0..1) {
            val src = if (pass == 0) px else tmp
            val dst = if (pass == 0) tmp else px
            for (y in 0 until h) for (x in 0 until w) {
                var a = 0; var rr = 0; var g = 0; var b = 0; var n = 0
                for (k in -r..r) {
                    val xx = if (pass == 0) (x + k).coerceIn(0, w - 1) else x
                    val yy = if (pass == 0) y else (y + k).coerceIn(0, h - 1)
                    val c = src[yy * w + xx]
                    a += c ushr 24; rr += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF; n++
                }
                dst[y * w + x] = ((a / n) shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }
}

/**
 * "Liquid glass" background for any view: the blurred wallpaper slice behind the view, a dark
 * tint for legibility, a soft top highlight, and a thin bright rim.
 */
class GlassDrawable(
    private val host: View,
    private val source: GlassSource,
    private val rootProvider: () -> View?,
    private val radiusPx: Float,
    private val tintProvider: () -> Int = { Color.argb(110, 18, 20, 26) },
    private val rim: Boolean = true,
) : Drawable() {
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
    }
    private val path = Path()
    private val rect = RectF()
    private val blurRect = RectF()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        rect.set(bounds)
        path.reset()
        path.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
        highlightPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.top + rect.height() * 0.55f,
            Color.argb(34, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP,
        )
        rimPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            Color.argb(110, 255, 255, 255), Color.argb(18, 255, 255, 255), Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        canvas.save()
        canvas.clipPath(path)
        val blur = source.blurred
        val root = rootProvider()
        if (blur != null && root != null && source.width > 0) {
            var ox = 0f
            var oy = 0f
            var v: View? = host
            while (v != null && v !== root) {
                ox += v.left + v.translationX - v.scrollX
                oy += v.top + v.translationY - v.scrollY
                v = v.parent as? View
            }
            blurRect.set(-ox, -oy, -ox + source.width, -oy + source.height)
            canvas.drawBitmap(blur, null, blurRect, bmpPaint)
        }
        tintPaint.color = tintProvider()
        canvas.drawRect(rect, tintPaint)
        canvas.drawRect(rect, highlightPaint)
        canvas.restore()
        if (rim) {
            val inset = rimPaint.strokeWidth / 2f
            canvas.drawRoundRect(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset, radiusPx, radiusPx, rimPaint)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: android.graphics.Outline) {
        outline.setRoundRect(bounds, radiusPx)
    }
}
