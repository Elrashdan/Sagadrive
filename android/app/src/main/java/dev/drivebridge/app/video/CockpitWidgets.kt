package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import dev.drivebridge.app.R

/** Colors of the Proton : Direct Drive cockpit (matches the AI Studio web design: slate + cyan). */
object Pd {
    val BG = Color.parseColor("#060B13")
    const val CARD = "#0F1724"
    const val CARD_STROKE = "#1C2A3B"
    const val CHIP = "#162232"
    const val CYAN = "#06B6D4"
    const val CYAN_LIGHT = "#22D3EE"
    const val INK_ON_CYAN = "#041018"
    const val TEXT = "#F1F5F9"
    const val TEXT_2 = "#B4BFD0"
    const val TEXT_3 = "#64748B"
    const val AMBER = "#F59E0B"
    const val AMBER_BG = "#33260A"
    const val RED = "#EF4444"
    const val GREEN = "#10B981"
}

enum class PoiKind(val labelAr: String, val labelEn: String, val osmTag: String, val color: String, val shortAr: String, val shortEn: String, val icon: Int) {
    FUEL("أقرب محطة وقود", "Nearest fuel", "amenity:fuel", "#22C55E", "وقود", "Fuel", R.drawable.ic_pd_fuel),
    SERVICE("صيانة قريبة", "Car service", "shop:car_repair", "#38BDF8", "صيانة", "Service", R.drawable.ic_pd_service),
    CAFE("مقهى", "Café", "amenity:cafe", "#F59E0B", "مقهى", "Café", R.drawable.ic_pd_cafe),
}

/**
 * [kind] is null for a searched place; [area] = street / district, for telling namesakes apart; [type] = Photon's
 * result type (house, street, locality, district, city, ...; "" when unknown).
 */
data class Poi(val name: String, val lat: Double, val lng: Double, val kind: PoiKind?, val area: String = "", val type: String = "") {
    /** A street or an area, not a point: its coordinates are only somewhere inside it (owner 2026-12-09). */
    val roughly: Boolean get() = type in setOf("street", "locality", "district", "city", "county", "state", "country")
}

/** Round road-sign style speed-limit badge (red ring, white face); shows "--" when unknown. */
class SpeedLimitBadgeView(context: Context) : View(context) {
    var limitKmh: Int? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    /** Not posted on the map: the usual limit for this kind of road, drawn with a dashed ring. */
    var estimated: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var overLimit: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(Pd.RED) }
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        typeface = CarType.bold(context)
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        ring.color = Color.parseColor(if (overLimit) "#DC2626" else Pd.RED)
        canvas.drawCircle(cx, cy, r, if (estimated) face else ring)
        if (estimated) {
            ring.style = Paint.Style.STROKE
            ring.strokeWidth = r * 0.2f
            ring.pathEffect = android.graphics.DashPathEffect(floatArrayOf(r * 0.28f, r * 0.2f), 0f)
            canvas.drawCircle(cx, cy, r * 0.86f, ring)
            ring.style = Paint.Style.FILL
            ring.pathEffect = null
        }
        canvas.drawCircle(cx, cy, r * 0.76f, face)
        // Owner 2026-12-09: an estimate must look like one (dashed ring and a leading tilde), unknown is a dash.
        val label = limitKmh?.let { if (estimated) "~$it" else "$it" } ?: "–"
        text.textSize = r * when { label.length >= 4 -> 0.5f; label.length == 3 -> 0.62f; else -> 0.78f }
        canvas.drawText(label, cx, cy + text.textSize * 0.36f, text)
    }
}

/** Apple CarPlay-like dark palette (system dark colours). */
object Cp {
    const val BAR = "#1C1C1E"
    const val CARD = "#1C1C1E"
    const val CARD_2 = "#2C2C2E"
    const val TEXT_2 = "#B4BBC7"
    const val BLUE = "#0A84FF"
    const val GREEN = "#30D158"
    const val RED = "#FF453A"
    const val ORANGE = "#FF9F0A"
    const val MAPS = "#34A853"
}
