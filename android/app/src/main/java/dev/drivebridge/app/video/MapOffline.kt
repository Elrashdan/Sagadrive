package dev.drivebridge.app.video

import android.content.Context
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.math.cos

/**
 * Keeps the map around Home and Work on the phone (both day and night styles), so the daily drives
 * show a map even with no internet. Downloaded once per saved place, only while online.
 * shortcut: 12 km around each place, zoom 10–14 (OpenFreeMap's deepest tiles; closer zooms are drawn from 14).
 */
object MapOffline {
    private const val RADIUS_M = 12_000.0
    private const val PREFS = "map_offline"
    private var busy = false

    fun ensure(context: Context, places: List<Pair<Double, Double>>, online: Boolean) {
        if (!online || busy) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val todo = places.flatMap { p -> listOf(LibreCockpitMap.NIGHT_STYLE, LibreCockpitMap.DAY_STYLE).map { p to it } }
            .firstOrNull { (p, style) -> !prefs.getBoolean(key(p, style), false) } ?: return
        busy = true
        val (p, style) = todo
        runCatching {
            MapLibre.getInstance(context.applicationContext)
            val def = OfflineTilePyramidRegionDefinition(style, bounds(p.first, p.second), 10.0, 14.0, context.resources.displayMetrics.density)
            OfflineManager.getInstance(context).createOfflineRegion(def, key(p, style).toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) = download(offlineRegion) { ok ->
                    if (ok) prefs.edit().putBoolean(key(p, style), true).apply()
                    busy = false
                }
                override fun onError(error: String) {
                    android.util.Log.w("DB/Map", "Offline region not created: $error")
                    busy = false
                }
            })
        }.onFailure {
            android.util.Log.w("DB/Map", "Offline map failed", it)
            busy = false
        }
    }

    private fun download(region: OfflineRegion, done: (Boolean) -> Unit) {
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (!status.isComplete) return
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                android.util.Log.i("DB/Map", "Offline map saved: ${status.completedResourceCount} files, ${status.completedResourceSize / 1_048_576} MB")
                done(true)
            }
            // A dropped connection: stop now, the next call (next minute) starts the place again.
            override fun onError(error: OfflineRegionError) {
                android.util.Log.w("DB/Map", "Offline map download error: ${error.reason} ${error.message}")
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = done(false)
                    override fun onError(error: String) = done(false)
                })
            }
            override fun mapboxTileCountLimitExceeded(limit: Long) = Unit // only Mapbox-hosted tiles count
        })
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    internal fun key(p: Pair<Double, Double>, style: String) = String.format(java.util.Locale.US, "%.3f,%.3f|%s", p.first, p.second, style.substringAfterLast('/'))

    internal fun bounds(lat: Double, lng: Double): LatLngBounds {
        val dLat = RADIUS_M / 111_320.0
        val dLng = RADIUS_M / (111_320.0 * cos(Math.toRadians(lat)))
        return LatLngBounds.Builder().include(LatLng(lat - dLat, lng - dLng)).include(LatLng(lat + dLat, lng + dLng)).build()
    }
}
