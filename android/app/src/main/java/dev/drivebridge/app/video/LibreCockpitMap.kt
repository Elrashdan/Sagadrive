package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.widget.FrameLayout
import dev.drivebridge.app.telemetry.TelemetryState
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.nav.Traffic
import kotlin.math.cos
import kotlin.math.sin
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Dark vector map (MapLibre + OpenFreeMap, OpenStreetMap data): free, no API key, sharp at any zoom,
 * labels stay upright while the map turns with the car, tilted 3D follow camera, and a route line.
 * Tiles already seen are kept on the phone and work offline.
 */
@SuppressLint("ViewConstructor")
class LibreCockpitMap(context: Context) : FrameLayout(context), CockpitMap {
    private val mapView: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var follow = true
    private var followAgainAt = 0L
    private var zoom = 16.2
    private var last: TelemetryState? = null
    private var lastKey = 0L
    private var lastCameraMs = 0L
    private var drawn: LatLng? = null // where the arrow is now
    private var drawnBearing = 0f
    private var glide: android.animation.ValueAnimator? = null
    private var arabicLabels: Boolean? = null
    private var started = false
    private var trafficKey = ""
    private var trafficAt = 0L

    // Created after MapLibre is initialised (it refuses earlier), see init.
    private val car: GeoJsonSource
    private val places: GeoJsonSource
    private val route: GeoJsonSource

    init {
        MapLibre.getInstance(context.applicationContext)
        car = GeoJsonSource(CAR)
        places = GeoJsonSource(PLACES)
        route = GeoJsonSource(ROUTE)
        // TextureView: the map sits under rounded glass cards inside the car window.
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionEnabled(false) // credited in the corner of the map card
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
        mapView = MapView(context, options)
        mapView.setMaximumFps(24) // the car screen shows 30; smoother only heats the phone
        addView(mapView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        mapView.onCreate(null)
        mapView.getMapAsync { m ->
            map = m
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    follow = false
                    followAgainAt = System.currentTimeMillis() + FOLLOW_AGAIN_MS
                }
            }
            m.setStyle(Style.Builder().fromUri(STYLE_URL)) { s ->
                // A map problem must never take the car screen down with it.
                runCatching { onStyle(s) }.onFailure { android.util.Log.e("DB/Map", "Style setup failed", it) }
            }
        }
    }

    private fun onStyle(s: Style) {
        style = s
        s.addSource(route)
        s.addSource(places)
        s.addSource(car)
        night(s)
        runCatching { bridges(s) }.onFailure { android.util.Log.e("DB/Map", "Bridge layers failed", it) }
        // Own prefix: the style's sprite already has a "car" icon.
        trafficKey = ""
        s.addImage("pdd-arrow", arrow())
        s.addImage("pdd-pin", pin("#FF453A"))
        PoiKind.values().forEach { s.addImage("pdd-" + it.name, pin(it.color)) }
        val round = arrayOf(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
        s.addLayer(LineLayer("route-casing", ROUTE).withProperties(*round, PropertyFactory.lineColor("#053B8C"), PropertyFactory.lineWidth(11f)))
        s.addLayer(LineLayer("route-line", ROUTE).withProperties(*round, PropertyFactory.lineColor("#3B9DFF"), PropertyFactory.lineWidth(7f)))
        s.addLayer(
            SymbolLayer("places", PLACES).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.textField(Expression.get("name")),
                PropertyFactory.textSize(14f),
                PropertyFactory.textColor("#FFFFFF"),
                PropertyFactory.textHaloColor("#000000"),
                PropertyFactory.textHaloWidth(1.5f),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOptional(true),
            ),
        )
        s.addLayer(
            SymbolLayer("car", CAR).withProperties(
                PropertyFactory.iconImage("pdd-arrow"),
                PropertyFactory.iconSize(1.5f), // was easy to lose on the tilted map
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconRotate(Expression.get("bearing")),
            ),
        )
        arabicLabels = null
        lastKey = 0L
        last?.let { updateLocation(it, true) }
    }

    /** Stronger night contrast than the stock style: dark ground, bright main roads, readable names. */
    private fun night(s: Style) {
        (s.getLayer("background") as? BackgroundLayer)?.setProperties(PropertyFactory.backgroundColor("#111824"))
        mapOf("water" to "#0B2A45", "landuse_residential" to "#1A2230", "park" to "#13291F", "landcover_wood" to "#13291F", "building" to "#232D3E", "aeroway-area" to "#1D2635")
            .forEach { (id, c) -> (s.getLayer(id) as? FillLayer)?.setProperties(PropertyFactory.fillColor(c)) }
        mapOf(
            "highway_path" to "#27374D", "highway_minor" to "#3A4B66",
            "highway_major_casing" to "#0C121C", "highway_major_inner" to "#5D7699", "highway_major_subtle" to "#4A5F7E",
            "highway_motorway_casing" to "#0C121C", "highway_motorway_inner" to "#D9A441", "highway_motorway_subtle" to "#A57F3A",
            "tunnel_motorway_casing" to "#0C121C", "tunnel_motorway_inner" to "#8A6D33",
        ).forEach { (id, c) -> (s.getLayer(id) as? LineLayer)?.setProperties(PropertyFactory.lineColor(c)) }
        s.layers.filterIsInstance<SymbolLayer>().forEach {
            it.setProperties(PropertyFactory.textColor("#DCE6F5"), PropertyFactory.textHaloColor("#0B111B"), PropertyFactory.textHaloWidth(1.6f))
        }
    }

    /** The stock style draws no motorway bridges at all: the 6 October bridge was missing and the car seemed off the road. */
    private fun bridges(s: Style) {
        val bridge = Expression.all(
            Expression.eq(Expression.get("brunnel"), "bridge"),
            Expression.match(Expression.get("class"), Expression.literal(false), *listOf("motorway", "trunk", "primary", "secondary").map { Expression.stop(it, true) }.toTypedArray()),
        )
        fun layer(id: String, color: Expression, vararg width: Expression.Stop) = LineLayer(id, "openmaptiles").apply {
            sourceLayer = "transportation"
            setFilter(bridge)
            setProperties(
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND), PropertyFactory.lineColor(color),
                PropertyFactory.lineWidth(Expression.interpolate(Expression.exponential(1.4f), Expression.zoom(), *width)),
            )
        }
        val casing = layer("pdd-bridge-casing", Expression.color(Color.parseColor("#E8EEF8")), Expression.stop(10, 2.5f), Expression.stop(16, 13f), Expression.stop(20, 34f))
        val inner = layer(
            "pdd-bridge",
            Expression.match(Expression.get("class"), Expression.color(Color.parseColor("#5D7699")), Expression.stop("motorway", Expression.color(Color.parseColor("#D9A441")))),
            Expression.stop(10, 1.5f), Expression.stop(16, 10f), Expression.stop(20, 29f),
        )
        s.addLayerAbove(casing, "railway_dashline")
        s.addLayerAbove(inner, "pdd-bridge-casing")
    }

    /** Congestion colours over the roads (and over the route line), downloaded again every few minutes. */
    private fun traffic(s: Style, now: Long) {
        val p = DashboardPrefs.current
        val key = if (p.traffic && isShown) p.trafficKey else ""
        if (key == trafficKey && (key.isEmpty() || now - trafficAt < TRAFFIC_MS)) return
        trafficKey = key
        trafficAt = now
        s.removeLayer(TRAFFIC)
        s.removeSource(TRAFFIC)
        if (key.isEmpty()) return
        s.addSource(RasterSource(TRAFFIC, TileSet("2.2.0", Traffic.tiles(key)).apply { maxZoom = 16f; minZoom = 7f }, 256))
        s.addLayerBelow(RasterLayer(TRAFFIC, TRAFFIC).withProperties(PropertyFactory.rasterOpacity(0.9f), PropertyFactory.rasterFadeDuration(0f)), "places")
    }

    /** Place and street names in the interface language when the map has them. */
    private fun setLabels(arabic: Boolean) {
        val s = style ?: return
        if (arabicLabels == arabic) return
        arabicLabels = arabic
        val wanted = Expression.get(if (arabic) "name:ar" else "name:en")
        // By layer id (place_city, highway_name_other, water_name…): reading textField back crashes in MapLibre.
        s.layers.filterIsInstance<SymbolLayer>().filter { it.id.startsWith("place_") || it.id.contains("name") }.forEach { layer ->
            layer.setProperties(PropertyFactory.textField(Expression.coalesce(wanted, Expression.get("name"))))
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!started) {
            started = true
            mapView.onStart()
            mapView.onResume()
        }
    }

    override fun onDetachedFromWindow() {
        glide?.cancel()
        if (started) {
            started = false
            runCatching { mapView.onPause() }
            runCatching { mapView.onStop() }
            runCatching { mapView.onDestroy() }
        }
        super.onDetachedFromWindow()
    }

    override fun updateLocation(state: TelemetryState, arabic: Boolean) {
        runCatching { follow(state, arabic) }.onFailure { android.util.Log.e("DB/Map", "Map update failed", it) }
    }

    private fun follow(state: TelemetryState, arabic: Boolean) {
        last = state
        val m = map ?: return
        val s = style ?: return
        setLabels(arabic)
        traffic(s, System.currentTimeMillis())
        val lat = state.latitude ?: return
        val lng = state.longitude ?: return
        val now = System.currentTimeMillis()
        if (!follow && followAgainAt in 1..now) follow = true.also { followAgainAt = 0L; lastKey = 0L }
        val key = (lat * 1e6).toLong() * 31 + (lng * 1e6).toLong() * 17 + (state.bearingDeg / 2f).toLong()
        if (key == lastKey || now - lastCameraMs < 400L) return
        lastKey = key
        lastCameraMs = now
        // The arrow and the camera glide together to where the car will be when the next fix arrives.
        val ahead = state.preciseSpeedKmh / 3.6 * GLIDE_MS / 1_000
        val rad = Math.toRadians(state.bearingDeg.toDouble())
        val target = LatLng(lat + ahead * cos(rad) / 111_320.0, lng + ahead * sin(rad) / (111_320.0 * cos(Math.toRadians(lat))))
        moveCar(target, state.bearingDeg)
        if (!follow) return
        val camera = CameraPosition.Builder()
            .target(target)
            .zoom(zoom)
            .tilt(45.0)
            .bearing(state.bearingDeg.toDouble())
            .padding(0.0, height * 0.35, 0.0, 0.0) // the car sits low so the road ahead fills the card
            .build()
        m.easeCamera(CameraUpdateFactory.newCameraPosition(camera), GLIDE_MS, false)
    }

    private fun moveCar(to: LatLng, bearing: Float) {
        glide?.cancel()
        val from = drawn?.takeIf { it.distanceTo(to) < 150 } ?: to
        val fromBearing = drawnBearing
        val turn = (bearing - fromBearing + 540f) % 360f - 180f
        var lastStep = -1
        glide = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GLIDE_MS.toLong()
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val f = it.animatedFraction
                val step = (f * 12).toInt() // 12 moves a second look smooth; more only heats the phone
                if (step == lastStep) return@addUpdateListener
                lastStep = step
                val at = LatLng(from.latitude + (to.latitude - from.latitude) * f, from.longitude + (to.longitude - from.longitude) * f)
                drawn = at
                drawnBearing = (fromBearing + turn * f + 360f) % 360f
                runCatching { car.setGeoJson(Feature.fromGeometry(Point.fromLngLat(at.longitude, at.latitude)).apply { addNumberProperty("bearing", drawnBearing) }) }
            }
            start()
        }
    }

    override fun adjustZoom(delta: Int) {
        zoom = (zoom + delta * 0.8).coerceIn(9.0, 18.5)
        map?.animateCamera(CameraUpdateFactory.zoomTo(zoom), 250)
    }

    override fun recenter() {
        follow = true
        followAgainAt = 0L
        zoom = 16.2
        lastKey = 0L
        lastCameraMs = 0L
        places.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        route.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        last?.let { updateLocation(it, arabicLabels != false) }
    }

    override fun showPin(lat: Double, lng: Double, label: String) {
        places.setGeoJson(place(lat, lng, label, "pdd-pin"))
        look(listOf(LatLng(lat, lng)))
    }

    override fun setPois(list: List<Poi>) {
        places.setGeoJson(FeatureCollection.fromFeatures(list.map { place(it.lat, it.lng, it.name, "pdd-" + (it.kind?.name ?: "pin")) }))
        if (list.isNotEmpty()) look(list.map { LatLng(it.lat, it.lng) })
    }

    override fun resumeFollow() {
        follow = true
        followAgainAt = 0L
        lastKey = 0L
        lastCameraMs = 0L
        last?.let { updateLocation(it, arabicLabels != false) }
    }

    override fun showRoute(points: List<Pair<Double, Double>>, frame: Boolean) {
        if (points.isEmpty()) {
            route.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
            return
        }
        route.setGeoJson(LineString.fromLngLats(points.map { (lat, lng) -> Point.fromLngLat(lng, lat) }))
        if (frame) look(points.map { (lat, lng) -> LatLng(lat, lng) }, resumeAfterMs = 60_000L)
    }

    private fun place(lat: Double, lng: Double, name: String, icon: String): Feature =
        Feature.fromGeometry(Point.fromLngLat(lng, lat)).apply {
            addStringProperty("name", name)
            addStringProperty("icon", icon)
        }

    /** Frames [points] (and the car) from straight above, then goes back to following the car. */
    private fun look(points: List<LatLng>, resumeAfterMs: Long = FOLLOW_AGAIN_MS) {
        follow = false
        followAgainAt = System.currentTimeMillis() + resumeAfterMs
        val all = points + listOfNotNull(last?.let { s -> s.latitude?.let { la -> s.longitude?.let { LatLng(la, it) } } })
        if (all.distinct().size < 2) {
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(all.first(), 15.0))
        } else {
            map?.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(all).build(), 0.0, 0.0, 90), 900)
        }
    }

    private fun arrow(): Bitmap = draw(76) { c, size ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.parseColor("#403B9DFF")
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        val path = Path().apply {
            moveTo(size / 2f, 12f)
            lineTo(size - 18f, size - 16f)
            lineTo(size / 2f, size - 26f)
            lineTo(18f, size - 16f)
            close()
        }
        p.color = Color.parseColor("#3B9DFF")
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = Color.WHITE
        c.drawPath(path, p)
    }

    private fun pin(color: String): Bitmap = draw(44) { c, size ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        p.color = Color.parseColor(color)
        c.drawCircle(size / 2f, size / 2f, size / 2f - 5f, p)
    }

    private fun draw(size: Int, block: (Canvas, Int) -> Unit): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { block(Canvas(it), size) }

    private companion object {
        const val STYLE_URL = "https://tiles.openfreemap.org/styles/fiord"
        const val CAR = "pdd-car"
        const val PLACES = "pdd-places"
        const val ROUTE = "pdd-route"
        const val GLIDE_MS = 1_000
        const val TRAFFIC = "pdd-traffic"
        const val TRAFFIC_MS = 4 * 60_000L
        const val FOLLOW_AGAIN_MS = 15_000L
    }
}
