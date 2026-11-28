package com.protonsaga.headunit.location

import android.location.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

enum class RadarType { FIXED, MOBILE, RED_LIGHT, AVERAGE_ZONE }

data class RadarCamera(
    val id: String,
    val lat: Double,
    val lng: Double,
    val speedLimitKmh: Int,
    val type: RadarType,
    val labelAr: String,
    val labelEn: String
)

data class ActiveRadarAlert(
    val camera: RadarCamera,
    val distanceMeters: Int,
    val isOverLimit: Boolean
)

/**
 * Radarbot-style proximity & directional approach alert engine.
 * Combines curated known radar locations with OpenStreetMap `highway=speed_camera` nodes.
 */
class RadarAlertEngine(
    private val knownCameras: MutableList<RadarCamera> = defaultKnownCameras().toMutableList()
) {
    companion object {
        fun defaultKnownCameras(): List<RadarCamera> = listOf(
            RadarCamera("rad-moshir-1", 30.0195, 31.3958, 80, RadarType.FIXED, "رادار ثابت · محور المشير طنطاوي", "Fixed Radar · El-Moshir Tantawy"),
            RadarCamera("rad-ring-1", 30.0289, 31.4218, 100, RadarType.FIXED, "رادار ثابت · الطريق الدائري", "Fixed Radar · Cairo Ring Road"),
            RadarCamera("rad-90-north", 30.0352, 31.4382, 80, RadarType.MOBILE, "رادار متحرك · التسعين الشمالي", "Mobile Radar · North 90th St"),
            RadarCamera("rad-90-south", 30.0258, 31.4418, 60, RadarType.RED_LIGHT, "كاميرا إشارة وسرعة · التسعين الجنوبي", "Red Light Cam · South 90th St")
        )
    }

    fun evaluateApproach(
        currentLocation: Location,
        headingDeg: Float,
        currentSpeedKmh: Int,
        alertRadiusMeters: Float = 800f
    ): ActiveRadarAlert? {
        var nearest: ActiveRadarAlert? = null

        for (cam in knownCameras) {
            val target = Location("radar").apply {
                latitude = cam.lat
                longitude = cam.lng
            }
            val distance = currentLocation.distanceTo(target)
            if (distance > alertRadiusMeters || distance < 12f) continue

            val bearingToCam = (currentLocation.bearingTo(target) + 360f) % 360f
            val angleDiff = abs(headingDeg - bearingToCam).let { if (it > 180f) 360f - it else it }
            if (angleDiff > 68f) continue

            if (nearest == null || distance < nearest.distanceMeters) {
                nearest = ActiveRadarAlert(
                    camera = cam,
                    distanceMeters = distance.toInt(),
                    isOverLimit = currentSpeedKmh > cam.speedLimitKmh
                )
            }
        }
        return nearest
    }

    suspend fun refreshOsmSpeedCameras(lat: Double, lng: Double) = withContext(Dispatchers.IO) {
        try {
            val query = "[out:json];node(around:2500,$lat,$lng)[\"highway\"=\"speed_camera\"];out;"
            val conn = (URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 5000
                doOutput = true
            }
            conn.outputStream.use { it.write("data=${URLEncoder.encode(query, "UTF-8")}".toByteArray()) }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val elements = JSONObject(conn.inputStream.bufferedReader().readText()).optJSONArray("elements") ?: return@withContext
                for (i in 0 until elements.length()) {
                    val node = elements.getJSONObject(i)
                    val id = "osm-${node.getLong("id")}"
                    if (knownCameras.none { it.id == id }) {
                        val tags = node.optJSONObject("tags")
                        val limit = tags?.optString("maxspeed")?.filter { it.isDigit() }?.toIntOrNull() ?: 80
                        knownCameras.add(
                            RadarCamera(
                                id = id,
                                lat = node.getDouble("lat"),
                                lng = node.getDouble("lon"),
                                speedLimitKmh = limit,
                                type = RadarType.FIXED,
                                labelAr = "رادار طريق (OSM) · $limit كم/س",
                                labelEn = "Speed Camera (OSM) · $limit km/h"
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Keep cached known cameras offline
        }
    }
}
