package dev.drivebridge.app.telemetry

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** One hour of the forecast: "14:00" local time, °C, WeatherSnapshot icon key, chance of rain 0..100 (-1 = unknown). */
data class ForecastHour(val time: String, val tempC: Double, val iconKey: String, val rainPct: Int)

/** One day: "2026-12-07", min/max °C, icon key, chance of rain, sunrise/sunset "06:21". */
data class ForecastDay(val date: String, val minC: Double, val maxC: Double, val iconKey: String, val rainPct: Int, val sunrise: String, val sunset: String)

data class WeatherForecast(
    val tempC: Double,
    val feelsC: Double,
    val humidityPct: Int,
    val windKmh: Double,
    val code: Int,
    val isDay: Boolean,
    val hours: List<ForecastHour>,
    val days: List<ForecastDay>,
    val fetchedAtMs: Long,
)

/**
 * The full weather screen's forecast (owner 2026-12-07: tapping the weather widget opens a weather app). Same free
 * Open-Meteo service and the same coordinates as the widget, nothing else leaves the phone. Kept 15 minutes in memory.
 */
object WeatherForecastClient {
    private const val KEEP_MS = 15 * 60 * 1000L
    @Volatile private var last: WeatherForecast? = null
    @Volatile private var lastLat = 0.0
    @Volatile private var lastLng = 0.0

    fun cached(): WeatherForecast? = last

    suspend fun load(lat: Double, lng: Double): WeatherForecast? {
        val c = last
        val near = kotlin.math.abs(lat - lastLat) < 0.05 && kotlin.math.abs(lng - lastLng) < 0.05
        if (c != null && near && System.currentTimeMillis() - c.fetchedAtMs < KEEP_MS) return c
        return withContext(Dispatchers.IO) {
            runCatching {
                val url = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                        "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
                        "&hourly=temperature_2m,weather_code,is_day,precipitation_probability" +
                        "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max" +
                        "&timezone=auto&forecast_days=7",
                    lat, lng,
                )
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", "DriveBridge-Android/1.0")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    parse(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()?.also { last = it; lastLat = lat; lastLng = lng } ?: c
        }
    }

    private fun parse(root: JSONObject): WeatherForecast {
        val cur = root.getJSONObject("current")
        val curTime = cur.optString("time")
        val h = root.getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val hourTimes = List(times.length()) { times.getString(it) }
        val from = firstHourIndex(hourTimes, curTime)
        val hours = (from until minOf(from + 12, hourTimes.size)).map { i ->
            val code = h.getJSONArray("weather_code").optInt(i)
            val day = h.optJSONArray("is_day")?.optInt(i, 1) != 0
            ForecastHour(
                time = hourTimes[i].substringAfter('T').take(5),
                tempC = h.getJSONArray("temperature_2m").optDouble(i),
                iconKey = WeatherSnapshot.mapWmoCode(code, day).iconKey,
                rainPct = h.optJSONArray("precipitation_probability")?.optInt(i, -1) ?: -1,
            )
        }
        val d = root.getJSONObject("daily")
        val dates = d.getJSONArray("time")
        val days = (0 until dates.length()).map { i ->
            ForecastDay(
                date = dates.getString(i),
                minC = d.getJSONArray("temperature_2m_min").optDouble(i),
                maxC = d.getJSONArray("temperature_2m_max").optDouble(i),
                iconKey = WeatherSnapshot.mapWmoCode(d.getJSONArray("weather_code").optInt(i), true).iconKey,
                rainPct = d.optJSONArray("precipitation_probability_max")?.optInt(i, -1) ?: -1,
                sunrise = d.getJSONArray("sunrise").optString(i).substringAfter('T').take(5),
                sunset = d.getJSONArray("sunset").optString(i).substringAfter('T').take(5),
            )
        }
        return WeatherForecast(
            tempC = cur.optDouble("temperature_2m"),
            feelsC = cur.optDouble("apparent_temperature", cur.optDouble("temperature_2m")),
            humidityPct = cur.optInt("relative_humidity_2m", -1),
            windKmh = cur.optDouble("wind_speed_10m", 0.0),
            code = cur.optInt("weather_code"),
            isDay = cur.optInt("is_day", 1) == 1,
            hours = hours,
            days = days,
            fetchedAtMs = System.currentTimeMillis(),
        )
    }

    /** The hour that holds [now] ("2026-12-07T14:15" → the "2026-12-07T14:00" entry); 0 when it is not in the list. */
    internal fun firstHourIndex(hourTimes: List<String>, now: String): Int {
        if (now.length < 13) return 0
        val hour = now.take(13)
        return hourTimes.indexOfFirst { it.take(13) >= hour }.coerceAtLeast(0)
    }
}
