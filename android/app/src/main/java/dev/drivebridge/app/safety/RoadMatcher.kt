package dev.drivebridge.app.safety

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** One OpenStreetMap road: class, posted limit (null = not tagged) and its polyline (lat, lng pairs). */
class RoadWay(val id: Long, val highway: String, val maxSpeed: Int?, val oneway: Boolean, val name: String, val pts: DoubleArray)

/** Reads roads from OpenStreetMap; [RoadTracker] finds the one being driven. */
object RoadMatcher {
    const val M_LAT = 111_320.0

    fun angleDiff(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180) 360 - d else d
    }

    /** OSM maxspeed: "90", "90 km/h", "55 mph"; null for "signals", "none", "EG:urban"… */
    fun parseMaxSpeed(raw: String?): Int? {
        val v = raw?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull() ?: return null
        val kmh = if (raw.contains("mph")) (v * 1.609).toInt() else v
        return kmh.takeIf { it in 5..160 }
    }

    /** Typical Egyptian car limit for a road class, used when the road itself is not tagged. */
    fun estimate(highway: String): Int? = when (highway) {
        "motorway" -> 120
        "trunk" -> 100
        "primary" -> 80
        "secondary", "motorway_link", "trunk_link" -> 60
        "tertiary", "primary_link", "secondary_link" -> 50
        else -> null
    }

    /** Egypt's limit inside cities, whatever the map calls the road: a city bridge is "motorway" there. */
    const val CITY_LIMIT = 60

    /**
     * Guess inside a city. Streets 60; but the city's fast roads (Ring Road, Suez road, the axes) are posted
     * 90–120, and capping them at 60 made the sign wrong all along them (owner 2026-12-07).
     */
    fun cityLimit(highway: String): Int = when (highway) {
        "motorway", "trunk" -> 90
        else -> CITY_LIMIT
    }

    /**
     * The limit posted on other pieces of the same road: same name, a main road class, the most common value
     * (the larger one on a tie). Null for unnamed roads or when no piece has a limit.
     */
    fun limitFromSameRoad(w: RoadWay, ways: List<RoadWay>): Int? {
        if (w.name.isBlank() || w.highway !in MAIN_ROADS) return null
        val counts = HashMap<Int, Int>()
        for (o in ways) {
            if (o.id == w.id || o.name != w.name || o.highway !in MAIN_ROADS) continue
            val v = o.maxSpeed ?: continue
            counts.merge(v, 1, Int::plus)
        }
        return counts.entries.maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })?.key
    }

    private val MAIN_ROADS = setOf("motorway", "trunk", "primary", "secondary")

    /** Homes all around = inside a city. */
    fun inCity(ways: List<RoadWay>, lat: Double, lng: Double): Boolean {
        val mLng = M_LAT * cos(Math.toRadians(lat))
        return ways.count { it.highway == "residential" && it.pts.size > 1 && hypot((it.pts[0] - lat) * M_LAT, (it.pts[1] - lng) * mLng) < 1_000 } >= 15
    }

    /** Overpass `out tags geom` elements → compact JSON for the on-phone cache. */
    fun compact(elements: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until elements.length()) {
            val e = elements.getJSONObject(i)
            val geom = e.optJSONArray("geometry") ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val pts = JSONArray()
            for (k in 0 until geom.length()) {
                val p = geom.optJSONObject(k) ?: continue
                pts.put(p.getDouble("lat")).put(p.getDouble("lon"))
            }
            val oneway = tags.optString("oneway") == "yes" || tags.optString("highway").startsWith("motorway")
            out.put(
                JSONObject().put("i", e.optLong("id")).put("h", tags.optString("highway"))
                    .put("m", parseMaxSpeed(tags.optString("maxspeed")) ?: 0).put("o", oneway)
                    .put("n", tags.optString("name:ar").ifBlank { tags.optString("name") }).put("p", pts),
            )
        }
        return out
    }

    fun parse(cache: JSONArray): List<RoadWay> = (0 until cache.length()).map { i ->
        val o = cache.getJSONObject(i)
        val p = o.getJSONArray("p")
        RoadWay(
            o.getLong("i"), o.getString("h"), o.getInt("m").takeIf { it > 0 }, o.getBoolean("o"), o.optString("n"),
            DoubleArray(p.length()) { p.getDouble(it) },
        )
    }
}
