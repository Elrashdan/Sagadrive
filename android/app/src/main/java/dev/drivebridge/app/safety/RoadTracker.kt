package dev.drivebridge.app.safety

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong

/**
 * Which road the car is on, remembered over time. A bridge and the street under it share the same spot on
 * the map and GPS cannot tell them apart, but a car only gets from one to the other where they join: so
 * each road keeps a running cost, and moving to a road that does not touch the last one near the car is
 * expensive. It is still possible, because the first guess may be wrong.
 */
class RoadTracker {
    /** [lat], [lng] = the car's place on the road, [bearing] = the road's direction of travel there. */
    class Match(val way: RoadWay, val lat: Double, val lng: Double, val bearing: Double, val offM: Double, val plausible: List<RoadWay>)

    private class Candidate(val way: RoadWay, val cost: Double, val lat: Double, val lng: Double, val bearing: Double, val offM: Double)

    private var costs: Map<Long, Double> = emptyMap()

    fun reset() {
        costs = emptyMap()
    }

    fun update(ways: List<RoadWay>, lat: Double, lng: Double, bearingDeg: Double, speedKmh: Int, accuracyM: Float): Match? {
        val mLat = RoadMatcher.M_LAT
        val mLng = mLat * cos(Math.toRadians(lat))
        val moving = speedKmh >= 8 // heading is unreliable when stopped
        val sigma = accuracyM.toDouble().coerceIn(15.0, 40.0)
        val joinM = 40 + speedKmh / 3.6 * 1.5
        val joins = HashMap<Long, MutableList<Long>>() // junction near the car → roads that meet there
        val seen = ArrayList<Candidate>()
        for (w in ways) {
            var best: Candidate? = null
            for (i in 0 until w.pts.size - 1 step 2) {
                val ax = (w.pts[i + 1] - lng) * mLng
                val ay = (w.pts[i] - lat) * mLat
                if (hypot(ax, ay) < joinM) joins.getOrPut(node(w.pts[i], w.pts[i + 1])) { ArrayList() } += w.id
                if (i + 3 >= w.pts.size) continue
                val dx = (w.pts[i + 3] - lng) * mLng - ax
                val dy = (w.pts[i + 2] - lat) * mLat - ay
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(ax + t * dx, ay + t * dy)
                if (d > MAX_DISTANCE_M) continue
                var along = (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
                var off = RoadMatcher.angleDiff(along, bearingDeg)
                if (!w.oneway && off > 90) {
                    along = (along + 180) % 360.0
                    off = 180 - off
                }
                if (moving && off > 60) continue // a crossing road, or the opposite carriageway
                var cost = d * d / (2 * sigma * sigma) + if (moving) off * off / 1_800.0 else 0.0
                // Nobody drives 80 km/h on the side street next to the motorway.
                if (speedKmh > 75 && (RoadMatcher.estimate(w.highway) ?: 0) < 60) cost += 1.5
                if (best == null || cost < best.cost) {
                    best = Candidate(w, cost, lat + (ay + t * dy) / mLat, lng + (ax + t * dx) / mLng, along, d)
                }
            }
            best?.let { seen += it }
        }
        if (seen.isEmpty()) return null

        val group = groups(joins.values)
        val reach = HashMap<Long, Double>() // cheapest way into each group of joined roads
        costs.forEach { (id, c) -> group[id]?.let { g -> reach.merge(g, c, ::minOf) } }
        val jump = JUMP_COST // the cheapest road so far always costs 0
        val total = seen.associate { c ->
            val from = minOf(costs[c.way.id] ?: jump, group[c.way.id]?.let { reach[it] } ?: jump, jump)
            // Standing still the same bad fix repeats: it is not new evidence.
            c.way.id to from + if (moving || costs.isEmpty()) c.cost else c.cost * 0.02
        }
        val min = total.values.min()
        costs = total.mapValues { it.value - min }
        val best = seen.minByOrNull { costs.getValue(it.way.id) }!!
        return Match(best.way, best.lat, best.lng, best.bearing, best.offM, seen.map { it.way }.filter { costs.getValue(it.id) < PLAUSIBLE })
    }

    /** Roads joined (also through one another) at the junctions near the car get the same number. */
    private fun groups(joins: Collection<List<Long>>): Map<Long, Long> {
        val parent = HashMap<Long, Long>()
        fun root(id: Long): Long {
            var r = id
            while (parent.getOrPut(r) { r } != r) r = parent.getValue(r)
            return r
        }
        joins.forEach { ids -> ids.forEach { parent[root(it)] = root(ids[0]) } }
        return parent.keys.toList().associateWith { root(it) }
    }

    private fun node(lat: Double, lng: Double): Long = ((lat * 1e7).roundToLong() shl 32) xor ((lng * 1e7).roundToLong() and 0xFFFFFFFFL)

    private companion object {
        const val MAX_DISTANCE_M = 45.0
        const val JUMP_COST = 25.0
        const val PLAUSIBLE = 5.0
    }
}
