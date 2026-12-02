package dev.drivebridge.app.nav

import java.net.HttpURLConnection
import java.net.URL

/** Live traffic flow from TomTom (covers Egypt). Free with the owner's own key; there is no keyless source. */
object Traffic {
    /** "relative0-dark": green = free, orange = slow, red = jammed, compared with the road's free speed. */
    fun tiles(key: String) = "https://api.tomtom.com/traffic/map/4/tile/flow/relative0-dark/{z}/{x}/{y}.png?tileSize=512&key=$key"

    /** Blocking: 200 = the key works, 401/403 = refused, 0 = no connection. */
    fun check(key: String): Int = runCatching {
        val conn = URL(tiles(key).replace("{z}/{x}/{y}", "12/2403/1689")).openConnection() as HttpURLConnection // central Cairo
        conn.connectTimeout = 6_000
        conn.readTimeout = 8_000
        try { conn.responseCode } finally { conn.disconnect() }
    }.getOrDefault(0)
}
