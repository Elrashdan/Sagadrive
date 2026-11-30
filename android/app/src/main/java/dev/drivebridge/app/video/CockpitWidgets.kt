package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.cos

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
    const val TEXT_2 = "#94A3B8"
    const val TEXT_3 = "#64748B"
    const val AMBER = "#F59E0B"
    const val AMBER_BG = "#33260A"
    const val RED = "#EF4444"
    const val GREEN = "#10B981"
}

enum class PoiKind(val labelAr: String, val labelEn: String, val overpass: String, val color: String) {
    FUEL("أقرب بنزينة", "Nearest fuel", "[amenity=fuel]", "#22C55E"),
    SERVICE("صيانة قريبة", "Car service", "[shop=car_repair]", "#38BDF8"),
    CAFE("كافيه", "Café", "[amenity=cafe]", "#F59E0B"),
}

data class Poi(val name: String, val lat: Double, val lng: Double, val kind: PoiKind)

/**
 * Nearby places and road speed limits from OpenStreetMap's free Overpass API (no API key), the
 * same source the web prototype used. All calls are background, best effort, and rate-limited.
 */
class NearbyPlacesService {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var lastLimitQueryAt = 0L
    @Volatile private var lastLimitLat = 0.0
    @Volatile private var lastLimitLng = 0.0

    fun findNearby(lat: Double, lng: Double, kind: PoiKind, onResult: (List<Poi>) -> Unit) {
        scope.launch {
            val q = "[out:json][timeout:10];node${kind.overpass}(around:4000,$lat,$lng);out 12;"
            val list = runCatching {
                val arr = query(q).getJSONArray("elements")
                (0 until arr.length()).map { i ->
                    val e = arr.getJSONObject(i)
                    val tags = e.optJSONObject("tags")
                    val name = tags?.optString("name:ar")?.takeIf { it.isNotBlank() }
                        ?: tags?.optString("name")?.takeIf { it.isNotBlank() }
                        ?: kind.labelAr
                    Poi(name, e.getDouble("lat"), e.getDouble("lon"), kind)
                }.sortedBy { distanceScore(lat, lng, it.lat, it.lng) }
            }.getOrDefault(emptyList())
            onResult(list)
        }
    }

    /** Max speed of the closest road, refreshed at most every 30 s or after ~150 m of driving. */
    fun maybeRefreshSpeedLimit(lat: Double, lng: Double, onResult: (Int?) -> Unit) {
        val now = System.currentTimeMillis()
        val moved = abs(lat - lastLimitLat) + abs(lng - lastLimitLng) > 0.0015
        if (now - lastLimitQueryAt < 30_000L && !moved) return
        lastLimitQueryAt = now
        lastLimitLat = lat
        lastLimitLng = lng
        scope.launch {
            val q = "[out:json][timeout:8];way(around:25,$lat,$lng)[highway][maxspeed];out tags 1;"
            val limit = runCatching {
                val arr = query(q).getJSONArray("elements")
                if (arr.length() == 0) null
                else arr.getJSONObject(0).getJSONObject("tags").optString("maxspeed")
                    .takeWhile { it.isDigit() }.toIntOrNull()
            }.getOrNull()
            onResult(limit)
        }
    }

    private fun query(q: String): JSONObject {
        val url = URL("https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(q, "UTF-8"))
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "ProtonDirectDrive/1.2")
        }
        try {
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun distanceScore(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val dx = (bLng - aLng) * cos(Math.toRadians(aLat))
        val dy = bLat - aLat
        return dx * dx + dy * dy
    }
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
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        ring.color = Color.parseColor(if (overLimit) "#DC2626" else Pd.RED)
        canvas.drawCircle(cx, cy, r, ring)
        canvas.drawCircle(cx, cy, r * 0.78f, face)
        val label = limitKmh?.toString() ?: "--"
        text.textSize = r * if (label.length >= 3) 0.62f else 0.78f
        canvas.drawText(label, cx, cy + text.textSize * 0.36f, text)
    }
}

/** Apple CarPlay-like dark palette (system dark colours). */
object Cp {
    const val BAR = "#1C1C1E"
    const val CARD = "#1C1C1E"
    const val CARD_2 = "#2C2C2E"
    const val TEXT_2 = "#8E8E93"
    const val BLUE = "#0A84FF"
    const val GREEN = "#30D158"
    const val RED = "#FF453A"
    const val ORANGE = "#FF9F0A"
    const val MAPS = "#34A853"
}
