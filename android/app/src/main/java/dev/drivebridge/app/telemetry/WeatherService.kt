package dev.drivebridge.app.telemetry

import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs

data class WeatherSnapshot(
    val temperatureC: Double,
    val weatherCode: Int,
    val windSpeedKmh: Double,
    val isDay: Boolean,
    val conditionAr: String,
    val conditionEn: String,
    val iconKey: String,
    val latitude: Double,
    val longitude: Double,
    val fetchedAtMs: Long,
) {
    fun toJson(): String = JSONObject().apply {
        put("temperatureC", temperatureC)
        put("weatherCode", weatherCode)
        put("windSpeedKmh", windSpeedKmh)
        put("isDay", isDay)
        put("latitude", latitude)
        put("longitude", longitude)
        put("fetchedAtMs", fetchedAtMs)
    }.toString()

    companion object {
        fun fromJson(raw: String): WeatherSnapshot? {
            if (raw.isBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                val code = obj.getInt("weatherCode")
                val isDay = obj.optBoolean("isDay", true)
                val mapped = mapWmoCode(code, isDay)
                WeatherSnapshot(
                    temperatureC = obj.getDouble("temperatureC"),
                    weatherCode = code,
                    windSpeedKmh = obj.optDouble("windSpeedKmh", 0.0),
                    isDay = isDay,
                    conditionAr = mapped.ar,
                    conditionEn = mapped.en,
                    iconKey = mapped.iconKey,
                    latitude = obj.optDouble("latitude", 0.0),
                    longitude = obj.optDouble("longitude", 0.0),
                    fetchedAtMs = obj.optLong("fetchedAtMs", 0L),
                )
            }.getOrNull()
        }

        data class WmoCondition(val ar: String, val en: String, val iconKey: String)

        fun mapWmoCode(code: Int, isDay: Boolean): WmoCondition = when (code) {
            0 -> WmoCondition(
                ar = if (isDay) "صافي" else "سماء صافية",
                en = "Clear",
                iconKey = if (isDay) "SUN" else "MOON",
            )
            1, 2 -> WmoCondition("غائم جزئياً", "Partly Cloudy", if (isDay) "PARTLY" else "CLOUD")
            3 -> WmoCondition("غائم", "Overcast", "CLOUD")
            45, 48 -> WmoCondition("ضباب", "Fog", "FOG")
            51, 53, 55, 56, 57 -> WmoCondition("رذاذ", "Drizzle", "RAIN")
            61, 63, 65, 66, 67, 80, 81, 82 -> WmoCondition("مطر", "Rain", "RAIN")
            71, 73, 75, 77, 85, 86 -> WmoCondition("ثلوج", "Snow", "SNOW")
            95, 96, 99 -> WmoCondition("عاصفة رعدية", "Thunderstorm", "STORM")
            else -> WmoCondition("طقس متقلب", "Weather", "CLOUD")
        }
    }
}

/**
 * Fetches live weather directly from Open-Meteo (free, no API key required) using the phone's
 * real GNSS coordinates, with both in-memory and DataStore persistence for offline driving stretches.
 */
class WeatherService(
    private val settingsRepository: SettingsRepository,
    private val logger: DiagnosticLogger,
) {
    @Volatile
    private var lastFetched: WeatherSnapshot? = null

    @Volatile
    private var lastAttemptMs: Long = 0L

    suspend fun loadCached(): WeatherSnapshot? {
        lastFetched?.let { return it }
        val raw = runCatching { settingsRepository.currentSettings().cachedWeatherJson }.getOrDefault("")
        val parsed = WeatherSnapshot.fromJson(raw)
        if (parsed != null) lastFetched = parsed
        return parsed
    }

    suspend fun fetchIfNeeded(latitude: Double, longitude: Double): WeatherSnapshot? {
        val now = System.currentTimeMillis()
        val cached = lastFetched ?: loadCached()
        if (cached != null) {
            val ageMs = now - cached.fetchedAtMs
            val movedFar = abs(cached.latitude - latitude) > 0.05 || abs(cached.longitude - longitude) > 0.05
            if (ageMs < REFRESH_INTERVAL_MS && !movedFar) {
                return cached
            }
        }
        if (now - lastAttemptMs < MIN_RETRY_GAP_MS) {
            return cached
        }
        lastAttemptMs = now

        val fresh = fetchFromOpenMeteo(latitude, longitude) ?: return cached
        lastFetched = fresh
        runCatching { settingsRepository.saveCachedWeatherJson(fresh.toJson()) }
        return fresh
    }

    private suspend fun fetchFromOpenMeteo(latitude: Double, longitude: Double): WeatherSnapshot? =
        withContext(Dispatchers.IO) {
            runCatching {
                val urlStr = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,wind_speed_10m,is_day&timezone=auto",
                    latitude,
                    longitude,
                )
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6_000
                    readTimeout = 6_000
                    setRequestProperty("User-Agent", "DriveBridge-Android/1.0")
                }
                try {
                    if (conn.responseCode !in 200..299) {
                        logger.w("WeatherService", "Open-Meteo HTTP ${conn.responseCode}")
                        return@withContext null
                    }
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = JSONObject(body)
                    val current = root.getJSONObject("current")
                    val temp = current.getDouble("temperature_2m")
                    val code = current.getInt("weather_code")
                    val wind = current.optDouble("wind_speed_10m", 0.0)
                    val isDay = current.optInt("is_day", 1) == 1
                    val mapped = WeatherSnapshot.mapWmoCode(code, isDay)
                    WeatherSnapshot(
                        temperatureC = temp,
                        weatherCode = code,
                        windSpeedKmh = wind,
                        isDay = isDay,
                        conditionAr = mapped.ar,
                        conditionEn = mapped.en,
                        iconKey = mapped.iconKey,
                        latitude = latitude,
                        longitude = longitude,
                        fetchedAtMs = System.currentTimeMillis(),
                    )
                } finally {
                    conn.disconnect()
                }
            }.onFailure { err ->
                logger.w("WeatherService", "Weather fetch failed (keeping cache): ${err.message}")
            }.getOrNull()
        }

    companion object {
        private const val REFRESH_INTERVAL_MS = 10 * 60 * 1000L
        private const val MIN_RETRY_GAP_MS = 45_000L
    }
}
