package dev.drivebridge.app.safety

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Which camera ahead the driver is warned about (owner, 1.25.1 drive): a camera on the other carriageway of a
 * divided road was announced, and two cameras ahead took turns. The cameras file has no direction, but the map
 * draws each carriageway as its own one-way road: a camera that lies closer to a one-way road going the other way
 * than to any road going the car's way belongs to the cars coming back.
 */
internal object RadarPick {
    /** A camera this far from every road is not judged by the roads (map missing there). */
    private const val ROAD_NEAR_M = 35.0

    /** Nearest road going the car's way and nearest one-way road going against it, in metres (null = none near). */
    class Sides(val withM: Double?, val againstM: Double?)

    fun sides(ways: List<RoadWay>, lat: Double, lng: Double, headingDeg: Double): Sides {
        val mLat = RoadMatcher.M_LAT
        val mLng = mLat * cos(Math.toRadians(lat))
        var with: Double? = null
        var against: Double? = null
        for (w in ways) {
            for (i in 0 until w.pts.size - 3 step 2) {
                val ax = (w.pts[i + 1] - lng) * mLng
                val ay = (w.pts[i] - lat) * mLat
                val dx = (w.pts[i + 3] - lng) * mLng - ax
                val dy = (w.pts[i + 2] - lat) * mLat - ay
                val len2 = dx * dx + dy * dy
                if (len2 == 0.0) continue
                val t = (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(ax + t * dx, ay + t * dy)
                if (d > ROAD_NEAR_M) continue
                val along = (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
                val off = RoadMatcher.angleDiff(along, headingDeg)
                val goesWith = off <= 60 || (!w.oneway && off >= 120)
                val goesAgainst = w.oneway && off >= 120
                if (goesWith && (with == null || d < with)) with = d
                if (goesAgainst && (against == null || d < against)) against = d
            }
        }
        return Sides(with, against)
    }

    /**
     * True when the camera belongs to the carriageway coming the other way: a one-way road against the car is
     * nearer to it, and it is more than 10 m from the car's own carriageway (owner 2026-12-09: a missed camera
     * costs far more than a false warning on the right road).
     */
    fun onOtherSide(s: Sides): Boolean {
        val against = s.againstM ?: return false
        val with = s.withM ?: return true // only a road against the car near it
        return with > OWN_SIDE_M && against < with
    }

    private const val OWN_SIDE_M = 10.0

    /**
     * The camera to warn about: the nearest one ahead, not on the other carriageway. [held] (the camera already
     * announced) stays chosen through a heading wobble (wider cone) until it is passed, so two cameras do not take
     * turns; a nearer new camera still wins.
     */
    fun pick(
        cameras: List<RadarPoint>,
        lat: Double,
        lng: Double,
        headingDeg: Double,
        leadM: Int,
        held: RadarPoint?,
        skipped: (RadarPoint) -> Unit = {},
        path: RadarPath? = null,
        offPath: (RadarPoint, String) -> Unit = { _, _ -> },
        waysAt: (RadarPoint) -> List<RoadWay>?,
    ): Pair<RadarPoint, Double>? {
        var best: Pair<RadarPoint, Double>? = null
        // A line shorter than this (map not loaded yet, junction right ahead) says too little: use the narrow cone.
        val line = path?.takeIf { it.pts.size >= 4 }
        for (c in cameras) {
            val d = dist(lat, lng, c.lat, c.lng)
            if (d > leadM) continue
            val off = RoadMatcher.angleDiff(bearing(lat, lng, c.lat, c.lng), headingDeg)
            if (off > 90.0 && d > 15.0) continue // behind the car
            val isHeld = c.id == held?.id
            val ways = waysAt(c)
            var along = d
            if (line != null) {
                // On the road being driven (or the route), not on a street beside it or crossing it.
                val at = line.locate(c.lat, c.lng) ?: continue
                val near = if (isHeld) RadarPath.ON_LINE_M + 12.0 else RadarPath.ON_LINE_M
                if (at.offM > near || at.alongM < 5.0 || at.alongM > leadM + 20.0) {
                    if (at.offM <= 80.0 && at.alongM in 5.0..leadM.toDouble()) offPath(c, "${at.offM.toInt()} m from the road ahead")
                    continue
                }
                // Within 30 m of the road ahead it is this road's camera, even when another road passes closer to the
                // node (owner 2026-12-09: 10 of 20 missed on 8 Dec, "closer to another road (0 m) than ... (14 m)").
                along = at.alongM
            } else {
                // No road line: only cameras almost straight ahead (the old wide cone took the street beside).
                val ahead = narrowAhead(d, off) || (isHeld && off <= 60.0 && d > 15.0)
                if (!ahead) continue
            }
            // Once announced, a later match that disagrees does not drop it: only passing it does.
            if (!isHeld && ways != null && onOtherSide(sides(ways, c.lat, c.lng, headingDeg))) { skipped(c); continue }
            if (best == null || along < best.second) best = c to along
        }
        return best
    }

    /** Without the road: up to 50° off the heading and at most 25 m (+4 % of the distance) to the side of the car's line. */
    fun narrowAhead(distanceM: Double, off: Double) = off <= 50.0 && distanceM * sin(Math.toRadians(off)) <= 25 + 0.04 * distanceM

    // Same formulas as RoadSafetyEngine's; that object needs Android to start, these run in plain tests.
    private fun dist(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * 6_371_000.0 * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun bearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lng2 - lng1)
        return (Math.toDegrees(atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl))) + 360.0) % 360.0
    }
}
