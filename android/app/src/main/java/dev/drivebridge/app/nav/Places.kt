package dev.drivebridge.app.nav

import dev.drivebridge.app.safety.RoadSafetyEngine
import dev.drivebridge.app.video.Poi
import dev.drivebridge.app.video.PoiKind
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/** Nearby places and place search from Photon (OpenStreetMap data, free, no key): answers in under a second. Blocking calls. */
object Places {
    private class Cached(val lat: Double, val lng: Double, val at: Long, val list: List<Poi>)
    private val cache = java.util.concurrent.ConcurrentHashMap<PoiKind, Cached>()

    /** Nearest first; throws when the service cannot be reached. */
    fun nearby(lat: Double, lng: Double, kind: PoiKind): List<Poi> {
        val now = System.currentTimeMillis()
        cache[kind]?.let { if (now - it.at < 10 * 60_000L && RoadSafetyEngine.haversine(lat, lng, it.lat, it.lng) < 1_000) return sort(it.list, lat, lng) }
        val json = get("https://photon.komoot.io/reverse?lat=$lat&lon=$lng&osm_tag=${kind.osmTag}&radius=10&limit=20")
        return sort(parse(json, kind), lat, lng).also { cache[kind] = Cached(lat, lng, now, it) }
    }

    /** Arabic letters in the query = Arabic, else English: from the words, never the screen's language (item 44). */
    fun queryArabic(text: String): Boolean = text.any { it in '؀'..'ۿ' || it in 'ݐ'..'ݿ' }

    /** Search rings around the car in metres (item 45): near, the area, the region, then the whole world (null). */
    internal val RINGS = listOf(10_000.0, 80_000.0, 800_000.0, null)

    /** What the last search did, for the log: language sent, ring that answered, results. */
    @Volatile var lastSearch = ""
        private set

    /**
     * Best matches for a typed or spoken place: the nearest ring around the car that has any, closest first.
     * Photon has no Arabic language option: Arabic queries go without one (matched against the map's own names,
     * which are local), Latin ones with lang=en. Nothing about the region is fixed: the rings come from the car's place.
     */
    fun search(text: String, lat: Double?, lng: Double?): List<Poi> {
        val ar = queryArabic(text)
        val q = "https://photon.komoot.io/api/?q=${URLEncoder.encode(text, "UTF-8")}${if (ar) "" else "&lang=en"}&limit=10"
        if (lat == null || lng == null) {
            return parse(get(q), null).also { lastSearch = "language ${if (ar) "ar (map names)" else "en"}, no location: whole world, ${it.size} results" }
        }
        for (r in RINGS) {
            val list = parse(get(q + "&lat=$lat&lon=$lng" + (r?.let { "&bbox=" + bbox(lat, lng, it) } ?: "")), null)
            if (list.isEmpty() && r != null) continue
            lastSearch = "language ${if (ar) "ar (map names)" else "en"}, ring ${r?.let { "${(it / 1000).toInt()} km" } ?: "world"}, ${list.size} results"
            return if (r == null) list else sort(list, lat, lng)
        }
        return emptyList()
    }

    /** minLon,minLat,maxLon,maxLat around a point. */
    internal fun bbox(lat: Double, lng: Double, radiusM: Double): String {
        val dLat = radiusM / 111_320.0
        val dLng = radiusM / (111_320.0 * kotlin.math.cos(Math.toRadians(lat)).coerceAtLeast(0.01))
        return String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", (lng - dLng).coerceAtLeast(-180.0), (lat - dLat).coerceAtLeast(-90.0), (lng + dLng).coerceAtMost(180.0), (lat + dLat).coerceAtMost(90.0))
    }

    /** A typed name, "lat, lng", or a link shared from Google Maps. */
    fun find(text: String, lat: Double?, lng: Double?): List<Poi> {
        coordinates(text)?.let { return listOf(point(it)) }
        val link = Regex("https://\\S+").find(text)?.value ?: return search(text, lat, lng)
        if (!isMapLink(link)) return emptyList()
        val full = URLDecoder.decode(resolve(link), "UTF-8")
        coordinates(full)?.let { return listOf(point(it)) }
        // The link names a place without saying where it is.
        val name = Regex("[?&](?:q|query|destination)=([^&]+)").find(full)?.groupValues?.get(1) ?: Regex("/place/([^/]+)").find(full)?.groupValues?.get(1) ?: return emptyList()
        return search(name.replace('+', ' '), lat, lng)
    }

    private fun point(c: Pair<Double, Double>) = Poi(String.format(Locale.US, "%.5f, %.5f", c.first, c.second), c.first, c.second, null)

    /** The exact pin (!3d!4d) wins over the middle of the view (@). */
    internal fun coordinates(text: String): Pair<Double, Double>? {
        val s = text.map { if (it in '٠'..'٩') '0' + (it - '٠') else if (it == '٫') '.' else if (it == '،') ',' else it }.joinToString("").trim()
        val n = "(-?\\d{1,3}\\.\\d+)"
        val found = listOf("!3d$n!4d$n", "[?&](?:q|query|destination|daddr|ll)=(?:loc:)?$n,\\s*\\+?$n", "@$n,$n", "/search/$n,\\s*\\+?$n", "^$n\\s*,\\s*$n$")
            .firstNotNullOfOrNull { Regex(it).find(s) } ?: return null
        val lat = found.groupValues[1].toDouble()
        val lng = found.groupValues[2].toDouble()
        return if (lat in -90.0..90.0 && lng in -180.0..180.0) lat to lng else null
    }

    internal fun isMapLink(url: String): Boolean = runCatching { URL(url) }.getOrNull()?.let {
        it.protocol == "https" && (it.host == "maps.app.goo.gl" || it.host == "goo.gl" || Regex("(www\\.|maps\\.)?google\\.(com|com\\.eg)").matches(it.host))
    } == true

    /** Follows a short link to its full address, inside Google's own hosts only. */
    private fun resolve(link: String): String {
        var url = link
        repeat(5) {
            if (coordinates(URLDecoder.decode(url, "UTF-8")) != null) return url
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 6_000
            conn.readTimeout = 8_000
            val next = try { conn.getHeaderField("Location") } finally { conn.disconnect() }
            if (next == null) return url
            url = URL(URL(url), next).toString()
            if (!isMapLink(url)) return url
        }
        return url
    }

    private fun sort(list: List<Poi>, lat: Double, lng: Double) = list.sortedBy { RoadSafetyEngine.haversine(lat, lng, it.lat, it.lng) }

    internal fun parse(json: JSONObject, kind: PoiKind?): List<Poi> {
        val features = json.optJSONArray("features") ?: return emptyList()
        return (0 until features.length()).mapNotNull { i ->
            val f = features.getJSONObject(i)
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val p = f.getJSONObject("properties")
            val name = p.optString("name").ifBlank { p.optString("street") }.ifBlank { kind?.labelAr ?: return@mapNotNull null }
            val area = listOf(p.optString("street"), p.optString("district"), p.optString("city"), p.optString("country"))
                .filter { it.isNotBlank() && it != name }.distinct().take(2).joinToString("، ")
            Poi(name, c.getDouble(1), c.getDouble(0), kind, area, p.optString("type"))
        }.distinctBy { it.name + (it.lat * 2000).toInt() + (it.lng * 2000).toInt() }
    }

    private fun get(url: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "Dashvia/${dev.drivebridge.app.BuildConfig.VERSION_NAME}")
        }
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
