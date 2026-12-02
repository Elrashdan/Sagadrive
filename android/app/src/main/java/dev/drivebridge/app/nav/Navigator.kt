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

data class NavState(
    val phase: NavPhase = NavPhase.IDLE,
    val destination: String = "",
    val route: NavRoute? = null,
    val step: NavStep? = null,
    val toStepM: Double = 0.0,
    val remainingM: Double = 0.0,
    val remainingS: Double = 0.0,
    val rerouting: Boolean = false,
)

/**
 * Turn-by-turn navigation on free OpenStreetMap routing (OSRM, no key): preview, live instructions,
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

    fun start(telemetryProvider: () -> TelemetryState, isArabic: () -> Boolean) {
        telemetry = telemetryProvider
        arabic = isArabic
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
        tracker = null
        _state.value = NavState(NavPhase.LOADING, name)
        load { route ->
            _state.value = if (route == null) _state.value.copy(phase = NavPhase.FAILED)
            else _state.value.copy(phase = NavPhase.PREVIEW, route = route, remainingM = route.meters, remainingS = route.seconds)
            if (drive && route != null) go()
        }
    }

    fun go() {
        val route = _state.value.route ?: return
        tracker = NavTracker(route)
        _state.value = _state.value.copy(phase = NavPhase.DRIVING)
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

    private fun load(done: (NavRoute?) -> Unit) {
        val to = target ?: return
        val t = telemetry?.invoke()
        val lat = t?.latitude
        val lng = t?.longitude
        val id = ++request
        if (lat == null || lng == null) {
            done(null)
            return
        }
        io.launch {
            // Moving: start on the side of the road the car drives on (a divided road was routed from the other side, the long way round).
            val heading = t?.takeIf { it.speedKmh >= 8 }?.bearingDeg?.toInt()
            val route = runCatching { fetch(lat, lng, to.first, to.second, heading) }
                .recoverCatching { fetch(lat, lng, to.first, to.second) } // no road that way within 40 m
                .getOrNull()
            main.post { if (id == request) done(route) }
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
        val u = tr.update(lat, lng, t.speedKmh, now)
        if (u.arrived) {
            RoadSafetyEngine.readAloud(if (ar) "لقد وصلت إلى وجهتك" else "You have arrived")
            stop()
            return
        }
        _state.value = _state.value.copy(step = u.step, toStepM = u.toStepM, remainingM = u.remainingM, remainingS = u.remainingS, rerouting = u.offRoute)
        if (u.say) {
            val what = NavText.instruction(u.step, ar)
            RoadSafetyEngine.readAloud(if (u.toStepM > 60) NavText.spokenDistance(u.toStepM, ar) + (if (ar) "، " else ", ") + what else what)
        }
        if (u.offRoute && now - rerouteAt > 8_000L) {
            rerouteAt = now
            load { route ->
                if (route != null && _state.value.phase == NavPhase.DRIVING) {
                    tracker = NavTracker(route)
                    _state.value = _state.value.copy(route = route, rerouting = false)
                }
            }
        }
    }

    private fun fetch(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double, heading: Int? = null): NavRoute {
        val query = "driving/$fromLng,$fromLat;$toLng,$toLat?overview=full&geometries=geojson&steps=true" +
            (heading?.let { "&bearings=${(it % 360 + 360) % 360},60;&radiuses=40;unlimited" } ?: "")
        var last: Exception? = null
        for (base in listOf("https://router.project-osrm.org/route/v1/", "https://routing.openstreetmap.de/routed-car/route/v1/")) {
            try {
                val conn = (URL(base + query).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 10_000
                    setRequestProperty("User-Agent", "ProtonDirectDrive/1.8")
                }
                try {
                    if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
                    return NavRoute.parseOsrm(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
                } finally {
                    conn.disconnect()
                }
            } catch (err: Exception) {
                last = err
            }
        }
        throw IOException("No routing server answered", last)
    }
}
