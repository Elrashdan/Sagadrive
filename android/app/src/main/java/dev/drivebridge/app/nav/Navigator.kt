package dev.drivebridge.app.nav

import android.os.Handler
import android.os.Looper
import dev.drivebridge.app.safety.RoadSafetyEngine
import dev.drivebridge.app.telemetry.TelemetryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class NavPhase { IDLE, LOADING, PREVIEW, DRIVING, FAILED }

/** Why no route came back, so the driver is told what to fix. */
enum class NavFailure { NO_GPS, OFFLINE, NO_ROUTE, SERVER }

/** No connection at all, a place no road reaches (the answer had no route), or a server that refused. */
internal fun routeFailure(e: Throwable?): NavFailure {
    val chain = generateSequence(e) { it.cause }.toList()
    return when {
        chain.any { it is java.net.UnknownHostException || it is java.net.ConnectException || it is java.net.SocketTimeoutException || it is java.net.NoRouteToHostException } -> NavFailure.OFFLINE
        chain.any { it is org.json.JSONException } -> NavFailure.NO_ROUTE
        else -> NavFailure.SERVER
    }
}


data class NavState(
    val phase: NavPhase = NavPhase.IDLE,
    val destination: String = "",
    val route: NavRoute? = null,
    /** Every route found for the preview ([route] is the chosen one); empty once driving. */
    val routes: List<NavRoute> = emptyList(),
    val step: NavStep? = null,
    val toStepM: Double = 0.0,
    val remainingM: Double = 0.0,
    val remainingS: Double = 0.0,
    val rerouting: Boolean = false,
    /** The last reroute could not reach any routing server: the old route is still followed. */
    val rerouteFailed: Boolean = false,
    val failure: NavFailure? = null,
)

/**
 * Turn-by-turn navigation on free OpenStreetMap routing (FOSSGIS OSRM, no key; OpenRouteService as backup
 * when ORS_API_KEY is set in local.properties): preview, live instructions,
 * spoken prompts and automatic rerouting. App-wide, so it keeps going while Android Auto is shown.
 * shortcut: no live traffic (OSRM has none); use Android Auto's maps when traffic matters.
 */
object Navigator {
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(NavState())
    val state: StateFlow<NavState> = _state.asStateFlow()

    private var telemetry: (() -> TelemetryState)? = null
    private var arabic: () -> Boolean = { true }
    private var tracker: NavTracker? = null
    private var target: Pair<Double, Double>? = null
    private var request = 0
    private var rerouteAt = 0L
    private var driveWanted = false

    /** App log (tag Nav): which routing server answered. */
    private var log: (String) -> Unit = {}

    fun start(telemetryProvider: () -> TelemetryState, isArabic: () -> Boolean, logLine: (String) -> Unit = {}) {
        telemetry = telemetryProvider
        arabic = isArabic
        log = logLine
        main.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            runCatching { step() }
            main.postDelayed(this, 500L)
        }
    }

    /** Loads the route to show it; driving starts with [go], or at once with [drive]. */
    fun preview(lat: Double, lng: Double, name: String, drive: Boolean = false) {
        target = lat to lng
        driveWanted = drive
        tracker = null
        _state.value = NavState(NavPhase.LOADING, name)
        load(alternatives = true) { routes, failure ->
            val route = routes.firstOrNull()
            _state.value = if (route == null) _state.value.copy(phase = NavPhase.FAILED, failure = failure)
            else _state.value.copy(phase = NavPhase.PREVIEW, route = route, routes = routes, remainingM = route.meters, remainingS = route.seconds)
            if (drive && route != null) go()
        }
    }

    /** The driver picked another of the previewed routes. */
    fun choose(index: Int) {
        val s = _state.value
        val r = s.routes.getOrNull(index) ?: return
        if (s.phase != NavPhase.PREVIEW || r === s.route) return
        _state.value = s.copy(route = r, remainingM = r.meters, remainingS = r.seconds)
    }

    /** Same destination again after a failure (the "Try again" button). */
    fun retry() {
        val to = target ?: return
        preview(to.first, to.second, _state.value.destination, driveWanted)
    }

    fun go() {
        val route = _state.value.route ?: return
        tracker = NavTracker(route, target ?: route.points.last())
        _state.value = _state.value.copy(phase = NavPhase.DRIVING, routes = emptyList())
        step()
    }

    fun stop() {
        request++
        tracker = null
        target = null
        _state.value = NavState()
    }

    /** Where the car is on the route being driven; null when not navigating. */
    fun place(lat: Double, lng: Double): NavRoute.Position? = tracker?.place(lat, lng)

    private fun load(alternatives: Boolean = false, done: (List<NavRoute>, NavFailure?) -> Unit) {
        val to = target ?: return
        val t = telemetry?.invoke()
        val lat = t?.latitude
        val lng = t?.longitude
        val id = ++request
        if (lat == null || lng == null) {
            done(emptyList(), NavFailure.NO_GPS)
            return
        }
        io.launch {
            // Moving: start on the side of the road the car drives on (a divided road was routed from the other side, the long way round).
            val heading = t?.takeIf { it.speedKmh >= 8 }?.bearingDeg?.toInt()
            val result = runCatching { fetch(lat, lng, to.first, to.second, heading, alternatives) }
                .recoverCatching { fetch(lat, lng, to.first, to.second, alternatives = alternatives) } // no road that way within 40 m
            val routes = result.getOrNull().orEmpty()
            main.post { if (id == request) done(routes, if (routes.isEmpty()) routeFailure(result.exceptionOrNull()) else null) }
        }
    }

    private fun step() {
        val tr = tracker ?: return
        if (_state.value.phase != NavPhase.DRIVING) return
        val t = telemetry?.invoke() ?: return
        val lat = t.latitude ?: return
        val lng = t.longitude ?: return
        val ar = arabic()
        val now = System.currentTimeMillis()
        val u = tr.update(lat, lng, t.speedKmh, now, t.bearingDeg.takeIf { t.speedKmh >= 5 })
        if (u.arrived) {
            log("arrived: ${tr.arrivedHow}")
            RoadSafetyEngine.readAloud(if (ar) "لقد وصلت إلى وجهتك" else "You have arrived", ar)
            stop()
            return
        }
        _state.value = _state.value.copy(step = u.step, toStepM = u.toStepM, remainingM = u.remainingM, remainingS = u.remainingS, rerouting = u.offRoute, rerouteFailed = u.offRoute && _state.value.rerouteFailed)
        if (u.say) {
            // One language per sentence, like Google's voice: the English voice cannot say an Arabic-script street name, so it is left out.
            fun sentence(step: NavStep) = NavText.instruction(step, ar).let { what -> if (u.toStepM > 60) NavText.spokenDistance(u.toStepM, ar) + (if (ar) "، " else ", ") + what else what }
            val full = sentence(if (ar) u.step else u.step.copy(name = u.step.name.takeUnless(RoadSafetyEngine::isArabic).orEmpty(), towards = u.step.towards.takeUnless(RoadSafetyEngine::isArabic).orEmpty()))
            // In Arabic the recorded voice wins over saying the street name (it is on the banner); TTS only when a piece is not recorded.
            val plain = if (ar) sentence(u.step.copy(name = "", towards = "")) else full
            RoadSafetyEngine.readAloud(if (ar && RoadSafetyEngine.recorded(plain)) plain else full, ar)
        }
        // After a failed try (no internet) wait longer, so a dead connection is not hammered every 8 s.
        if (u.offRoute && now - rerouteAt > (if (_state.value.rerouteFailed) 20_000L else 8_000L)) {
            rerouteAt = now
            load { routes, _ ->
                val route = routes.firstOrNull()
                if (_state.value.phase != NavPhase.DRIVING) return@load
                if (route != null) {
                    tracker = NavTracker(route, target ?: route.points.last())
                    _state.value = _state.value.copy(route = route, rerouting = false, rerouteFailed = false)
                } else {
                    _state.value = _state.value.copy(rerouteFailed = true)
                }
            }
        }
    }

    /** [alternatives]: up to 3 routes (OSRM's pick first); a reroute asks for one. */
    private fun fetch(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double, heading: Int? = null, alternatives: Boolean = false): List<NavRoute> {
        val query = "driving/$fromLng,$fromLat;$toLng,$toLat?overview=full&geometries=geojson&steps=true" +
            (if (alternatives) "&alternatives=3" else "") +
            (heading?.let { "&bearings=${(it % 360 + 360) % 360},60;&radiuses=40;unlimited" } ?: "")
        // Owner 2026-12-07: routes took odd side streets and ignored traffic. With the driver's own TomTom key (the
        // one for the traffic colours) TomTom routes first, with live traffic; OSRM is the backup.
        val tomTomKey = dev.drivebridge.app.dashboard.DashboardPrefs.current.trafficKey.trim()
        if (tomTomKey.isNotEmpty()) {
            val url = "https://api.tomtom.com/routing/1/calculateRoute/$fromLat,$fromLng:$toLat,$toLng/json" +
                "?key=$tomTomKey&traffic=true&routeType=fastest&travelMode=car&instructionsType=coded&routeRepresentation=polyline&sectionType=traffic" +
                (if (alternatives) "&maxAlternatives=2" else "") +
                (heading?.let { "&vehicleHeading=${(it % 360 + 360) % 360}" } ?: "")
            runCatching { NavRoute.parseTomTom(JSONObject(http(url))).filter { it.points.size > 1 } }
                .onFailure { log("TomTom routing failed (${it.message}), using OSRM") }
                .getOrNull()?.takeIf { it.isNotEmpty() }?.let { log("route from TomTom with live traffic (${it.size})"); return it }
        }
        // The public OSRM demo (router.project-osrm.org) is not for apps; FOSSGIS gives the same OSRM answer and heading support.
        val first = runCatching { NavRoute.parseOsrmAll(JSONObject(http("https://routing.openstreetmap.de/routed-car/route/v1/$query"))).ifEmpty { throw org.json.JSONException("No routes") } }
        first.getOrNull()?.let { return it }
        val key = dev.drivebridge.app.BuildConfig.ORS_API_KEY
        if (key.isBlank()) throw IOException("No routing server answered", first.exceptionOrNull())
        val body = "{\"coordinates\":[[$fromLng,$fromLat],[$toLng,$toLat]]}"
        return runCatching { listOf(NavRoute.parseOrs(JSONObject(http("https://api.heigit.org/openrouteservice/v2/directions/driving-car/geojson", key, body)))) }
            .getOrElse { throw IOException("No routing server answered", it) }
    }

    /** GET, or POST of a JSON [body] with an Authorization [key]. Throws on anything but HTTP 200. */
    private fun http(url: String, key: String? = null, body: String? = null): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "Dashvia/${dev.drivebridge.app.BuildConfig.VERSION_NAME}")
            if (key != null) setRequestProperty("Authorization", key)
            if (body != null) {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(body.toByteArray()) }
            }
        }
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
