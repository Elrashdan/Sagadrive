package dev.drivebridge.app.safety

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.telemetry.TelemetryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class LimitSource { ROAD, FALLBACK }

data class RadarPoint(val id: String, val lat: Double, val lng: Double, val maxSpeed: Int?, val user: Boolean)

data class RadarAlert(val point: RadarPoint, val distanceM: Int, val limitKmh: Int?)

data class RoadSafetyState(
    val speedKmh: Int = 0,
    val limitKmh: Int? = null,
    val limitSource: LimitSource = LimitSource.FALLBACK,
    val overLimit: Boolean = false,
    val radar: RadarAlert? = null,
    val camerasNearby: Int = 0,
    val tripMeters: Double = 0.0,
)

/**
 * Live road speed limit + Radarbot-style speed-camera alerts, all from OpenStreetMap (free, no key).
 *
 * - Speed limit: Overpass `way[highway][maxspeed]` around the car, cached per ~200 m grid cell in
 *   SQLite (works offline on roads already driven); untagged roads use the user's fallback limit.
 * - Cameras: Overpass `highway=speed_camera` nodes and `enforcement=maxspeed` relations within
 *   5 km, cached in SQLite, plus points the user saved. Only cameras AHEAD (±45° of the heading)
 *   raise an alert.
 */
object RoadSafetyEngine {
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(RoadSafetyState())
    val state: StateFlow<RoadSafetyState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var db: Db? = null
    private var telemetry: (() -> TelemetryState)? = null
    private var arabic: () -> Boolean = { true }
    private var started = false

    @Volatile private var cameras: List<RadarPoint> = emptyList()
    private var camFetchLat = 0.0
    private var camFetchLng = 0.0
    private var camFetchAt = 0L
    private val limitCells = HashMap<String, Int>() // -1 = untagged road
    private var lastLimitQueryAt = 0L
    private var limitInFlight = false
    @Volatile private var roadLimit: Int? = null

    // Alert bookkeeping
    private var announcedId: String? = null
    private var chimedNearId: String? = null
    private var lastOverChimeAt = 0L
    private var wasOver = false
    private var tripLat: Double? = null
    private var tripLng: Double? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull() }

    fun start(context: Context, telemetryProvider: () -> TelemetryState, isArabic: () -> Boolean) {
        if (started) return
        started = true
        appContext = context.applicationContext
        telemetry = telemetryProvider
        arabic = isArabic
        db = Db(context.applicationContext)
        io.launch { cameras = db?.loadCameras().orEmpty() }
        main.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            runCatching { step() }
            main.postDelayed(this, 1_000L)
        }
    }

    fun resetTrip() {
        _state.value = _state.value.copy(tripMeters = 0.0)
        tripLat = null
        tripLng = null
    }

    /** Saves a user radar point at the car's current position. Returns false without a fix. */
    fun markRadarHere(): Boolean {
        val t = telemetry?.invoke() ?: return false
        val lat = t.latitude ?: return false
        val lng = t.longitude ?: return false
        val p = RadarPoint("u-${System.currentTimeMillis()}", lat, lng, roadLimit, user = true)
        cameras = cameras + p
        io.launch { db?.saveCameras(listOf(p)) }
        return true
    }

    fun userPoints(): List<RadarPoint> = cameras.filter { it.user }

    fun deleteUserPoint(id: String) {
        cameras = cameras.filterNot { it.id == id }
        io.launch { db?.deleteCamera(id) }
    }

    private fun step() {
        val t = telemetry?.invoke() ?: return
        val prefs = DashboardPrefs.current
        val lat = t.latitude
        val lng = t.longitude
        val speed = t.speedKmh
        var trip = _state.value.tripMeters

        if (lat != null && lng != null) {
            val pl = tripLat
            val pg = tripLng
            if (pl != null && pg != null) {
                val d = haversine(pl, pg, lat, lng)
                if (d in 2.0..300.0) trip += d
            }
            tripLat = lat
            tripLng = lng
            if (t.isOnline) {
                maybeFetchCameras(lat, lng)
                maybeFetchLimit(lat, lng)
            }
            roadLimit = lookupCell(lat, lng)
        }

        val limit = roadLimit ?: prefs.fallbackLimitKmh
        val source = if (roadLimit != null) LimitSource.ROAD else LimitSource.FALLBACK
        val over = speed > limit + 3
        if (over && prefs.overspeedChime) {
            val now = System.currentTimeMillis()
            if (!wasOver || now - lastOverChimeAt > 10_000L) {
                lastOverChimeAt = now
                beep(ToneGenerator.TONE_PROP_BEEP2, 180)
            }
        }
        wasOver = over

        val alert = if (prefs.radarEnabled && lat != null && lng != null) findRadarAhead(lat, lng, t, prefs.radarLeadMeters) else null
        handleAlertAudio(alert, prefs.radarVoice, prefs.radarChime)

        val nearby = if (lat != null && lng != null) cameras.count { haversine(lat, lng, it.lat, it.lng) < 5_000 } else 0
        _state.value = RoadSafetyState(speed, limit, source, over, alert, nearby, trip)
    }

    private fun findRadarAhead(lat: Double, lng: Double, t: TelemetryState, leadM: Int): RadarAlert? {
        val moving = t.speedKmh >= 8
        var best: RadarAlert? = null
        for (c in cameras) {
            val d = haversine(lat, lng, c.lat, c.lng)
            if (d > leadM) continue
            if (moving) {
                val brg = bearing(lat, lng, c.lat, c.lng)
                if (angleDiff(brg, t.bearingDeg.toDouble()) > 45.0) continue
            } else continue // parked: no alerts (heading is unreliable when stopped)
            if (best == null || d < best.distanceM) {
                best = RadarAlert(c, d.roundToInt(), c.maxSpeed ?: roadLimit)
            }
        }
        return best
    }

    private fun handleAlertAudio(alert: RadarAlert?, voice: Boolean, chime: Boolean) {
        if (alert == null) {
            announcedId = null
            chimedNearId = null
            return
        }
        val id = alert.point.id
        if (announcedId != id) {
            announcedId = id
            if (chime) beep(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350)
            if (voice) speak(announcement(alert))
        } else if (alert.distanceM < 150 && chimedNearId != id) {
            chimedNearId = id
            if (chime) beep(ToneGenerator.TONE_PROP_BEEP, 220)
        }
    }

    fun announcement(alert: RadarAlert): String {
        val d = (alert.distanceM / 50) * 50
        val lim = alert.limitKmh
        return if (arabic()) {
            "تحذير: رادار ثابت بعد $d متر" + (lim?.let { "، السرعة القصوى $it" } ?: "")
        } else {
            "Speed camera in $d meters" + (lim?.let { ", limit $it" } ?: "")
        }
    }

    private fun speak(text: String) {
        val ctx = appContext ?: return
        if (tts == null) {
            tts = TextToSpeech(ctx) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.language = if (arabic()) Locale("ar") else Locale.US
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "radar")
                }
            }
            return
        }
        if (!ttsReady) return
        tts?.language = if (arabic()) Locale("ar") else Locale.US
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "radar")
    }

    /** Reads [text] aloud (used by notifications "Read aloud"). */
    fun readAloud(text: String) = speak(text)

    private fun beep(toneType: Int, ms: Int) {
        runCatching { tone?.startTone(toneType, ms) }
    }

    // ------------------------------------------------------------------ Overpass

    private fun maybeFetchCameras(lat: Double, lng: Double) {
        val now = System.currentTimeMillis()
        val moved = haversine(lat, lng, camFetchLat, camFetchLng) > 2_000
        if (!moved && now - camFetchAt < 30 * 60_000L) return
        camFetchAt = now
        camFetchLat = lat
        camFetchLng = lng
        io.launch {
            val q = "[out:json][timeout:15];(" +
                "node[\"highway\"=\"speed_camera\"](around:5000,$lat,$lng);" +
                "relation[\"type\"=\"enforcement\"][\"enforcement\"=\"maxspeed\"](around:5000,$lat,$lng);" +
                ");out center tags;"
            val found = runCatching {
                val arr = overpass(q).getJSONArray("elements")
                (0 until arr.length()).mapNotNull { i ->
                    val e = arr.getJSONObject(i)
                    val la = if (e.has("lat")) e.getDouble("lat") else e.optJSONObject("center")?.optDouble("lat") ?: return@mapNotNull null
                    val lo = if (e.has("lon")) e.getDouble("lon") else e.optJSONObject("center")?.optDouble("lon") ?: return@mapNotNull null
                    val ms = e.optJSONObject("tags")?.optString("maxspeed")?.takeWhile { it.isDigit() }?.toIntOrNull()
                    RadarPoint("osm-${e.optString("type")}-${e.optLong("id")}", la, lo, ms, user = false)
                }
            }.getOrNull() ?: return@launch
            db?.saveCameras(found)
            val byId = LinkedHashMap<String, RadarPoint>()
            cameras.forEach { byId[it.id] = it }
            found.forEach { byId[it.id] = it }
            cameras = byId.values.toList()
        }
    }

    private fun cellKey(lat: Double, lng: Double) = "${floor(lat * 500).toLong()}_${floor(lng * 500).toLong()}"

    private fun lookupCell(lat: Double, lng: Double): Int? {
        val v = limitCells[cellKey(lat, lng)] ?: return roadLimit.takeIf { limitInFlight }
        return v.takeIf { it > 0 }
    }

    private fun maybeFetchLimit(lat: Double, lng: Double) {
        val key = cellKey(lat, lng)
        if (limitCells.containsKey(key) || limitInFlight) return
        val now = System.currentTimeMillis()
        if (now - lastLimitQueryAt < 6_000L) return
        lastLimitQueryAt = now
        limitInFlight = true
        io.launch {
            val cached = db?.loadCell(key)
            val value = cached ?: runCatching {
                val q = "[out:json][timeout:8];way(around:35,$lat,$lng)[\"highway\"][\"maxspeed\"];out tags 3;"
                val arr = overpass(q).getJSONArray("elements")
                if (arr.length() == 0) -1
                else arr.getJSONObject(0).getJSONObject("tags").optString("maxspeed").takeWhile { it.isDigit() }.toIntOrNull() ?: -1
            }.getOrNull()
            main.post {
                limitInFlight = false
                if (value != null) {
                    limitCells[key] = value
                    if (cached == null) io.launch { db?.saveCell(key, value) }
                }
            }
        }
    }

    private fun overpass(q: String): JSONObject {
        val url = URL("https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(q, "UTF-8"))
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "ProtonDirectDrive/1.6")
        }
        try {
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------ geometry

    fun haversine(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun bearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lng2 - lng1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    fun angleDiff(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180) 360 - d else d
    }

    // ------------------------------------------------------------------ SQLite cache

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "road_safety.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE cameras(id TEXT PRIMARY KEY, lat REAL, lng REAL, maxspeed INTEGER, user INTEGER, at INTEGER)")
            db.execSQL("CREATE TABLE cells(cell TEXT PRIMARY KEY, lim INTEGER, at INTEGER)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

        fun loadCameras(): List<RadarPoint> = readableDatabase.rawQuery("SELECT id,lat,lng,maxspeed,user FROM cameras", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(RadarPoint(c.getString(0), c.getDouble(1), c.getDouble(2), if (c.isNull(3)) null else c.getInt(3), c.getInt(4) == 1))
                }
            }
        }

        fun saveCameras(list: List<RadarPoint>) {
            val w = writableDatabase
            w.beginTransaction()
            try {
                list.forEach { p ->
                    w.insertWithOnConflict("cameras", null, ContentValues().apply {
                        put("id", p.id); put("lat", p.lat); put("lng", p.lng)
                        if (p.maxSpeed != null) put("maxspeed", p.maxSpeed) else putNull("maxspeed")
                        put("user", if (p.user) 1 else 0); put("at", System.currentTimeMillis())
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                }
                w.setTransactionSuccessful()
            } finally {
                w.endTransaction()
            }
        }

        fun deleteCamera(id: String) {
            writableDatabase.delete("cameras", "id=?", arrayOf(id))
        }

        /** Cached limit for a cell, valid for 7 days (-1 = untagged road). */
        fun loadCell(cell: String): Int? = readableDatabase.rawQuery(
            "SELECT lim FROM cells WHERE cell=? AND at>?",
            arrayOf(cell, (System.currentTimeMillis() - 7L * 86_400_000L).toString()),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else null }

        fun saveCell(cell: String, lim: Int) {
            writableDatabase.insertWithOnConflict("cells", null, ContentValues().apply {
                put("cell", cell); put("lim", lim); put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}
