package dev.drivebridge.app.safety

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.telemetry.TelemetryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** ROAD = the sign's value from the map, ESTIMATE = usual limit for this kind of road, UNKNOWN = no alerts. */
enum class LimitSource { ROAD, ESTIMATE, UNKNOWN }

enum class RadarKind(val ar: String, val en: String) {
    FIXED("رادار سرعة ثابت", "Speed camera"),
    SIGNAL("كاميرا إشارة مرور", "Red-light camera"),
    SECTION("رادار متوسط السرعة", "Average-speed camera"),
    OTHER("كاميرا مخالفات", "Traffic camera"),
    SAVED("رادار محفوظ", "Saved camera"),
    ;

    companion object {
        /** OpenStreetMap `enforcement=*`; a plain speed-camera node has none. */
        fun fromOsm(enforcement: String?) = when (enforcement) {
            null, "", "maxspeed" -> FIXED
            "traffic_signals" -> SIGNAL
            "average_speed" -> SECTION
            else -> OTHER
        }
    }
}

data class RadarPoint(
    val id: String, val lat: Double, val lng: Double, val maxSpeed: Int?, val user: Boolean,
    val kind: RadarKind = if (user) RadarKind.SAVED else RadarKind.FIXED,
)

data class RadarAlert(val point: RadarPoint, val distanceM: Int, val limitKmh: Int?)

data class RoadSafetyState(
    val speedKmh: Int = 0,
    val limitKmh: Int? = null,
    val limitSource: LimitSource = LimitSource.UNKNOWN,
    val roadName: String = "",
    val overLimit: Boolean = false,
    val radar: RadarAlert? = null,
    /** The warning capsule: only for a few seconds when a camera is first announced. */
    val radarShown: Boolean = false,
    /** The car's place on its road, for drawing. */
    val snap: RoadSnap? = null,
    val camerasNearby: Int = 0,
    val tripMeters: Double = 0.0,
)

class RoadSnap(val lat: Double, val lng: Double, val bearing: Double, val fixMs: Long)

/** In front of the car and near its line, not on the next street: [off] degrees from the heading. */
internal fun cameraAhead(distanceM: Double, off: Double) = off <= 45.0 && distanceM * sin(Math.toRadians(off)) <= 60 + 0.1 * distanceM

internal fun parseCameras(lines: Sequence<String>): List<RadarPoint> = lines.mapNotNull { line ->
    val p = line.split(',')
    RadarPoint("osm-node-${p[0]}", p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null, p.getOrNull(2)?.toDoubleOrNull() ?: return@mapNotNull null, p.getOrNull(3)?.toIntOrNull(), user = false)
}.toList()

internal fun radarAnnouncement(alert: RadarAlert, speedKmh: Int, ar: Boolean): String {
    val d = (alert.distanceM / 50 * 50).coerceAtLeast(50)
    val lim = alert.limitKmh
    val over = lim != null && speedKmh > lim + 3
    return if (ar) {
        "انتبه، ${alert.point.kind.ar} ${dev.drivebridge.app.nav.NavText.spokenDistance(d.toDouble(), true)}" + (lim?.let { "، السرعة القصوى $it" } ?: "") + if (over) "، خفّف السرعة" else ""
    } else {
        "${alert.point.kind.en} in $d meters" + (lim?.let { ", limit $it" } ?: "") + if (over) ", slow down" else ""
    }
}

/**
 * Live road speed limit + Radarbot-style speed-camera alerts, all from OpenStreetMap (free, no key).
 *
 * - Speed limit: every main road in the surrounding ~3 km square is downloaded once (kept 30 days in
 *   SQLite, works offline), and [RoadTracker] follows the one being driven. Roads without a tagged limit
 *   show the usual limit of their class (the city limit inside cities) and never alert.
 * - Cameras: Egypt's are shipped in assets/cameras_eg.csv (works offline), refreshed from Overpass
 *   within 5 km and cached in SQLite, plus points the user saved. Only cameras AHEAD (±45° of the
 *   heading, close to its line) raise an alert: spoken kind and distance once, then [RadarBeeper] near it.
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
    private val roadCells = java.util.concurrent.ConcurrentHashMap<String, List<RoadWay>>()
    private val cellsInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val cellRetryAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tracker = RoadTracker()
    private var road: RoadWay? = null
    private var match: RoadTracker.Match? = null
    private var snap: RoadSnap? = null
    private var inCity = false
    private var lastMatchMs = 0L
    private var lastFixMs = 0L
    private var lastStepMs = 0L
    private val postedLimit: Int? get() = road?.let { corrected(it) ?: it.maxSpeed }

    /**
     * Owner 2026-12-07: the Ring Road and the Suez road showed 60/80 where 90–120 is posted. The map tags the limit
     * on some pieces of a road and not on others; a piece without it now takes the limit posted on the other pieces
     * of the same named road nearby (shown as a guess: it never sounds the over-speed alert).
     */
    private val namedLimit: Int? get() = road?.let { RoadMatcher.limitFromSameRoad(it, nearbyWays()) }

    /** Without the roads around (backup lookup) there is no telling city from highway, so no guess. */
    private val roadLimit: Int? get() = postedLimit ?: namedLimit ?: road?.takeIf { it.pts.isNotEmpty() }?.let { w ->
        RoadMatcher.estimate(w.highway)?.let { if (inCity) minOf(it, RoadMatcher.cityLimit(w.highway)) else it }
    }

    private fun nearbyWays(): List<RoadWay> {
        val r = road ?: return emptyList()
        if (r.pts.size < 2) return emptyList()
        val row = floor(r.pts[0] / CELL_DEG).toInt()
        val col = floor(r.pts[1] / CELL_DEG).toInt()
        val out = ArrayList<RoadWay>()
        for (dr in -1..1) for (dc in -1..1) roadCells["${row + dr}_${col + dc}"]?.let { out += it }
        return out
    }
    private val corrections by lazy { appContext?.getSharedPreferences("limit_corrections", Context.MODE_PRIVATE) }

    /** A named road is corrected along its whole length (the map splits it into many short pieces). */
    private fun correctionKey(w: RoadWay) = if (w.name.isBlank()) "id:${w.id}" else "${w.highway}:${w.name}"
    private fun corrected(w: RoadWay): Int? = corrections?.getInt(correctionKey(w), 0)?.takeIf { it > 0 }

    /** The driver taps the sign when the map is wrong: next usual limit, and after 120 back to the map's own. */
    fun correctLimit(): String {
        val w = road ?: return if (arabic()) "لا يوجد طريق معروف هنا بعد" else "No known road here yet"
        val steps = listOf(40, 50, 60, 70, 80, 90, 100, 110, 120)
        val next = if (corrected(w) == 120) null else steps.firstOrNull { it > (roadLimit ?: 0) } ?: steps.first()
        corrections?.edit()?.apply { if (next == null) remove(correctionKey(w)) else putInt(correctionKey(w), next) }?.apply()
        return when {
            next == null -> if (arabic()) "تم الرجوع إلى حد الخريطة" else "Back to the map's limit"
            arabic() -> "حد السرعة لهذا الطريق: $next كم/س"
            else -> "Limit for this road: $next km/h"
        }
    }

    private var limitBefore: Pair<String, Int>? = null // road and its correction (0 = none) before the driver started changing it

    fun beginLimitEdit() {
        limitBefore = road?.let { correctionKey(it) to (corrected(it) ?: 0) }
    }

    fun undoLimitEdit() {
        val (key, value) = limitBefore ?: return
        corrections?.edit()?.apply { if (value == 0) remove(key) else putInt(key, value) }?.apply()
    }

    // Alert bookkeeping
    private var announced: RadarPoint? = null
    private var announcedSeenAt = 0L
    private val otherSideLogged = HashSet<String>()
    private var shownAlert: RadarAlert? = null
    private var shownAt = 0L
    private var beeper: RadarBeeper? = null
    private var chiming = false
    private var firstWarnM = 0 // where the first warning of [announced] was given
    private var secondFor: String? = null // the camera whose second warning was given
    private var demoStart = 0L
    private var lastOverChimeAt = 0L
    private var wasOver = false
    private var overSince = 0L
    private var tripLat: Double? = null
    private var tripLng: Double? = null

    // Effectiveness lines in the app log (Settings → logs), read after a real drive.
    private val safetyLog = SafetyLog { line -> (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Safety", line) }

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    fun start(context: Context, telemetryProvider: () -> TelemetryState, isArabic: () -> Boolean) {
        if (started) return
        started = true
        appContext = context.applicationContext
        telemetry = telemetryProvider
        arabic = isArabic
        db = Db(context.applicationContext)
        beeper = RadarBeeper { talking }
        io.launch {
            val byId = LinkedHashMap<String, RadarPoint>()
            runCatching { context.assets.open("cameras_eg.csv").bufferedReader().useLines { parseCameras(it) } }.getOrDefault(emptyList()).forEach { byId[it.id] = it }
            db?.loadCameras().orEmpty().forEach { byId[it.id] = it }
            cameras.forEach { byId[it.id] = it }
            cameras = byId.values.toList()
        }
        main.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            runCatching { step() }
            main.postDelayed(this, 250L) // a new GPS fix is used at once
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

    /** Settings' "Try it": a pretend camera comes closer for 15 seconds. */
    fun playDemo() {
        announced = null
        demoStart = System.currentTimeMillis()
    }

    private fun demoAlert(leadM: Int): RadarAlert? {
        val left = 1.0 - (System.currentTimeMillis() - demoStart) / 15_000.0
        return if (left <= 0) null else RadarAlert(RadarPoint("demo", 0.0, 0.0, 60, user = false), (leadM * left).roundToInt(), 60)
    }

    fun userPoints(): List<RadarPoint> = cameras.filter { it.user }

    /** Cameras within [radiusM] of a place, for the map's camera icons (owner 1.25.2: "like Radarbot"). */
    fun camerasNear(lat: Double, lng: Double, radiusM: Double): List<RadarPoint> {
        val dLat = radiusM / 111_320.0
        val dLng = dLat / cos(Math.toRadians(lat)).coerceAtLeast(0.2)
        val gone = hidden()
        return cameras.filter { abs(it.lat - lat) <= dLat && abs(it.lng - lng) <= dLng && it.id !in gone }
    }

    private val hiddenPrefs by lazy { appContext?.getSharedPreferences("radar_hidden", Context.MODE_PRIVATE) }

    /** Cameras the driver said are not there (long press on the camera card); a saved one of their own is deleted. */
    private fun hidden(): Set<String> = hiddenPrefs?.getStringSet("ids", null) ?: emptySet()

    /** The camera on screen is not there: never announce it again. Returns its id (for Undo), or null. */
    fun hideShownCamera(): String? {
        val c = (shownAlert?.point ?: return null).takeIf { it.id != "demo" } ?: return null
        hiddenPrefs?.edit()?.putStringSet("ids", hidden() + c.id)?.apply()
        (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Safety", "camera ${c.id} hidden by the driver (not there)")
        shownAlert = null
        announced = null
        beeper?.stop()
        _state.value = _state.value.copy(radar = null, radarShown = false)
        return c.id
    }

    fun unhideCamera(id: String) {
        hiddenPrefs?.edit()?.putStringSet("ids", hidden() - id)?.apply()
    }

    fun deleteUserPoint(id: String) {
        cameras = cameras.filterNot { it.id == id }
        io.launch { db?.deleteCamera(id) }
    }

    private fun step() {
        val t = telemetry?.invoke() ?: return
        if (t.activeConsumers == 0) { // no car and no preview: GPS is off
            beeper?.stop()
            return
        }
        val now = System.currentTimeMillis()
        val newFix = t.lastLocationTimeMs != lastFixMs
        if (!newFix && now - lastStepMs < 1_000L) return
        lastFixMs = t.lastLocationTimeMs
        lastStepMs = now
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
            }
            if (newFix) updateRoad(lat, lng, t)
        }

        val limit = roadLimit
        val source = when {
            limit == null -> LimitSource.UNKNOWN
            postedLimit != null -> LimitSource.ROAD
            else -> LimitSource.ESTIMATE
        }
        // Never on a guess: the limit is posted, GPS is good, and no other road the car may be on allows this speed.
        val allowed = match?.plausible?.mapNotNull { corrected(it) ?: it.maxSpeed ?: RoadMatcher.estimate(it.highway) }?.maxOrNull()
        val overNow = source == LimitSource.ROAD && allowed != null && speed > allowed + 3 && t.accuracyMeters <= 30f && !t.isDeadReckoning
        if (!overNow) overSince = 0L else if (overSince == 0L) overSince = now
        val over = overNow && now - overSince >= 3_000L // one bad speed reading is not speeding
        if (over && prefs.overspeedChime) {
            if (!wasOver || now - lastOverChimeAt > 60_000L) {
                lastOverChimeAt = now
                AlertBell.ring(AlertBell.Kind.OVERSPEED)
            }
        }
        wasOver = over

        val lead = RadarLead.forSpeed(speed) // follows the speed on every reading
        val alert = demoAlert(lead)
            ?: if (prefs.radarEnabled && lat != null && lng != null) findRadarAhead(lat, lng, t) else null
        handleAlertAudio(alert, speed, lead, prefs)
        if (lat != null && lng != null) runCatching {
            val near = cameras.mapNotNull { c ->
                val d = haversine(lat, lng, c.lat, c.lng)
                if (d > SafetyLog.MISS_M) null else SafetyLog.Near(c, d, RoadMatcher.angleDiff(bearing(lat, lng, c.lat, c.lng), t.bearingDeg.toDouble()))
            }
            safetyLog.step(now, speed, road, limit, source, over, alert, near)
        }

        val nearby = if (lat != null && lng != null) cameras.count { haversine(lat, lng, it.lat, it.lng) < 5_000 } else 0
        // Card and bubble stay until the camera is passed; a reading or two without it (heading jitter close to it) does not hide them.
        if (alert != null) { shownAlert = alert; shownAt = now }
        // Owner 2026-12-07: chimes went on after the camera was passed. The 2.5 s grace is for heading jitter
        // before the camera; once it is beside or behind the car the alert ends at once.
        if (alert == null && lat != null && lng != null) shownAlert?.point?.let { p ->
            val d = haversine(lat, lng, p.lat, p.lng)
            if (d < 15 || RoadMatcher.angleDiff(bearing(lat, lng, p.lat, p.lng), t.bearingDeg.toDouble()) > 80) shownAt = 0L
        }
        val shown = alert ?: shownAlert?.takeIf { now - shownAt < 2_500L }
        _state.value = RoadSafetyState(speed, limit, source, road?.name.orEmpty(), over, shown, shown != null, snap, nearby, trip)
    }

    private fun findRadarAhead(lat: Double, lng: Double, t: TelemetryState): RadarAlert? {
        if (t.speedKmh < 8) return null // parked: no alerts (heading is unreliable when stopped)
        // Same road and direction only: a camera of the carriageway coming back is skipped (RadarPick).
        val held = announced?.takeIf { System.currentTimeMillis() - announcedSeenAt < 10_000L }
        val leadM = RadarLead.pickRange(t.speedKmh, held?.let { haversine(lat, lng, it.lat, it.lng) })
        val skip = { cam: RadarPoint ->
            if (otherSideLogged.add(cam.id)) (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Safety", "camera ${cam.id} skipped: on the carriageway coming the other way")
        }
        val offPath = { cam: RadarPoint, why: String ->
            if (offPathLogged.add(cam.id)) (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Safety", "camera ${cam.id} not on the road ahead: $why")
        }
        val path = runCatching { pathAhead(lat, lng, t, leadM + 100.0) }.getOrNull()
        val gone = hidden()
        val usable = if (gone.isEmpty()) cameras else cameras.filterNot { it.id in gone }
        val (c, d) = RadarPick.pick(usable, lat, lng, t.bearingDeg.toDouble(), leadM, held, skip, path, offPath) { cam ->
            roadCells["${floor(cam.lat / CELL_DEG).toInt()}_${floor(cam.lng / CELL_DEG).toInt()}"]
        } ?: return null
        return RadarAlert(c, d.roundToInt(), c.maxSpeed ?: postedLimit)
    }

    private val offPathLogged = HashSet<String>()

    /**
     * The line the car will drive: the route while navigating (and on it), else the matched road followed forward.
     * Null when neither is known (roads not loaded): [RadarPick] then uses a narrow cone.
     */
    private fun pathAhead(lat: Double, lng: Double, t: TelemetryState, lengthM: Double): RadarPath? {
        val nav = dev.drivebridge.app.nav.Navigator.state.value
        val route = nav.route
        if (nav.phase == dev.drivebridge.app.nav.NavPhase.DRIVING && route != null) {
            val p = dev.drivebridge.app.nav.Navigator.place(lat, lng)
            if (p != null && p.offM < 40) {
                val out = ArrayList<Double>()
                out += p.lat; out += p.lng
                var walked = 0.0
                var prev = p.lat to p.lng
                for (i in (p.segment + 1) until route.points.size) {
                    val q = route.points[i]
                    walked += RadarPath.meters(prev.first, prev.second, q.first, q.second)
                    out += q.first; out += q.second
                    prev = q
                    if (walked > lengthM) break
                }
                return RadarPath(out.toDoubleArray(), emptySet())
            }
        }
        val m = match ?: return null
        if (m.offM > 40) return null
        // The road ahead may run into the next map square: give the follower both.
        val ways = ArrayList<RoadWay>()
        val row = floor(lat / CELL_DEG).toInt()
        val col = floor(lng / CELL_DEG).toInt()
        for (dr in -1..1) for (dc in -1..1) roadCells["${row + dr}_${col + dc}"]?.let { ways += it }
        return RadarPath.follow(m.way, m.lat, m.lng, m.bearing, ways, lengthM)
    }

    private fun handleAlertAudio(alert: RadarAlert?, speedKmh: Int, leadM: Int, prefs: dev.drivebridge.app.dashboard.DashPrefs) {
        // One reading without the camera (heading jitter or slowing near it) must not end the chimes: same 2.5 s grace as the card.
        if (!prefs.radarChime || (alert == null && System.currentTimeMillis() - shownAt >= 2_500L)) {
            if (chiming) (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Safety", "radar chimes off")
            chiming = false
            beeper?.stop()
        }
        if (alert == null) return
        // Said once per camera: not again after a red light.
        val now = System.currentTimeMillis()
        val before = announced
        // The other carriageway's twin is no longer picked (RadarPick), so only the same camera (or a second map
        // point for it, a few metres away) counts as said: a second camera 50-100 m on is announced (log 6-12-2026).
        val same = before != null && now - announcedSeenAt < 120_000L &&
            (before.id == alert.point.id || haversine(before.lat, before.lng, alert.point.lat, alert.point.lng) < 30)
        announcedSeenAt = now
        val second = RadarLead.second(leadM)
        val warnAgain = same && secondFor != alert.point.id && alert.distanceM <= second && firstWarnM > second + 50
        if (!same || warnAgain) {
            if (!same) { announced = alert.point; firstWarnM = alert.distanceM; secondFor = null }
            else secondFor = alert.point.id
            (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Safety",
                "camera ${alert.point.id}: ${if (same) "second" else "first"} warning at ${alert.distanceM} m (speed $speedKmh, distance now $leadM m, second at $second m)")
            AlertBell.ring(AlertBell.Kind.CAMERA)
            // The sentence after the siren (1.3 s), not over it.
            if (prefs.radarVoice) radarAnnouncement(alert, speedKmh, arabic()).let { text -> main.postDelayed({ speak(text, arabic(), radar = true) }, if (prefs.alertBell) 1_350L else 0L) }
        }
        // Radarbot-like: the sentence first, then soft chimes closer and closer until the camera is passed (owner 2026-12-02: at any speed).
        if (prefs.radarChime) {
            if (!chiming) (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Safety", "radar chimes from ${alert.distanceM} m")
            chiming = true
            beeper?.update(alert.distanceM, leadM, speedKmh)
        }
    }

    /** [arabicVoice]: the voice for the whole sentence (null = by the text's own letters, for messages read aloud). */
    private fun speak(text: String, arabicVoice: Boolean? = null, radar: Boolean = false, recordedVoice: Boolean = true) {
        val ctx = appContext ?: return
        // A camera sentence comes first: nothing cuts it, and a sentence it cut (or that came meanwhile) is said after it.
        if (!radar && talking && radarTalking) { held = text to arabicVoice; return }
        held = if (radar) current else null
        current = if (radar) null else text to arabicVoice
        radarTalking = radar
        talking = true
        // Nav and camera sentences in Arabic: the recorded voice when every piece is recorded.
        if (arabicVoice == true && recordedVoice) VoicePack.clips(text, VoicePack.load(ctx))?.let { files ->
            val id = "${++utterance}"
            AlertDucking.set(true)
            main.removeCallbacks(voiceEnd)
            main.postDelayed(voiceEnd, 30_000L)
            tts?.stop()
            VoicePack.play(ctx, files, done = { voiceEnded(id) }, failed = { if (id == "$utterance") speak(text, arabicVoice, radar, recordedVoice = false) })
            return
        }
        VoicePack.stop() // a newer sentence cuts the older one
        // The driver's engine (phone Settings → Audio), else Google's when the phone has it: some makers' Arabic sounds robotic.
        // Only an engine other apps may open: Samsung's is closed to them (log 1.21.7: SamsungTTSService exported=false).
        fun usable(pkg: String) = runCatching {
            ctx.packageManager.queryIntentServices(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE).setPackage(pkg), 0).any { it.serviceInfo.exported }
        }.getOrDefault(false)
        val engine = DashboardPrefs.current.ttsEngine.takeIf { it.isNotBlank() && usable(it) }
            ?: "com.google.android.tts".takeIf { usable(it) }
        if (tts != null && engine != ttsEngine) { tts?.shutdown(); tts = null; ttsReady = false; voiceFor.clear() }
        if (tts == null) {
            ttsEngine = engine
            tts = TextToSpeech(ctx, { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                val log = (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger
                log?.i("Voice", "asked engine $engine, ready=$ttsReady")
                val bound = tts?.let { e -> runCatching { TextToSpeech::class.java.getMethod("getCurrentEngine").invoke(e) as? String }.getOrNull() }
                // Android quietly took another engine (owner 1.21.6: Samsung asked, Google spoke): ask the chosen one ourselves to log why.
                if (engine != null && bound != null && bound != engine) {
                    val probe = object : android.content.ServiceConnection {
                        override fun onServiceConnected(n: android.content.ComponentName?, b: android.os.IBinder?) { log?.i("Voice", "$engine answers us directly"); runCatching { ctx.unbindService(this) } }
                        override fun onServiceDisconnected(n: android.content.ComponentName?) = Unit
                    }
                    val why = runCatching { ctx.bindService(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE).setPackage(engine), probe, Context.BIND_AUTO_CREATE) }
                        .fold({ if (it) "bind ok" else "bind refused" }, { "${it.javaClass.simpleName}: ${it.message}" })
                    log?.i("Voice", "phone used $bound instead of $engine ($why)")
                }
                if (ttsReady) {
                    tts?.setAudioAttributes(AlertDucking.attributes)
                    tts?.setOnUtteranceProgressListener(utterances)
                    say(text, arabicVoice)
                } else voiceEnd.run() // no speech engine: never leave the chimes and later sentences waiting
            }, engine)
            return
        }
        if (ttsReady) say(text, arabicVoice) else voiceEnd.run()
    }

    private var utterance = 0
    private var ttsEngine: String? = null
    /** "engine / voice[ / no ar voice]" of the last sentence the speech engine said (phone Settings shows it after a try). */
    @Volatile var spokenBy = ""
        private set
    private var talking = false
    private var radarTalking = false
    private var current: Pair<String, Boolean?>? = null
    private var held: Pair<String, Boolean?>? = null
    private val voiceEnd = Runnable {
        talking = false
        radarTalking = false
        current = null
        AlertDucking.set(false)
    }

    private fun say(text: String, arabicVoice: Boolean? = null) {
        val id = "${++utterance}" // a newer sentence cuts the older one, whose end must not bring the music back
        AlertDucking.set(true)
        main.removeCallbacks(voiceEnd)
        main.postDelayed(voiceEnd, 30_000L) // in case the speech engine dies without saying so
        // The text's own language: an Arabic message was read with the English voice when the app was in English.
        val locale = if (arabicVoice ?: isArabic(text)) Locale("ar", "EG") else Locale.US
        tts?.let { e ->
            val has = e.setLanguage(locale) >= TextToSpeech.LANG_AVAILABLE
            bestVoice(e, locale)?.let { v -> if (e.voice?.name != v.name) e.voice = v }
            e.setSpeechRate(if (locale.language == "ar") 0.95f else 1f) // Arabic street names are easier to catch a little slower
            // Which engine and voice really speak: Android quietly uses another engine when the chosen one cannot start (owner: "Samsung = Google").
            val bound = runCatching { TextToSpeech::class.java.getMethod("getCurrentEngine").invoke(e) as? String }.getOrNull() // hidden; may be blocked
            spokenBy = "${bound ?: ttsEngine ?: "?"} / ${e.voice?.name ?: "-"}${if (has) "" else " / no ${locale.language} voice"}"
            (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Voice", "speaking with $spokenBy")
        }
        // To a file, then our own player pinned to the car's Bluetooth: the engine's own playback went into Android Auto and was lost.
        tts?.stop()
        val file = java.io.File(appContext?.cacheDir ?: run { voiceEnded(id); return }, "tts_$id.wav")
        if (tts?.synthesizeToFile(text, android.os.Bundle(), file, id) != TextToSpeech.SUCCESS) voiceEnded(id)
    }

    private val voiceFor = HashMap<String, android.speech.tts.Voice?>()

    /**
     * The most natural voice for [locale]'s language: highest quality, Egyptian first, and with internet Google's online
     * voice (the on-phone Arabic one sounded robotic to the owner, 1.19.1 log: ar-xa-x-arz-local); without it the on-phone one.
     */
    private fun bestVoice(e: TextToSpeech, locale: Locale): android.speech.tts.Voice? {
        val online = telemetry?.invoke()?.isOnline == true
        return voiceFor.getOrPut("${locale.language}/$online") {
        val v = runCatching { e.voices }.getOrNull().orEmpty()
            .filter { it.locale.language == locale.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features && (online || !it.isNetworkConnectionRequired) }
            .maxWithOrNull(compareBy({ it.quality }, { it.locale.country == locale.country }, { it.isNetworkConnectionRequired == online }))
        (appContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Voice", "engine ${e.defaultEngine}, ${locale.language} voice ${v?.name ?: "default"} quality ${v?.quality ?: "-"}${if (v?.isNetworkConnectionRequired == true) " online" else ""}")
        v
        }
    }

    private fun voiceEnded(id: String?) = main.post {
        if (id == "$utterance") {
            main.removeCallbacks(voiceEnd)
            voiceEnd.run()
            held?.let { (text, ar) -> held = null; speak(text, ar) }
        }
    }

    private val utterances = object : UtteranceProgressListener() {
        override fun onStart(id: String?) = Unit
        override fun onDone(id: String?) {
            main.post {
                if (id != "$utterance") return@post
                val file = java.io.File(appContext?.cacheDir ?: run { voiceEnded(id); return@post }, "tts_$id.wav")
                val wav = runCatching { VoicePack.wav(file.readBytes()) }.getOrNull()
                file.delete()
                if (wav == null) voiceEnded(id) else VoicePack.playPcm(wav.first, wav.second, done = { voiceEnded(id) }, failed = { voiceEnded(id) })
            }
        }
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) { voiceEnded(id) }
        override fun onError(id: String?, errorCode: Int) { voiceEnded(id) }
        override fun onStop(id: String?, interrupted: Boolean) { voiceEnded(id) }
    }

    /** Reads [text] aloud (used by notifications "Read aloud"). */
    fun readAloud(text: String, arabicVoice: Boolean? = null) = speak(text, arabicVoice)

    /** True when [text] can be said by the recorded Arabic voice. */
    fun recorded(text: String) = appContext?.let { VoicePack.clips(text, VoicePack.load(it)) } != null

    fun isArabic(text: String) = text.any { it in '؀'..'ۿ' }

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
                "relation[\"type\"=\"enforcement\"](around:5000,$lat,$lng);" +
                ");out center tags;"
            val found = runCatching {
                val arr = Overpass.query(q).getJSONArray("elements")
                (0 until arr.length()).mapNotNull { i ->
                    val e = arr.getJSONObject(i)
                    val la = if (e.has("lat")) e.getDouble("lat") else e.optJSONObject("center")?.optDouble("lat") ?: return@mapNotNull null
                    val lo = if (e.has("lon")) e.getDouble("lon") else e.optJSONObject("center")?.optDouble("lon") ?: return@mapNotNull null
                    val tags = e.optJSONObject("tags")
                    val ms = tags?.optString("maxspeed")?.takeWhile { it.isDigit() }?.toIntOrNull()
                    RadarPoint("osm-${e.optString("type")}-${e.optLong("id")}", la, lo, ms, user = false, kind = RadarKind.fromOsm(tags?.optString("enforcement")))
                }
            }.getOrNull()
            if (found == null) { // servers busy: try again in a minute, not in half an hour
                main.post { camFetchAt = System.currentTimeMillis() - 29 * 60_000L }
                return@launch
            }
            db?.saveCameras(found)
            val byId = LinkedHashMap<String, RadarPoint>()
            cameras.forEach { byId[it.id] = it }
            found.forEach { byId[it.id] = it }
            cameras = byId.values.toList()
        }
    }

    private val roadHold = RoadHold()

    private fun updateRoad(lat: Double, lng: Double, t: TelemetryState) {
        val row = floor(lat / CELL_DEG).toInt()
        val col = floor(lng / CELL_DEG).toInt()
        // The square the car is in, plus the one it is heading to (about 45 s ahead at 120 km/h).
        val rad = Math.toRadians(t.bearingDeg.toDouble())
        val ahead = CELL_DEG * 0.5
        val here = "${row}_$col"
        loadCell(row, col, t.isOnline)
        if (t.speedKmh >= 8) {
            loadCell(floor((lat + cos(rad) * ahead) / CELL_DEG).toInt(), floor((lng + sin(rad) * ahead) / CELL_DEG).toInt(), t.isOnline)
        }
        val ways = roadCells[here]
        if (ways == null) { // not downloaded (servers busy): ask which single road this is
            match = null
            snap = null
            locateBackup(lat, lng, t)
            return
        }
        val now = System.currentTimeMillis()
        match = tracker.update(ways, lat, lng, t.bearingDeg.toDouble(), t.speedKmh, t.accuracyMeters)
        val m = match
        snap = m?.takeIf { it.offM <= t.accuracyMeters.coerceIn(20f, 35f) }?.let { RoadSnap(it.lat, it.lng, it.bearing, t.lastLocationTimeMs) }
        if (m != null) {
            road = roadHold.pick(road, m.way, lat, lng, t.speedKmh, now)
            inCity = RoadMatcher.inCity(ways, lat, lng)
            lastMatchMs = now
        } else if (now - lastMatchMs > 8_000L) {
            road = null // really off the known roads, not just one bad fix
        }
    }

    /** [t] as the map should draw it: on the route while navigating, else on the road being driven. */
    fun onRoad(t: TelemetryState): TelemetryState {
        val shown = placeOnRoad(t)
        val la = shown.latitude ?: return shown
        val lo = shown.longitude ?: return shown
        // Parked or crawling, GPS wanders 5–15 m: keep the arrow where it is until the car really moved.
        val held = heldAt
        if (held != null && t.speedKmh < 6 && haversine(held.first, held.second, la, lo) < t.accuracyMeters.toDouble().coerceIn(15.0, 40.0)) {
            return shown.copy(latitude = held.first, longitude = held.second, bearingDeg = heldBearing)
        }
        heldAt = la to lo
        heldBearing = shown.bearingDeg
        return shown
    }

    private var heldAt: Pair<Double, Double>? = null
    private var heldBearing = 0f

    private fun placeOnRoad(t: TelemetryState): TelemetryState {
        val lat = t.latitude ?: return t
        val lng = t.longitude ?: return t
        dev.drivebridge.app.nav.Navigator.place(lat, lng)?.let { p ->
            // Heading means nothing when stopped: then only the distance decides, so the arrow does not flip route ↔ road.
            if (p.offM < 35 && (t.speedKmh < 8 || RoadMatcher.angleDiff(p.bearing, t.bearingDeg.toDouble()) < 60)) return t.copy(latitude = p.lat, longitude = p.lng, bearingDeg = p.bearing.toFloat())
        }
        val s = _state.value.snap?.takeIf { t.lastLocationTimeMs - it.fixMs < 1_500L } ?: return t
        return t.copy(latitude = s.lat, longitude = s.lng, bearingDeg = s.bearing.toFloat())
    }

    private var backupAt = 0L
    private var backupLat = 0.0
    private var backupLng = 0.0

    private fun locateBackup(lat: Double, lng: Double, t: TelemetryState) {
        val now = System.currentTimeMillis()
        if (!t.isOnline || t.speedKmh < 8 || now - backupAt < 6_000L || haversine(lat, lng, backupLat, backupLng) < 100) return
        backupAt = now
        backupLat = lat
        backupLng = lng
        io.launch {
            val found = runCatching { RoadLocate.at(lat, lng, t.bearingDeg) }
            main.post { if (found.isSuccess) road = found.getOrNull() }
        }
    }

    private fun loadCell(row: Int, col: Int, online: Boolean) {
        val key = "${row}_$col"
        if (roadCells.containsKey(key) || (cellRetryAt[key] ?: 0L) > System.currentTimeMillis() || !cellsInFlight.add(key)) return
        io.launch {
            try {
                var json = db?.loadRoads(key)
                if (json == null && online) {
                    // A margin around the square so a road on its edge still matches.
                    val s = row * CELL_DEG - 0.002
                    val w = col * CELL_DEG - 0.002
                    val q = "[out:json][timeout:25];way($s,$w,${s + CELL_DEG + 0.004},${w + CELL_DEG + 0.004})" +
                        "[highway~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street)(_link)?$\"];out tags geom;"
                    json = RoadMatcher.compact(Overpass.query(q).getJSONArray("elements")).toString().also { db?.saveRoads(key, it) }
                }
                if (json != null) {
                    if (roadCells.size > 12) roadCells.clear()
                    roadCells[key] = RoadMatcher.parse(org.json.JSONArray(json))
                }
            } catch (_: Exception) {
                cellRetryAt[key] = System.currentTimeMillis() + 20_000L
            } finally {
                cellsInFlight.remove(key)
            }
        }
    }

    private const val CELL_DEG = 0.03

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

    // ------------------------------------------------------------------ SQLite cache

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "road_safety.db", null, 4) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE cameras(id TEXT PRIMARY KEY, lat REAL, lng REAL, maxspeed INTEGER, user INTEGER, at INTEGER, kind TEXT)")
            createRoads(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS cells") // v1's one-limit-per-200 m cache; saved cameras are kept
            createRoads(db)
            if (oldVersion < 3) db.execSQL("ALTER TABLE cameras ADD COLUMN kind TEXT")
            db.execSQL("DELETE FROM roads") // v4 also keeps residential streets
        }

        private fun createRoads(db: SQLiteDatabase) =
            db.execSQL("CREATE TABLE IF NOT EXISTS roads(cell TEXT PRIMARY KEY, json TEXT, at INTEGER)")

        fun loadCameras(): List<RadarPoint> = readableDatabase.rawQuery("SELECT id,lat,lng,maxspeed,user,kind FROM cameras", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val p = RadarPoint(c.getString(0), c.getDouble(1), c.getDouble(2), if (c.isNull(3)) null else c.getInt(3), c.getInt(4) == 1)
                    add(RadarKind.entries.firstOrNull { it.name == c.getString(5) }?.let { p.copy(kind = it) } ?: p)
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
                        put("user", if (p.user) 1 else 0); put("at", System.currentTimeMillis()); put("kind", p.kind.name)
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

        fun loadRoads(cell: String): String? = readableDatabase.rawQuery(
            "SELECT json FROM roads WHERE cell=? AND at>?",
            arrayOf(cell, (System.currentTimeMillis() - 30L * 86_400_000L).toString()),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

        fun saveRoads(cell: String, json: String) {
            writableDatabase.insertWithOnConflict("roads", null, ContentValues().apply {
                put("cell", cell); put("json", json); put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}
