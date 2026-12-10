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
import kotlin.math.abs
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
import org.maplibre.android.style.sources.GeoJsonOptions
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
    /** Set by recenter / resumeFollow / setDriving: the next fix moves the camera even if the car has not moved. */
    private var cameraDue = false
    private var followAgainAt = 0L
    private var zoom = BROWSE_ZOOM
    private val bands = ZoomBands()
    private var zoomAt = 0L
    private var zoomChanges = 0
    private var manualZoom = false // set by + / -: holds until the next band change
    private var driftLogAt = 0L
    private var driving = false
    private var line: dev.drivebridge.app.nav.NavRoute? = null // the drawn route
    private var lineSeg = 0
    private var segKind = IntArray(0) // per route segment: 0 clear (blue), 1 slower (amber), 2 heavy (red)
    private var aheadAt = 0L
    private var aheadData: FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())
    private var ahead: GeoJsonSource? = null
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
    private var styleFailedAt = 0L
    private val destroyLater = Runnable { destroyMap() }

    /** Shown only while the map style could not be downloaded (first start without internet). */
    private val offlineNote = android.widget.TextView(context).apply {
        typeface = CarType.regular(context)
        setTextColor(Color.WHITE)
        textSize = 16f
        gravity = android.view.Gravity.CENTER
        setPadding(36, 20, 36, 20)
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 40f; setColor(Color.parseColor("#CC111824")) }
        visibility = GONE
    }

    // New sources for every style (day/night swap); the last route and pins are kept to put back.
    private var car: GeoJsonSource? = null
    private var places: GeoJsonSource? = null
    private var route: GeoJsonSource? = null
    private var placesData: FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())
    private var cams: GeoJsonSource? = null
    private var camData: FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())
    private var camKey = ""
    private var routeData: FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())
    private var nightStyle = true
    private var insets = intArrayOf(90, 90, 90, 90) // left, top, right, bottom: what the bars cover

    init {
        MapLibre.getInstance(context.applicationContext)
        // TextureView: the map sits under rounded glass cards inside the car window.
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionEnabled(false) // credited in the corner of the map card
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
        mapView = MapView(context, options)
        mapView.setMaximumFps(30) // = the encoder rate; 24 into a 30 fps stream stuttered (a repeated frame every 4)
        addView(mapView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(offlineNote, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        mapView.onCreate(null)
        // No style = an empty dark card and no route layers: say why, and try again (see follow()).
        mapView.addOnDidFailLoadingMapListener { err ->
            android.util.Log.w("DB/Map", "Map style failed to load: $err")
            if (style == null) {
                styleFailedAt = System.currentTimeMillis()
                showOfflineNote(arabicLabels != false)
            }
        }
        mapView.getMapAsync { m ->
            map = m
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    follow = false
                    followAgainAt = System.currentTimeMillis() + FOLLOW_AGAIN_MS
                }
            }
            loadStyle(m)
        }
    }

    // A map problem must never take the car screen down with it.
    private fun loadStyle(m: MapLibreMap) {
        style = null
        m.setStyle(Style.Builder().fromUri(if (nightStyle) STYLE_URL else DAY_STYLE_URL)) { s ->
            runCatching { onStyle(s) }.onFailure { android.util.Log.e("DB/Map", "Style setup failed", it) }
        }
    }

    /** Dark map from sunset to sunrise, the light one by day (readable in sunshine). */
    override fun setNight(on: Boolean) {
        if (on == nightStyle) return
        nightStyle = on
        map?.let { loadStyle(it) }
    }

    override fun setFrameInsets(left: Int, top: Int, right: Int, bottom: Int) {
        insets = intArrayOf(left, top, right, bottom)
    }

    /** A small picture of what the map shows now, for the glass of the cards over it. */
    fun snapshot(w: Int, h: Int): Bitmap? {
        if (destroyed || w < 4 || h < 4) return null
        fun find(v: android.view.View): android.view.TextureView? =
            v as? android.view.TextureView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        return runCatching { find(mapView)?.takeIf { it.isAvailable }?.getBitmap(w, h) }.getOrNull()
    }

    private fun setRoute(fc: FeatureCollection) { routeData = fc; route?.setGeoJson(fc) }
    private var alts: GeoJsonSource? = null
    private var altData: FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())
    private var altPoints: List<LatLng> = emptyList()
    private fun setPlaces(fc: FeatureCollection) { placesData = fc; places?.setGeoJson(fc) }

    private fun showOfflineNote(arabic: Boolean) {
        offlineNote.text = if (arabic) "تحتاج الخريطة إلى الإنترنت في أول تشغيل" else "The map needs internet the first time"
        offlineNote.visibility = VISIBLE
    }

    private fun onStyle(s: Style) {
        style = s
        styleFailedAt = 0L
        offlineNote.visibility = GONE
        route = GeoJsonSource(ROUTE, routeData).also { s.addSource(it) }
        ahead = GeoJsonSource(AHEAD, aheadData).also { s.addSource(it) }
        alts = GeoJsonSource(ALTS, altData).also { s.addSource(it) }
        places = GeoJsonSource(PLACES, placesData).also { s.addSource(it) }
        cams = GeoJsonSource(CAMS, camData).also { s.addSource(it) }
        car = GeoJsonSource(CAR).also { s.addSource(it) }
        if (nightStyle) {
            night(s)
            runCatching { bridges(s) }.onFailure { android.util.Log.e("DB/Map", "Bridge layers failed", it) }
        }
        // Own prefix: the style's sprite already has a "car" icon.
        trafficKey = ""
        s.addImage("pdd-arrow", arrow())
        s.addImage("pdd-pin", pin("#FF453A"))
        PoiKind.values().forEach { s.addImage("pdd-" + it.name, pin(it.color)) }
        dev.drivebridge.app.safety.RadarKind.values().forEach {
            s.addImage("pdd-cam-" + it.name, camera(camColor(it), glow = false))
            s.addImage("pdd-cam-on-" + it.name, camera(camColor(it), glow = true))
        }
        val round = arrayOf(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
        // Thin when zoomed out (the preview), full width while following the car.
        fun width(vararg w: Pair<Int, Float>) = PropertyFactory.lineWidth(Expression.interpolate(Expression.linear(), Expression.zoom(), *w.map { Expression.stop(it.first, it.second) }.toTypedArray()))
        s.addLayer(LineLayer("route-alt", ALTS).withProperties(*round, PropertyFactory.lineColor("#8A96AA"), PropertyFactory.lineOpacity(0.85f), width(10 to 3f, 16 to 7f, 19 to 11f)))
        // Owner 2026-12-09: one width at every zoom (8 dp, 1 dp darker edge), no glow. The whole route is drawn
        // grey (driven); the part ahead of the arrow is a second line on top, cut at the arrow, so the edge is one
        // clean step. (A line gradient was used before: the map paints it from a 256-step strip over the whole
        // route, so on a long route the grey-blue edge smeared over tens of metres.)
        s.addLayer(LineLayer("route-casing", ROUTE).withProperties(*round, PropertyFactory.lineColor("#4A5262"), PropertyFactory.lineWidth(10f)))
        s.addLayer(LineLayer("route-line", ROUTE).withProperties(*round, PropertyFactory.lineColor("#9AA3B2"), PropertyFactory.lineWidth(8f)))
        fun byKind(clear: String, slow: String, heavy: String) = Expression.match(Expression.toNumber(Expression.get("k")), Expression.literal(clear),
            Expression.stop(1, Expression.literal(slow)), Expression.stop(2, Expression.literal(heavy)))
        s.addLayer(LineLayer("ahead-casing", AHEAD).withProperties(*round, PropertyFactory.lineColor(Expression.toColor(byKind("#053B8C", "#8A5200", "#8C1D17"))), PropertyFactory.lineWidth(10f)))
        s.addLayer(LineLayer("ahead-line", AHEAD).withProperties(*round, PropertyFactory.lineColor(Expression.toColor(byKind("#3B9DFF", "#FF9F0A", "#FF453A"))), PropertyFactory.lineWidth(8f)))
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
        // Cameras: small far out, larger close in; the one being warned about larger still. Hidden zoomed far out.
        val camSize = Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(11, 0.45f), Expression.stop(14, 0.7f), Expression.stop(17, 0.95f), Expression.stop(19, 1.1f))
        s.addLayer(
            SymbolLayer("cameras", CAMS).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconSize(Expression.product(camSize, Expression.toNumber(Expression.get("scale")))),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.symbolSortKey(Expression.get("sort")),
                PropertyFactory.textField(Expression.get("limit")),
                PropertyFactory.textSize(12f),
                PropertyFactory.textColor("#FFFFFF"),
                PropertyFactory.textHaloColor("#B0000000"),
                PropertyFactory.textHaloWidth(1.6f),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
                PropertyFactory.textOptional(true),
            ).apply { minZoom = 11f },
        )
        s.addLayer(
            SymbolLayer("car", CAR).withProperties(
                PropertyFactory.iconImage("pdd-arrow"),
                PropertyFactory.iconSize(if (driving) DRIVE_ARROW else BROWSE_ARROW),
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
        // Under the route: the blue line must stay readable where there is traffic.
        s.addLayerBelow(RasterLayer(TRAFFIC, TRAFFIC).withProperties(PropertyFactory.rasterOpacity(0.9f), PropertyFactory.rasterFadeDuration(0f)), "route-casing")
    }

    /** Place and street names in the interface language when the map has them. */
    private fun setLabels(arabic: Boolean) {
        val s = style ?: return
        if (arabicLabels == arabic) return
        arabicLabels = arabic
        val wanted = Expression.get(if (arabic) "name:ar" else "name:en")
        // By layer id (place_city, highway_name_other, water_name…): reading textField back crashes in MapLibre.
        s.layers.filterIsInstance<SymbolLayer>().filter { it.id.startsWith("place") || it.id.startsWith("label") || it.id.contains("name") }.forEach { layer ->
            layer.setProperties(PropertyFactory.textField(Expression.coalesce(wanted, Expression.get("name"))))
        }
    }

    private var destroyed = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(destroyLater)
        if (!started && !destroyed) {
            started = true
            mapView.onStart()
            mapView.onResume()
        }
    }

    // Pause now, destroy a little later: a view that is only moved (re-attached at once) must not
    // come back as a destroyed MapView (black map or crash).
    override fun onDetachedFromWindow() {
        glide?.cancel()
        if (started) {
            started = false
            runCatching { mapView.onPause() }
            runCatching { mapView.onStop() }
            postDelayed(destroyLater, DESTROY_AFTER_MS)
        }
        super.onDetachedFromWindow()
    }

    private fun destroyMap() {
        if (started || destroyed) return
        destroyed = true
        runCatching { mapView.onDestroy() }
    }

    override fun updateLocation(state: TelemetryState, arabic: Boolean) {
        runCatching { follow(state, arabic) }.onFailure { android.util.Log.e("DB/Map", "Map update failed", it) }
    }

    private fun follow(state: TelemetryState, arabic: Boolean) {
        last = state
        val m = map ?: return
        if (style == null && styleFailedAt > 0L) {
            showOfflineNote(arabic)
            if (System.currentTimeMillis() - styleFailedAt > STYLE_RETRY_MS) {
                styleFailedAt = 0L // set again by the listener if this try fails too
                loadStyle(m)
            }
        }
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
        // Standing still: GPS wanders a metre or two and re-rendered the whole map each fix.
        val still = drawn?.let { it.distanceTo(target) < 3.0 && abs((state.bearingDeg - drawnBearing + 540f) % 360f - 180f) < 3f } == true
        // A camera asked for (My location, a route started) is moved even when the car stands still (owner, 1.27.0:
        // after Start and after My location the map stayed where it was while parked).
        if (still && !cameraDue) return
        if (!still) moveCar(target, state.bearingDeg)
        if (!follow) return
        cameraDue = false
        if (driving && bandZoom(m, state, now)) return
        // Owner 2026-12-09: "the zoom breathes". Nothing here changes it between bands, so a zoom that is not the
        // one asked for after a settled ease means something else moved it: say so (at most once a minute).
        val actual = m.cameraPosition.zoom
        if (driving && now - zoomAt > 3_000L && abs(actual - zoom) > 0.3 && now - driftLogAt > 60_000L) {
            driftLogAt = now
            log("zoom is ${"%.1f".format(actual)} but ${"%.1f".format(zoom)} was asked for (moved by something else)")
        }
        val camera = CameraPosition.Builder()
            .target(target)
            .zoom(zoom)
            .tilt(45.0)
            .bearing(state.bearingDeg.toDouble())
            // Following the car, browsing or navigating (owner 2026-12-10, Google Maps photos: "the arrow right at the
            // bottom so I see the road ahead"): 70 % of the free height added on top puts the arrow 85 % of the way
            // down the free map area (it was the middle, and 3/4 down while navigating).
            .padding(insets[0].toDouble(), insets[1] + (height - insets[1] - insets[3]).coerceAtLeast(0) * ARROW_LOW, insets[2].toDouble(), insets[3].toDouble())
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
                if (driving) passed(at)
                drawnBearing = (fromBearing + turn * f + 360f) % 360f
                runCatching { car?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(at.longitude, at.latitude)).apply { addNumberProperty("bearing", drawnBearing) }) }
            }
            start()
        }
    }

    /** Cuts the line ahead at the arrow itself (called as the arrow glides), so no blue is left behind it. */
    private fun passed(at: LatLng) {
        val l = line ?: return
        val p = l.locate(at.latitude, at.longitude, lineSeg)
        if (p.offM > 40.0) return // off the route: keep the cut where it was until the new route comes
        val now = System.currentTimeMillis()
        // 4 cuts a second: the arrow covers the few metres moved in between, and the phone is spared re-sending the route.
        if (p.segment == lineSeg && now - aheadAt < 250L) return
        lineSeg = p.segment
        aheadAt = now
        setAhead(aheadFeatures(l.points, segKind, p.segment, p.lat to p.lng))
    }

    private fun setAhead(fc: FeatureCollection) { aheadData = fc; ahead?.setGeoJson(fc) }

    /**
     * Zoom from the speed band and the next turn, changed only when one of them changes, at most every 2 s, in
     * 400 ms around the arrow (the camera target is the arrow, so it stays put). True = the camera was moved here.
     */
    private fun bandZoom(m: MapLibreMap, state: TelemetryState, now: Long): Boolean {
        val nav = dev.drivebridge.app.nav.Navigator.state.value
        val toTurn = nav.toStepM.takeIf { nav.route != null }
        if (bands.update(state.preciseSpeedKmh.toDouble(), toTurn)) manualZoom = false
        val want = bands.zoom
        if (manualZoom || want == zoom || now - zoomAt < 2_000L) return false
        zoom = want
        zoomAt = now
        zoomChanges++
        log("zoom ${"%.1f".format(want)}: ${bands.label} (speed ${state.preciseSpeedKmh.toInt()} km/h" +
            (toTurn?.let { ", turn in ${it.toInt()} m" } ?: "") + "), change $zoomChanges this drive")
        m.animateCamera(CameraUpdateFactory.zoomTo(zoom), 400)
        return true
    }

    private fun log(line: String) {
        (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Map", line) ?: android.util.Log.i("DB/Map", line)
    }

    /** Navigating: close in on the road with a big arrow (owner 2026-12-02, like Google Maps); otherwise the browsing view. */
    override fun setDriving(on: Boolean) {
        if (on == driving) return
        driving = on
        if (!on && zoomChanges > 0) log("zoom changed $zoomChanges times this drive")
        bands.reset()
        zoomChanges = 0
        zoomAt = 0L
        manualZoom = false
        zoom = if (on) bands.zoom else BROWSE_ZOOM
        style?.getLayer("car")?.setProperties(PropertyFactory.iconSize(if (on) DRIVE_ARROW else BROWSE_ARROW))
        if (!on) line?.let { setAhead(aheadFeatures(it.points, segKind, 0, it.points.first())) }
        cameraDue = true
        lastKey = 0L
        lastCameraMs = 0L
    }

    override fun adjustZoom(delta: Int) {
        zoom = (zoom + delta * 0.8).coerceIn(9.0, 18.5)
        manualZoom = driving
        map?.animateCamera(CameraUpdateFactory.zoomTo(zoom), 250)
    }

    override fun recenter() {
        follow = true
        cameraDue = true
        followAgainAt = 0L
        zoom = if (driving) bands.zoom else BROWSE_ZOOM
        manualZoom = false
        lastKey = 0L
        lastCameraMs = 0L
        setPlaces(FeatureCollection.fromFeatures(emptyList<Feature>()))
        setRoute(FeatureCollection.fromFeatures(emptyList<Feature>()))
        last?.let { updateLocation(it, arabicLabels != false) }
    }

    override fun showPin(lat: Double, lng: Double, label: String) {
        setPlaces(FeatureCollection.fromFeature(place(lat, lng, label, "pdd-pin")))
        look(listOf(LatLng(lat, lng)))
    }

    override fun setPois(list: List<Poi>) {
        setPlaces(FeatureCollection.fromFeatures(list.map { place(it.lat, it.lng, it.name, "pdd-" + (it.kind?.name ?: "pin")) }))
        if (list.isNotEmpty()) look(list.map { LatLng(it.lat, it.lng) })
    }

    override fun resumeFollow() {
        follow = true
        cameraDue = true
        followAgainAt = 0L
        lastKey = 0L
        lastCameraMs = 0L
        last?.let { updateLocation(it, arabicLabels != false) }
    }

    override fun showRoute(points: List<Pair<Double, Double>>, frame: Boolean, jams: List<dev.drivebridge.app.nav.NavJam>) {
        line = points.takeIf { it.size > 1 }?.let { dev.drivebridge.app.nav.NavRoute(it, emptyList(), 1.0, 0.0) }
        lineSeg = 0
        segKind = segmentKinds(points.size, jams)
        if (points.size < 2) {
            setRoute(FeatureCollection.fromFeatures(emptyList<Feature>()))
            setAhead(FeatureCollection.fromFeatures(emptyList<Feature>()))
            return
        }
        setAhead(aheadFeatures(points, segKind, 0, points.first()))
        setRoute(FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(points.map { (lat, lng) -> Point.fromLngLat(lng, lat) }))))
        if (frame) look(points.map { (lat, lng) -> LatLng(lat, lng) } + altPoints, resumeAfterMs = 60_000L)
    }

    override fun showAlternatives(routes: List<List<Pair<Double, Double>>>) {
        altPoints = routes.flatten().map { (lat, lng) -> LatLng(lat, lng) }
        altData = FeatureCollection.fromFeatures(routes.map { r -> Feature.fromGeometry(LineString.fromLngLats(r.map { (lat, lng) -> Point.fromLngLat(lng, lat) })) })
        alts?.setGeoJson(altData)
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
        val (l, t, r, b) = insets
        if (all.distinct().size < 2) {
            // Padding replaces the follow camera's (car low on the card), so the pin lands in the free middle.
            map?.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(all.first()).zoom(15.0).tilt(0.0).bearing(0.0).padding(l.toDouble(), t.toDouble(), r.toDouble(), b.toDouble()).build()))
        } else {
            map?.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(all).build(), 0.0, 0.0, l, t, r, b), 900)
        }
    }

    /**
     * Car arrow like Google Maps (owner 2026-12-07): a big blue arrow on a white disc with a soft shadow. The disc
     * covers the place where the driven (grey) and coming (blue) parts of the route meet under the car, which looked
     * odd around the old faint halo.
     */
    private fun arrow(): Bitmap = draw(108) { c, size ->
        val cx = size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        p.setShadowLayer(7f, 0f, 2f, Color.argb(110, 0, 0, 0))
        c.drawCircle(cx, cx, size / 2f - 9f, p)
        p.clearShadowLayer()
        val path = Path().apply {
            moveTo(cx, 20f)
            lineTo(size - 27f, size - 25f)
            lineTo(cx, size - 38f)
            lineTo(27f, size - 25f)
            close()
        }
        p.color = Color.parseColor("#1A73E8")
        c.drawPath(path, p)
    }

    private fun pin(color: String): Bitmap = draw(44) { c, size ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        p.color = Color.parseColor(color)
        c.drawCircle(size / 2f, size / 2f, size / 2f - 5f, p)
    }

    override fun setCameras(list: List<dev.drivebridge.app.safety.RadarPoint>, alertId: String?) {
        val key = "${list.size}:${list.firstOrNull()?.id}:${list.lastOrNull()?.id}:$alertId"
        if (key == camKey) return
        camKey = key
        camData = FeatureCollection.fromFeatures(
            list.map { c ->
                val on = c.id == alertId
                Feature.fromGeometry(Point.fromLngLat(c.lng, c.lat)).apply {
                    addStringProperty("icon", (if (on) "pdd-cam-on-" else "pdd-cam-") + c.kind.name)
                    addNumberProperty("scale", if (on) 1.45f else 1f)
                    addNumberProperty("sort", if (on) 1 else 0)
                    addStringProperty("limit", c.maxSpeed?.toString().orEmpty())
                }
            },
        )
        cams?.setGeoJson(camData)
    }

    private fun camColor(k: dev.drivebridge.app.safety.RadarKind) = when (k) {
        dev.drivebridge.app.safety.RadarKind.SIGNAL -> "#FF9F0A"
        dev.drivebridge.app.safety.RadarKind.SAVED -> "#22D3EE"
        else -> "#FF453A"
    }

    /** Our own camera badge: a coloured disc with a white rim and a white camera; [glow] = a soft halo for the alert. */
    private fun camera(color: String, glow: Boolean): Bitmap = draw(64) { c, size ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val mid = size / 2f
        val r = if (glow) 20f else 22f
        if (glow) {
            p.color = Color.parseColor(color)
            p.alpha = 70
            c.drawCircle(mid, mid, mid, p)
            p.alpha = 255
        }
        p.color = Color.WHITE
        c.drawCircle(mid, mid, r, p)
        p.color = Color.parseColor(color)
        c.drawCircle(mid, mid, r - 3.5f, p)
        // Camera: body, lens, and the small bump on top.
        p.color = Color.WHITE
        val bw = r * 1.05f
        val bh = r * 0.68f
        c.drawRoundRect(mid - bw / 2, mid - bh / 2 + 2f, mid + bw / 2, mid + bh / 2 + 2f, 4f, 4f, p)
        c.drawRect(mid - bw / 4, mid - bh / 2 - 2f, mid + bw / 8, mid - bh / 2 + 3f, p)
        p.color = Color.parseColor(color)
        c.drawCircle(mid, mid + 2f, bh * 0.32f, p)
    }

    private fun draw(size: Int, block: (Canvas, Int) -> Unit): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { block(Canvas(it), size) }

    companion object {
        const val NIGHT_STYLE = "https://tiles.openfreemap.org/styles/fiord"
        const val DAY_STYLE = "https://tiles.openfreemap.org/styles/liberty"
        private const val STYLE_URL = NIGHT_STYLE
        private const val DAY_STYLE_URL = DAY_STYLE
        private const val CAR = "pdd-car"
        private const val PLACES = "pdd-places"
        private const val CAMS = "pdd-cameras"
        private const val ROUTE = "pdd-route"
        private const val AHEAD = "pdd-route-ahead"

        /** 0 clear, 1 slower, 2 heavy for each segment (point i to i+1); segments without traffic data stay clear. */
        internal fun segmentKinds(points: Int, jams: List<dev.drivebridge.app.nav.NavJam>): IntArray = IntArray((points - 1).coerceAtLeast(0)).also { k ->
            for (j in jams) for (i in j.from.coerceAtLeast(0) until j.to.coerceAtMost(k.size)) k[i] = maxOf(k[i], if (j.heavy) 2 else 1)
        }

        /** The route from [cut] (on segment [seg]) to its end, one line per run of the same traffic kind (property "k"). */
        internal fun aheadPieces(points: List<Pair<Double, Double>>, kinds: IntArray, seg: Int, cut: Pair<Double, Double>): List<Pair<Int, List<Pair<Double, Double>>>> {
            val out = ArrayList<Pair<Int, List<Pair<Double, Double>>>>()
            if (seg !in kinds.indices) return out
            var kind = kinds[seg]
            var run = arrayListOf(cut)
            for (i in seg until kinds.size) {
                if (kinds[i] != kind) { out += kind to run; kind = kinds[i]; run = arrayListOf(run.last()) }
                run += points[i + 1]
            }
            out += kind to run
            return out
        }

        private fun aheadFeatures(points: List<Pair<Double, Double>>, kinds: IntArray, seg: Int, cut: Pair<Double, Double>) =
            FeatureCollection.fromFeatures(aheadPieces(points, kinds, seg, cut).map { (k, run) ->
                Feature.fromGeometry(LineString.fromLngLats(run.map { (lat, lng) -> Point.fromLngLat(lng, lat) })).apply { addNumberProperty("k", k) }
            })
        private const val ALTS = "pdd-route-alts"
        private const val GLIDE_MS = 1_000
        /** Share of the free map height added above the camera centre: the car arrow sits 85 % of the way down. */
        private const val ARROW_LOW = 0.7
        private const val BROWSE_ZOOM = 16.2
        // Image is 108 px since 1.28 (disc). Phase 5 (owner: bigger arrow): 1.35 / 1.8, about a third larger than 1.0 / 1.35.
        private const val BROWSE_ARROW = 1.35f
        private const val DRIVE_ARROW = 1.8f
        private const val TRAFFIC = "pdd-traffic"
        private const val TRAFFIC_MS = 4 * 60_000L
        private const val FOLLOW_AGAIN_MS = 15_000L
        private const val STYLE_RETRY_MS = 15_000L
        private const val DESTROY_AFTER_MS = 3_000L
    }
}

/**
 * Navigation zoom bands (owner 2026-12-09): under 30 km/h close in, 30 to 80 middle, over 80 wide; 4 km/h either
 * side of an edge does not switch, so a wobble around 30 or 80 holds the band. Within 300 m of the next turn the
 * view widens a step (until 350 m, so a turn at the edge does not flicker it).
 */
internal class ZoomBands {
    var band = 0
        private set
    var nearTurn = false
        private set

    /** True when the band or the near-turn state changed. */
    fun update(speedKmh: Double, toTurnM: Double?): Boolean {
        var b = band
        while (true) {
            val next = when {
                b < EDGES.size && speedKmh > EDGES[b] + DEAD -> b + 1
                b > 0 && speedKmh < EDGES[b - 1] - DEAD -> b - 1
                else -> b
            }
            if (next == b) break
            b = next
        }
        val near = toTurnM != null && toTurnM < (if (nearTurn) 350.0 else 300.0)
        val changed = b != band || near != nearTurn
        band = b
        nearTurn = near
        return changed
    }

    fun reset() { band = 0; nearTurn = false }

    val zoom: Double get() = ZOOMS[band] - (if (nearTurn) TURN_WIDEN else 0.0)
    val label: String get() = listOf("under 30", "30 to 80", "over 80")[band] + (if (nearTurn) ", near the turn" else "")

    companion object {
        private val EDGES = intArrayOf(30, 80)
        private const val DEAD = 4
        private val ZOOMS = doubleArrayOf(17.8, 17.0, 16.2)
        private const val TURN_WIDEN = 0.6
    }
}
