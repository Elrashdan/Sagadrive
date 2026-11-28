package com.protonsaga.headunit.location

import android.location.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class SpeedLimitResult(
    val limitKmh: Int?,
    val roadName: String? = null
)

/**
 * Throttled & cached OpenStreetMap Overpass API speed limit detector (zero API keys).
 * Triggers only when vehicle moves > 150 meters or after 15 seconds.
 */
class OverpassSpeedLimitService {
    private var lastLocation: Location? = null
    private var lastQueryMs: Long = 0L
    private var cachedResult: SpeedLimitResult = SpeedLimitResult(null)

    suspend fun queryIfNeeded(location: Location): SpeedLimitResult {
        val now = System.currentTimeMillis()
        val prev = lastLocation
        val movedMeters = prev?.distanceTo(location) ?: Float.MAX_VALUE
        val elapsedMs = now - lastQueryMs

        if (movedMeters < 150f && elapsedMs < 15_000L) {
            return cachedResult
        }

        return withContext(Dispatchers.IO) {
            try {
                val query = "[out:json];way(around:35,${location.latitude},${location.longitude})[\"maxspeed\"];out tags;"
                val url = URL("https://overpass-api.de/api/interpreter")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
                conn.outputStream.use { os ->
                    os.write("data=${URLEncoder.encode(query, "UTF-8")}".toByteArray())
                }

                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val body = conn.inputStream.bufferedReader().readText()
                    val elements = JSONObject(body).optJSONArray("elements")
                    var foundLimit: Int? = null
                    var foundRoad: String? = null
                    if (elements != null) {
                        for (i in 0 until elements.length()) {
                            val tags = elements.getJSONObject(i).optJSONObject("tags") ?: continue
                            val maxspeed = tags.optString("maxspeed", "")
                            val digits = Regex("""\d{2,3}""").find(maxspeed)?.value?.toIntOrNull()
                            if (digits != null) {
                                foundLimit = digits
                                foundRoad = tags.optString("name:ar")
                                    .ifBlank { tags.optString("name") }
                                break
                            }
                        }
                    }
                    lastLocation = location
                    lastQueryMs = now
                    cachedResult = SpeedLimitResult(foundLimit, foundRoad)
                    cachedResult
                } else {
                    if (now - lastQueryMs < 90_000L) cachedResult else SpeedLimitResult(null)
                }
            } catch (_: Exception) {
                if (now - lastQueryMs < 90_000L) cachedResult else SpeedLimitResult(null)
            }
        }
    }
}
