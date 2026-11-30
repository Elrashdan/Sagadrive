package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import dev.drivebridge.app.R
import dev.drivebridge.app.apps.AppLaunchResult
import dev.drivebridge.app.apps.InstalledAppsRepository
import dev.drivebridge.app.apps.LaunchableApp
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.media.MediaPlaybackState
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.notifications.CarNotification
import dev.drivebridge.app.notifications.NotificationBridge
import dev.drivebridge.app.notifications.VoiceDictationHelper
import dev.drivebridge.app.settings.AppLanguage
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.telemetry.NetworkKind
import dev.drivebridge.app.telemetry.PhoneTelemetryRepository
import dev.drivebridge.app.telemetry.TelemetryState
import dev.drivebridge.app.video.keyboard.CarDashboardWebView
import dev.drivebridge.app.video.keyboard.DashboardKeyboardController
import dev.drivebridge.app.video.keyboard.DashboardKeyboardPopupView
import dev.drivebridge.app.video.keyboard.KeyboardActionKind
import dev.drivebridge.app.video.keyboard.KeyboardInputMode
import dev.drivebridge.app.video.keyboard.KeyboardLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

enum class InfotainmentTab {
    COCKPIT,
    BROWSER,
    APPS,
    NOTIFICATIONS,
}

/**
 * Full, live 7-inch Automotive Infotainment cockpit view rendered inside [DashboardPresentation]
 * on the VirtualDisplay AND directly inside [CarPreviewActivity] for car-free testing.
 *
 * Calibrated via [CarScreenGeometry.DashboardUiScale]:
 * - 10 dp outer bezel safe margins
 * - Persistent 68 dp vertical navigation rail (Right edge by default, configurable in Settings)
 * - 60/40 landscape home split (60% live OSM map + destination search, 40% speedometer/weather + media)
 * - Built-in Dashboard Browser with `CarDashboardWebView` + JS DOM input bridge
 * - Global Arabic & English pop-up keyboard (`DashboardKeyboardController` + `DashboardKeyboardPopupView`)
 *   scoped cleanly inside the content pane so it never covers the navigation rail or triggers phone IME.
 */
class InfotainmentDashboardView(
    context: Context,
    private val telemetryRepository: PhoneTelemetryRepository,
    private val mediaController: MediaSessionController,
    private val appsRepository: InstalledAppsRepository,
    private val liveCarStateProvider: () -> LiveCarState,
    private val settingsProvider: () -> AppSettings,
    private val onSwitchDisplayMode: (DisplayMode) -> Unit,
    private val onLaunchApp: (packageName: String, allowPhoneFallback: Boolean) -> AppLaunchResult,
    val keyboardController: DashboardKeyboardController = DashboardKeyboardController(
        defaultLanguage = if (settingsProvider().language == AppLanguage.EN) KeyboardLanguage.EN else KeyboardLanguage.AR,
    ),
) : FrameLayout(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tileCache = MapTileCache(context)
    private val voiceDictation = VoiceDictationHelper(context)

    private var uiScale: CarScreenGeometry.DashboardUiScale = computeInitialScale()
    private var lastRailOnRight: Boolean = settingsProvider().isRailOnRight()
    private var activeTab: InfotainmentTab = InfotainmentTab.COCKPIT
    private var lastRenderedNotificationsHash: Int = 0
    private var lastRenderedAppsHash: Int = 0
    private var appsSearchQuery: String = ""
    private var lastHeadsUpKey: String? = null
    private var voiceTargetKey: String? = null
    private var voicePartialText: String = ""
    private var isDictating: Boolean = false
    private var activeBannerText: String? = null
    private var bannerFallbackPkg: String? = null
    private var bannerExpireAtMs: Long = 0L

    // Root shell (Vertical: top bar, center pane, bottom dock) — the AI Studio "Proton : Direct Drive" layout
    private lateinit var rootRow: LinearLayout
    private lateinit var contentPaneRoot: FrameLayout
    private lateinit var dockRow: LinearLayout

    // Top bar widgets
    private lateinit var tvClock: TextView
    private lateinit var tvWeather: TextView
    private lateinit var tvStatusPills: TextView
    private lateinit var alertsPill: LinearLayout
    private lateinit var tvBellBadge: TextView

    // Status card widgets
    private lateinit var speedLimitBadge: SpeedLimitBadgeView
    private lateinit var tvBrandSub: TextView
    private lateinit var tvDriveStatus: TextView
    private lateinit var tvTileTemp: TextView
    private lateinit var tvTileTrip: TextView
    private lateinit var tvTileBattery: TextView

    // Media card widgets
    private lateinit var mediaSourcesRow: LinearLayout
    private lateinit var tvVolume: TextView
    private var lastSourcesKey: String = ""

    // Map overlays & nearby places
    private val nearbyPlaces = NearbyPlacesService()
    @Volatile private var speedLimitKmh: Int? = null
    private var tripStartLat: Double? = null
    private var tripStartLng: Double? = null
    private var tripMeters: Double = 0.0
    private var lastTripLat: Double? = null
    private var lastTripLng: Double? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager

    // Liquid-glass wallpaper (declared before init{} because the layout is built there)
    private val glassSource = GlassSource()
    private val wallpaperView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }
    private var stopWallpaperListener: (() -> Unit)? = null

    // Tab content containers
    private lateinit var cockpitContainer: LinearLayout
    private lateinit var browserContainer: LinearLayout
    private lateinit var appsContainer: LinearLayout
    private lateinit var appsGrid: GridLayout
    private lateinit var appsCapabilityHint: TextView
    private lateinit var etAppsSearch: EditText
    private lateinit var notificationsContainer: ScrollView
    private lateinit var notificationsList: LinearLayout

    // Browser widgets
    private lateinit var etUrlBar: EditText
    private lateinit var pbBrowserLoading: ProgressBar
    private lateinit var webView: CarDashboardWebView

    // Cockpit widgets
    private lateinit var speedGaugeView: LiveSpeedGaugeView
    private lateinit var liveMapView: CockpitMap
    private lateinit var etMapSearch: EditText
    private lateinit var ivAlbumArt: ImageView
    private lateinit var tvMediaApp: TextView
    private lateinit var tvMediaTitle: TextView
    private lateinit var tvMediaArtist: TextView
    private lateinit var pbMediaProgress: ProgressBar
    private lateinit var btnMediaPlayPause: ImageView

    // Heads-up, safety banner & global bilingual pop-up keyboard
    private lateinit var headsUpCard: LinearLayout
    private lateinit var tvHeadsUpSender: TextView
    private lateinit var tvHeadsUpBody: TextView
    private lateinit var headsUpQuickReplyRow: LinearLayout
    private lateinit var safetyBannerCard: LinearLayout
    private lateinit var tvSafetyBanner: TextView
    private lateinit var btnSafetyPhoneFallback: Button
    private lateinit var keyboardPopupView: DashboardKeyboardPopupView

    // Bottom dock items that represent an in-dashboard tab (others launch apps)
    private val dockTabItems = HashMap<InfotainmentTab, android.view.ViewGroup>()

    private val refreshTick = object : Runnable {
        override fun run() {
            syncUi()
            mainHandler.postDelayed(this, 160L)
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        addView(wallpaperView)
        buildLayout()
    }

    /** Loads the chosen wallpaper at the dashboard's exact size and refreshes every glass surface. */
    private fun loadWallpaper(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val wall = runCatching { DashboardWallpaper.load(context, w, h) }.getOrNull() ?: return
        glassSource.prepare(wall)
        wallpaperView.setImageBitmap(wall)
        invalidateGlass(this)
    }

    private fun invalidateGlass(v: View) {
        v.invalidate()
        if (v is ViewGroup) for (i in 0 until v.childCount) invalidateGlass(v.getChildAt(i))
    }

    /** Liquid-glass background for [host]; [strong] adds more tint for small controls over the map. */
    private fun glassBg(host: View, radiusDp: Float, strong: Boolean = false): GlassDrawable =
        GlassDrawable(
            host = host,
            source = glassSource,
            rootProvider = { this },
            radiusPx = dpF(radiusDp),
            tint = if (strong) Color.argb(150, 22, 24, 30) else Color.argb(105, 16, 18, 24),
        )

    private fun computeInitialScale(): CarScreenGeometry.DashboardUiScale {
        val dm = context.resources.displayMetrics
        val s = settingsProvider()
        val w = dm.widthPixels.takeIf { it > 0 } ?: s.effectiveWidth
        val h = dm.heightPixels.takeIf { it > 0 } ?: s.effectiveHeight
        val dpi = s.effectiveDensityDpi(w, h)
        return CarScreenGeometry.computeDashboardUiScale(w, h, dpi, s.uiScaleMultiplier)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            val s = settingsProvider()
            val dpi = s.effectiveDensityDpi(w, h)
            uiScale = CarScreenGeometry.computeDashboardUiScale(w, h, dpi, s.uiScaleMultiplier)
            if (::keyboardPopupView.isInitialized) {
                keyboardPopupView.updateScale(uiScale)
            }
            applyBezelAndRailGeometry(s.isRailOnRight())
            if (w != glassSource.width || h != glassSource.height) loadWallpaper(w, h)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.post(refreshTick)
        // Wallpaper changed on the phone → repaint the car dashboard right away.
        stopWallpaperListener = DashboardWallpaper.listen(context) { mainHandler.post { loadWallpaper(width, height) } }
    }

    override fun onDetachedFromWindow() {
        stopWallpaperListener?.invoke()
        stopWallpaperListener = null
        mainHandler.removeCallbacks(refreshTick)
        voiceDictation.stop()
        keyboardController.hide()
        if (::webView.isInitialized) {
            runCatching { webView.stopLoading() }
        }
        super.onDetachedFromWindow()
    }

    fun showTransientBanner(message: String, fallbackPackageName: String? = null, durationMs: Long = 6_500L) {
        activeBannerText = message
        bannerFallbackPkg = fallbackPackageName
        bannerExpireAtMs = System.currentTimeMillis() + durationMs
        mainHandler.post { syncUi() }
    }

    fun navigateBack(): Boolean {
        if (keyboardController.state.value.isVisible) {
            keyboardController.hide()
            return true
        }
        if (activeTab == InfotainmentTab.BROWSER && ::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
            return true
        }
        if (activeTab != InfotainmentTab.COCKPIT) {
            selectTab(InfotainmentTab.COCKPIT)
            return true
        }
        return false
    }

    private fun buildLayout() {
        val inset = uiScale.bezelInsetPx
        setPadding(inset, inset, inset, inset)
        val isAr = settingsProvider().language == AppLanguage.AR
        // Text and cards follow the language; the CarPlay side bar stays on the driver's side.
        layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        rootRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        contentPaneRoot = FrameLayout(context).apply {
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        buildCockpitPanel()
        buildAppsPanel()
        buildNotificationsPanel()
        contentPaneRoot.addView(cockpitContainer)
        contentPaneRoot.addView(appsContainer)
        contentPaneRoot.addView(notificationsContainer)
        buildHeadsUpOverlay()
        buildSafetyBannerOverlay()
        keyboardPopupView = DashboardKeyboardPopupView(
            context = context,
            controller = keyboardController,
            voiceDictation = voiceDictation,
            uiScale = uiScale,
        ).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        contentPaneRoot.addView(keyboardPopupView)

        dockRow = buildSideBar(isAr)
        attachSideBar(settingsProvider().isRailOnRight())

        addView(rootRow)
        selectTab(InfotainmentTab.COCKPIT)
    }

    private fun attachSideBar(onRight: Boolean) {
        rootRow.removeAllViews()
        val barLp = LinearLayout.LayoutParams(dp(86f), LinearLayout.LayoutParams.MATCH_PARENT)
        if (onRight) {
            rootRow.addView(contentPaneRoot)
            rootRow.addView(dockRow, barLp.apply { leftMargin = uiScale.spacingPx })
        } else {
            rootRow.addView(dockRow, barLp.apply { rightMargin = uiScale.spacingPx })
            rootRow.addView(contentPaneRoot)
        }
        lastRailOnRight = onRight
    }

    private fun applyBezelAndRailGeometry(railOnRight: Boolean) {
        val inset = uiScale.bezelInsetPx
        if (paddingLeft != inset) setPadding(inset, inset, inset, inset)
        if (::dockRow.isInitialized && railOnRight != lastRailOnRight) attachSideBar(railOnRight)
    }

    // ------------------------------------------------------------------ CarPlay side bar

    /** Time and status, three app shortcuts, voice, and the dashboard / app-grid switch. */
    private fun buildSideBar(isAr: Boolean): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = glassBg(this, 24f)
            setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
        }
        tvClock = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        bar.addView(tvClock)
        tvWeather = TextView(context).apply {
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        bar.addView(tvWeather)
        tvStatusPills = TextView(context).apply {
            setTextColor(Color.parseColor("#1C1C1E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        alertsPill = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Cp.ORANGE, dpF(9f))
            setPadding(dp(8f), dp(1f), dp(8f), dp(1f))
            visibility = View.GONE
            addView(tvStatusPills)
            setOnClickListener { showTransientBanner(currentIssues(settingsProvider().language == AppLanguage.AR).joinToString(" · ")) }
        }
        bar.addView(alertsPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(18f)).apply { topMargin = dp(4f) })

        bar.addView(View(context), LinearLayout.LayoutParams(1, 0, 0.6f))

        // Shortcuts: map/dashboard · music · messages · Android Auto
        bar.addView(sideShortcut(appIcon(GOOGLE_MAPS_PKG, null) ?: glyphTile(Cp.MAPS, R.drawable.ic_pd_navigation)) {
            selectTab(InfotainmentTab.COCKPIT)
            liveMapView.recenter()
        }.also { dockTabItems[InfotainmentTab.COCKPIT] = it })
        bar.addView(sideShortcut(musicIcon()) { openMusic(isAr) })
        val messages = sideShortcut(glyphTile(Cp.GREEN, R.drawable.ic_pd_message)) {
            selectTab(if (activeTab == InfotainmentTab.NOTIFICATIONS) InfotainmentTab.COCKPIT else InfotainmentTab.NOTIFICATIONS)
        }
        tvBellBadge = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(Cp.RED, dpF(9f))
            visibility = View.GONE
        }
        messages.addView(tvBellBadge, FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.TOP or Gravity.END))
        dockTabItems[InfotainmentTab.NOTIFICATIONS] = messages
        bar.addView(messages)
        bar.addView(sideShortcut(appIcon(dev.drivebridge.app.aa.AndroidAutoLauncher.PACKAGE, null) ?: glyphTile(Cp.BLUE, R.drawable.ic_pd_navigation)) {
            keyboardController.hide()
            onSwitchDisplayMode(DisplayMode.ANDROID_AUTO)
        })

        bar.addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))

        // Voice + dashboard/grid switch (CarPlay's bottom button)
        bar.addView(roundIconButton(R.drawable.ic_pd_mic, GLASS, Color.WHITE, 42f) { startVoiceSearch() }.apply {
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(8f)
        })
        val gridSwitch = roundIconButton(R.drawable.ic_pd_apps, GLASS, Color.WHITE, 42f) {
            selectTab(if (activeTab == InfotainmentTab.APPS) InfotainmentTab.COCKPIT else InfotainmentTab.APPS)
        }
        bar.addView(gridSwitch)
        return bar
    }

    private fun sideShortcut(icon: android.graphics.drawable.Drawable?, onClick: () -> Unit): FrameLayout =
        FrameLayout(context).apply {
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            addView(ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(60f), dp(58f)).apply { bottomMargin = dp(2f) }
            setOnClickListener { onClick() }
        }

    private fun styleDockActive(item: android.view.ViewGroup, active: Boolean) {
        item.background = if (active) roundedBg("#33FFFFFF", dpF(18f)) else null
    }

    /** Things the driver should know about (orange badge under the clock). */
    private fun currentIssues(isAr: Boolean): List<String> {
        val t = telemetryRepository.state.value
        val list = ArrayList<String>()
        if (!t.locationPermissionGranted) list += if (isAr) "صلاحية الموقع مقفولة" else "Location permission off"
        else if (!t.hasGpsFix && !t.isDeadReckoning) list += if (isAr) "مستني إشارة GPS" else "Waiting for GPS"
        if (!t.isOnline) list += if (isAr) "مفيش إنترنت (الخريطة والطقس)" else "Offline (map and weather)"
        if (!NotificationBridge.isNotificationAccessEnabled(context)) {
            list += if (isAr) "قراءة الإشعارات مقفولة" else "Notification access off"
        }
        return list
    }

    // ------------------------------------------------------------------ dashboard (CarPlay layout)

    private fun buildCockpitPanel() {
        val isAr = settingsProvider().language == AppLanguage.AR
        cockpitContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            // Spatial order follows the driver, not the reading direction (like Android Auto):
            // side bar | map | widgets on a left-hand-drive car, in Arabic and English alike.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        val railRight = settingsProvider().isRailOnRight()

        // ---- Map (free dark OpenStreetMap; Google Maps only if a key is ever added)
        val mapCard = FrameLayout(context).apply {
            background = glassBg(this, 24f)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.55f).apply {
                if (railRight) leftMargin = uiScale.spacingPx else rightMargin = uiScale.spacingPx
            }
        }
        val mapView: View = if (dev.drivebridge.app.BuildConfig.MAPS_API_KEY.isNotBlank()) {
            runCatching { GoogleCockpitMap(context) }.getOrNull() ?: LiveOsmMapView(context, tileCache)
        } else {
            LiveOsmMapView(context, tileCache)
        }
        liveMapView = mapView as CockpitMap
        mapCard.addView(mapView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Search pill
        val searchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            // Inside the pill, follow the language: Arabic puts the search icon on the right.
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            background = glassBg(this, 23f, strong = true)
            setPadding(dp(14f), 0, dp(5f), 0)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(46f), Gravity.TOP).apply {
                setMargins(dp(12f), dp(12f), dp(12f), 0)
            }
        }
        searchRow.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_pd_search)
            setColorFilter(Color.parseColor(Cp.TEXT_2))
        }, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { marginEnd = dp(8f) })
        etMapSearch = EditText(context).apply {
            hint = if (isAr) "إلى فين؟" else "Where to?"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            showSoftInputOnFocus = false
            background = null
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        // Tapping the field opens the Arabic/English pop-up keyboard (not the phone's IME).
        keyboardController.attachEditText(
            editText = etMapSearch,
            inputMode = KeyboardInputMode.SEARCH,
            actionKind = KeyboardActionKind.SEARCH,
            hint = etMapSearch.hint.toString(),
            onSubmit = { query -> searchDestination(query) },
        )
        searchRow.addView(etMapSearch)
        searchRow.addView(roundIconButton(R.drawable.ic_pd_mic, Cp.BLUE, Color.WHITE, 36f) { startVoiceSearch() })
        mapCard.addView(searchRow)

        // Map buttons (end side)
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(12f)
            }
        }
        controls.addView(roundIconButton(R.drawable.ic_pd_my_location, GLASS, Color.parseColor(Cp.BLUE), 44f) { liveMapView.recenter() }.apply {
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(8f)
        })
        controls.addView(roundIconButton(R.drawable.ic_pd_add, GLASS, Color.WHITE, 44f) { liveMapView.adjustZoom(1) }.apply {
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(8f)
        })
        controls.addView(roundIconButton(R.drawable.ic_pd_remove, GLASS, Color.WHITE, 44f) { liveMapView.adjustZoom(-1) })
        mapCard.addView(controls)

        // Nearby chips
        val chips = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(12f), 0, dp(12f), dp(16f))
            }
        }
        PoiKind.values().forEach { kind ->
            chips.addView(chip(if (isAr) kind.labelAr else kind.labelEn, kind.color) { showNearby(kind) })
        }
        mapCard.addView(chips)
        mapCard.addView(TextView(context).apply {
            text = if (mapView is GoogleCockpitMap) "" else "© OpenStreetMap © CARTO"
            setTextColor(Color.parseColor("#7F8EA3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(12f), dp(3f))
            }
        })
        // ---- Widgets column: Now Playing over Drive (text follows the language)
        val sideCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        sideCol.addView(buildMediaCard(isAr))
        sideCol.addView(buildStatusCard(isAr))
        // The map always sits next to the side bar, closest to the driver.
        if (railRight) {
            cockpitContainer.addView(sideCol)
            cockpitContainer.addView(mapCard)
        } else {
            cockpitContainer.addView(mapCard)
            cockpitContainer.addView(sideCol)
        }
    }

    /** CarPlay "Now Playing" widget. */
    private fun buildMediaCard(isAr: Boolean): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBg(this, 24f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.15f).apply {
                bottomMargin = uiScale.spacingPx
            }
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        ivAlbumArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg(Cp.CARD_2, dpF(12f))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            setOnClickListener { openMusic(isAr) }
        }
        top.addView(ivAlbumArt, LinearLayout.LayoutParams(dp(72f), dp(72f)).apply { marginEnd = dp(12f) })
        val meta = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        tvMediaTitle = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tvMediaArtist = TextView(context).apply {
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tvMediaApp = TextView(context).apply {
            setTextColor(Color.parseColor(Cp.GREEN))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
        }
        meta.addView(tvMediaTitle)
        meta.addView(tvMediaArtist)
        meta.addView(tvMediaApp)
        top.addView(meta, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(top)

        pbMediaProgress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#48484A"))
            layoutDirection = View.LAYOUT_DIRECTION_LTR // playback progress never mirrors
        }
        card.addView(pbMediaProgress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4f)).apply {
            topMargin = dp(6f)
            bottomMargin = dp(4f)
        })

        // vol- · prev · play · next · vol+ — transport controls keep LTR order in every language
        // (Material RTL guidance: playback direction is not reading direction).
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        mediaSourcesRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tvVolume = TextView(context).apply {
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setOnClickListener { changeVolume(true) }
            setOnLongClickListener { changeVolume(false); true }
        }
        controls.addView(roundIconButton(R.drawable.ic_pd_vol_down, GLASS, Color.WHITE, 38f) { changeVolume(false) })
        controls.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(roundIconButton(R.drawable.ic_pd_prev, null, Color.WHITE, 46f) { mediaController.previous() })
        btnMediaPlayPause = roundIconButton(R.drawable.ic_pd_play, "#FFFFFF", Color.BLACK, 52f) { mediaController.playPause() }
        controls.addView(btnMediaPlayPause, LinearLayout.LayoutParams(dp(52f), dp(52f)).apply { setMargins(dp(10f), 0, dp(10f), 0) })
        controls.addView(roundIconButton(R.drawable.ic_pd_next, null, Color.WHITE, 46f) { mediaController.next() })
        controls.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(roundIconButton(R.drawable.ic_pd_vol_up, GLASS, Color.WHITE, 38f) { changeVolume(true) })
        card.addView(controls)
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bottom.addView(mediaSourcesRow, LinearLayout.LayoutParams(0, dp(24f), 1f))
        bottom.addView(tvVolume)
        card.addView(bottom, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4f)
        })
        return card
    }

    /** Drive widget: speed dial + speed limit + weather / trip / battery. */
    private fun buildStatusCard(isAr: Boolean): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassBg(this, 24f)
            setPadding(dp(12f), dp(10f), dp(14f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        speedGaugeView = LiveSpeedGaugeView(context)
        card.addView(speedGaugeView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

        val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_emblem) }, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { marginEnd = dp(6f) })
            addView(TextView(context).apply {
                text = "SAGA"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                letterSpacing = 0.15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
        })
        tvBrandSub = TextView(context).apply {
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
        }
        brand.addView(tvBrandSub)
        head.addView(brand, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        speedLimitBadge = SpeedLimitBadgeView(context)
        head.addView(speedLimitBadge, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        info.addView(head)
        tvDriveStatus = TextView(context).apply {
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(4f), 0, dp(4f))
            maxLines = 1
        }
        info.addView(tvDriveStatus)
        tvTileTemp = statRow(info, if (isAr) "الجو" else "Outside")
        tvTileTrip = statRow(info, if (isAr) "الرحلة" else "Trip")
        tvTileBattery = statRow(info, if (isAr) "البطارية" else "Battery")
        card.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f).apply { marginStart = dp(8f) })
        return card
    }

    private fun statRow(parent: LinearLayout, label: String): TextView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val v = TextView(context).apply {
            text = "--"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        row.addView(v)
        parent.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2f)
        })
        return v
    }

    private fun changeVolume(raise: Boolean) {
        runCatching {
            audioManager.adjustStreamVolume(
                android.media.AudioManager.STREAM_MUSIC,
                if (raise) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
                0,
            )
        }
        syncUi()
    }

    // ------------------------------------------------------------------ web apps & music

    private data class WebApp(
        val labelAr: String,
        val labelEn: String,
        val url: String,
        val color: String,
        val glyph: Int,
        val pkg: String?,
        val desktopSite: Boolean = false,
        val isVideo: Boolean = false,
    )

    // A getter, not a stored val: the layout is built from init{}, before later initializers run.
    private val webApps: List<WebApp>
        get() = listOf(
        WebApp("يوتيوب", "YouTube", "https://m.youtube.com", "#FF0033", R.drawable.ic_pd_play, YOUTUBE_PKG, isVideo = true),
        WebApp("سبوتيفاي", "Spotify", "https://open.spotify.com", "#1DB954", R.drawable.ic_pd_music, "com.spotify.music", desktopSite = true),
        WebApp("أنغامي", "Anghami", "https://play.anghami.com", "#8E2DE2", R.drawable.ic_pd_music, "com.anghami", desktopSite = true),
        WebApp("يوتيوب ميوزك", "YT Music", "https://music.youtube.com", "#FF0000", R.drawable.ic_pd_music, "com.google.android.apps.youtube.music", desktopSite = true),
        )

    /** Opens a streaming site inside the car dashboard (web app), not on the phone. */
    private fun openWebApp(app: WebApp, isAr: Boolean) {
        val s = settingsProvider()
        val t = telemetryRepository.state.value
        if (app.isVideo && s.drivingSafetyVideoLock && t.speedKmh > s.drivingSafetySpeedKmh) {
            showTransientBanner(
                if (isAr) "سلامة القيادة: الفيديو بيشتغل والعربية واقفة بس" else "Driving safety: video only while parked",
            )
            return
        }
        ensureBrowser()
        webView.settings.userAgentString = if (app.desktopSite) DESKTOP_UA else null
        selectTab(InfotainmentTab.BROWSER)
        navigateBrowserInput(app.url)
    }

    private fun openMusic(isAr: Boolean) {
        val media = mediaController.state.value
        if (media.hasActiveSession && media.packageName.isNotBlank()) {
            webApps.firstOrNull { it.pkg == media.packageName }?.let { openWebApp(it, isAr); return }
        }
        openWebApp(webApps[1], isAr)
    }

    private fun musicIcon(): android.graphics.drawable.Drawable? =
        appIcon("com.spotify.music", null) ?: glyphTile("#1DB954", R.drawable.ic_pd_music)

    // ------------------------------------------------------------------ map actions

    private fun searchDestination(raw: String) {
        val query = raw.trim()
        keyboardController.hide()
        if (query.isEmpty()) return
        val isAr = settingsProvider().language == AppLanguage.AR
        etMapSearch.setText(query)
        selectTab(InfotainmentTab.COCKPIT)
        Thread {
            val hit = runCatching {
                @Suppress("DEPRECATION")
                android.location.Geocoder(context, if (isAr) Locale("ar") else Locale.getDefault())
                    .getFromLocationName(query, 1)?.firstOrNull()
            }.getOrNull()
            mainHandler.post {
                if (hit != null) {
                    liveMapView.showPin(hit.latitude, hit.longitude, query)
                    showTransientBanner(if (isAr) "على الخريطة: $query" else "On the map: $query")
                } else {
                    showTransientBanner(if (isAr) "مالقيتش «$query». جرّب اسم أوضح." else "Couldn't find \"$query\". Try a clearer name.")
                }
            }
        }.start()
    }

    private fun showNearby(kind: PoiKind) {
        val isAr = settingsProvider().language == AppLanguage.AR
        val t = telemetryRepository.state.value
        val lat = t.latitude
        val lng = t.longitude
        if (lat == null || lng == null) {
            showTransientBanner(if (isAr) "مستني إشارة GPS الأول" else "Waiting for a GPS fix first")
            return
        }
        showTransientBanner(if (isAr) "بدوّر على ${kind.labelAr}…" else "Looking for ${kind.labelEn}…", durationMs = 2_500L)
        nearbyPlaces.findNearby(lat, lng, kind) { list ->
            mainHandler.post {
                liveMapView.setPois(list)
                val first = list.firstOrNull()
                showTransientBanner(
                    when {
                        first == null -> if (isAr) "مفيش نتايج قريبة" else "Nothing nearby"
                        isAr -> "أقرب ${kind.labelAr}: ${first.name} (${list.size} على الخريطة)"
                        else -> "Nearest: ${first.name} (${list.size} on the map)"
                    },
                )
            }
        }
    }

    private fun startVoiceSearch() {
        val isAr = settingsProvider().language == AppLanguage.AR
        selectTab(InfotainmentTab.COCKPIT)
        voiceDictation.startListening(
            arabicLocale = isAr,
            onListeningChanged = { listening ->
                if (listening) showTransientBanner(if (isAr) "بسمعك… قول اسم المكان" else "Listening… say a place", durationMs = 4_000L)
            },
            onPartialResult = { partial -> etMapSearch.setText(partial) },
            onFinalResult = { text -> searchDestination(text) },
            onError = { err -> showTransientBanner(err) },
        )
    }

    // ------------------------------------------------------------------ icons

    private fun isInstalled(pkg: String): Boolean =
        runCatching { context.packageManager.getApplicationInfo(pkg, 0); true }.getOrDefault(false)

    /** The app's real launcher icon, or [fallbackRes] tinted, or null. */
    private fun appIcon(pkg: String?, fallbackRes: Int?): android.graphics.drawable.Drawable? =
        pkg?.let { runCatching { context.packageManager.getApplicationIcon(it) }.getOrNull() }
            ?: fallbackRes?.let { vector(it, "#FFFFFF") }

    private fun vector(res: Int, tint: String): android.graphics.drawable.Drawable? =
        androidx.core.content.ContextCompat.getDrawable(context, res)?.mutate()?.apply { setTint(Color.parseColor(tint)) }

    /** CarPlay-style rounded colour tile with a white glyph (for web apps / built-ins without an app icon). */
    private fun glyphTile(color: String, glyph: Int): android.graphics.drawable.Drawable {
        val bg = GradientDrawable().apply {
            cornerRadius = 1000f * 0.0f + dpF(14f)
            setColor(Color.parseColor(color))
        }
        val fg = vector(glyph, "#FFFFFF")
        val layer = android.graphics.drawable.LayerDrawable(arrayOf(bg, fg))
        val inset = dp(13f)
        layer.setLayerInset(1, inset, inset, inset, inset)
        layer.setLayerSize(0, dp(56f), dp(56f))
        layer.setLayerSize(1, dp(56f) - inset * 2, dp(56f) - inset * 2)
        return layer
    }

    private fun defaultDialerPackage(): String =
        runCatching {
            context.packageManager.resolveActivity(android.content.Intent(android.content.Intent.ACTION_DIAL), 0)
                ?.activityInfo?.packageName
        }.getOrNull() ?: "com.google.android.dialer"

    /** Minimal LaunchableApp for the shared tap handler. */
    private fun packageLabel(pkg: String, fallbackLabel: String): LaunchableApp {
        val label = runCatching {
            context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(fallbackLabel)
        return appsRepository.apps.value.firstOrNull { it.packageName == pkg }
            ?: LaunchableApp(
                packageName = pkg,
                label = label,
                icon = null,
                category = dev.drivebridge.app.apps.AppCategory.OTHER,
                isVideoApp = pkg == YOUTUBE_PKG,
                isPinned = false,
            )
    }

    /** One CarPlay home-screen icon: big rounded icon + label. */
    private fun carPlayTile(icon: android.graphics.drawable.Drawable?, label: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            addView(ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(64f), dp(64f)))
            addView(TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6f), 0, 0)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            setOnClickListener { onClick() }
        }

    /** The fixed first page of the CarPlay home grid. */
    private fun featuredTiles(isAr: Boolean): List<LinearLayout> {
        val list = ArrayList<LinearLayout>()
        list += carPlayTile(appIcon(GOOGLE_MAPS_PKG, null) ?: glyphTile(Cp.MAPS, R.drawable.ic_pd_navigation), if (isAr) "الخرائط" else "Maps") {
            selectTab(InfotainmentTab.COCKPIT)
        }
        webApps.forEach { w ->
            list += carPlayTile(appIcon(w.pkg, null) ?: glyphTile(w.color, w.glyph), if (isAr) w.labelAr else w.labelEn) { openWebApp(w, isAr) }
        }
        list += carPlayTile(appIcon(dev.drivebridge.app.aa.AndroidAutoLauncher.PACKAGE, null) ?: glyphTile(Cp.BLUE, R.drawable.ic_pd_navigation), if (isAr) "أندرويد أوتو" else "Android Auto") {
            onSwitchDisplayMode(DisplayMode.ANDROID_AUTO)
        }
        list += carPlayTile(glyphTile(Cp.GREEN, R.drawable.ic_pd_message), if (isAr) "الرسائل" else "Messages") {
            selectTab(InfotainmentTab.NOTIFICATIONS)
        }
        val dialer = defaultDialerPackage()
        list += carPlayTile(appIcon(dialer, null) ?: glyphTile(Cp.GREEN, R.drawable.ic_pd_phone), if (isAr) "الهاتف" else "Phone") {
            handleAppTap(packageLabel(dialer, "Phone"), isAr)
        }
        list += carPlayTile(appIcon(CHROME_PKG, null) ?: glyphTile(Cp.BLUE, R.drawable.ic_pd_search), if (isAr) "المتصفح" else "Browser") {
            ensureBrowser()
            webView.settings.userAgentString = null
            selectTab(InfotainmentTab.BROWSER)
            if (webView.url.isNullOrBlank()) webView.loadUrl("https://www.google.com")
        }
        return list
    }

    // ------------------------------------------------------------------ small builders

    private fun roundIconButton(res: Int, bg: String?, tint: Int, sizeDp: Float, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(res)
            setColorFilter(tint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            if (bg == GLASS) background = glassBg(this, sizeDp / 2f, strong = true)
            else if (bg != null) background = roundedBg(bg, dpF(sizeDp / 2f))
            val pad = dp(sizeDp * 0.24f)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            setOnClickListener { onClick() }
        }

    private fun roundIconButton(res: Int, bg: String?, tint: String, sizeDp: Float, onClick: () -> Unit): ImageView =
        roundIconButton(res, bg, Color.parseColor(tint), sizeDp, onClick)

    private fun chip(label: String, accent: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            background = glassBg(this, 19f, strong = true)
            // Colour dot marks the place type (fuel green, service blue, café amber)
            setCompoundDrawablesRelativeWithIntrinsicBounds(GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(accent))
                setSize(dp(9f), dp(9f))
            }, null, null, null)
            compoundDrawablePadding = dp(8f)
            setPadding(dp(14f), 0, dp(14f), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38f)).apply {
                marginEnd = dp(6f)
            }
            setOnClickListener { onClick() }
        }

    /**
     * Built-in Automotive Dashboard Browser with URL EditText (`KeyboardInputMode.URL`) and
     * `CarDashboardWebView` wired to `DashboardKeyboardController` JS input bridge so both the
     * URL bar AND web page `<input>`/`<textarea>` elements use the Arabic/English pop-up keyboard.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun buildBrowserPanel() {
        browserContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedBg("#101A2A", dpF(16f))
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        val navRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(6f)
            }
        }
        val navBtnSize = dp(46f)
        val btnBack = compactButton("◀") { if (webView.canGoBack()) webView.goBack() }.apply {
            layoutParams = LinearLayout.LayoutParams(navBtnSize, navBtnSize).apply { marginEnd = dp(4f) }
        }
        val btnFwd = compactButton("▶") { if (webView.canGoForward()) webView.goForward() }.apply {
            layoutParams = LinearLayout.LayoutParams(navBtnSize, navBtnSize).apply { marginEnd = dp(4f) }
        }
        val btnReload = compactButton("↻") { webView.reload() }.apply {
            layoutParams = LinearLayout.LayoutParams(navBtnSize, navBtnSize).apply { marginEnd = dp(6f) }
        }

        etUrlBar = EditText(context).apply {
            hint = context.getString(R.string.car_browser_url_hint)
            setText("https://www.google.com")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            showSoftInputOnFocus = false
            background = roundedBg("#09111E", dpF(10f), strokeColor = "#243957")
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(0, navBtnSize, 1f).apply {
                marginEnd = dp(6f)
            }
        }
        val btnGo = compactButton(context.getString(R.string.car_keyboard_go), accent = true) {
            navigateBrowserInput(etUrlBar.text?.toString().orEmpty())
            keyboardController.hide()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, navBtnSize)
        }

        keyboardController.attachEditText(
            editText = etUrlBar,
            inputMode = KeyboardInputMode.URL,
            actionKind = KeyboardActionKind.GO,
            hint = context.getString(R.string.car_browser_url_hint),
            onSubmit = { raw -> navigateBrowserInput(raw) },
        )

        navRow.addView(btnBack)
        navRow.addView(btnFwd)
        navRow.addView(btnReload)
        navRow.addView(etUrlBar)
        navRow.addView(btnGo)
        browserContainer.addView(navRow)

        // Quick bookmarks row
        val bookmarksRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(6f)
            }
        }
        val quickSites = listOf(
            "Google" to "https://www.google.com",
            "Maps" to "https://www.google.com/maps",
            "YouTube" to "https://m.youtube.com",
            "Wikipedia" to "https://ar.wikipedia.org",
        )
        quickSites.forEach { (title, url) ->
            bookmarksRow.addView(
                compactButton(title) { navigateBrowserInput(url) }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(38f), 1f).apply { setMargins(dp(3f), 0, dp(3f), 0) }
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                },
            )
        }
        browserContainer.addView(bookmarksRow)

        pbBrowserLoading = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4f))
        }
        browserContainer.addView(pbBrowserLoading)

        webView = CarDashboardWebView(context).apply {
            setBackgroundColor(Color.parseColor("#0B1320"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            // Web apps (YouTube, Spotify, Anghami): play without an extra tap, keep logins.
            settings.mediaPlaybackRequiresUserGesture = false
            settings.databaseEnabled = true
            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            keyboardController.attachWebView(this)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    pbBrowserLoading.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                    pbBrowserLoading.progress = newProgress
                }

                // Spotify / Anghami web players need protected-media (Widevine) to play.
                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                    val wanted = request?.resources ?: return
                    val allowed = wanted.filter { it == android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                    if (allowed.isNotEmpty()) request.grant(allowed.toTypedArray()) else request.deny()
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank()) {
                        etUrlBar.setText(url)
                    }
                    if (view != null) {
                        keyboardController.injectWebViewInputBridge(view)
                    }
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        browserContainer.addView(webView)
    }

    private fun openBrowserWithQuery(url: String) {
        ensureBrowser()
        selectTab(InfotainmentTab.BROWSER)
        navigateBrowserInput(url)
    }

    /** Builds the browser panel the first time it is needed, under the overlays. */
    private fun ensureBrowser() {
        if (::browserContainer.isInitialized) return
        buildBrowserPanel()
        contentPaneRoot.addView(browserContainer, 1)
    }

    private fun navigateBrowserInput(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val targetUrl = when {
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
        etUrlBar.setText(targetUrl)
        webView.loadUrl(targetUrl)
    }

    private fun buildAppsPanel() {
        appsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // Real-time App Filter Search Bar wired to global Arabic/English pop-up keyboard
        etAppsSearch = EditText(context).apply {
            hint = context.getString(R.string.car_apps_search_hint)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            showSoftInputOnFocus = false
            background = glassBg(this, 21f)
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(42f),
            ).apply {
                bottomMargin = dp(6f)
            }
        }
        keyboardController.attachEditText(
            editText = etAppsSearch,
            inputMode = KeyboardInputMode.SEARCH,
            actionKind = KeyboardActionKind.SEARCH,
            hint = context.getString(R.string.car_apps_search_hint),
            onSubmit = { q ->
                appsSearchQuery = q.trim()
                lastRenderedAppsHash = 0
                syncUi()
            },
        )
        etAppsSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                if (q != appsSearchQuery) {
                    appsSearchQuery = q
                    lastRenderedAppsHash = 0
                    syncUi()
                }
            }
        })
        appsContainer.addView(etAppsSearch)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        // CarPlay home: featured car apps first (web apps, Maps, Android Auto, Messages, Phone, Browser)
        val isAr = settingsProvider().language == AppLanguage.AR
        val featured = GridLayout(context).apply {
            columnCount = APP_GRID_COLUMNS
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        featuredTiles(isAr).forEach { tile ->
            featured.addView(tile, GridLayout.LayoutParams().apply {
                width = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            })
        }
        wrapper.addView(featured)
        appsCapabilityHint = TextView(context).apply {
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(8f), dp(10f), dp(8f), dp(2f))
        }
        appsGrid = GridLayout(context).apply {
            columnCount = APP_GRID_COLUMNS
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        wrapper.addView(appsCapabilityHint)
        wrapper.addView(appsGrid)
        scroll.addView(wrapper)
        appsContainer.addView(scroll)
    }

    private fun buildNotificationsPanel() {
        notificationsContainer = ScrollView(context).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        notificationsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        notificationsContainer.addView(notificationsList)
    }

    /**
     * Compact floating Heads-Up notification strip (max 84 dp tall, 2 lines max) positioned at the
     * top safe inset so it never obscures the speedometer or center map route.
     */
    private fun buildHeadsUpOverlay() {
        headsUpCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = glassBg(this, 18f, strong = true)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ).apply {
                setMargins(dp(4f), dp(4f), dp(4f), 0)
            }
        }
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8f)
            }
        }
        tvHeadsUpSender = TextView(context).apply {
            setTextColor(Color.parseColor("#14E0C5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tvHeadsUpBody = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(tvHeadsUpSender)
        textCol.addView(tvHeadsUpBody)

        headsUpQuickReplyRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        headsUpCard.addView(textCol)
        headsUpCard.addView(headsUpQuickReplyRow)
        contentPaneRoot.addView(headsUpCard)
    }

    private fun buildSafetyBannerOverlay() {
        safetyBannerCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = roundedBg("#F22B1418", dpF(14f), strokeColor = "#F97316")
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply {
                setMargins(dp(4f), 0, dp(4f), dp(4f))
            }
        }
        tvSafetyBanner = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnSafetyPhoneFallback = compactButton(context.getString(R.string.car_open_on_phone)) {
            val pkg = bannerFallbackPkg ?: return@compactButton
            bannerFallbackPkg = null
            safetyBannerCard.visibility = View.GONE
            onLaunchApp(pkg, true)
        }.apply { visibility = View.GONE }
        val btnDismiss = compactButton("✕") {
            activeBannerText = null
            bannerFallbackPkg = null
            safetyBannerCard.visibility = View.GONE
        }
        safetyBannerCard.addView(tvSafetyBanner)
        safetyBannerCard.addView(btnSafetyPhoneFallback)
        safetyBannerCard.addView(btnDismiss)
        contentPaneRoot.addView(safetyBannerCard)
    }

    private fun selectTab(tab: InfotainmentTab) {
        if (activeTab != tab) {
            keyboardController.hide()
        }
        activeTab = tab
        cockpitContainer.visibility = if (tab == InfotainmentTab.COCKPIT) View.VISIBLE else View.GONE
        if (::browserContainer.isInitialized) browserContainer.visibility = if (tab == InfotainmentTab.BROWSER) View.VISIBLE else View.GONE
        appsContainer.visibility = if (tab == InfotainmentTab.APPS) View.VISIBLE else View.GONE
        notificationsContainer.visibility = if (tab == InfotainmentTab.NOTIFICATIONS) View.VISIBLE else View.GONE

        dockTabItems.forEach { (t, item) -> styleDockActive(item, t == tab) }
        syncUi()
    }

    /** setText only when the value changed, so an idle dashboard does not relayout 6x a second. */
    private fun TextView.setIfChanged(value: CharSequence) {
        if (text?.toString() != value.toString()) text = value
    }

    private fun syncUi() {
        val telemetry = telemetryRepository.state.value
        val media = mediaController.state.value
        val settings = settingsProvider()
        val liveCar = liveCarStateProvider()
        val isAr = settings.language == AppLanguage.AR

        applyBezelAndRailGeometry(settings.isRailOnRight())

        // Effective speed combines car ECU (if reported) with fused GNSS+IMU telemetry.
        val speedKmh = if (liveCar.speedKmh > 0) liveCar.speedKmh else telemetry.speedKmh
        val displaySpeed = if (settings.useMph) (speedKmh * 0.621371f).roundToInt() else speedKmh
        val unitLabel = telemetry.speedUnitLabel(settings.useMph)

        // Sync global keyboard preferences & real GPS driving-safety state
        keyboardController.updatePreferences(
            defaultLanguage = if (isAr) KeyboardLanguage.AR else KeyboardLanguage.EN,
            arabicIndicDigits = settings.keyboardArabicIndicDigits,
        )
        keyboardController.updateDrivingState(
            speedKmh = speedKmh,
            lockEnabled = settings.keyboardDrivingSafetyLock,
            thresholdKmh = settings.keyboardSafetySpeedKmh,
            passengerOverride = settings.keyboardPassengerOverride,
            quickReplies = if (isAr) settings.customQuickRepliesAr else settings.customQuickRepliesEn,
        )

        // 1. Top bar: clock, weather, alerts pill, notification badge
        tvClock.setIfChanged(telemetry.formattedTime)
        tvWeather.setIfChanged(telemetry.weather?.let { "${it.temperatureC.roundToInt()}°" } ?: "--°")
        val issues = currentIssues(isAr)
        alertsPill.visibility = if (issues.isEmpty()) View.GONE else View.VISIBLE
        tvStatusPills.setIfChanged(
            if (issues.size == 1) issues.first()
            else if (isAr) "${issues.size} تنبيهات" else "${issues.size} alerts",
        )
        val notifs = NotificationBridge.notifications.value
        tvBellBadge.visibility = if (notifs.isEmpty()) View.GONE else View.VISIBLE
        tvBellBadge.setIfChanged(if (notifs.size > 9) "9+" else notifs.size.toString())

        // 2. Status card: brand line, speed limit, drive status, tiles
        tvBrandSub.setIfChanged(
            when {
                telemetry.isDeadReckoning -> if (isAr) "تقدير حركة (بدون GPS)" else "Dead reckoning"
                telemetry.hasGpsFix -> "GPS ±${telemetry.accuracyMeters.roundToInt()}${if (isAr) "م" else "m"}"
                !telemetry.locationPermissionGranted -> if (isAr) "الموقع مقفول" else "Location off"
                else -> if (isAr) "بدوّر على GPS…" else "Finding GPS…"
            },
        )
        val lat = telemetry.latitude
        val lng = telemetry.longitude
        if (lat != null && lng != null && telemetry.isOnline) {
            nearbyPlaces.maybeRefreshSpeedLimit(lat, lng) { limit -> speedLimitKmh = limit }
        }
        updateTrip(lat, lng)
        val limit = speedLimitKmh
        val over = limit != null && speedKmh > limit + 3
        speedLimitBadge.limitKmh = limit
        speedLimitBadge.overLimit = over
        tvDriveStatus.setIfChanged(
            when {
                over -> if (isAr) "خفّف السرعة: الحد $limit" else "Slow down: limit $limit"
                speedKmh < 3 -> if (isAr) "العربية واقفة" else "Parked"
                else -> if (isAr) "مسار القيادة آمن" else "Driving safely"
            },
        )
        tvDriveStatus.setTextColor(Color.parseColor(if (over) Pd.RED else Pd.TEXT_2))
        tvTileTemp.setIfChanged(telemetry.weather?.let { "${it.temperatureC.roundToInt()}°" } ?: "--")
        tvTileTrip.setIfChanged(
            if (tripMeters < 1000) "${tripMeters.roundToInt()} ${if (isAr) "م" else "m"}"
            else String.format(Locale.US, "%.1f %s", tripMeters / 1000.0, if (isAr) "كم" else "km"),
        )
        tvTileBattery.setIfChanged(if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}%" else "--")

        // 3. Speed gauge & map
        speedGaugeView.updateState(
            speedValue = displaySpeed,
            unitLabel = unitLabel,
            maxScale = if (settings.useMph) 140 else 220,
            telemetry = telemetry,
            odometerKm = liveCar.odometerKm,
            headlampsOn = liveCar.headlampsOn,
            isArabic = isAr,
        )
        liveMapView.updateLocation(telemetry, isAr)

        // 4. Media card
        bindMediaCard(media, isAr)

        // 5. Active drawers
        if (activeTab == InfotainmentTab.APPS) {
            bindAppsDrawerIfChanged(appsRepository.apps.value, isAr)
        }
        if (activeTab == InfotainmentTab.NOTIFICATIONS) {
            bindNotificationsDrawerIfChanged(notifs, settings, isAr)
        }

        // 6. Compact Heads-up notification banner (hidden while keyboard is active)
        bindHeadsUp(
            if (keyboardController.state.value.isVisible) null else NotificationBridge.latestHeadsUp.value,
            settings,
            isAr,
        )

        // 7. Safety / Multi-display transient banner
        val now = System.currentTimeMillis()
        if (activeBannerText != null && now < bannerExpireAtMs && !keyboardController.state.value.isVisible) {
            safetyBannerCard.visibility = View.VISIBLE
            tvSafetyBanner.text = activeBannerText
            btnSafetyPhoneFallback.visibility = if (bannerFallbackPkg != null) View.VISIBLE else View.GONE
        } else if (media.lastSafetyPausedApp != null && !keyboardController.state.value.isVisible) {
            safetyBannerCard.visibility = View.VISIBLE
            tvSafetyBanner.text = if (isAr) {
                "سلامة القيادة: تم إيقاف ${media.lastSafetyPausedApp} تلقائياً لتجاوز السرعة ${settings.drivingSafetySpeedKmh} كم/س"
            } else {
                "Driving Safety: Paused ${media.lastSafetyPausedApp} above ${settings.drivingSafetySpeedKmh} km/h"
            }
            btnSafetyPhoneFallback.visibility = View.GONE
        } else {
            if (activeBannerText != null && now >= bannerExpireAtMs) {
                activeBannerText = null
                bannerFallbackPkg = null
            }
            safetyBannerCard.visibility = View.GONE
        }
    }

    private fun updateTrip(lat: Double?, lng: Double?) {
        if (lat == null || lng == null) return
        if (tripStartLat == null) {
            tripStartLat = lat
            tripStartLng = lng
        }
        val pLat = lastTripLat
        val pLng = lastTripLng
        if (pLat != null && pLng != null) {
            val out = FloatArray(1)
            android.location.Location.distanceBetween(pLat, pLng, lat, lng, out)
            if (out[0] in 2f..300f) tripMeters += out[0] // ignore GPS jitter and jumps
        }
        lastTripLat = lat
        lastTripLng = lng
    }

    private fun bindMediaCard(media: MediaPlaybackState, isAr: Boolean) {
        // Volume readout
        runCatching {
            val max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            tvVolume.setIfChanged("${(cur * 100) / max}%")
        }
        bindMediaSources(media)
        btnMediaPlayPause.setImageResource(if (media.isPlaying) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
        when {
            media.needsNotificationAccess -> {
                tvMediaApp.setIfChanged("")
                tvMediaTitle.setIfChanged(if (isAr) "فعّل قراءة الإشعارات" else "Turn on notification access")
                tvMediaArtist.setIfChanged(if (isAr) "عشان تتحكم في سبوتيفاي ويوتيوب من هنا" else "Needed to control Spotify and YouTube here")
                ivAlbumArt.setImageBitmap(null)
                pbMediaProgress.progress = 0
            }
            !media.hasActiveSession -> {
                tvMediaApp.setIfChanged("")
                tvMediaTitle.setIfChanged(if (isAr) "مفيش حاجة شغالة" else "Nothing playing")
                tvMediaArtist.setIfChanged(if (isAr) "شغّل سبوتيفاي أو يوتيوب أو أنغامي" else "Start Spotify, YouTube or Anghami")
                ivAlbumArt.setImageBitmap(null)
                pbMediaProgress.progress = 0
            }
            else -> {
                tvMediaApp.setIfChanged(media.appName)
                tvMediaTitle.setIfChanged(media.title.ifBlank { media.appName })
                tvMediaArtist.setIfChanged(media.artist.ifBlank { media.album })
                if (ivAlbumArt.tag !== media.albumArt) {
                    ivAlbumArt.tag = media.albumArt
                    ivAlbumArt.setImageBitmap(media.albumArt)
                }
                val pos = media.estimatedPositionMs()
                pbMediaProgress.progress =
                    if (media.durationMs > 0L) ((pos * 1000L) / media.durationMs).toInt().coerceIn(0, 1000) else 0
            }
        }
    }

    /** Source chips (Spotify · YT Music · …): one per active media session, tap to control it. */
    private fun bindMediaSources(media: MediaPlaybackState) {
        val key = media.sessions.joinToString("|") { it.appName } + "#" + media.activeIndex
        if (key == lastSourcesKey) return
        lastSourcesKey = key
        mediaSourcesRow.removeAllViews()
        media.sessions.take(3).forEachIndexed { index, s ->
            val active = index == media.activeIndex
            mediaSourcesRow.addView(TextView(context).apply {
                text = s.appName
                setTextColor(Color.parseColor(if (active) Pd.TEXT else Pd.TEXT_2))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 1
                background = roundedBg(if (active) "#1E3A2F" else Pd.CHIP, dpF(9f), strokeColor = if (active) Pd.GREEN else null)
                setPadding(dp(10f), 0, dp(10f), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT).apply {
                    marginEnd = dp(6f)
                }
                setOnClickListener { mediaController.switchSession(index) }
            })
        }
    }

    private fun bindAppsDrawerIfChanged(apps: List<LaunchableApp>, isAr: Boolean) {
        val filtered = if (appsSearchQuery.isBlank()) {
            apps
        } else {
            apps.filter {
                it.label.contains(appsSearchQuery, ignoreCase = true) ||
                    it.packageName.contains(appsSearchQuery, ignoreCase = true)
            }
        }
        val hash = filtered.size * 31 + appsSearchQuery.hashCode() + filtered.take(12).sumOf { it.packageName.hashCode() } + if (isAr) 1 else 0
        if (hash == lastRenderedAppsHash && appsGrid.childCount > 0) return
        lastRenderedAppsHash = hash

        appsCapabilityHint.text = if (isAr) "كل التطبيقات (${filtered.size})" else "All apps (${filtered.size})"

        appsGrid.removeAllViews()
        if (filtered.isEmpty()) {
            val emptyTv = TextView(context).apply {
                text = if (appsSearchQuery.isNotBlank()) {
                    if (isAr) "لا توجد تطبيقات مطابقة لـ «$appsSearchQuery»" else "No installed apps match \"$appsSearchQuery\""
                } else {
                    if (isAr) "جاري تحميل التطبيقات المثبتة…" else "Loading installed apps…"
                }
                setTextColor(Color.parseColor("#9CB2C9"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(12f), dp(16f), dp(12f), dp(16f))
            }
            appsGrid.addView(emptyTv)
            return
        }

        filtered.take(30).forEach { appItem ->
            val icon = appIcon(appItem.packageName, null)
                ?: appItem.icon?.let { android.graphics.drawable.BitmapDrawable(resources, it) }
            appsGrid.addView(
                carPlayTile(icon, appItem.label) { handleAppTap(appItem, isAr) },
                GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                },
            )
        }
    }

    private fun handleAppTap(appItem: LaunchableApp, isAr: Boolean) {
        when (val result = onLaunchApp(appItem.packageName, false)) {
            is AppLaunchResult.LaunchedOnCarDisplay -> {
                showTransientBanner(
                    if (isAr) "تم تشغيل ${result.label} على شاشة السيارة"
                    else "Launched ${result.label} on car display",
                )
            }
            is AppLaunchResult.BlockedByDrivingSafety -> {
                showTransientBanner(
                    if (isAr) "سلامة القيادة: تشغيل ${result.label} متوقف أثناء الحركة (> ${result.thresholdKmh} كم/س)"
                    else "Driving Safety: ${result.label} is blocked above ${result.thresholdKmh} km/h",
                )
            }
            is AppLaunchResult.VirtualDisplayRestricted -> {
                val hint = if (isAr) {
                    if (result.shizukuInstalled) {
                        "قيّد النظام فتح ${result.label} على الشاشة الافتراضية — فعّل جسر Shizuku/ADB أو افتحه على الهاتف"
                    } else {
                        "قيّد أندرويد فتح ${result.label} على الشاشة الثانوية (${result.reason}) — يمكنك استخدام Android Auto أو فتحه على الهاتف"
                    }
                } else {
                    if (result.shizukuInstalled) {
                        "Android blocked ${result.label} on virtual display — grant Shizuku/ADB multi-display or open on phone"
                    } else {
                        "Stock Android restricted ${result.label} on virtual display (${result.reason}) — use Android Auto or open on phone"
                    }
                }
                showTransientBanner(hint, fallbackPackageName = result.packageName, durationMs = 9_000L)
            }
            is AppLaunchResult.LaunchedOnPhoneFallback -> {
                showTransientBanner(
                    if (isAr) "تم فتح ${result.label} على شاشة الهاتف" else "Opened ${result.label} on phone",
                )
            }
            is AppLaunchResult.NotInstalled -> {
                showTransientBanner(if (isAr) "التطبيق غير مثبت" else "App not installed")
            }
        }
    }

    private fun bindNotificationsDrawerIfChanged(
        items: List<CarNotification>,
        settings: AppSettings,
        isAr: Boolean,
    ) {
        val hash = items.hashCode() + (if (isDictating) 7 else 0) + voicePartialText.hashCode() + if (isAr) 3 else 0
        if (hash == lastRenderedNotificationsHash && notificationsList.childCount > 0) return
        lastRenderedNotificationsHash = hash

        notificationsList.removeAllViews()

        if (!NotificationBridge.isNotificationAccessEnabled(context)) {
            notificationsList.addView(
                TextView(context).apply {
                    text = if (isAr) {
                        "صلاحية قراءة الإشعارات غير مفعّلة بعد.\nافتح معالج الإعداد في الهاتف ومنح DriveBridge صلاحية الإشعارات لعرض رسائل WhatsApp وTelegram والرد عليها."
                    } else {
                        "Notification access is not enabled yet.\nOpen the Setup Wizard on your phone and enable Notification Access for DriveBridge to see and reply to messages."
                    }
                    setTextColor(Color.parseColor("#F59E0B"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setPadding(dp(14f), dp(18f), dp(14f), dp(18f))
                    background = roundedBg("#182334", dpF(14f))
                },
            )
            return
        }

        if (isDictating || voicePartialText.isNotBlank()) {
            notificationsList.addView(
                TextView(context).apply {
                    text = if (isAr) "🎙 جاري الاستماع: $voicePartialText" else "🎙 Listening: $voicePartialText"
                    setTextColor(Color.parseColor("#14E0C5"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                    background = roundedBg("#102636", dpF(12f))
                },
            )
        }

        if (items.isEmpty()) {
            notificationsList.addView(
                TextView(context).apply {
                    text = if (isAr) "لا توجد رسائل جديدة حالياً." else "No active messages right now."
                    setTextColor(Color.parseColor("#9CB2C9"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setPadding(dp(14f), dp(24f), dp(14f), dp(24f))
                },
            )
            return
        }

        val quickReplies = if (isAr) settings.customQuickRepliesAr else settings.customQuickRepliesEn
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        items.forEach { notif ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = glassBg(this, 18f)
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(8f) }
            }

            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            if (notif.appIcon != null) {
                topRow.addView(
                    ImageView(context).apply {
                        setImageBitmap(notif.appIcon)
                        layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { marginEnd = dp(8f) }
                    },
                )
            }
            topRow.addView(
                TextView(context).apply {
                    text = "${notif.sender} · ${notif.appName}"
                    setTextColor(Color.parseColor("#14E0C5"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            topRow.addView(
                TextView(context).apply {
                    text = timeFmt.format(Date(notif.timestampMs))
                    setTextColor(Color.parseColor("#8CA3BD"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                },
            )
            card.addView(topRow)

            card.addView(
                TextView(context).apply {
                    text = notif.message
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setPadding(0, dp(6f), 0, dp(8f))
                },
            )

            // Action row: Voice Reply, Global Pop-Up Bilingual Keyboard Reply, Mark Read, Dismiss
            val actionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
            }
            if (notif.canDirectReply) {
                actionRow.addView(compactButton(if (isAr) "🎙 صوتي" else "🎙 Voice", accent = true) {
                    startVoiceReply(notif, isAr)
                })
                actionRow.addView(compactButton(if (isAr) "⌨ كتابة" else "⌨ Type") {
                    openGlobalKeyboardReply(notif, isAr)
                })
            }
            actionRow.addView(compactButton(if (isAr) "✓ مقروء" else "✓ Read") {
                NotificationBridge.markAsRead(context, notif.key)
            })
            actionRow.addView(compactButton(if (isAr) "✕ إخفاء" else "✕ Dismiss") {
                NotificationBridge.dismiss(notif.key)
            })
            card.addView(actionRow)

            if (notif.canDirectReply && quickReplies.isNotEmpty()) {
                val quickRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(6f), 0, 0)
                }
                quickReplies.take(3).forEach { qr ->
                    quickRow.addView(
                        compactButton(qr) {
                            val ok = NotificationBridge.sendDirectReply(context, notif.key, qr)
                            showTransientBanner(
                                if (ok) context.getString(R.string.car_reply_sent)
                                else context.getString(R.string.car_reply_failed),
                            )
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(42f), 1f).apply { setMargins(dp(3f), 0, dp(3f), 0) }
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        },
                    )
                }
                card.addView(quickRow)
            }

            notificationsList.addView(card)
        }
    }

    private fun bindHeadsUp(headsUp: CarNotification?, settings: AppSettings, isAr: Boolean) {
        if (headsUp == null || activeTab == InfotainmentTab.NOTIFICATIONS) {
            headsUpCard.visibility = View.GONE
            lastHeadsUpKey = null
            return
        }
        headsUpCard.visibility = View.VISIBLE
        if (lastHeadsUpKey == headsUp.key) return
        lastHeadsUpKey = headsUp.key

        tvHeadsUpSender.text = "${headsUp.sender} · ${headsUp.appName}"
        tvHeadsUpBody.text = headsUp.message
        headsUpQuickReplyRow.removeAllViews()

        if (headsUp.canDirectReply) {
            headsUpQuickReplyRow.addView(
                compactButton("🎙", accent = true) {
                    startVoiceReply(headsUp, isAr)
                },
            )
            val quick = (if (isAr) settings.customQuickRepliesAr else settings.customQuickRepliesEn).firstOrNull()
            if (!quick.isNullOrBlank()) {
                headsUpQuickReplyRow.addView(
                    compactButton(if (isAr) "رد سريع" else "Quick") {
                        val ok = NotificationBridge.sendDirectReply(context, headsUp.key, quick)
                        showTransientBanner(
                            if (ok) context.getString(R.string.car_reply_sent)
                            else context.getString(R.string.car_reply_failed),
                        )
                    },
                )
            }
        }
        headsUpQuickReplyRow.addView(
            compactButton("✕") {
                NotificationBridge.clearHeadsUp()
                headsUpCard.visibility = View.GONE
            },
        )
    }

    private fun startVoiceReply(notif: CarNotification, isAr: Boolean) {
        voiceTargetKey = notif.key
        voicePartialText = ""
        voiceDictation.startListening(
            arabicLocale = isAr,
            onListeningChanged = { listening ->
                isDictating = listening
                syncUi()
            },
            onPartialResult = { partial ->
                voicePartialText = partial
                syncUi()
            },
            onFinalResult = { text ->
                val targetKey = voiceTargetKey
                voiceTargetKey = null
                voicePartialText = ""
                if (targetKey != null) {
                    val ok = NotificationBridge.sendDirectReply(context, targetKey, text)
                    showTransientBanner(
                        if (ok) "${context.getString(R.string.car_reply_sent)}: $text"
                        else context.getString(R.string.car_reply_failed),
                    )
                }
            },
            onError = { err ->
                voiceTargetKey = null
                voicePartialText = ""
                showTransientBanner(err)
            },
        )
    }

    private fun openGlobalKeyboardReply(notif: CarNotification, isAr: Boolean) {
        val hint = if (isAr) "رد على ${notif.sender}…" else "Reply to ${notif.sender}…"
        keyboardController.openCallbackSession(
            initialText = "",
            hint = hint,
            inputMode = KeyboardInputMode.TEXT,
            actionKind = KeyboardActionKind.SEND,
            onSubmit = { reply ->
                val trimmed = reply.trim()
                if (trimmed.isNotEmpty()) {
                    val ok = NotificationBridge.sendDirectReply(context, notif.key, trimmed)
                    showTransientBanner(
                        if (ok) context.getString(R.string.car_reply_sent)
                        else context.getString(R.string.car_reply_failed),
                    )
                }
            },
        )
    }

    private fun compactButton(label: String, accent: Boolean = false, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            minHeight = dp(42f)
            minimumHeight = dp(42f)
            minWidth = 0
            minimumWidth = 0
            setTextColor(if (accent) Color.parseColor("#041A17") else Color.WHITE)
            background = roundedBg(if (accent) "#14E0C5" else "#1B2C45", dpF(10f))
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(4f), dp(2f), dp(4f), dp(2f)) }
            setOnClickListener { onClick() }
        }

    private companion object {
        const val GOOGLE_MAPS_PKG = "com.google.android.apps.maps"
        const val YOUTUBE_PKG = "com.google.android.youtube"
        const val CHROME_PKG = "com.android.chrome"
        val MUSIC_PKGS = listOf("com.spotify.music", "com.anghami", "com.google.android.apps.youtube.music")
        const val APP_GRID_COLUMNS = 5
        const val GLASS = "glass" // marker: draw a liquid-glass background instead of a flat colour
        const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    }

    private fun dp(value: Float): Int = uiScale.rawDp(value)
    private fun dpF(value: Float): Float = value * uiScale.dpScale

    private fun roundedBg(fillHex: String, radiusPx: Float, strokeColor: String? = null): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(Color.parseColor(fillHex))
            if (strokeColor != null) {
                setStroke(2, Color.parseColor(strokeColor))
            }
        }
}

/**
 * Hardware-fused Speedometer + G-Force / Driving Dynamics gauge view with tabular digits.
 */
private class LiveSpeedGaugeView(context: Context) : View(context) {
    private var speedVal = 0
    private var unitStr = "km/h"
    private var maxSpeed = 220
    private var telemetry = TelemetryState()
    private var odoKm = 0
    private var lampsOn = false
    private var arabic = true

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#101A2A") }
    private val ringBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1D2C42")
        style = Paint.Style.STROKE
        strokeWidth = 16f
        strokeCap = Paint.Cap.ROUND
    }
    private val ringAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14E0C5")
        style = Paint.Style.STROKE
        strokeWidth = 16f
        strokeCap = Paint.Cap.ROUND
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 68f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        fontFeatureSettings = "tnum"
        textAlign = Paint.Align.CENTER
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CB2C9")
        textSize = 18f
        textAlign = Paint.Align.CENTER
    }
    private val metricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        textSize = 16f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val barBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B2B40") }
    private val barAccelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#14E0C5") }
    private val barBrakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F97316") }

    fun updateState(
        speedValue: Int,
        unitLabel: String,
        maxScale: Int,
        telemetry: TelemetryState,
        odometerKm: Int,
        headlampsOn: Boolean,
        isArabic: Boolean,
    ) {
        this.speedVal = speedValue
        this.unitStr = unitLabel
        this.maxSpeed = maxScale
        this.telemetry = telemetry
        this.odoKm = odometerKm
        this.lampsOn = headlampsOn
        this.arabic = isArabic
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Clean dial like the web design: 270° track, red top zone, cyan progress, one big number.
        val radius = minOf(w * 0.42f, h * 0.44f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val stroke = (radius * 0.12f).coerceIn(8f, 18f)
        ringBgPaint.strokeWidth = stroke
        ringAccentPaint.strokeWidth = stroke
        barBrakePaint.style = Paint.Style.STROKE
        barBrakePaint.strokeWidth = stroke
        barBrakePaint.strokeCap = Paint.Cap.ROUND
        barBrakePaint.color = Color.parseColor("#7F1D1D")
        ringBgPaint.color = Color.parseColor("#1E293B")
        ringAccentPaint.color = Color.parseColor(Pd.CYAN_LIGHT)
        val arcRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.drawArc(arcRect, 135f, 270f, false, ringBgPaint)
        canvas.drawArc(arcRect, 135f + 270f * 0.75f, 270f * 0.25f, false, barBrakePaint)
        val sweep = (speedVal.coerceIn(0, maxSpeed) / maxSpeed.toFloat()) * 270f
        if (sweep > 0.5f) canvas.drawArc(arcRect, 135f, sweep, false, ringAccentPaint)

        speedPaint.textSize = (radius * 0.72f).coerceIn(40f, 96f)
        canvas.drawText("$speedVal", cx, cy + speedPaint.textSize * 0.28f, speedPaint)
        subPaint.textSize = (radius * 0.2f).coerceIn(14f, 24f)
        subPaint.color = Color.parseColor(Pd.TEXT_2)
        val unit = if (arabic && !unitStr.contains("mph", ignoreCase = true)) "كم/س" else unitStr
        canvas.drawText(unit, cx, cy + radius * 0.58f, subPaint)
    }
}

/**
 * Live OSM Slippy-Map tile canvas with heading-up rotation, auto-follow on real GNSS coordinates,
 * and offline asset tile fallback.
 */
private class LiveOsmMapView(
    context: Context,
    private val tileCache: MapTileCache,
) : View(context), CockpitMap {

    private var telemetry = TelemetryState()
    private var isArabic = true
    private var zoomLevel = 15

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0D1826") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#18293E")
        strokeWidth = 1.5f
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14E0C5")
        style = Paint.Style.FILL
    }
    private val markerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#031917")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC091321") }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18f
        textAlign = Paint.Align.CENTER
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D9E8F8")
        textSize = 15f
    }

    // Search pin / nearby places; when a pin is shown the map centers on it instead of the car.
    private var pinLat: Double? = null
    private var pinLng: Double? = null
    private var pinLabel: String = ""
    private var followCar = true
    private var pois: List<Poi> = emptyList()
    private var lastDrawKey = 0L
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(Pd.RED) }
    private val poiPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val poiStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 20f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }

    override fun updateLocation(state: TelemetryState, arabic: Boolean) {
        isArabic = arabic
        // Redraw only when something visible changed (position, heading, fix) — saves encoder work.
        val key = (state.latitude?.times(1e5)?.toLong() ?: 0L) * 31 +
            (state.longitude?.times(1e5)?.toLong() ?: 0L) * 17 + (state.bearingDeg / 2f).toLong() +
            (if (state.hasGpsFix) 1 else 0) + (if (state.locationPermissionGranted) 2 else 0)
        telemetry = state
        if (key != lastDrawKey) {
            lastDrawKey = key
            invalidate()
        }
    }

    override fun adjustZoom(delta: Int) {
        zoomLevel = (zoomLevel + delta).coerceIn(11, 18)
        invalidate()
    }

    override fun recenter() {
        followCar = true
        pinLat = null
        pinLng = null
        pois = emptyList()
        invalidate()
    }

    override fun showPin(lat: Double, lng: Double, label: String) {
        pinLat = lat
        pinLng = lng
        pinLabel = label
        followCar = false
        zoomLevel = 15
        invalidate()
    }

    override fun setPois(list: List<Poi>) {
        pois = list
        invalidate()
    }

    /** Screen position of a lat/lng relative to the map center, before heading rotation. */
    private fun project(lat: Double, lng: Double, cTileX: Double, cTileY: Double, cx: Float, cy: Float): Pair<Float, Float> {
        val (tx, ty) = MapTileCache.latLngToTileXY(lat, lng, zoomLevel)
        return (cx + ((tx - cTileX) * TILE_SIZE_PX).toFloat()) to (cy + ((ty - cTileY) * TILE_SIZE_PX).toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRoundRect(RectF(0f, 0f, w, h), 18f, 18f, bgPaint)

        val carLat = telemetry.latitude
        val carLng = telemetry.longitude
        val lat = if (!followCar && pinLat != null) pinLat!! else carLat
        val lng = if (!followCar && pinLng != null) pinLng!! else carLng
        if (lat == null || lng == null) {
            drawEmptyGpsState(canvas, w, h)
            return
        }
        // Heading-up only while following the car; north-up when looking at a searched place.
        val rotation = if (followCar) -telemetry.bearingDeg else 0f

        val (tileXf, tileYf) = MapTileCache.latLngToTileXY(lat, lng, zoomLevel)
        val centerTileX = floor(tileXf).toInt()
        val centerTileY = floor(tileYf).toInt()
        val fracX = ((tileXf - centerTileX) * TILE_SIZE_PX).toFloat()
        val fracY = ((tileYf - centerTileY) * TILE_SIZE_PX).toFloat()

        val cx = w * 0.5f
        val cy = h * 0.55f

        canvas.save()
        val clipPath = Path().apply {
            addRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 16f, 16f, Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        canvas.rotate(rotation, cx, cy)

        for (dx in -2..2) {
            for (dy in -2..2) {
                val tx = centerTileX + dx
                val ty = centerTileY + dy
                val left = cx + dx * TILE_SIZE_PX - fracX
                val top = cy + dy * TILE_SIZE_PX - fracY
                val dst = Rect(left.toInt(), top.toInt(), (left + TILE_SIZE_PX).toInt(), (top + TILE_SIZE_PX).toInt())
                val bmp = tileCache.getTile(zoomLevel, tx, ty, telemetry.isOnline) {
                    postInvalidate()
                }
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, dst, null)
                } else {
                    canvas.drawRect(dst, gridPaint)
                }
            }
        }
        // Markers (drawn in the same rotated frame as the tiles, labels kept upright)
        val pts = ArrayList<Triple<Float, Float, Poi?>>()
        pois.forEach { p ->
            val (px, py) = project(p.lat, p.lng, tileXf, tileYf, cx, cy)
            pts += Triple(px, py, p)
        }
        canvas.restore()
        val rad = Math.toRadians(rotation.toDouble())
        fun rotated(px: Float, py: Float): Pair<Float, Float> {
            val dx = px - cx
            val dy = py - cy
            return (cx + (dx * kotlin.math.cos(rad) - dy * kotlin.math.sin(rad)).toFloat()) to
                (cy + (dx * kotlin.math.sin(rad) + dy * kotlin.math.cos(rad)).toFloat())
        }
        pts.forEach { (px, py, p) ->
            val (sx, sy) = rotated(px, py)
            if (sx < 0 || sy < 0 || sx > w || sy > h || p == null) return@forEach
            poiPaint.color = Color.parseColor(p.kind.color)
            canvas.drawCircle(sx, sy, 11f, poiPaint)
            canvas.drawCircle(sx, sy, 11f, poiStroke)
            canvas.drawText(p.name.take(22), sx, sy - 18f, labelPaint)
        }
        val pLat = pinLat
        val pLng = pinLng
        if (pLat != null && pLng != null) {
            val (px, py) = project(pLat, pLng, tileXf, tileYf, cx, cy)
            val (sx, sy) = rotated(px, py)
            canvas.drawCircle(sx, sy - 14f, 13f, pinPaint)
            canvas.drawCircle(sx, sy - 14f, 13f, poiStroke)
            canvas.drawText(pinLabel.take(26), sx, sy - 36f, labelPaint)
        }

        // Car marker (only where the car actually is)
        if (carLat != null && carLng != null) {
            val (px, py) = if (followCar) cx to cy else rotated(project(carLat, carLng, tileXf, tileYf, cx, cy).first, project(carLat, carLng, tileXf, tileYf, cx, cy).second)
            if (px in 0f..w && py in 0f..h) {
                val chevron = Path().apply {
                    moveTo(px, py - 18f)
                    lineTo(px + 13f, py + 13f)
                    lineTo(px, py + 6f)
                    lineTo(px - 13f, py + 13f)
                    close()
                }
                canvas.drawCircle(px, py, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3306B6D4") })
                canvas.drawPath(chevron, markerPaint)
                canvas.drawPath(chevron, markerStrokePaint)
            }
        }
    }

    private fun drawEmptyGpsState(canvas: Canvas, w: Float, h: Float) {
        var gx = 36f
        while (gx < w) {
            canvas.drawLine(gx, 10f, gx, h - 10f, gridPaint)
            gx += 36f
        }
        var gy = 36f
        while (gy < h) {
            canvas.drawLine(10f, gy, w - 10f, gy, gridPaint)
            gy += 36f
        }
        val msg = when {
            !telemetry.locationPermissionGranted ->
                if (isArabic) "امنح صلاحية الموقع لعرض الخريطة الحية" else "Grant Location permission for live map"
            else ->
                if (isArabic) "جاري البحث عن إشارة GPS…" else "Acquiring live GPS fix…"
        }
        canvas.drawText(msg, w * 0.5f, h * 0.56f, textPaint)
    }

    companion object {
        private const val TILE_SIZE_PX = 256
    }
}
