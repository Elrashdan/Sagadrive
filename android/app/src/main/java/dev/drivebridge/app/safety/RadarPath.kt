package dev.drivebridge.app.safety

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * The road ahead of the car, as a line, for camera warnings (owner 2026-12-07: "it keeps warning me about cameras
 * on the side street or a street near me while I am not on that road"). The old test only looked at the angle and
 * the distance from the car, which let a camera 100 m to the side count as "ahead".
 *
 * Now a camera is warned about only when it lies on this line: while navigating the route itself, otherwise the
 * road being driven followed forward through the junctions where it carries straight on (same name first). A
 * camera that is closer to another road than to this line belongs to that road.
 */
internal class RadarPath(
    /** lat, lng, lat, lng… from the car forward. */
    val pts: DoubleArray,
    /** Roads the line runs on (empty for a route line). */
    val wayIds: Set<Long>,
) {
    /** Metres along the line to the place nearest the camera, and the camera's distance from the line. */
    class OnPath(val alongM: Double, val offM: Double)

    fun locate(lat: Double, lng: Double): OnPath? {
        val mLng = M_LAT * cos(Math.toRadians(lat))
        var best: OnPath? = null
        var walked = 0.0
        for (i in 0 until pts.size - 3 step 2) {
            val ax = (pts[i + 1] - lng) * mLng
            val ay = (pts[i] - lat) * M_LAT
            val dx = (pts[i + 3] - lng) * mLng - ax
            val dy = (pts[i + 2] - lat) * M_LAT - ay
            val len = hypot(dx, dy)
            if (len > 0.0) {
                val t = (-(ax * dx + ay * dy) / (len * len)).coerceIn(0.0, 1.0)
                val d = hypot(ax + t * dx, ay + t * dy)
                if (best == null || d < best.offM) best = OnPath(walked + t * len, d)
            }
            walked += len
        }
        return best
    }

    companion object {
        private const val M_LAT = RoadMatcher.M_LAT

        /** A camera this close to the line is on it (camera points sit at the roadside, wide roads ~3 lanes each way). */
        const val ON_LINE_M = 28.0

        /** Another road this much closer to the camera than the line takes it. */
        const val OTHER_ROAD_MARGIN_M = 6.0

        /** The route ahead of [fromAlongM], up to [lengthM] metres. [routeAlong] = metres from the start to each point. */
        fun fromRoute(points: List<Pair<Double, Double>>, routeAlong: DoubleArray, carLat: Double, carLng: Double, fromAlongM: Double, lengthM: Double): RadarPath {
            val out = ArrayList<Double>()
            out += carLat; out += carLng
            for (i in points.indices) {
                val a = routeAlong.getOrNull(i) ?: break
                if (a <= fromAlongM) continue
                out += points[i].first; out += points[i].second
                if (a > fromAlongM + lengthM) break
            }
            return RadarPath(out.toDoubleArray(), emptySet())
        }

        /**
         * The road [way] followed forward from the car's place on it ([lat], [lng], going [bearing]) for [lengthM]
         * metres; at its end the road that carries straight on (same name preferred, at most a gentle bend) continues
         * the line. Stops where no road carries on (a T junction: which way the driver turns is unknown).
         */
        fun follow(way: RoadWay, lat: Double, lng: Double, bearing: Double, ways: List<RoadWay>, lengthM: Double): RadarPath {
            val out = ArrayList<Double>()
            out += lat; out += lng
            val ids = HashSet<Long>()
            var left = lengthM
            // First road: from the vertex after the car, in the direction of travel.
            var cur = way
            var (idx, forward) = startOnWay(way, lat, lng, bearing)
            var prevLat = lat
            var prevLng = lng
            var heading = bearing
            var hops = 0
            while (left > 0 && hops < 12) {
                ids += cur.id
                val n = cur.pts.size / 2
                var i = idx
                while (left > 0 && i in 0 until n) {
                    val pLat = cur.pts[2 * i]
                    val pLng = cur.pts[2 * i + 1]
                    val step = meters(prevLat, prevLng, pLat, pLng)
                    if (step > 0.5) heading = bearingOf(prevLat, prevLng, pLat, pLng)
                    left -= step
                    out += pLat; out += pLng
                    prevLat = pLat; prevLng = pLng
                    i += if (forward) 1 else -1
                }
                if (left <= 0) break
                val next = carryOn(cur, prevLat, prevLng, heading, ways) ?: break
                cur = next.first
                idx = next.second
                forward = next.third
                hops++
            }
            return RadarPath(out.toDoubleArray(), ids)
        }

        /** Index of the first vertex ahead of the car on [w], and whether ahead means up the list. */
        private fun startOnWay(w: RoadWay, lat: Double, lng: Double, bearing: Double): Pair<Int, Boolean> {
            val n = w.pts.size / 2
            var bestSeg = 0
            var bestD = Double.MAX_VALUE
            val mLng = M_LAT * cos(Math.toRadians(lat))
            for (i in 0 until n - 1) {
                val ax = (w.pts[2 * i + 1] - lng) * mLng
                val ay = (w.pts[2 * i] - lat) * M_LAT
                val dx = (w.pts[2 * i + 3] - lng) * mLng - ax
                val dy = (w.pts[2 * i + 2] - lat) * M_LAT - ay
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(ax + t * dx, ay + t * dy)
                if (d < bestD) { bestD = d; bestSeg = i }
            }
            if (n < 2) return 0 to true
            val segBearing = bearingOf(w.pts[2 * bestSeg], w.pts[2 * bestSeg + 1], w.pts[2 * bestSeg + 2], w.pts[2 * bestSeg + 3])
            val forward = w.oneway || RoadMatcher.angleDiff(segBearing, bearing) <= 90.0
            return if (forward) (bestSeg + 1) to true else bestSeg to false
        }

        /** The road that carries on from the end point: its starting vertex there and the direction along it. */
        private fun carryOn(from: RoadWay, lat: Double, lng: Double, heading: Double, ways: List<RoadWay>): Triple<RoadWay, Int, Boolean>? {
            var best: Triple<RoadWay, Int, Boolean>? = null
            var bestScore = Double.MAX_VALUE
            for (w in ways) {
                if (w.id == from.id) continue
                val n = w.pts.size / 2
                for (i in 0 until n) {
                    if (meters(lat, lng, w.pts[2 * i], w.pts[2 * i + 1]) > 3.0) continue
                    // Leave the junction up the list, and (two-way roads) down the list.
                    for (up in booleanArrayOf(true, false)) {
                        if (!up && w.oneway) continue
                        val j = if (up) i + 1 else i - 1
                        if (j !in 0 until n) continue
                        val turn = RoadMatcher.angleDiff(bearingOf(lat, lng, w.pts[2 * j], w.pts[2 * j + 1]), heading)
                        val sameName = from.name.isNotBlank() && w.name == from.name
                        if (turn > if (sameName) 60.0 else 35.0) continue
                        val score = turn - if (sameName) 30.0 else 0.0
                        if (score < bestScore) { bestScore = score; best = Triple(w, j, up) }
                    }
                }
            }
            return best
        }

        /** Distance from the camera to the nearest road among [ways] other than [onPath] ones, in metres. */
        fun otherRoadM(ways: List<RoadWay>, onPath: Set<Long>, lat: Double, lng: Double): Double? {
            val mLng = M_LAT * cos(Math.toRadians(lat))
            var best: Double? = null
            for (w in ways) {
                if (w.id in onPath) continue
                if (w.highway == "service" || w.highway == "footway" || w.highway == "path") continue
                for (i in 0 until w.pts.size - 3 step 2) {
                    val ax = (w.pts[i + 1] - lng) * mLng
                    val ay = (w.pts[i] - lat) * M_LAT
                    val dx = (w.pts[i + 3] - lng) * mLng - ax
                    val dy = (w.pts[i + 2] - lat) * M_LAT - ay
                    val len2 = dx * dx + dy * dy
                    val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                    val d = hypot(ax + t * dx, ay + t * dy)
                    if (best == null || d < best) best = d
                }
            }
            return best
        }

        fun meters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val mLng = M_LAT * cos(Math.toRadians(lat1))
            return hypot((lng2 - lng1) * mLng, (lat2 - lat1) * M_LAT)
        }

        fun bearingOf(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val mLng = M_LAT * cos(Math.toRadians(lat1))
            return (Math.toDegrees(atan2((lng2 - lng1) * mLng, (lat2 - lat1) * M_LAT)) + 360.0) % 360.0
        }
    }
}
