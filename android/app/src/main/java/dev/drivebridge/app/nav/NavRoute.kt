package dev.drivebridge.app.nav

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One turn of the route. [alongM] = metres from the start of the route to the turn. */
data class NavStep(val type: String, val modifier: String, val name: String, val towards: String, val exit: Int, val alongM: Double)

/** Driving route: polyline with running distances, and the turns on it. Pure Kotlin + org.json. */
/** Traffic on points [from]..[to] of the route: [heavy] = major delay or closure, else slower than normal. */
class NavJam(val from: Int, val to: Int, val heavy: Boolean)

/** [jams] and [delayS] come only from a router with live traffic (TomTom); null [delayS] = no traffic data. */
class NavRoute(
    val points: List<Pair<Double, Double>>, val steps: List<NavStep>, val meters: Double, val seconds: Double,
    val jams: List<NavJam> = emptyList(), val delayS: Double? = null,
) {
    /** Metres from the start to each point, stretched so the last one equals the service's total. */
    private val along: DoubleArray = DoubleArray(points.size).also { a ->
        for (i in 1 until points.size) a[i] = a[i - 1] + meters(points[i - 1], points[i])
        val k = if (a.isNotEmpty() && a.last() > 0) meters / a.last() else 1.0
        for (i in a.indices) a[i] *= k
    }

    /** Traffic on the whole route: 0 normal, 1 slower, 2 heavy; null = the router gave no traffic data. */
    val trafficLevel: Int? get() = delayS?.let { val r = if (seconds > 0) it / seconds else 0.0; if (r < 0.1) 0 else if (r < 0.3) 1 else 2 }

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
        fun parseOsrm(json: JSONObject): NavRoute = parseOsrm(json, 0)

        /** Every route in the answer (the first is OSRM's pick; the others come with `alternatives=`). */
        fun parseOsrmAll(json: JSONObject): List<NavRoute> = (0 until json.getJSONArray("routes").length()).map { parseOsrm(json, it) }

        private fun parseOsrm(json: JSONObject, index: Int): NavRoute {
            val r = json.getJSONArray("routes").getJSONObject(index)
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

        /**
         * TomTom Routing `calculateRoute` answer (`instructionsType=coded`, `traffic=true`), every route in it, turned
         * into the same steps as OSRM. Travel time includes live traffic.
         */
        fun parseTomTom(json: JSONObject): List<NavRoute> {
            val routes = json.getJSONArray("routes")
            return (0 until routes.length()).map { ri ->
                val r = routes.getJSONObject(ri)
                val pts = ArrayList<Pair<Double, Double>>()
                val legs = r.getJSONArray("legs")
                for (l in 0 until legs.length()) {
                    val pp = legs.getJSONObject(l).getJSONArray("points")
                    for (i in 0 until pp.length()) pp.getJSONObject(i).let { pts += it.getDouble("latitude") to it.getDouble("longitude") }
                }
                val steps = ArrayList<NavStep>()
                val ins = r.optJSONObject("guidance")?.optJSONArray("instructions")
                for (i in 0 until (ins?.length() ?: 0)) {
                    val s = ins!!.getJSONObject(i)
                    val (type, modifier) = tomTomManeuver(s.optString("maneuver"))
                    val name = s.optString("street").ifBlank { s.optJSONArray("roadNumbers")?.optString(0).orEmpty() }
                    steps += NavStep(type, modifier, name, s.optString("signpostText"), s.optInt("roundaboutExitNumber"), s.optDouble("routeOffsetInMeters", 0.0))
                }
                // Asked with sectionType=traffic. magnitudeOfDelay: 0 unknown (left blue, no guess), 1 minor,
                // 2 moderate, 3 major, 4 undefined (closures).
                val jams = ArrayList<NavJam>()
                val sec = r.optJSONArray("sections")
                for (i in 0 until (sec?.length() ?: 0)) {
                    val s = sec!!.getJSONObject(i)
                    if (s.optString("sectionType") != "TRAFFIC") continue
                    val m = s.optInt("magnitudeOfDelay", 0)
                    if (m in 1..4) jams += NavJam(s.optInt("startPointIndex"), s.optInt("endPointIndex"), heavy = m >= 3)
                }
                val sum = r.getJSONObject("summary")
                NavRoute(pts, steps, sum.getDouble("lengthInMeters"), sum.getDouble("travelTimeInSeconds"), jams,
                    sum.optDouble("trafficDelayInSeconds").takeUnless { it.isNaN() })
            }
        }

        /** TomTom maneuver codes → OSRM type/modifier, so NavText and NavTracker need no change. */
        internal fun tomTomManeuver(m: String): Pair<String, String> = when (m) {
            "DEPART" -> "depart" to ""
            "ARRIVE", "ARRIVE_LEFT", "ARRIVE_RIGHT" -> "arrive" to ""
            "TURN_LEFT" -> "turn" to "left"
            "TURN_RIGHT" -> "turn" to "right"
            "BEAR_LEFT" -> "turn" to "slight left"
            "BEAR_RIGHT" -> "turn" to "slight right"
            "SHARP_LEFT" -> "turn" to "sharp left"
            "SHARP_RIGHT" -> "turn" to "sharp right"
            "KEEP_LEFT", "MOTORWAY_EXIT_LEFT" -> "fork" to "slight left"
            "KEEP_RIGHT", "MOTORWAY_EXIT_RIGHT" -> "fork" to "slight right"
            "MAKE_UTURN", "TRY_MAKE_UTURN" -> "turn" to "uturn"
            "ENTER_MOTORWAY", "ENTER_HIGHWAY", "ENTER_FREEWAY" -> "on ramp" to "straight"
            "TAKE_EXIT" -> "off ramp" to "slight right"
            "ROUNDABOUT_LEFT", "ROUNDABOUT_RIGHT", "ROUNDABOUT_CROSS", "ROUNDABOUT_BACK" -> "roundabout" to ""
            else -> "continue" to "straight" // FOLLOW, STRAIGHT, SWITCH_*, ferries
        }

        /** OpenRouteService `/v2/directions/driving-car/geojson` answer, turned into the same steps as OSRM. */
        fun parseOrs(json: JSONObject): NavRoute {
            val f = json.getJSONArray("features").getJSONObject(0)
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = (0 until c.length()).map { c.getJSONArray(it).getDouble(1) to c.getJSONArray(it).getDouble(0) }
            val p = f.getJSONObject("properties")
            val steps = ArrayList<NavStep>()
            var along = 0.0
            val segs = p.optJSONArray("segments")
            for (g in 0 until (segs?.length() ?: 0)) {
                val ss = segs!!.getJSONObject(g).optJSONArray("steps") ?: continue
                for (i in 0 until ss.length()) {
                    val s = ss.getJSONObject(i)
                    // ORS instruction types 0..13 → OSRM type/modifier, so NavText and NavTracker need no change.
                    val (type, modifier) = when (s.optInt("type", 6)) {
                        0 -> "turn" to "left"; 1 -> "turn" to "right"
                        2 -> "turn" to "sharp left"; 3 -> "turn" to "sharp right"
                        4 -> "turn" to "slight left"; 5 -> "turn" to "slight right"
                        7 -> "roundabout" to ""; 8 -> "exit roundabout" to ""
                        9 -> "turn" to "uturn"; 10 -> "arrive" to ""; 11 -> "depart" to ""
                        12 -> "fork" to "slight left"; 13 -> "fork" to "slight right"
                        else -> "continue" to "straight"
                    }
                    steps += NavStep(type, modifier, s.optString("name").takeUnless { it == "-" }.orEmpty(), "", s.optInt("exit_number"), along)
                    along += s.optDouble("distance", 0.0)
                }
            }
            val sum = p.getJSONObject("summary")
            return NavRoute(pts, steps, sum.optDouble("distance", along), sum.optDouble("duration", 0.0))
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
        m >= 1_000 -> {
            val half = (m / 500).roundToInt() / 2.0 // 1, 1.5, 2 …
            val n = if (half % 1.0 == 0.0) half.toInt().toString() else String.format(java.util.Locale.US, "%.1f", half)
            when {
                !ar -> if (half == 1.0) "In one kilometer" else "In $n kilometers"
                half == 1.0 -> "بعد كيلومتر"
                half == 2.0 -> "بعد كيلومترين"
                else -> "بعد $n كيلومتر"
            }
        }
        // Arabic counted noun: 11–99 take "مترًا", hundreds and round numbers take "متر" (200 متر, 150 مترًا).
        else -> ((m / 50).roundToInt() * 50).coerceAtLeast(50).let { if (ar) "بعد $it " + (if (it % 100 in 11..99) "مترًا" else "متر") else "In $it meters" }
    }

    /** Trip time for the bar: "12 دقيقة", "1 ساعة 5 دقائق" / "12 min", "1 h 5 min". */
    /** [short]: the trip bar's "26 د" / "1 س 5 د", so the arrival time still fits at 1024×592. */
    fun duration(seconds: Double, ar: Boolean, short: Boolean = false): String {
        val min = (seconds / 60).roundToInt().coerceAtLeast(1)
        fun mins(n: Int) = if (!ar) "$n min" else if (short) "$n د" else "$n " + (if (n in 3..10) "دقائق" else "دقيقة")
        if (min < 60) return mins(min)
        val h = min / 60
        val hours = if (!ar) "$h h" else if (short) "$h س" else "$h ساعة"
        return if (min % 60 == 0) hours else "$hours ${mins(min % 60)}"
    }
}

/** Follows the car along a [NavRoute] and decides what to show, what to say, and when to reroute. */
/**
 * [dest] is the place itself (the route ends on the nearest road, which may be short of it). Arrival (owner
 * 2026-12-09): within [arriveRadiusM] of the place and either under 5 km/h for 10 s or with the place behind.
 */
class NavTracker(val route: NavRoute, place: Pair<Double, Double> = route.points.last()) {
    private val end = route.points.last()
    private val gap = NavRoute.meters(end, place)
    /** Over 70 m from any road the car cannot get within 100 m of the place: then the road's end is the goal. */
    private val dest: Pair<Double, Double> = if (gap > 70.0) end else place
    /** 30 m; a place set back from the road (a compound, a mall, a station yard) gets the gap on top, up to 100 m. */
    val arriveRadiusM: Double = if (gap > 70.0) 30.0 else 30.0 + gap
    private var slowSince = 0L
    /** Set with [Update.arrived]: why and where, for the log. */
    var arrivedHow = ""
        private set
    private var segment = 0
    private var offSinceMs = 0L
    private var saidKey = ""
    private var farSaid = -1

    class Update(val step: NavStep, val stepIndex: Int, val toStepM: Double, val remainingM: Double, val remainingS: Double, val offRoute: Boolean, val arrived: Boolean, val say: Boolean)

    fun place(lat: Double, lng: Double) = route.locate(lat, lng, segment)

    fun update(lat: Double, lng: Double, speedKmh: Int, nowMs: Long, headingDeg: Float? = null): Update {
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
        val toPlace = NavRoute.meters(lat to lng, dest)
        val near = toPlace <= arriveRadiusM
        if (!near || speedKmh >= 5) slowSince = 0L else if (slowSince == 0L) slowSince = nowMs
        val stopped = slowSince > 0L && nowMs - slowSince >= 10_000L
        val behind = near && speedKmh >= 5 && headingDeg != null &&
            abs((Math.toDegrees(kotlin.math.atan2((dest.second - lng) * cos(Math.toRadians(lat)), dest.first - lat)) - headingDeg + 540.0) % 360.0 - 180.0) > 100.0
        val arrived = stopped || behind
        if (arrived) arrivedHow = "${toPlace.toInt()} m from the place, $speedKmh km/h, " + (if (stopped) "stopped 10 s" else "place behind") + " (radius ${arriveRadiusM.toInt()} m" + (if (gap > 70.0) ", place ${gap.toInt()} m off the road: aimed at the road's end)" else ")")
        // Early call (about 12 s ahead, up to 1 km) and a final one (about 5 s ahead).
        val mps = speedKmh / 3.6
        val early = (mps * 14).coerceIn(200.0, 1_000.0)
        val last = (mps * 5).coerceIn(35.0, 160.0)
        var say = false
        if (!off && !quiet(step)) {
            if (toStep <= last) {
                if (saidKey != "L$index") { say = true; saidKey = "L$index"; farSaid = index }
            } else if (toStep <= early && farSaid != index) { say = true; farSaid = index }
        }
        return Update(step, index, toStep, remaining, if (route.meters > 0) route.seconds * remaining / route.meters else 0.0, off && nowMs - offSinceMs > 4_000L, arrived, say)
    }

    /** "Continue straight" (a new street name, a straight fork) is on the banner only: spoken prompts are for real turns (owner 2026-12-02). */
    private fun quiet(s: NavStep) = s.type in setOf("turn", "new name", "continue", "end of road", "fork", "notification") && s.modifier != "uturn" && NavText.side(s.modifier) == 0
}
