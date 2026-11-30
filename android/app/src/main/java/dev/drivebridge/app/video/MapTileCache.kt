package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/**
 * Live OpenStreetMap tile fetcher with in-memory LRU cache, app-cache disk persistence, and
 * automatic fallback to bundled offline `assets/tiles/{z}/{x}/{y}.png` tiles.
 */
class MapTileCache(private val context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val diskDir = File(appContext.cacheDir, "dark_tiles_2x").apply { mkdirs() }

    private val memoryCache = object : LruCache<String, Bitmap>(48) {}
    private val inFlight = Collections.synchronizedSet(HashSet<String>())

    fun getTile(z: Int, x: Int, y: Int, isOnline: Boolean, onTileReady: () -> Unit): Bitmap? {
        val n = 1 shl z
        val wrappedX = ((x % n) + n) % n
        if (y < 0 || y >= n) return null

        val key = "$z/$wrappedX/$y"
        memoryCache.get(key)?.let { return it }

        if (inFlight.add(key)) {
            scope.launch {
                try {
                    val bmp = loadFromDisk(z, wrappedX, y)
                        ?: (if (isOnline) downloadAndCache(z, wrappedX, y) else null)
                        ?: loadFromAssets(z, wrappedX, y)
                    if (bmp != null) {
                        memoryCache.put(key, bmp)
                        onTileReady()
                    }
                } finally {
                    inFlight.remove(key)
                }
            }
        }
        return null
    }

    private fun loadFromDisk(z: Int, x: Int, y: Int): Bitmap? {
        val file = File(diskDir, "${z}_${x}_${y}.png")
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun loadFromAssets(z: Int, x: Int, y: Int): Bitmap? {
        return runCatching {
            appContext.assets.open("tiles/$z/$x/$y.png").use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
    }

    private fun downloadAndCache(z: Int, x: Int, y: Int): Bitmap? {
        return runCatching {
            // Dark basemap (CARTO Dark Matter, OpenStreetMap data) to match the cockpit design.
            val sub = "abcd"[(x + y) % 4]
            // @2x = 512px retina tiles drawn into 256px cells: crisper streets and Arabic labels.
            val url = URL("https://$sub.basemaps.cartocdn.com/dark_all/$z/$x/$y@2x.png")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("User-Agent", "DriveBridge-Android-Infotainment/1.0")
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.isEmpty()) return null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val file = File(diskDir, "${z}_${x}_${y}.png")
                runCatching {
                    FileOutputStream(file).use { it.write(bytes) }
                }
                bmp
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    companion object {
        /** Converts WGS-84 latitude/longitude into fractional Slippy-Map tile coordinates at [zoom]. */
        fun latLngToTileXY(latDeg: Double, lngDeg: Double, zoom: Int): Pair<Double, Double> {
            val n = 2.0.pow(zoom.toDouble())
            val clampedLat = latDeg.coerceIn(-85.0511, 85.0511)
            val latRad = Math.toRadians(clampedLat)
            val x = ((lngDeg + 180.0) / 360.0) * n
            val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
            return x to y
        }
    }
}
