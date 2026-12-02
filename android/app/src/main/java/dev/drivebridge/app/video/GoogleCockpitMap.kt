package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.widget.FrameLayout
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import dev.drivebridge.app.telemetry.TelemetryState

/** What the cockpit needs from a map, so Google Maps and the free OSM fallback are interchangeable. */
interface CockpitMap {
    fun updateLocation(state: TelemetryState, arabic: Boolean)
    fun adjustZoom(delta: Int)
    fun recenter()
    fun showPin(lat: Double, lng: Double, label: String)
    fun setPois(list: List<Poi>)
    /** [frame] zooms out to show all of it; an empty list removes the route. */
    fun showRoute(points: List<Pair<Double, Double>>, frame: Boolean = true) = Unit
    /** Back to following the car, keeping pins and the route. */
    fun resumeFollow() = recenter()
}

/**
 * Real Google Maps (Maps SDK for Android — dynamic mobile maps have no usage charge; it only needs
 * an API key). Dark night style, live traffic, heading-up 3D follow camera like CarPlay.
 */
class GoogleCockpitMap(context: Context) : FrameLayout(context), CockpitMap {
    private val mapView = MapView(
        context,
        GoogleMapOptions()
            .compassEnabled(false)
            .mapToolbarEnabled(false)
            .zoomControlsEnabled(false)
            .rotateGesturesEnabled(true)
            .tiltGesturesEnabled(false),
    )
    private var map: GoogleMap? = null
    private var carMarker: Marker? = null
    private var pinMarker: Marker? = null
    private val poiMarkers = ArrayList<Marker>()
    private var follow = true
    private var zoom = 16.5f
    private var lastCameraMs = 0L
    private var lastState: TelemetryState? = null
    private var lifecycleStarted = false

    init {
        addView(mapView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        mapView.onCreate(null)
        mapView.getMapAsync { m ->
            map = m
            runCatching { m.setMapStyle(MapStyleOptions(NIGHT_STYLE)) }
            m.isTrafficEnabled = true
            m.isBuildingsEnabled = true
            m.uiSettings.isMapToolbarEnabled = false
            m.uiSettings.isCompassEnabled = false
            m.setOnCameraMoveStartedListener { reason ->
                if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) follow = false
            }
            lastState?.let { updateLocation(it, true) }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!lifecycleStarted) {
            lifecycleStarted = true
            mapView.onStart()
            mapView.onResume()
        }
    }

    override fun onDetachedFromWindow() {
        if (lifecycleStarted) {
            lifecycleStarted = false
            runCatching { mapView.onPause() }
            runCatching { mapView.onStop() }
            runCatching { mapView.onDestroy() }
        }
        super.onDetachedFromWindow()
    }

    override fun updateLocation(state: TelemetryState, arabic: Boolean) {
        lastState = state
        val m = map ?: return
        val lat = state.latitude ?: return
        val lng = state.longitude ?: return
        val pos = LatLng(lat, lng)
        val marker = carMarker ?: m.addMarker(
            MarkerOptions().position(pos).flat(true).anchor(0.5f, 0.5f).zIndex(10f)
                .icon(BitmapDescriptorFactory.fromBitmap(carArrow())),
        )?.also { carMarker = it }
        marker?.position = pos
        marker?.rotation = state.bearingDeg
        val now = System.currentTimeMillis()
        if (follow && now - lastCameraMs > 900L) {
            lastCameraMs = now
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(pos).zoom(zoom).tilt(45f).bearing(state.bearingDeg).build(),
                ),
                800,
                null,
            )
        }
    }

    override fun adjustZoom(delta: Int) {
        zoom = (zoom + delta).coerceIn(10f, 19f)
        map?.animateCamera(CameraUpdateFactory.zoomBy(delta.toFloat()))
    }

    override fun recenter() {
        follow = true
        zoom = 16.5f
        pinMarker?.remove()
        pinMarker = null
        poiMarkers.forEach { it.remove() }
        poiMarkers.clear()
        lastCameraMs = 0L
        lastState?.let { updateLocation(it, true) }
    }

    override fun showPin(lat: Double, lng: Double, label: String) {
        val m = map ?: return
        follow = false
        pinMarker?.remove()
        pinMarker = m.addMarker(MarkerOptions().position(LatLng(lat, lng)).title(label))
        pinMarker?.showInfoWindow()
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), 15f))
    }

    override fun setPois(list: List<Poi>) {
        val m = map ?: return
        poiMarkers.forEach { it.remove() }
        poiMarkers.clear()
        list.forEach { p ->
            val hue = when (p.kind) {
                null -> BitmapDescriptorFactory.HUE_RED
                PoiKind.FUEL -> BitmapDescriptorFactory.HUE_GREEN
                PoiKind.SERVICE -> BitmapDescriptorFactory.HUE_AZURE
                PoiKind.CAFE -> BitmapDescriptorFactory.HUE_ORANGE
            }
            m.addMarker(MarkerOptions().position(LatLng(p.lat, p.lng)).title(p.name).icon(BitmapDescriptorFactory.defaultMarker(hue)))
                ?.let { poiMarkers += it }
        }
        if (list.isNotEmpty()) {
            follow = false
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(list.first().lat, list.first().lng), 14.5f))
        }
    }

    private fun carArrow(): Bitmap {
        val size = 72
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#400A84FF") }
        c.drawCircle(size / 2f, size / 2f, size / 2f, halo)
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0A84FF") }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val p = Path().apply {
            moveTo(size / 2f, 10f)
            lineTo(size - 16f, size - 14f)
            lineTo(size / 2f, size - 24f)
            lineTo(16f, size - 14f)
            close()
        }
        c.drawPath(p, body)
        c.drawPath(p, stroke)
        return bmp
    }

    companion object {
        /** Google's standard "night" map style. */
        private const val NIGHT_STYLE = """[
{"elementType":"geometry","stylers":[{"color":"#1d2027"}]},
{"elementType":"labels.text.fill","stylers":[{"color":"#8a9099"}]},
{"elementType":"labels.text.stroke","stylers":[{"color":"#1d2027"}]},
{"featureType":"administrative.locality","elementType":"labels.text.fill","stylers":[{"color":"#c9ced3"}]},
{"featureType":"poi","elementType":"labels.text.fill","stylers":[{"color":"#9aa3ad"}]},
{"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#1f2d26"}]},
{"featureType":"road","elementType":"geometry","stylers":[{"color":"#2c313a"}]},
{"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#22262d"}]},
{"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#9ca3af"}]},
{"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#3d4450"}]},
{"featureType":"road.highway","elementType":"geometry.stroke","stylers":[{"color":"#2a2f38"}]},
{"featureType":"transit","elementType":"geometry","stylers":[{"color":"#2a2f38"}]},
{"featureType":"water","elementType":"geometry","stylers":[{"color":"#0e1a2b"}]},
{"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#4e6d8c"}]}
]"""
    }
}
