package dev.drivebridge.app.nav

import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One turn of the route. [alongM] = metres from the start of the route to the turn. */
data class NavStep(val type: String, val modifier: String, val name: String, val towards: String, val exit: Int, val alongM: Double)

/** Driving route: polyline with running distances, and the turns on it. Pure Kotlin + org.json. */
class NavRoute(val points: List<Pair<Double, Double>>, val steps: List<NavStep>, val meters: Double, val seconds: Double) {
    /** Metres from the start to each point, stretched so the last one equals the service's total. */
    private val along: DoubleArray = DoubleArray(points.size).also { a ->
        for (i in 1 until points.size) a[i] = a[i - 1] + meters(points[i - 1], points[i])
        val k = if (a.isNotEmpty() && a.last() > 0) meters / a.last() else 1.0
        for (i in a.indices) a[i] *= k
    }

    class Position(val alongM: Double, val offM: Double, val segment: Int, val lat: Double = 0.0, val lng: Double = 0.0, val bearing: Double = 0.0)

    /** Nearest place on the route. [fromSegment] keeps the car from jumping ahead where the route crosses itself. */
    fun locate(lat: Double, lng: Double, fromSegment: Int = 0): Position {
        var best = Position(0.0, Double.MAX_VALUE, 0)
        val near = search(lat, lng, (fromSegment - 3).coerceAtLeast(0), fromSegment + 80)
        best = near ?: best
        // Lost the local window (U-turn, GPS gap): look at the whole route.
        if (best.offM > 60.0) search(lat, lng, 0, points.size)?.let { if (it.offM < best.offM) best = it }
        return best
    }

    private fun search(lat: Double, lng: Double, from: Int, to: Int): Position? {
        val mLng = 111_320.0 * cos(Math.toRadians(lat))
        var best: Position? = null
        for (i in from until minOf(to, points.size - 1)) {
            val ax = (points[i].second - lng) * mLng
            val ay = (points[i].first - lat) * 111_320.0
            val dx = (points[i + 1].second - lng) * mLng - ax
            val dy = (points[i + 1].first - lat) * 111_320.0 - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val d = hypot(ax + t * dx, ay + t * dy)
            if (best == null || d < best.offM) {
                best = Position(
                    along[i] + t * (along[i + 1] - along[i]), d, i, lat + (ay + t * dy) / 111_320.0, lng + (ax + t * dx) / mLng,
                    (Math.toDegrees(kotlin.math.atan2(dx, dy)) + 360.0) % 360.0,
                )
            }
        }
        return best
    }

    companion object {
        fun meters(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
            val mLng = 111_320.0 * cos(Math.toRadians(a.first))
            return hypot((b.second - a.second) * mLng, (b.first - a.first) * 111_320.0)
        }

        /** OSRM `route/v1` answer with `steps=true&overview=full&geometries=geojson`. */
        fun parseOsrm(json: JSONObject): NavRoute {
            val r = json.getJSONArray("routes").getJSONObject(0)
            val c = r.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = (0 until c.length()).map { c.getJSONArray(it).getDouble(1) to c.getJSONArray(it).getDouble(0) }
            val steps = ArrayList<NavStep>()
            var along = 0.0
            val legs = r.getJSONArray("legs")
            for (l in 0 until legs.length()) {
                val ss = legs.getJSONObject(l).getJSONArray("steps")
                for (i in 0 until ss.length()) {
                    val s = ss.getJSONObject(i)
                    val m = s.getJSONObject("maneuver")
                    steps += NavStep(
                        m.optString("type"), m.optString("modifier"), s.optString("name").ifBlank { s.optString("ref") },
                        s.optString("destinations").substringBefore(',').trim(), m.optInt("exit"), along,
                    )
                    along += s.getDouble("distance")
                }
            }
            return NavRoute(pts, steps, r.getDouble("distance"), r.getDouble("duration"))
        }
    }
}

/** What the driver reads and hears. */
object NavText {
    fun instruction(s: NavStep, ar: Boolean): String {
        val onto = s.name.ifBlank { s.towards }
        val to = when {
            onto.isBlank() -> ""
            ar -> " إلى $onto"
            else -> " onto $onto"
        }
        val side = side(s.modifier)
        return when (s.type) {
            "arrive" -> if (ar) "لقد وصلت إلى وجهتك" else "You have arrived"
            "roundabout", "rotary", "roundabout turn" -> when {
                s.exit > 0 && ar -> "ادخل الدوار واخرج من المخرج ${s.exit}" + to
                s.exit > 0 -> "Enter the roundabout and take exit ${s.exit}" + to
                ar -> "ادخل الدوار"
                else -> "Enter the roundabout"
            }
            "exit roundabout", "exit rotary" -> (if (ar) "اخرج من الدوار" else "Leave the roundabout") + to
            "merge" -> (if (ar) "اندمج مع الطريق" else "Merge") + to
            "off ramp" -> (if (ar) "اخرج" + sideAr(side) else "Take the exit" + sideEn(side)) + to
            "on ramp" -> (if (ar) "اصعد إلى الطريق السريع" + sideAr(side) else "Take the ramp" + sideEn(side)) + to
            "fork" -> (if (ar) "الزم" + (if (side == 0) " الوسط" else sideAr(side).replace("إلى", "").replace("  ", " ")) else "Keep" + (if (side == 0) " straight" else if (side > 0) " right" else " left")) + to
            else -> when {
                s.modifier == "uturn" -> if (ar) "قم بالدوران للخلف" else "Make a U-turn"
                side == 0 -> (if (ar) "تابع السير" else "Continue straight") + to
                s.modifier.startsWith("slight") -> (if (ar) "انحرف قليلًا" + sideAr(side) else "Bear" + sideEn(side, "")) + to
                s.modifier.startsWith("sharp") -> (if (ar) "انعطف بشدة" + sideAr(side) else "Turn sharp" + sideEn(side, "")) + to
                else -> (if (ar) "انعطف" + sideAr(side) else "Turn" + sideEn(side, "")) + to
            }
        }
    }

    /** -1 left, 0 straight, +1 right. */
    fun side(modifier: String): Int = when {
        modifier.contains("right") -> 1
        modifier.contains("left") -> -1
        else -> 0
    }

    private fun sideAr(side: Int) = when (side) { 1 -> " إلى اليمين"; -1 -> " إلى اليسار"; else -> "" }
    private fun sideEn(side: Int, on: String = " on the") = when (side) { 1 -> "$on right"; -1 -> "$on left"; else -> "" }

    /** Rounded for glancing and speaking: 2.4 km, 800 m, 50 m. */
    fun distance(m: Double, ar: Boolean): String = when {
        m >= 1_000 -> String.format(java.util.Locale.US, "%.1f %s", m / 1000, if (ar) "كم" else "km")
        m >= 100 -> "${(m / 50).roundToInt() * 50} ${if (ar) "م" else "m"}"
        else -> "${(m / 10).roundToInt().coerceAtLeast(1) * 10} ${if (ar) "م" else "m"}"
    }

    fun spokenDistance(m: Double, ar: Boolean): String = when {
        m >= 1_000 -> if (ar) "بعد كيلومتر" else "In one kilometer"
        else -> ((m / 50).roundToInt() * 50).coerceAtLeast(50).let { if (ar) "بعد $it مترًا" else "In $it meters" }
    }
}

/** Follows the car along a [NavRoute] and decides what to show, what to say, and when to reroute. */
class NavTracker(val route: NavRoute) {
    private var segment = 0
    private var offSinceMs = 0L
    private var saidKey = ""
    private var farSaid = -1

    class Update(val step: NavStep, val stepIndex: Int, val toStepM: Double, val remainingM: Double, val remainingS: Double, val offRoute: Boolean, val arrived: Boolean, val say: Boolean)

    fun place(lat: Double, lng: Double) = route.locate(lat, lng, segment)

    fun update(lat: Double, lng: Double, speedKmh: Int, nowMs: Long): Update {
        val p = route.locate(lat, lng, segment)
        val off = p.offM > 50.0
        if (!off) {
            segment = p.segment
            offSinceMs = 0L
        } else if (offSinceMs == 0L) offSinceMs = nowMs
        val index = route.steps.indexOfFirst { it.type != "depart" && it.alongM > p.alongM + 4.0 }.let { if (it < 0) route.steps.lastIndex else it }
        val step = route.steps[index]
        val toStep = (step.alongM - p.alongM).coerceAtLeast(0.0)
        val remaining = (route.meters - p.alongM).coerceAtLeast(0.0)
        val arrived = remaining < 30.0 && !off
        // Early call (about 12 s ahead, up to 1 km) and a final one (about 5 s ahead).
        val mps = speedKmh / 3.6
        val early = (mps * 14).coerceIn(200.0, 1_000.0)
        val last = (mps * 5).coerceIn(35.0, 160.0)
        var say = false
        if (!off) {
            if (toStep <= last) {
                if (saidKey != "L$index") { say = true; saidKey = "L$index"; farSaid = index }
            } else if (toStep <= early && farSaid != index) { say = true; farSaid = index }
        }
        return Update(step, index, toStep, remaining, if (route.meters > 0) route.seconds * remaining / route.meters else 0.0, off && nowMs - offSinceMs > 4_000L, arrived, say)
    }
}
