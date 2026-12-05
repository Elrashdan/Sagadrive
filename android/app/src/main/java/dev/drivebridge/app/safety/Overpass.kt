package dev.drivebridge.app.safety

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Free OpenStreetMap queries. Any public server may be down or overloaded, so all are asked and the first answer wins. */
object Overpass {
    private val servers = listOf(
        "https://overpass.private.coffee/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
    )
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "overpass").apply { isDaemon = true } }

    /** Blocking; throws when every server fails. */
    fun query(q: String): JSONObject = pool.invokeAny(servers.map { Callable { ask(it, q) } }, 25, TimeUnit.SECONDS)

    private fun ask(server: String, q: String): JSONObject {
        val conn = (URL(server).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 22_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("User-Agent", "Dashvia/${dev.drivebridge.app.BuildConfig.VERSION_NAME}")
        }
        try {
            conn.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
