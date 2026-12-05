package dev.drivebridge.app.safety

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Backup for the speed limit while the surrounding roads cannot be downloaded: asks Valhalla (free, no key) which road this is. */
object RoadLocate {
    /** Blocking; null = no road here, throws on network trouble. */
    fun at(lat: Double, lng: Double, bearingDeg: Float): RoadWay? {
        val body = JSONObject()
            .put("locations", JSONArray().put(JSONObject().put("lat", lat).put("lon", lng).put("heading", bearingDeg.toInt()).put("heading_tolerance", 60).put("radius", 30)))
            .put("costing", "auto").put("verbose", true)
        val conn = (URL("https://valhalla1.openstreetmap.de/locate").openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 8_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", "Dashvia/${dev.drivebridge.app.BuildConfig.VERSION_NAME}")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            return parse(JSONArray(conn.inputStream.bufferedReader().use { it.readText() }))
        } finally {
            conn.disconnect()
        }
    }

    internal fun parse(answer: JSONArray): RoadWay? {
        val edges = answer.optJSONObject(0)?.optJSONArray("edges") ?: return null
        val e = (0 until edges.length()).map { edges.getJSONObject(it) }.minByOrNull { it.optDouble("distance", 1e9) } ?: return null
        val info = e.getJSONObject("edge_info")
        val c = e.getJSONObject("edge").getJSONObject("classification")
        val names = info.optJSONArray("names")
        val name = if (names == null || names.length() == 0) "" else names.getString(names.length() - 1) // route numbers come first
        return RoadWay(
            info.optLong("way_id"), c.optString("classification") + if (c.optBoolean("link")) "_link" else "",
            info.optInt("speed_limit").takeIf { it in 5..160 }, true, name, DoubleArray(0),
        )
    }
}
