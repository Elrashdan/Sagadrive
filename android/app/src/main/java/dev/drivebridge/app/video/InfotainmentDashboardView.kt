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
import dev.drivebridge.app.nav.VoiceCommand
import dev.drivebridge.app.apps.AppLaunchResult
import dev.drivebridge.app.apps.InstalledAppsRepository
import dev.drivebridge.app.apps.LaunchableApp
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.connection.carState
import dev.drivebridge.app.connection.words
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.media.MediaPlaybackState
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.notifications.CarNotification
import dev.drivebridge.app.notifications.NotificationBridge
import dev.drivebridge.app.dashboard.withPlace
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

/** Long enough to hear the reply read back and reach Cancel. */
internal fun replyWaitMs(text: String): Long = (4_000L + text.length * 80L).coerceAtMost(12_000L)

enum class InfotainmentTab {
    COCKPIT,
    BROWSER,
    APPS,
    NOTIFICATIONS,
    MEDIA,
    PHONE,
    SETTINGS,
    /** The weather "app" the weather widget opens (owner 2026-12-07). */
    WEATHER,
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
    private val initialTab: InfotainmentTab = InfotainmentTab.COCKPIT,
    /** Set when the view is not on the car display itself (phone preview). */
    private val carSize: Pair<Int, Int>? = null,
    val keyboardController: DashboardKeyboardController = DashboardKeyboardController(
        defaultLanguage = if (settingsProvider().language == AppLanguage.EN) KeyboardLanguage.EN else KeyboardLanguage.AR,
    ),
) : FrameLayout(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tileCache = MapTileCache(context)
    private val voiceDictation = VoiceDictationHelper(context).also { keyboardController.voiceHelper = it }

    private var uiScale: CarScreenGeometry.DashboardUiScale = computeInitialScale()
    private var lastRailOnRight: Boolean = false
    private var activeTab: InfotainmentTab = InfotainmentTab.COCKPIT
    private var lastRenderedNotificationsHash: Int = 0
    private var lastRenderedAppsHash: Int = 0
    private var appsSearchQuery: String = ""
    private var voiceTargetKey: String? = null
    private var voicePartialText: String = ""
    private var isDictating: Boolean = false
    private var activeBannerText: String? = null
    private var bannerAction: BannerAction? = null
    private var pendingReply: Runnable? = null
    private var bannerExpireAtMs: Long = 0L
    private var carStateBanner: String? = null
    private var badSince = 0L
    private val recheckCarState = Runnable { syncUi() }
    private val CAR_STATE_GRACE_MS = 8_000L

    // Root shell (Vertical: top bar, center pane, bottom dock) — the AI Studio "Proton : Direct Drive" layout
    private lateinit var rootRow: LinearLayout
    private lateinit var contentPaneRoot: FrameLayout
    private lateinit var dockRow: LinearLayout

    // Top bar widgets
    private lateinit var tvClock: TextView
    private lateinit var tvWeather: TextView
    private lateinit var tvBellBadge: TextView
    private lateinit var messagesPill: View
    private lateinit var tvAmPm: TextView
    private lateinit var btGlyph: LinkGlyphView
    private lateinit var signalGlyph: LinkGlyphView

    // Status card widgets
    private lateinit var speedLimitBadge: SpeedLimitBadgeView
    private lateinit var tvBrandSub: TextView
    private lateinit var tvDriveStatus: TextView
    private lateinit var tvTileTemp: TextView
    private lateinit var tvTileTrip: TextView


    // Map overlays & nearby places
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
    private var night = false
    private var nightAllowed = true
    private var nightAt = 0L
    private val nightShade = View(context).apply {
        setBackgroundColor(Color.argb(60, 0, 0, 0))
        visibility = GONE
    }

    // Tab content containers
    private lateinit var cockpitContainer: LinearLayout
    private lateinit var appsContainer: LinearLayout
    private lateinit var appsGrid: GridLayout
    private lateinit var appsCapabilityHint: TextView
    private lateinit var etAppsSearch: EditText
    private lateinit var notificationsContainer: GlassNotificationsPanel
    private lateinit var mediaPanel: CarMediaPanel
    private lateinit var settingsPanel: CarSettingsPanel
    private lateinit var phonePanel: PhonePanel
    private lateinit var weatherPanel: CarWeatherPanel
    private lateinit var searchPill: View
    private lateinit var chipsBar: View
    /** The driver's favourite places (set on the phone): a row under the place types while searching. */
    private lateinit var favBar: android.widget.HorizontalScrollView
    private lateinit var favRow: LinearLayout
    private var favShown: List<dev.drivebridge.app.dashboard.FavoritePlace>? = null
    private lateinit var speedPill: View
    private lateinit var mapControls: LinearLayout
    private lateinit var widgetsColumn: View
    private lateinit var driveCard: View
    /** The speed widget at the top of [driveCard]: a camera alert covers only this (owner 2026-12-07). */
    private lateinit var speedWidget: View
    private var naylHeader: NaylSpeedHeader? = null
    private val drivePlace = android.graphics.Rect() // the drive card's last place on the home screen
    private var reply: ReplyState? = null
    private var controlsShownUntil = 0L
    private val hideMapControls = Runnable { applyMapControls() }
    private var lastMapAlertId: String? = null
    private var camsAtMs = 0L
    private var camsAt: Pair<Double, Double>? = null
    // The alert bar on other screens (declared above init: the layout is built there).
    private var barCard: View? = null
    private var barInset = 0
    private var barAnim: android.animation.ValueAnimator? = null
    private lateinit var btnFullscreen: ImageView
    private lateinit var navBanner: NavBannerView
    /** The next turn in the side column; the map's own banner is shown only while the widgets are hidden. */
    private lateinit var sideTurn: NavBannerView
    private lateinit var infoStats: View
    private lateinit var turnCard: View
    private lateinit var weatherCard: LinearLayout
    private lateinit var weatherGlyph: WeatherGlyphView
    private lateinit var tvWxCondition: TextView
    private lateinit var batteryBar: BatteryRingView
    private var weatherDay: Boolean? = null
    private lateinit var navBar: NavBarView
    private lateinit var routeChoices: RouteChoicesView
    private lateinit var placesList: PlacesListView
    private var mapFullscreen = false
    private var driveStatusOver: Boolean? = null
    private var waitingFor: Boolean? = null // Home (true) or Work pressed before GPS was ready
    private var waitingPlace: Poi? = null // a search result picked before GPS was ready
    private var searchSeq = 0 // only the newest search may show its results
    private var drawnRoute: dev.drivebridge.app.nav.NavRoute? = null
    private var drawnPhase = dev.drivebridge.app.nav.NavPhase.IDLE
    private lateinit var radarCard: RadarCardView

    // Chrome-style browser (built on first use)
    private var browser: ChromeBrowserPanel? = null

    // Cockpit widgets
    private lateinit var speedGaugeView: LiveSpeedGaugeView
    private lateinit var liveMapView: CockpitMap
    private lateinit var etMapSearch: EditText

    // Heads-up, safety banner & global bilingual pop-up keyboard
    private lateinit var mediaCard: NowPlayingCard
    /** Nayl home: the media bubble in the car panel (phase 8); null on the other home. */
    private var naylMedia: MediaBubbleView? = null
    private lateinit var messageCard: MessageHeadsUpView
    private lateinit var callCard: CallCardView
    private lateinit var overspeedFrame: OverspeedFrameView
    private var issuesAt = 0L
    private lateinit var safetyBannerCard: LinearLayout
    private lateinit var tvSafetyBanner: TextView
    private lateinit var btnBannerAction: Button
    private lateinit var keyboardPopupView: DashboardKeyboardPopupView

    // Bottom dock items that represent an in-dashboard tab (others launch apps)
    private val dockTabItems = HashMap<InfotainmentTab, android.view.ViewGroup>()

    // Shared car UI kit (glass, type, accent) + map speed overlay + radio state in the media card
    private val kit = CarKit(context, { uiScale }, glassSource, { this })
    private lateinit var mapSpeedTv: TextView
    private lateinit var mapLimitBadge: SpeedLimitBadgeView
    private val pulseStart = System.currentTimeMillis()

    private val refreshTick = object : Runnable {
        override fun run() {
            if (isShown) syncUi() // hidden behind Android Auto: no work at all
            mainHandler.postDelayed(this, 200L)
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        // The wallpaper is this view's own background (edge to edge); the bezel padding only insets the cards.
        buildLayout()
    }

    /** Loads the chosen wallpaper at the dashboard's exact size and refreshes every glass surface. */
    private fun loadWallpaper(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        // Nayl style: a plain dark screen, no picture behind the cards.
        val day = if (nayl()) android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(Color.parseColor("#08090B")) }
            else runCatching { DashboardWallpaper.load(context, w, h) }.getOrNull() ?: return
        val wall = if (!night) day else day.copy(android.graphics.Bitmap.Config.ARGB_8888, true).also { Canvas(it).drawColor(Color.argb(115, 0, 0, 0)) }
        glassSource.prepare(wall)
        background = android.graphics.drawable.BitmapDrawable(resources, wall)
        invalidateGlass(this)
    }

    /** After sunset: a darker wallpaper and a light shade over the whole screen. Android Auto has its own night mode. */
    internal fun applyNight(on: Boolean) {
        nightAt = System.currentTimeMillis()
        if (night == on) return
        night = on
        // 1.28.0 (owner: at night everything was dim and unclear): only the wallpaper darkens; the cards and text stay
        // at full brightness. The whole-screen shade stays off.
        nightShade.visibility = GONE
        loadWallpaper(width, height)
    }

    private fun checkNight() {
        val allowed = dev.drivebridge.app.dashboard.DashboardPrefs.current.nightDim
        if (System.currentTimeMillis() - nightAt < 60_000L && allowed == nightAllowed) return
        nightAllowed = allowed
        val t = telemetryRepository.state.value
        val dark = dev.drivebridge.app.aa.NightModeCalculator.isNightNow(t.latitude, t.longitude)
        applyNight(allowed && dark)
        liveMapView.setNight(dark) // the map follows the sun even when the wallpaper dimming is off
        if (liveMapView is LibreCockpitMap) {
            val p = dev.drivebridge.app.dashboard.DashboardPrefs.current
            val saved = listOfNotNull(
                p.homeLat?.let { la -> p.homeLng?.let { la to it } },
                p.workLat?.let { la -> p.workLng?.let { la to it } },
            )
            MapOffline.ensure(context, saved, t.isOnline)
        }
    }

    private fun invalidateGlass(v: View) {
        v.invalidate()
        if (v is ViewGroup) for (i in 0 until v.childCount) invalidateGlass(v.getChildAt(i))
    }

    /** Liquid-glass background for [host]; [strong] adds more tint for small controls over the map. */
    private fun glassBg(host: View, radiusDp: Float, strong: Boolean = false): android.graphics.drawable.Drawable =
        kit.glassBg(host, radiusDp, strong)

    /** Dock side: the dashboard setting wins, "Auto" falls back to the app setting. */
    private fun railOnRight(): Boolean = when (dev.drivebridge.app.dashboard.DashboardPrefs.current.dockSide) {
        dev.drivebridge.app.dashboard.DockSide.LEFT -> false
        dev.drivebridge.app.dashboard.DockSide.RIGHT -> true
        dev.drivebridge.app.dashboard.DockSide.AUTO -> settingsProvider().isRailOnRight()
    }

    private fun computeInitialScale(): CarScreenGeometry.DashboardUiScale {
        val dm = context.resources.displayMetrics
        val s = settingsProvider()
        val w = carSize?.first ?: dm.widthPixels.takeIf { it > 0 } ?: s.effectiveWidth
        val h = carSize?.second ?: dm.heightPixels.takeIf { it > 0 } ?: s.effectiveHeight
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
            applyBezelAndRailGeometry(railOnRight())
            if (w != glassSource.width || h != glassSource.height) loadWallpaper(w, h)
        }
    }

    private var glassMapCard: ViewGroup? = null

    /** Every 1.5 s: a 1/8-size grab of the map, blurred, then the cards on it redraw. */
    private val mapGlassTick = object : Runnable {
        override fun run() {
            val card = glassMapCard
            val map = liveMapView as? LibreCockpitMap
            val src = kit.mapGlass
            if (card != null && map != null && src != null && card.isShown && card.width > 0) {
                map.snapshot(card.width / 8, card.height / 8)?.let { bmp ->
                    src.prepareSmall(bmp, card.width, card.height)
                    fun redraw(v: View) { v.invalidate(); (v as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) redraw(g.getChildAt(i)) } }
                    for (i in 0 until card.childCount) card.getChildAt(i).takeIf { it !== map }?.let(::redraw)
                }
            }
            mainHandler.postDelayed(this, 1_500L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.post(refreshTick)
        mainHandler.post(mapGlassTick)
        // Wallpaper changed on the phone → repaint the car dashboard right away.
        stopWallpaperListener = DashboardWallpaper.listen(context) { mainHandler.post { loadWallpaper(width, height) } }
    }

    override fun onDetachedFromWindow() {
        stopWallpaperListener?.invoke()
        stopWallpaperListener = null
        mainHandler.removeCallbacks(refreshTick)
        mainHandler.removeCallbacks(mapGlassTick)
        cancelReply()
        closeBanner()
        keyboardController.hide()
        browser?.pauseAll()
        super.onDetachedFromWindow()
    }

    private var pressedView: View? = null

    /** Every control dips the instant a finger lands, so the driver knows the touch arrived. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                pressedView = clickableAt(this, ev.x, ev.y)?.also { it.animate().alpha(0.55f).setDuration(40).start() }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                pressedView?.animate()?.alpha(1f)?.setDuration(160)?.start()
                pressedView = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun clickableAt(group: ViewGroup, x: Float, y: Float): View? {
        for (i in group.childCount - 1 downTo 0) {
            val c = group.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            val cx = x + group.scrollX - c.left - c.translationX
            val cy = y + group.scrollY - c.top - c.translationY
            if (cx < 0 || cy < 0 || cx >= c.width || cy >= c.height) continue
            val inner = (c as? ViewGroup)?.let { clickableAt(it, cx, cy) }
            if (inner != null) return inner
            if (c is android.webkit.WebView || c is EditText || c is ScrollView || c === callCard) return null
            if (c.hasOnClickListeners()) return c
        }
        return null
    }

    fun showTransientBanner(message: String, fallbackPackageName: String? = null, durationMs: Long = 6_500L) = showBanner(
        message, durationMs, fallbackPackageName?.let { pkg -> BannerAction(context.getString(R.string.car_open_on_phone)) { onLaunchApp(pkg, true) } },
    )

    private class BannerAction(val label: String, val run: () -> Unit)

    private var shownCarState: dev.drivebridge.app.connection.CarState? = null

    /**
     * Items 29-30: Android Auto not running or dropped → say so on the car screen with one button that opens Android
     * Auto on the phone and restarts our session (the phone's head unit server can only be started inside Android Auto).
     */
    private fun showCarState(isAr: Boolean) {
        val app = context.applicationContext as? dev.drivebridge.app.DriveBridgeApp ?: return
        val snap = app.connectionState.snapshot.value
        val st = snap.carState()
        val bad = st == dev.drivebridge.app.connection.CarState.NOT_RUNNING || st == dev.drivebridge.app.connection.CarState.DROPPED
        // Owner 2026-12-10: "the dashboard always says Android Auto is not connected although it is". The banner
        // stayed its full minute after the session came back, and showed in the few seconds before every session
        // starts. Now it goes the moment Android Auto answers, and shows only after 8 s of real trouble.
        if (!bad) {
            badSince = 0L
            shownCarState = st
            if (carStateBanner != null && activeBannerText == carStateBanner) { activeBannerText = null; bannerAction = null; bannerExpireAtMs = 0L }
            carStateBanner = null
            return
        }
        val now = System.currentTimeMillis()
        if (badSince == 0L) badSince = now
        if (now - badSince < CAR_STATE_GRACE_MS) {
            mainHandler.removeCallbacks(recheckCarState)
            mainHandler.postDelayed(recheckCarState, CAR_STATE_GRACE_MS - (now - badSince) + 50)
            return
        }
        if (st == shownCarState) return
        shownCarState = st
        val why = when (snap.aaDropped) {
            "link" -> if (isAr) " (انقطع اتصال الشاشة)" else " (the screen link dropped)"
            "session" -> if (isAr) " (توقفت الجلسة عن الرد)" else " (the session stopped answering)"
            "Android Auto app" -> if (isAr) " (أنهاه تطبيق Android Auto)" else " (the Android Auto app ended it)"
            else -> ""
        }
        carStateBanner = st.words(isAr) + why
        showBanner(st.words(isAr) + why, 60_000L, BannerAction(if (isAr) "افتح Android Auto" else "Open Android Auto") {
            val opened = dev.drivebridge.app.aa.AndroidAutoLauncher.open(context.applicationContext)
            app.logger.i("Link", "car screen: open Android Auto on the phone = $opened, restarting the session")
            runCatching {
                context.startService(android.content.Intent(context, dev.drivebridge.app.service.UsbLinkForegroundService::class.java)
                    .setAction(dev.drivebridge.app.service.UsbLinkForegroundService.ACTION_RETRY_AA))
            }
            if (!opened) showTransientBanner(if (isAr) "افتح Android Auto على الهاتف ← ⋮ ← Start head unit server" else "On the phone: Android Auto → ⋮ → Start head unit server")
        })
    }

    private fun showBanner(message: String, durationMs: Long, action: BannerAction?) {
        activeBannerText = message
        bannerAction = action
        bannerExpireAtMs = System.currentTimeMillis() + durationMs
        mainHandler.post { syncUi() }
    }

    fun navigateBack(): Boolean {
        if (keyboardController.state.value.isVisible) {
            keyboardController.hide()
            return true
        }
        val b = browser
        if (b?.exitVideo() == true) return true
        if (activeTab == InfotainmentTab.BROWSER && b != null && b.canGoBack()) {
            b.goBack()
            return true
        }
        if (activeTab != InfotainmentTab.COCKPIT) {
            selectTab(InfotainmentTab.COCKPIT)
            return true
        }
        if (placesList.visibility == View.VISIBLE) {
            placesList.hide()
            return true
        }
        if (mapFullscreen) {
            setMapFullscreen(false)
            return true
        }
        return false
    }

    private fun buildLayout() {
        val inset = uiScale.bezelInsetPx + dp(10f) // breathing room from the screen edge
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
            clipToPadding = false // the alert bar sits in the room the screens make at the bottom
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        buildCockpitPanel()
        buildAppsPanel()
        buildNotificationsPanel()
        mediaPanel = CarMediaPanel(kit, isAr, keyboardController, { raise -> changeVolume(raise) }, { volumePercent() }, mediaController, { appIcon(it, null) }, ::openPhoneApp) { showTransientBanner(it) }
        settingsPanel = CarSettingsPanel(kit, isAr, { showTransientBanner(it) }) { mode ->
            keyboardController.hide()
            onSwitchDisplayMode(mode)
        }
        contentPaneRoot.addView(cockpitContainer)
        contentPaneRoot.addView(appsContainer)
        contentPaneRoot.addView(notificationsContainer)
        contentPaneRoot.addView(mediaPanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        contentPaneRoot.addView(settingsPanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        phonePanel = PhonePanel(kit, isAr, keyboardController) { showTransientBanner(it) }
        contentPaneRoot.addView(phonePanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        weatherPanel = CarWeatherPanel(kit, isAr) { selectTab(InfotainmentTab.COCKPIT) }
        contentPaneRoot.addView(weatherPanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        messageCard = MessageHeadsUpView(
            kit, isAr,
            onVoiceReply = { startVoiceReply(it, settingsProvider().language == AppLanguage.AR) },
            onTypeReply = { openGlobalKeyboardReply(it, settingsProvider().language == AppLanguage.AR) },
            onOpen = { selectTab(InfotainmentTab.NOTIFICATIONS) },
            onCancelReply = { cancelReply() },
        )
        contentPaneRoot.addView(messageCard, LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT)) // placed by placeAlertCard
        buildSafetyBannerOverlay()
        radarCard = RadarCardView(kit, isAr).apply {
            // Owner 2026-12-07: some map cameras do not exist. Long press = "no camera here", with Undo.
            contentDescription = if (isAr) "رادار، اضغط مطولًا إن لم يكن هنا رادار" else "Camera, long-press if there is no camera here"
            setOnClickListener { showTransientBanner(if (kitArabic()) "اضغط مطولًا إن لم يكن هنا رادار" else "Long-press if there is no camera here", durationMs = 3_500L) }
            setOnLongClickListener { hideShownCamera(); true }
        }
        contentPaneRoot.addView(radarCard, LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT)) // placed by placeAlertCard
        keyboardPopupView = DashboardKeyboardPopupView(
            context = context,
            controller = keyboardController,
            voiceDictation = voiceDictation,
            uiScale = uiScale,
        ).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        contentPaneRoot.addView(keyboardPopupView)
        callCard = CallCardView(kit, isAr) { showTransientBanner(it) }
        contentPaneRoot.addView(callCard, LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT)) // placed by placeAlertCard

        dockRow = buildSideBar(isAr)
        attachSideBar(railOnRight())

        addView(rootRow)
        // Edge to edge, over everything, under the fingers (it never takes touches).
        clipToPadding = false
        clipChildren = false
        val shadeEdge = dp(40f) // past the bezel padding, to the screen's edge
        addView(nightShade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(-shadeEdge, -shadeEdge, -shadeEdge, -shadeEdge) })
        overspeedFrame = OverspeedFrameView(context)
        val edge = uiScale.bezelInsetPx + dp(10f)
        addView(overspeedFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(-edge, -edge, -edge, -edge) })
        selectTab(initialTab)
    }

    private fun nayl() = dev.drivebridge.app.dashboard.DashboardPrefs.current.dashStyle == 1

    private fun attachSideBar(onRight: Boolean) {
        rootRow.removeAllViews()
        if (nayl()) {
            // Screens on top, the dock as a bar along the bottom.
            rootRow.orientation = LinearLayout.VERTICAL
            rootRow.addView(contentPaneRoot, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            rootRow.addView(dockRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(NAYL_BAR_DP)).apply { topMargin = uiScale.spacingPx })
            lastRailOnRight = onRight
            return
        }
        val barLp = LinearLayout.LayoutParams(dp(DOCK_DP), LinearLayout.LayoutParams.MATCH_PARENT)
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
        val inset = uiScale.bezelInsetPx + dp(10f) // breathing room from the screen edge
        if (paddingLeft != inset) setPadding(inset, inset, inset, inset)
        if (::dockRow.isInitialized && railOnRight != lastRailOnRight) attachSideBar(railOnRight)
    }

    // ------------------------------------------------------------------ CarPlay side bar

    /**
     * Dock on the driver side, sized for 1024x592: a clock header (weather, or what needs attention and new
     * messages) and five equal slots (Home, Media, Phone, Android Auto, More: all apps and Settings). The slots
     * share whatever height is left, so nothing is ever clipped.
     */
    private fun buildSideBar(isAr: Boolean): LinearLayout {
        // Nayl style (owner 2026-12-07, beta): the same dock lies along the bottom of the screen.
        val isNayl = nayl()
        val bar = LinearLayout(context).apply {
            orientation = if (isNayl) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (isNayl) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
            background = if (isNayl) roundedBg("#F20B0C0E", dpF(22f)) else kit.glassBg(this, 28f, soft = true)
            if (isNayl) setPadding(dp(18f), dp(4f), dp(18f), dp(4f)) else setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
        }
        // 1. Header: clock, weather and an alerts count; tapping it opens Settings.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            contentDescription = if (isAr) "الساعة، المس لفتح الإعدادات" else "Clock, tap for settings"
            setOnClickListener {
                selectTab(if (activeTab == InfotainmentTab.SETTINGS) InfotainmentTab.COCKPIT else InfotainmentTab.SETTINGS)
            }
        }
        tvClock = TextView(context).apply {
                typeface = CarType.regular(context)
            setTextColor(Color.WHITE)
            // Nayl bottom bar: 34 sp bold (owner 2026-12-09, item 35). The side dock is 84 dp wide: "12:37" at 34 sp would be cut, so 20.
            if (nayl()) setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f) else setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            typeface = CarType.bold(context)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            gravity = Gravity.CENTER
            maxLines = 1
        }
        // Clock with AM/PM beside it (12-hour clock), like the owner's drawing.
        val clockRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        clockRow.addView(tvClock)
        tvAmPm = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            typeface = CarType.bold(context)
            includeFontPadding = false
            maxLines = 1
            setPadding(dp(2f), 0, 0, dp(2f))
        }
        clockRow.addView(tvAmPm)
        header.addView(clockRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        // The time itself sits in the middle of the dock (owner): the row moves by half the AM/PM, as far as the room allows.
        // Not in Nayl: there the chip sits beside the clock and the shift pushed the clock into it (owner 2026-12-10).
        if (!isNayl) clockRow.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val slack = ((header.width - v.width) / 2f).coerceAtLeast(0f)
            val shift = minOf(tvAmPm.width / 2f, slack)
            if (v.translationX != shift) v.translationX = shift
        }
        tvWeather = TextView(context).apply {
                typeface = CarType.regular(context)
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        // New messages sit by the clock; the Messages screen is one tap away (also in More).
        tvBellBadge = TextView(context).apply {
            typeface = CarType.bold(context)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        // Status bubble under the clock (owner's drawing): messages bell with a red dot, Bluetooth, phone signal.
        // A tap opens the messages, like the red pill it replaces.
        val bubble = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            // Nayl: a dark chip with light signs instead of the white iPhone-style bubble.
            // Nayl (owner round 4: the chip was too small beside the 32 dp dock glyphs): 40 dp tall, 22-24 dp signs.
            background = if (isNayl) roundedBg("#1D1F23", dpF(20f)) else roundedBg("#F2F4F7", dpF(13f))
            if (isNayl) setPadding(dp(12f), 0, dp(12f), 0) else setPadding(dp(6f), 0, dp(6f), 0)
            contentDescription = if (isAr) "الرسائل والاتصال" else "Messages and connection"
            setOnClickListener { selectTab(if (activeTab == InfotainmentTab.NOTIFICATIONS) InfotainmentTab.COCKPIT else InfotainmentTab.NOTIFICATIONS) }
        }
        val bell = FrameLayout(context)
        bell.addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_bell); setColorFilter(Color.parseColor(if (isNayl) "#E8EAED" else "#1C1C1E")) }, FrameLayout.LayoutParams(dp(if (isNayl) 22f else 16f), dp(if (isNayl) 22f else 16f), Gravity.CENTER))
        messagesPill = View(context).apply {
            background = roundedBg("#FF3B30", dpF(4f))
            visibility = View.GONE
        }
        bell.addView(messagesPill, FrameLayout.LayoutParams(dp(if (isNayl) 10f else 8f), dp(if (isNayl) 10f else 8f), Gravity.TOP or Gravity.END))
        val sign = if (isNayl) 22f else 15f
        bubble.addView(bell, LinearLayout.LayoutParams(dp(if (isNayl) 26f else 19f), dp(if (isNayl) 26f else 19f)))
        val ink = Color.parseColor(if (isNayl) "#E8EAED" else "#1C1C1E")
        btGlyph = LinkGlyphView(context, bluetooth = true, inkColor = ink)
        bubble.addView(btGlyph, LinearLayout.LayoutParams(dp(sign), dp(sign)).apply { marginStart = dp(if (isNayl) 10f else 3f) })
        signalGlyph = LinkGlyphView(context, bluetooth = false, inkColor = ink)
        bubble.addView(signalGlyph, LinearLayout.LayoutParams(dp(sign), dp(sign)).apply { marginStart = dp(if (isNayl) 10f else 3f) })
        // Nayl: the 34 sp clock leaves no room under it in the 72 dp bar, so the chip sits beside it.
        if (isNayl) { header.orientation = LinearLayout.HORIZONTAL; header.gravity = Gravity.CENTER_VERTICAL; header.layoutDirection = View.LAYOUT_DIRECTION_LTR }
        header.addView(bubble, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(if (isNayl) 40f else 26f)).apply { if (isNayl) marginStart = dp(20f) else topMargin = dp(8f) })
        if (isNayl) bar.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        else bar.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 2-5. Weighted slots
        val slots = LinearLayout(context).apply { orientation = if (isNayl) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        fun slotLp() = if (isNayl) LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(4f), 0, dp(4f), 0) }
            else LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(0, dp(2f), 0, dp(2f)) }
        slots.addView(dockSlot(dockGlyph("#0A84FF", R.drawable.ic_pd_home), if (isAr) "الرئيسية" else "Home") {
            selectTab(InfotainmentTab.COCKPIT)
            centerMap()
        }.also { dockTabItems[InfotainmentTab.COCKPIT] = it }, slotLp())
        slots.addView(dockSlot(dockGlyph("#FF6B35", R.drawable.ic_pd_radio), if (isAr) "الوسائط" else "Media") {
            selectTab(if (activeTab == InfotainmentTab.MEDIA) InfotainmentTab.COCKPIT else InfotainmentTab.MEDIA)
        }.also { dockTabItems[InfotainmentTab.MEDIA] = it }, slotLp())
        slots.addView(dockSlot(dockGlyph("#16803C", R.drawable.ic_pd_phone), if (isAr) "الهاتف" else "Phone") {
            selectTab(if (activeTab == InfotainmentTab.PHONE) InfotainmentTab.COCKPIT else InfotainmentTab.PHONE)
        }.also { dockTabItems[InfotainmentTab.PHONE] = it }, slotLp())
        // Owner 2026-12-10: in Nayl the white arrow did not read as Android Auto; both homes now show the phone's own
        // Android Auto icon (the arrow only when Android Auto is not installed).
        slots.addView(dockSlot(appIcon(dev.drivebridge.app.aa.AndroidAutoLauncher.PACKAGE, null) ?: dockGlyph("#7C5CFF", R.drawable.ic_pd_navigation), if (isAr) "أوتو" else "Auto") {
            keyboardController.hide()
            onSwitchDisplayMode(DisplayMode.ANDROID_AUTO)
        }, slotLp())
        if (isNayl) bar.addView(slots, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(12f) })
        else bar.addView(slots, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6f) })

        // More: every app and screen, Settings included.
        slots.addView(dockSlot(dockGlyph("#5B6270", R.drawable.ic_pd_apps), if (isAr) "المزيد" else "More") {
            selectTab(if (activeTab == InfotainmentTab.APPS) InfotainmentTab.COCKPIT else InfotainmentTab.APPS)
        }.also { dockTabItems[InfotainmentTab.APPS] = it }, slotLp())
        if (isNayl) {
            // The bar ends with the outside temperature (opens the weather) and the volume at the end.
            bar.addView(tvWeather.apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = CarType.bold(context)
                textDirection = View.TEXT_DIRECTION_LTR
                contentDescription = if (isAr) "الطقس" else "Weather"
                setOnClickListener { selectTab(InfotainmentTab.WEATHER) }
            }, LinearLayout.LayoutParams(dp(70f), LinearLayout.LayoutParams.MATCH_PARENT).apply { marginStart = dp(8f) })
            for (raise in listOf(false, true)) {
                bar.addView(ImageView(context).apply {
                    setImageResource(if (raise) R.drawable.ic_pd_vol_up else R.drawable.ic_pd_vol_down)
                    setColorFilter(Color.WHITE)
                    setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
                    contentDescription = if (raise) (if (isAr) "رفع الصوت" else "Volume up") else (if (isAr) "خفض الصوت" else "Volume down")
                    setOnClickListener { changeVolume(raise) }
                }, LinearLayout.LayoutParams(dp(52f), dp(52f)))
            }
        }
        return bar
    }

    /** One weighted dock slot: a large icon centred in the slot's height ([label] is read by screen readers). */
    private fun dockSlot(icon: android.graphics.drawable.Drawable?, label: String, onClick: () -> Unit): FrameLayout =
        FrameLayout(context).apply {
            contentDescription = label
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                // Icons only, larger, like CarPlay (owner 1.27.0); the name stays for screen readers. Fixed places.
                addView(ImageView(context).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, if (nayl()) LinearLayout.LayoutParams(dp(32f), dp(32f)) else LinearLayout.LayoutParams(dp(50f), dp(50f)))
            }
            addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            // Nayl (item 34): nothing drawn around the glyph; a press is a round ripple (no mask = circle), target >= 48 dp.
            if (nayl()) {
                minimumWidth = dp(48f); minimumHeight = dp(48f)
                foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Color.argb(70, 255, 255, 255)), null, null)
            }
            setOnClickListener { onClick() }
        }

    /** Nayl: the bare white glyph on black (owner 2026-12-09, item 34); otherwise the coloured tile. */
    private fun dockGlyph(color: String, glyph: Int): android.graphics.drawable.Drawable? =
        if (nayl()) androidx.core.content.ContextCompat.getDrawable(context, glyph)?.mutate()?.apply { setTint(Color.WHITE) } else glyphTile(color, glyph)

    private fun styleDockActive(item: android.view.ViewGroup, active: Boolean) {
        if (nayl()) { // no box: the picked one is the accent colour
            ((item.getChildAt(0) as? android.view.ViewGroup)?.getChildAt(0) as? ImageView)?.setColorFilter(if (active) kit.accent else Color.WHITE)
            return
        }
        item.background = if (active) roundedBg("#33FFFFFF", dpF(16f)) else null
    }

    /** Things the driver should know about: one word for the badge under the clock, and the full sentence. */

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
        val railRight = railOnRight()

        // ---- Map (free dark OpenStreetMap; Google Maps only if a key is ever added)
        // Any touch on the map shows its buttons for a while (CarPlay-like clean map, owner 1.27.0).
        val mapCard = object : FrameLayout(context) {
            override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
                if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) revealMapControls()
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            background = kit.glassBg(this, 28f, soft = true)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.42f).apply {
                if (railRight) rightMargin = uiScale.spacingPx else leftMargin = uiScale.spacingPx
            }
        }
        val mapView: View = runCatching { LibreCockpitMap(context) }
            .onFailure { android.util.Log.e("DB/Map", "Vector map unavailable", it) }
            .getOrNull() ?: LiveOsmMapView(context, tileCache)
        liveMapView = mapView as CockpitMap
        mapCard.addView(mapView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        if (mapView is LibreCockpitMap) {
            kit.mapGlass = GlassSource()
            kit.mapRoot = { mapCard }
            glassMapCard = mapCard
        }

        // Search pill
        val searchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            // Inside the pill, follow the language: Arabic puts the search icon on the right.
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(16f), 0, dp(4f), 0) // relative: the mic sits 4 dp from the pill's end in Arabic too
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(58f), Gravity.TOP).apply {
                setMargins(dp(12f), dp(12f), dp(12f), 0)
            }
        }
        searchRow.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_pd_search)
            setColorFilter(Color.WHITE)
        }, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { marginEnd = dp(8f) })
        etMapSearch = EditText(context).apply {
                typeface = CarType.regular(context)
            hint = if (isAr) "إلى أين؟" else "Where to?"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(225, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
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
        // Owner 2026-12-10, like Google Maps: Home and Work live in the search bar, not in a row at the bottom of the
        // map (the map gets that room). Tap = routes to it; long-press = save where you are now.
        searchRow.addView(roundIconButton(R.drawable.ic_pd_home, null, Color.WHITE, 50f) { goSaved(true) }.apply {
            contentDescription = if (isAr) "المنزل" else "Home"
            setOnLongClickListener { saveHere(true); true }
        }, LinearLayout.LayoutParams(dp(50f), dp(50f)).apply { marginEnd = dp(2f) })
        searchRow.addView(roundIconButton(R.drawable.ic_pd_work, null, Color.WHITE, 50f) { goSaved(false) }.apply {
            contentDescription = if (isAr) "العمل" else "Work"
            setOnLongClickListener { saveHere(false); true }
        }, LinearLayout.LayoutParams(dp(50f), dp(50f)).apply { marginEnd = dp(6f) })
        searchRow.addView(roundIconButton(R.drawable.ic_pd_mic, Cp.BLUE, Color.WHITE, 50f) { startVoiceSearch() }.apply { contentDescription = if (isAr) "أمر صوتي" else "Voice command" }, LinearLayout.LayoutParams(dp(50f), dp(50f))) // a circle 4 dp from the pill's edge on every side
        searchPill = searchRow
        mapCard.addView(searchRow)

        // Map buttons (end side)
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.BOTTOM).apply {
                bottomMargin = dp(90f)
                marginEnd = dp(12f)
            }
        }
        controls.addView(roundIconButton(R.drawable.ic_pd_my_location, GLASS, Color.WHITE, 56f) { centerMap() }.apply {
            contentDescription = if (isAr) "موقعي" else "My location"
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(6f)
        })
        btnFullscreen = roundIconButton(R.drawable.ic_pd_fullscreen, GLASS, Color.WHITE, 56f) { setMapFullscreen(!mapFullscreen) }.apply {
            contentDescription = if (isAr) "ملء الشاشة" else "Full screen"
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(6f)
        }
        controls.addView(btnFullscreen, 0)
        mapControls = controls
        controls.alpha = 0f
        controls.visibility = View.INVISIBLE
        controls.addView(roundIconButton(R.drawable.ic_pd_add, GLASS, Color.WHITE, 56f) { liveMapView.adjustZoom(1) }.apply {
            contentDescription = if (isAr) "تكبير الخريطة" else "Zoom in"
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(6f)
        })
        controls.addView(roundIconButton(R.drawable.ic_pd_remove, GLASS, Color.WHITE, 56f) { liveMapView.adjustZoom(-1) }.apply { contentDescription = if (isAr) "تصغير الخريطة" else "Zoom out" })
        mapCard.addView(controls)

        // Nearby places (fuel, café, ...): under the search bar while it is being typed in, like Google Maps' search
        // page; otherwise hidden, so the bottom of the map is free (owner 2026-12-10).
        val chips = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(64f), Gravity.TOP).apply { setMargins(dp(9f), dp(76f), dp(9f), 0) }
            visibility = View.GONE
        }
        PoiKind.values().forEach { kind ->
            chips.addView(chip(kind.icon, if (isAr) kind.shortAr else kind.shortEn) { showNearby(kind) }.apply { contentDescription = if (isAr) kind.labelAr else kind.labelEn })
        }
        chipsBar = chips
        mapCard.addView(chipsBar)
        favRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        favBar = android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(52f), Gravity.TOP).apply { setMargins(dp(12f), dp(146f), dp(12f), 0) }
            visibility = View.GONE
            addView(favRow, android.widget.FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        mapCard.addView(favBar)

        // Live speed + the road's limit sign, top end of the map under the search pill.
        val speedOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = glassBg(this, 26f, strong = true)
            setPadding(dp(6f), dp(6f), dp(14f), dp(6f))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(80f)
                marginStart = dp(12f)
                marginEnd = dp(12f)
            }
        }
        speedOverlay.asRadarButton()
        mapLimitBadge = SpeedLimitBadgeView(context)
        speedOverlay.addView(mapLimitBadge.asLimitButton(), LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { marginEnd = dp(10f) })
        mapSpeedTv = TextView(context).apply {
                typeface = CarType.regular(context)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f)
            typeface = CarType.bold(context)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            gravity = Gravity.CENTER
            minWidth = dp(64f)
        }
        speedOverlay.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(mapSpeedTv)
            addView(TextView(context).apply {
                typeface = CarType.regular(context)
                text = if (isAr) "كم/س" else "km/h"
                setTextColor(Color.parseColor(Cp.TEXT_2))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                includeFontPadding = false
                gravity = Gravity.CENTER
            })
        })
        speedPill = speedOverlay
        mapCard.addView(speedOverlay)
        // Cards on the map show the map blurred through them (the wallpaper glass looked like solid grey there).
        searchRow.background = kit.searchBg(searchRow, 29f, overMap = true)
        speedOverlay.background = kit.mapGlassBg(speedOverlay, 26f)
        for (g in listOf(controls, chips)) for (i in 0 until g.childCount) g.getChildAt(i).let { it.background = kit.mapGlassBg(it, if (g === chips) 20f else 28f) }

        mapCard.addView(TextView(context).apply {
                typeface = CarType.regular(context)
            text = when (mapView) {
                is LibreCockpitMap -> "© OpenStreetMap © OpenFreeMap"
                else -> "© OpenStreetMap"
            }
            setTextColor(Color.parseColor("#7F8EA3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f) // map credit, not meant for the driver
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(12f), dp(3f))
            }
        })
        // ---- Navigation and search results, above everything else on the map
        navBanner = NavBannerView(kit, isAr)
        mapCard.addView(navBanner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { setMargins(dp(10f), dp(10f), dp(10f), 0) })
        navBar = NavBarView(
            kit, isAr,
            onStart = {
                dev.drivebridge.app.nav.Navigator.go()
                liveMapView.resumeFollow()
            },
            onStop = { dev.drivebridge.app.nav.Navigator.stop() },
            onRetry = { dev.drivebridge.app.nav.Navigator.retry() },
        )
        mapCard.addView(navBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(10f), 0, dp(10f), dp(10f)) })
        routeChoices = RouteChoicesView(kit, isAr) { dev.drivebridge.app.nav.Navigator.choose(it) }
        mapCard.addView(routeChoices, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(10f), 0, dp(10f), dp(82f)) }) // above the two-line preview bar
        placesList = PlacesListView(
            kit, isAr,
            onPick = { routeTo(it, settingsProvider().language == AppLanguage.AR) }, // a tap shows the routes first, like Google Maps (owner, 1.19.2)
            onClose = { placesList.hide() },
        )
        mapCard.addView(placesList, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(dp(10f), dp(78f), dp(10f), dp(10f)) })

        // ---- Widgets column: Now Playing over Drive (text follows the language)
        val sideCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        driveCard = buildStatusCard(isAr)
        sideCol.addView(driveCard)
        val media = buildMediaCard(isAr)
        if (nayl()) {
            // Nayl (owner 2026-12-07, second look): one dark car panel on the driver's side: the speed large at
            // the top, the car on its road, then weather and trip (or the next turn). Music is in the bottom bar.
            val status = driveCard as LinearLayout
            status.removeView(speedWidget)
            sideCol.removeAllViews()
            val panel = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg("#F2121316", dpF(24f))
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
            val header = NaylSpeedHeader(kit, isAr)
            naylHeader = header
            panel.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            // Only the car under the speed (phase 6: no route or turn on the car; the turn is on the map).
            val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            body.addView(CarSceneView(context), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            panel.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            // Music: the Android Auto media bubble, always under the battery ring with what played last (play resumes
            // it); it opens downwards over the car.
            val frame = FrameLayout(context)
            frame.addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val bubble = MediaBubbleView(kit, isAr, mediaController, fixed = true, openApp = ::openPhoneApp) { }.apply { docked = true }
            // Under the battery, top-left in every language (fixed places, owner 2026-12-08).
            frame.addView(bubble, FrameLayout.LayoutParams(bubble.size, bubble.size, Gravity.TOP or Gravity.LEFT).apply {
                topMargin = dp(48f) // under the battery capsule (header padding 10 + 30 + 8)
                leftMargin = dp(14f) // near the edge, like the limit sign on the right (owner 2026-12-08)
            })
            naylMedia = bubble
            // The road's limit in the bottom-right corner of the panel, over the road (owner 2026-12-08: not beside the speed).
            frame.addView(header.limitSign, FrameLayout.LayoutParams(dp(64f), dp(64f), Gravity.BOTTOM or Gravity.RIGHT).apply {
                rightMargin = dp(14f); bottomMargin = dp(14f)
            })
            speedWidget = header // a camera covers the speed, as on the other home screen
            // Calls and messages cover the whole panel while they show (owner 2026-12-08: squeezed under the speed, the
            // message text did not show); the speed moves to the map meanwhile.
            driveCard = frame // an alert covers the bubble too
            sideCol.addView(frame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
            (mapCard.layoutParams as LinearLayout.LayoutParams).apply { weight = 1.5f; leftMargin = uiScale.spacingPx; rightMargin = 0 }
            cockpitContainer.addView(sideCol)
            cockpitContainer.addView(mapCard)
            widgetsColumn = sideCol
            return
        }
        sideCol.addView(media)
        widgetsColumn = sideCol
        // Owner's 1.27.0 drawing: the widgets sit next to the side bar, the map beyond them.
        if (railRight) {
            cockpitContainer.addView(mapCard)
            cockpitContainer.addView(sideCol)
        } else {
            cockpitContainer.addView(sideCol)
            cockpitContainer.addView(mapCard)
        }
    }

    private fun buildMediaCard(isAr: Boolean): View {
        val tiles = webApps.filter { it.pkg != "com.google.android.apps.youtube.music" }.map { w ->
            NowPlayingCard.Launcher(appIcon(w.pkg, null) ?: glyphTile(w.color, w.glyph), if (isAr) w.labelAr else w.labelEn) { openWebApp(w) }
        } + NowPlayingCard.Launcher(glyphTile("#FF6B35", R.drawable.ic_pd_radio), if (isAr) "الراديو" else "Radio") { selectTab(InfotainmentTab.MEDIA) }
        mediaCard = NowPlayingCard(
            kit, isAr,
            onPrevious = { if (radioMode()) dev.drivebridge.app.radio.RadioEngine.previous() else mediaController.previous() },
            onPlayPause = { if (radioMode()) dev.drivebridge.app.radio.RadioEngine.togglePlay() else if (mediaController.state.value.isPlaying) mediaController.pause() else mediaController.play(::openPhoneApp) },
            onNext = { if (radioMode()) dev.drivebridge.app.radio.RadioEngine.next() else mediaController.next() },
            onVolume = { raise -> changeVolume(raise) },
            volumeText = { volumePercent() },
            onOpen = { selectTab(InfotainmentTab.MEDIA) },
            onNextSource = {
                val m = mediaController.state.value
                if (!radioMode() && m.sessions.size > 1) mediaController.switchSession((m.activeIndex + 1) % m.sessions.size)
            },
            onSwipe = { switchSource() },
            launchers = tiles,
        )
        // Under the speed, weather and trip widgets (owner 1.27.0 drawing).
        mediaCard.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.95f).apply {
            topMargin = uiScale.spacingPx
        }
        return mediaCard
    }

    /**
     * The upper widgets of the side column, after the owner's 1.27.0 drawing: a wide speed widget (dial, road limit,
     * then warnings, phone battery and the drive line), and under it weather and trip side by side, which become the
     * next turn while navigating. Alerts cover all of it together (the whole [driveCard]); the music stays.
     */
    private fun buildStatusCard(isAr: Boolean): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 2.3f)
        }
        // GPS line: still kept up to date for screen readers, no longer drawn; the drive line says enough.
        tvBrandSub = TextView(context)

        // Speed widget: dial | limit | battery and warning, the drive line across the whole width under them
        // (it carries "slow down", so it is never cut short).
        val speed = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(dp(10f), dp(6f), dp(14f), dp(8f))
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        speedGaugeView = LiveSpeedGaugeView(context).asRadarButton()
        row.addView(speedGaugeView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        speedLimitBadge = SpeedLimitBadgeView(context)
        row.addView(speedLimitBadge.asLimitButton(), LinearLayout.LayoutParams(dp(62f), dp(62f)).apply { setMargins(dp(4f), 0, dp(10f), 0) })
        val side = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        batteryBar = BatteryRingView(context)
        side.addView(batteryBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(26f)))
        row.addView(side, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        speed.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        tvDriveStatus = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = CarType.bold(context)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(dp(10f), dp(4f), dp(10f), dp(5f))
        }
        speed.addView(View(context).apply { setBackgroundColor(Color.argb(36, 255, 255, 255)) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply { setMargins(dp(4f), dp(4f), 0, dp(4f)) })
        speed.addView(tvDriveStatus, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        speedWidget = speed
        card.addView(speed, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.25f).apply { bottomMargin = uiScale.spacingPx })

        // Weather | trip, or the next turn while navigating
        val middle = FrameLayout(context)
        val stats = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        weatherCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(4f), dp(12f), dp(4f))
            visibility = View.GONE // until there is a forecast: never an empty card
            // Owner 2026-12-07: a widget opens its full app, like on a phone.
            contentDescription = if (isAr) "الطقس، اضغط لفتح التوقعات" else "Weather, tap for the forecast"
            setOnClickListener { selectTab(InfotainmentTab.WEATHER) }
        }
        weatherCard.addView(widgetLabel(if (isAr) "الطقس" else "Weather").apply { setTextColor(Color.WHITE) })
        val tempRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tvTileTemp = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 29f)
            typeface = CarType.bold(context)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
            textDirection = View.TEXT_DIRECTION_LTR
        }
        tempRow.addView(tvTileTemp, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        weatherGlyph = WeatherGlyphView(context)
        tempRow.addView(weatherGlyph, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        weatherCard.addView(tempRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, 0) })
        tvWxCondition = widgetLabel("").apply { setTextColor(Color.WHITE) }
        weatherCard.addView(tvWxCondition)
        stats.addView(weatherCard, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = uiScale.spacingPx })
        val trip = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
        }
        val tripRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tripRow.addView(widgetLabel(if (isAr) "الرحلة" else "Trip"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        tvTileTrip = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = CarType.bold(context)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
        }
        tripRow.addView(tvTileTrip)
        trip.addView(tripRow)
        stats.addView(trip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        middle.addView(stats, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        infoStats = stats
        val turn = FrameLayout(context).apply {
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            visibility = View.INVISIBLE
        }
        sideTurn = NavBannerView(kit, isAr).apply {
            background = null
            elevation = 0f
            isClickable = false
            setPaddingRelative(0, 0, 0, 0)
        }
        turn.addView(sideTurn, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        turnCard = turn
        turn.contentDescription = if (isAr) "المنعطف التالي، اضغط لتكبير الخريطة" else "Next turn, tap for the full map"
        turn.setOnClickListener { setMapFullscreen(true) } // a widget opens its full app (owner 2026-12-07)
        middle.addView(turn, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        card.addView(middle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return card
    }

    /** -1 = Bluetooth off or unknown, 0 = on, 1 = a headset or car audio is connected (only asked when allowed). */
    private fun bluetoothLink(): Int = runCatching {
        val a = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: return -1
        if (!a.isEnabled) return -1
        val allowed = android.os.Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!allowed) return 0
        val connected = listOf(android.bluetooth.BluetoothProfile.HEADSET, android.bluetooth.BluetoothProfile.A2DP)
            .any { a.getProfileConnectionState(it) == android.bluetooth.BluetoothProfile.STATE_CONNECTED }
        if (connected) 1 else 0
    }.getOrDefault(-1)

    /** Phone signal bars 0..4, or -1 when there is no SIM signal to show (needs Android 9). */
    private fun signalBars(): Int = if (android.os.Build.VERSION.SDK_INT < 28) -1 else runCatching {
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
        if (tm == null || tm.simState != android.telephony.TelephonyManager.SIM_STATE_READY) -1 else tm.signalStrength?.level ?: -1
    }.getOrDefault(-1)

    private fun widgetLabel(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(Color.parseColor(Cp.TEXT_2))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = CarType.regular(context)
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }

    /** Day sky or night sky behind the weather widget. */
    private fun skyBg(day: Boolean) = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        if (day) intArrayOf(Color.parseColor("#E07DBEF2"), Color.parseColor("#E04A90D6")) else intArrayOf(Color.parseColor("#E0304A86"), Color.parseColor("#E0182448")),
    ).apply { cornerRadius = dpF(28f) }

    /** Long-press the speed the moment a camera is passed: it is saved here, with Undo. */
    private fun <T : View> T.asRadarButton(): T = apply {
        val ar = kitArabic()
        contentDescription = if (ar) "السرعة، اضغط مطولًا لحفظ رادار هنا" else "Speed, long-press to save a camera here"
        setOnClickListener { showTransientBanner(if (ar) "اضغط مطولًا على السرعة لحفظ رادار هنا" else "Long-press the speed to save a camera here", durationMs = 3_500L) }
        setOnLongClickListener { saveRadarHere(); true }
    }

    private fun hideShownCamera() {
        val engine = dev.drivebridge.app.safety.RoadSafetyEngine
        val id = engine.hideShownCamera() ?: return
        showBanner(if (kitArabic()) "لن ننبّه عن هذا الرادار بعد الآن" else "This camera will not be announced again", 8_000L,
            BannerAction(if (kitArabic()) "تراجع" else "Undo") { engine.unhideCamera(id) })
    }

    private fun saveRadarHere() {
        val engine = dev.drivebridge.app.safety.RoadSafetyEngine
        if (!engine.markRadarHere()) return showTransientBanner(if (kitArabic()) "في انتظار إشارة GPS أولًا" else "Waiting for a GPS fix first")
        val id = engine.userPoints().lastOrNull()?.id ?: return
        showBanner(if (kitArabic()) "تم حفظ رادار هنا" else "Camera saved here", 8_000L, BannerAction(if (kitArabic()) "تراجع" else "Undo") { engine.deleteUserPoint(id) })
    }

    /** A name for screen readers only: the limit is never edited in the car (owner 2026-12-09, "I am driving"). */
    private fun SpeedLimitBadgeView.asLimitButton() = apply {
        contentDescription = if (settingsProvider().language == AppLanguage.AR) "حد السرعة" else "Speed limit"
    }

    /**
     * Owner 2026-12-09 (item 18): the buttons sometimes did nothing. Every press moves STREAM_MUSIC (the stream the
     * bubble's ring shows), read from a fresh AudioManager each time, and is logged with the volume before and after
     * and where media plays now; a press that changed nothing below the top is retried once with the volume UI flag.
     */
    private fun changeVolume(raise: Boolean) {
        val am = context.applicationContext.getSystemService(android.media.AudioManager::class.java) ?: return
        val stream = android.media.AudioManager.STREAM_MUSIC
        val dir = if (raise) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER
        val before = am.getStreamVolume(stream)
        val max = am.getStreamMaxVolume(stream)
        val result = runCatching {
            am.adjustStreamVolume(stream, dir, 0)
            if (am.getStreamVolume(stream) == before && (if (raise) before < max else before > 0)) {
                am.adjustStreamVolume(stream, dir, android.media.AudioManager.FLAG_SHOW_UI)
                "retried"
            } else "ok"
        }.getOrElse { "failed: ${it.javaClass.simpleName}" }
        val after = am.getStreamVolume(stream)
        val route = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 33) am.getAudioDevicesForAttributes(
                android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build(),
            ).joinToString { "${it.productName} (type ${it.type})" } else "unknown"
        }.getOrDefault("unknown")
        (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Media",
            "volume ${if (raise) "+" else "-"}: $before -> $after of $max ($result), fixed=${am.isVolumeFixed}, media on $route")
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
    private fun openWebApp(app: WebApp) {
        if (app.isVideo && videoLocked()) {
            showVideoLocked()
            return
        }
        ensureBrowser().open(app.url, desktop = app.desktopSite)
        selectTab(InfotainmentTab.BROWSER)
    }

    private fun videoLocked(): Boolean {
        val s = settingsProvider()
        return !dev.drivebridge.app.dashboard.DashboardPrefs.current.youtubeUnlock &&
            s.drivingSafetyVideoLock && telemetryRepository.state.value.speedKmh > s.drivingSafetySpeedKmh
    }

    private fun showVideoLocked() = showTransientBanner(
        if (settingsProvider().language == AppLanguage.AR) "سلامة القيادة: يعمل الفيديو عند توقف السيارة فقط (يمكن تغيير ذلك من الإعدادات)"
        else "Driving safety: video only while parked (change it in Settings)",
    )

    /** Home / Work chips: show the saved place on the map with the straight-line distance. */
    /** [drive]: start at once (voice, hands on the wheel); a tap on the chip shows the routes first. */
    private fun goSaved(home: Boolean, drive: Boolean = false) {
        val isAr = settingsProvider().language == AppLanguage.AR
        val p = dev.drivebridge.app.dashboard.DashboardPrefs.current
        val lat = if (home) p.homeLat else p.workLat
        val lng = if (home) p.homeLng else p.workLng
        val name = if (home) (if (isAr) "المنزل" else "Home") else (if (isAr) "العمل" else "Work")
        if (lat == null || lng == null) {
            showTransientBanner(
                if (isAr) "حدّد «$name» من الهاتف: لوحة القيادة ثم الأماكن، أو اضغط مطولًا وأنت هناك"
                else "Set \"$name\" on the phone (Dashboard, Places), or long-press while you are there",
            )
            return
        }
        selectTab(InfotainmentTab.COCKPIT)
        if (telemetryRepository.state.value.latitude == null) {
            waitingFor = home // starts by itself with the first GPS fix
            liveMapView.showPin(lat, lng, name)
            showTransientBanner(gpsProblem(isAr) ?: if (isAr) "تبدأ الملاحة إلى «$name» فور وصول إشارة GPS" else "Navigation to \"$name\" starts with the first GPS signal")
            return
        }
        waitingFor = null
        liveMapView.showPin(lat, lng, name)
        dev.drivebridge.app.nav.Navigator.preview(lat, lng, name, drive)
        syncUi()
    }

    /** The nearest fuel station, garage or café asked for by voice: no tap needed to start. */
    private fun driveTo(p: Poi) {
        placesList.hide()
        waitingFor = null
        liveMapView.showPin(p.lat, p.lng, p.name)
        dev.drivebridge.app.nav.Navigator.preview(p.lat, p.lng, p.name, drive = true)
        syncUi()
    }

    /** Shows the place and loads a route to it; the driver starts it from the bar at the bottom. */
    private fun routeTo(p: Poi, isAr: Boolean) {
        val lat = p.lat
        val lng = p.lng
        val name = p.name
        // A street or an area has no single point: the pin says so instead of looking exact (owner 2026-12-09).
        val label = if (p.roughly) name + (if (isAr) " · بالقرب من هنا" else " · near here") else name
        navLog("pin \"$name\" at ${"%.5f, %.5f".format(Locale.US, lat, lng)} (type ${p.type.ifEmpty { "unknown" }}, ${if (p.roughly) "area: near here" else "point"}), drawn at the same place")
        waitingFor = null
        waitingPlace = null
        if (telemetryRepository.state.value.latitude == null) {
            waitingPlace = p // the route starts by itself with the first fix
            liveMapView.showPin(lat, lng, label)
            showTransientBanner(gpsProblem(isAr) ?: if (isAr) "في انتظار إشارة GPS لحساب المسار" else "Waiting for GPS to find a route")
            return
        }
        liveMapView.showPin(lat, lng, label)
        dev.drivebridge.app.nav.Navigator.preview(lat, lng, name)
        syncUi()
    }

    private fun navLog(line: String) {
        (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Nav", line)
    }

    private fun saveHere(home: Boolean) {
        val isAr = settingsProvider().language == AppLanguage.AR
        val t = telemetryRepository.state.value
        val lat = t.latitude
        val lng = t.longitude
        if (lat == null || lng == null) {
            showTransientBanner(gpsProblem(isAr) ?: if (isAr) "في انتظار إشارة GPS أولًا" else "Waiting for a GPS fix first")
            return
        }
        fun save() {
            dev.drivebridge.app.dashboard.DashboardPrefs.update { it.withPlace(home, lat, lng, "") }
            showTransientBanner(
                if (home) (if (isAr) "تم حفظ موقع المنزل" else "Home saved") else (if (isAr) "تم حفظ موقع العمل" else "Work saved"),
            )
        }
        val p = dev.drivebridge.app.dashboard.DashboardPrefs.current
        if ((if (home) p.homeLat else p.workLat) == null) return save()
        // A long press happens by accident on a moving car: never replace a saved place without asking.
        val name = if (home) (if (isAr) "المنزل" else "Home") else (if (isAr) "العمل" else "Work")
        showBanner(
            if (isAr) "استبدال موقع «$name» بمكانك الحالي؟" else "Replace \"$name\" with where you are?", 10_000L,
            BannerAction(if (isAr) "استبدال" else "Replace") { save() },
        )
    }

    /** Phone media or radio on the card; what was playing hands over to the other one. */
    private fun switchSource() {
        val toRadio = !radioMode()
        val radio = dev.drivebridge.app.radio.RadioEngine
        val playing = if (toRadio) mediaController.state.value.isPlaying else radio.state.value.isPlaying
        dev.drivebridge.app.dashboard.DashboardPrefs.update { it.copy(mediaSourceRadio = toRadio) }
        if (playing && toRadio) {
            mediaController.pause()
            if (!radio.state.value.isPlaying) radio.togglePlay()
        } else if (playing) {
            radio.pause()
            mediaController.play(::openPhoneApp)
        }
        syncUi()
    }

    private fun openPhoneApp(pkg: String) {
        onLaunchApp(pkg, true)
    }

    private fun musicIcon(): android.graphics.drawable.Drawable? =
        appIcon("com.spotify.music", null) ?: glyphTile("#1DB954", R.drawable.ic_pd_music)

    // ------------------------------------------------------------------ map actions

    /** Why there is no GPS fix, when it is not just waiting: permission refused or location turned off on the phone. */
    private fun gpsProblem(isAr: Boolean): String? {
        val lm = context.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager
        return when {
            !telemetryRepository.state.value.locationPermissionGranted -> if (isAr) "اسمح للتطبيق بالوصول إلى الموقع من الهاتف" else "Allow location access on the phone"
            lm != null && !androidx.core.location.LocationManagerCompat.isLocationEnabled(lm) -> if (isAr) "فعّل خدمة الموقع في الهاتف" else "Turn on Location on the phone"
            else -> null
        }
    }

    /** A favourite place from the phone: the routes and Start, like a search result. */
    private fun goFavorite(f: dev.drivebridge.app.dashboard.FavoritePlace) {
        keyboardController.hide()
        navLog("favourite \"${f.name}\"")
        routeTo(Poi(f.name, f.lat, f.lng, null, f.note), settingsProvider().language == AppLanguage.AR)
    }

    private fun searchDestination(raw: String) {
        val query = raw.trim()
        keyboardController.hide()
        if (query.isEmpty()) return
        val isAr = settingsProvider().language == AppLanguage.AR
        // The driver's own saved places are found first, by name (typed or said).
        val favs = dev.drivebridge.app.dashboard.FavoritePlaces.matching(query)
        if (favs.size == 1) { etMapSearch.setText(query); selectTab(InfotainmentTab.COCKPIT); goFavorite(favs[0]); return }
        if (favs.size > 1) {
            etMapSearch.setText(query); selectTab(InfotainmentTab.COCKPIT)
            showPlaces(query, favs.map { Poi(it.name, it.lat, it.lng, null, it.note) })
            return
        }
        etMapSearch.setText(query)
        selectTab(InfotainmentTab.COCKPIT)
        val seq = ++searchSeq
        showTransientBanner(if (isAr) "جارٍ البحث عن «$query»…" else "Searching for \"$query\"…", durationMs = 12_000L)
        Thread {
            val t = telemetryRepository.state.value
            val found = runCatching { dev.drivebridge.app.nav.Places.search(query, t.latitude, t.longitude) }
            // The phone's own geocoder knows some addresses the map does not.
            val hits = found.getOrNull().orEmpty().ifEmpty {
                runCatching {
                    @Suppress("DEPRECATION")
                    android.location.Geocoder(context, if (dev.drivebridge.app.nav.Places.queryArabic(query)) Locale("ar") else Locale.ENGLISH).getFromLocationName(query, 3)
                        ?.map { Poi(it.featureName ?: query, it.latitude, it.longitude, null, it.getAddressLine(0).orEmpty()) }
                }.getOrNull().orEmpty()
            }
            navLog("search \"$query\" (${dev.drivebridge.app.nav.Places.lastSearch}): ${hits.size} results" + (hits.firstOrNull()?.let { " , first ${"%.5f, %.5f".format(Locale.US, it.lat, it.lng)} type ${it.type.ifEmpty { "unknown" }}" } ?: ""))
            mainHandler.post {
                if (seq != searchSeq || !isAttachedToWindow) return@post // a newer search, or the dashboard was rebuilt
                showTransientBanner("", durationMs = 0L)
                when {
                    hits.size == 1 -> routeTo(hits[0], isAr)
                    hits.isNotEmpty() -> showPlaces(query, hits)
                    found.isFailure -> showTransientBanner(if (isAr) "تعذر البحث، تحقق من الإنترنت" else "Search failed, check the internet")
                    else -> showTransientBanner(if (isAr) "لم يُعثر على «$query». جرّب اسمًا أوضح." else "Couldn't find \"$query\". Try a clearer name.")
                }
            }
        }.start()
    }

    private fun showNearby(kind: PoiKind, startNearest: Boolean = false) {
        val isAr = settingsProvider().language == AppLanguage.AR
        val t = telemetryRepository.state.value
        val lat = t.latitude
        val lng = t.longitude
        if (lat == null || lng == null) {
            showTransientBanner(gpsProblem(isAr) ?: if (isAr) "في انتظار إشارة GPS أولًا" else "Waiting for a GPS fix first")
            return
        }
        showTransientBanner(if (isAr) "جارٍ البحث عن ${kind.labelAr}…" else "Looking for ${kind.labelEn}…", durationMs = 12_000L)
        val seq = ++searchSeq
        Thread {
            val found = runCatching { dev.drivebridge.app.nav.Places.nearby(lat, lng, kind) }
            mainHandler.post {
                if (seq != searchSeq || !isAttachedToWindow) return@post
                val list = found.getOrNull()
                when {
                    list == null -> showTransientBanner(if (isAr) "تعذر البحث، تحقق من الإنترنت" else "Search failed, check the internet")
                    list.isEmpty() -> showTransientBanner(if (isAr) "لا توجد نتائج في نطاق 10 كم" else "Nothing within 10 km")
                    else -> {
                        showTransientBanner("", durationMs = 0L)
                        if (startNearest) driveTo(list.first())
                        else showPlaces(if (isAr) kind.labelAr else kind.labelEn, list)
                    }
                }
            }
        }.start()
    }

    private fun showPlaces(heading: String, list: List<Poi>) {
        val t = telemetryRepository.state.value
        liveMapView.setPois(list)
        placesList.show(heading, list, t.latitude, t.longitude)
    }

    private fun centerMap() {
        placesList.hide()
        if (dev.drivebridge.app.nav.Navigator.state.value.phase == dev.drivebridge.app.nav.NavPhase.IDLE) liveMapView.recenter() else liveMapView.resumeFollow()
    }

    /** Until when the map's buttons show after a touch; always in full screen (its exit button is there). */
    private fun revealMapControls() {
        controlsShownUntil = System.currentTimeMillis() + MAP_CONTROLS_MS
        applyMapControls()
        removeCallbacks(hideMapControls)
        postDelayed(hideMapControls, MAP_CONTROLS_MS + 50L)
    }

    private fun applyMapControls() {
        if (!::mapControls.isInitialized) return
        val show = mapFullscreen || System.currentTimeMillis() < controlsShownUntil
        val c = mapControls
        if (show == (c.visibility == View.VISIBLE && c.alpha > 0f)) return
        c.animate().cancel()
        if (!Motion.enabled) {
            c.alpha = if (show) 1f else 0f
            c.visibility = if (show) View.VISIBLE else View.INVISIBLE
            return
        }
        if (show) {
            c.visibility = View.VISIBLE
            c.translationX = 0f
            c.animate().alpha(1f).setDuration(220).setInterpolator(Motion.easeOut).start()
        } else {
            c.animate().alpha(0f).setDuration(Motion.LEAVE_MS).setInterpolator(Motion.easeIn).withEndAction { c.visibility = View.INVISIBLE }.start()
        }
    }

    /** Map over the whole screen: hides the dock and the widgets. The same button or Back leaves it. */
    private fun setMapFullscreen(on: Boolean) {
        if (mapFullscreen == on) return
        mapFullscreen = on
        dockRow.visibility = if (on) View.GONE else View.VISIBLE
        widgetsColumn.visibility = if (on) View.GONE else View.VISIBLE
        applyMapControls()
        bindNavigation()
        btnFullscreen.setImageResource(if (on) R.drawable.ic_pd_fullscreen_exit else R.drawable.ic_pd_fullscreen)
        val isAr = settingsProvider().language == AppLanguage.AR
        btnFullscreen.contentDescription = if (on) (if (isAr) "الخروج من ملء الشاشة" else "Exit full screen") else (if (isAr) "ملء الشاشة" else "Full screen")
    }

    private fun bindNavigation() {
        val nav = dev.drivebridge.app.nav.Navigator.state.value
        navBanner.bind(nav)
        sideTurn.bind(nav)
        val turning = sideTurn.visibility == View.VISIBLE
        infoStats.visibility = if (turning) View.INVISIBLE else View.VISIBLE
        turnCard.visibility = if (turning) View.VISIBLE else View.INVISIBLE
        if (!mapFullscreen && !nayl()) navBanner.visibility = View.GONE // the side widget shows the turn (Nayl: none, so the map does)
        navBar.bind(nav)
        routeChoices.bind(nav)
        val choosing = routeChoices.visibility == View.VISIBLE
        val idle = nav.phase == dev.drivebridge.app.nav.NavPhase.IDLE
        val driving = nav.phase == dev.drivebridge.app.nav.NavPhase.DRIVING
        searchPill.visibility = if (driving) View.INVISIBLE else View.VISIBLE
        updateSearchChips(idle)
        (speedPill.layoutParams as LayoutParams).let { lp ->
            // While a route is shown the bars own the top and bottom: speed moves to the free corner above the trip bar.
            val g = if (driving) Gravity.BOTTOM or Gravity.START else Gravity.TOP or Gravity.START
            if (lp.gravity != g) {
                lp.gravity = g
                lp.topMargin = if (driving) 0 else dp(80f)
                lp.bottomMargin = if (driving) dp(100f) else 0
                lp.marginStart = dp(12f)
                speedPill.layoutParams = lp
            }
        }
        (mapControls.layoutParams as LayoutParams).let { lp ->
            val bottom = dp(if (idle) 90f else if (choosing) 158f else 98f)
            if (lp.bottomMargin != bottom) {
                lp.bottomMargin = bottom
                mapControls.layoutParams = lp
                // Zoom buttons stay while driving too (owner 2026-12-02); only the route choices need the room.
                for (i in 2 until mapControls.childCount) mapControls.getChildAt(i).visibility = if (choosing) View.GONE else View.VISIBLE
            }
        }
        frameInsets(driving)
        if (nav.route !== drawnRoute) {
            drawnRoute = nav.route
            liveMapView.showAlternatives(if (nav.phase == dev.drivebridge.app.nav.NavPhase.PREVIEW) nav.routes.filter { it !== nav.route }.map { it.points } else emptyList())
            liveMapView.showRoute(nav.route?.points.orEmpty(), frame = !driving, jams = nav.route?.jams.orEmpty())
            if (nav.route == null && drawnPhase != dev.drivebridge.app.nav.NavPhase.IDLE && idle) liveMapView.recenter()
        }
        liveMapView.setDriving(driving) // the map greys the driven part under its own arrow
        if (driving && drawnPhase != dev.drivebridge.app.nav.NavPhase.DRIVING) {
            liveMapView.showAlternatives(emptyList()) // the grey routes go once one is driven
            liveMapView.resumeFollow()
        }
        drawnPhase = nav.phase
    }

    /** What the bars and buttons cover on the map card, so a framed route or pin is not hidden under them. */
    private fun frameInsets(driving: Boolean) {
        val map = liveMapView as View
        if (map.height == 0) return
        val gap = dp(12f)
        // Sizes from the layout above (a bar just made visible is not measured yet when the route arrives).
        val top = maxOf(if (::favBar.isInitialized && favBar.visibility == View.VISIBLE) dp(200f) else if (chipsBar.visibility == View.VISIBLE) dp(140f) else if (searchPill.visibility == View.VISIBLE) dp(70f) else 0, if (navBanner.visibility == View.VISIBLE) navBanner.bottom else 0) + gap
        val bottom = when {
            routeChoices.visibility == View.VISIBLE -> dp(150f) // choices (≈60dp) over the preview bar
            navBar.visibility == View.VISIBLE -> maxOf(dp(72f), if (navBar.height > 0) map.height - navBar.top else 0) // 52dp pill + padding + 10dp margin
            else -> 0
        } + gap
        val right = if (!driving && mapControls.width > 0) map.width - mapControls.left + gap else gap
        liveMapView.setFrameInsets(gap, top, right, bottom)
    }

    /** The nearby-place row shows while the search field is being typed in (keyboard up) and nothing is navigating. */
    private fun updateSearchChips(idle: Boolean = drawnPhase == dev.drivebridge.app.nav.NavPhase.IDLE) {
        if (!::chipsBar.isInitialized || !::etMapSearch.isInitialized) return
        val show = idle && etMapSearch.hasFocus() && keyboardController.state.value.isVisible
        val v = if (show) View.VISIBLE else View.GONE
        if (chipsBar.visibility != v) chipsBar.visibility = v
        if (!::favBar.isInitialized) return
        val favs = dev.drivebridge.app.dashboard.FavoritePlaces.current
        if (favs != favShown) {
            favShown = favs
            favRow.removeAllViews()
            favs.forEach { f ->
                favRow.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    contentDescription = f.name
                    setPaddingRelative(dp(12f), 0, dp(16f), 0)
                    addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_star_filled); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(8f) })
                    addView(kit.text(f.name, 17f, Color.WHITE, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = dp(220f) })
                    setOnClickListener { goFavorite(f) }
                    background = kit.mapGlassBg(this, 26f)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(6f) })
            }
        }
        val fv = if (show && favs.isNotEmpty()) View.VISIBLE else View.GONE
        if (favBar.visibility != fv) favBar.visibility = fv
    }

    private fun startVoiceSearch() {
        val isAr = settingsProvider().language == AppLanguage.AR
        selectTab(InfotainmentTab.COCKPIT)
        voiceDictation.startListening(
            arabicLocale = isAr,
            onListeningChanged = { listening ->
                if (listening) showTransientBanner(if (isAr) "جارٍ الاستماع… قل اسم مكان، أو «أقرب محطة وقود»، أو «اتصل بأحمد»" else "Listening… say a place, nearest fuel, or call Ahmed", durationMs = 5_000L)
            },
            onPartialResult = { partial -> etMapSearch.setText(partial) },
            onFinalResult = { text -> obey(text, isAr) },
            onError = { err -> showTransientBanner(err) },
        )
    }

    private fun obey(said: String, isAr: Boolean) {
        if (said.isBlank()) return
        etMapSearch.setText("")
        val radio = dev.drivebridge.app.radio.RadioEngine
        val stations = (radio.state.value.favorites + radio.presets).distinctBy { it.id }
        when (val c = dev.drivebridge.app.nav.VoiceCommands.parse(said, stations.map { it.name })) {
            is VoiceCommand.Saved -> goSaved(c.home, drive = true)
            is VoiceCommand.Nearest -> showNearby(c.kind, startNearest = true)
            is VoiceCommand.Radio -> if (c.station != null) radio.play(stations[c.station]) else if (!radio.state.value.isPlaying) radio.togglePlay()
            is VoiceCommand.Call -> {
                selectTab(InfotainmentTab.PHONE)
                phonePanel.find(c.name)
                showTransientBanner(if (isAr) "اضغط زر الاتصال بجانب الاسم" else "Press the call button beside the name", durationMs = 4_000L)
            }
            VoiceCommand.RadarHere -> saveRadarHere()
            VoiceCommand.StopRoute -> dev.drivebridge.app.nav.Navigator.stop()
            VoiceCommand.AndroidAuto -> onSwitchDisplayMode(DisplayMode.ANDROID_AUTO)
            is VoiceCommand.Search -> searchDestination(c.text)
        }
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
                typeface = CarType.regular(context)
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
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
            list += carPlayTile(appIcon(w.pkg, null) ?: glyphTile(w.color, w.glyph), if (isAr) w.labelAr else w.labelEn) { openWebApp(w) }
        }
        list += carPlayTile(appIcon(dev.drivebridge.app.aa.AndroidAutoLauncher.PACKAGE, null) ?: glyphTile(Cp.BLUE, R.drawable.ic_pd_navigation), if (isAr) "أندرويد أوتو" else "Android Auto") {
            onSwitchDisplayMode(DisplayMode.ANDROID_AUTO)
        }
        list += carPlayTile(glyphTile(Cp.GREEN, R.drawable.ic_pd_message), if (isAr) "الرسائل" else "Messages") {
            selectTab(InfotainmentTab.NOTIFICATIONS)
        }
        list += carPlayTile(appIcon(defaultDialerPackage(), null) ?: glyphTile(Cp.GREEN, R.drawable.ic_pd_phone), if (isAr) "الهاتف" else "Phone") {
            selectTab(InfotainmentTab.PHONE)
        }
        list += carPlayTile(appIcon(CHROME_PKG, null) ?: glyphTile(Cp.BLUE, R.drawable.ic_pd_search), if (isAr) "المتصفح" else "Browser") {
            ensureBrowser().ensureTab()
            selectTab(InfotainmentTab.BROWSER)
        }
        list += carPlayTile(glyphTile("#FF6B35", R.drawable.ic_pd_radio), if (isAr) "الراديو" else "Radio") {
            selectTab(InfotainmentTab.MEDIA)
        }
        list += carPlayTile(glyphTile("#636366", R.drawable.ic_pd_settings), if (isAr) "الإعدادات" else "Settings") {
            selectTab(InfotainmentTab.SETTINGS)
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

    /** White icon and word on dark map glass: the coloured icons were hard to see on the day map (owner 2026-12-03). */
    private fun chip(icon: Int, label: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = glassBg(this, 20f, strong = true)
            contentDescription = label
            addView(ImageView(context).apply { setImageResource(icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(27f), dp(27f)))
            addView(kit.text(label, 16f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; includeFontPadding = false; setPadding(0, dp(3f), 0, 0) })
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(3f), 0, dp(3f), 0) }
            setOnClickListener { onClick() }
        }

    /** Builds the Chrome-style browser the first time it is needed, under the overlays. */
    private fun ensureBrowser(): ChromeBrowserPanel {
        browser?.let { return it }
        val b = ChromeBrowserPanel(kit, settingsProvider().language == AppLanguage.AR, keyboardController, videoAllowed = {
            if (videoLocked()) showVideoLocked()
            !videoLocked()
        }, onVideoFullscreen = { on -> dockRow.visibility = if (on) View.GONE else View.VISIBLE }, onMessage = { showTransientBanner(it) }).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        browser = b
        contentPaneRoot.addView(b, 1)
        return b
    }

    private fun buildAppsPanel() {
        appsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // Real-time App Filter Search Bar wired to global Arabic/English pop-up keyboard
        etAppsSearch = EditText(context).apply {
                typeface = CarType.regular(context)
            hint = context.getString(R.string.car_apps_search_hint)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            showSoftInputOnFocus = false
            background = kit.searchBg(this, 21f)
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
        val appsLp = etAppsSearch.layoutParams
        appsContainer.addView(kit.withMic(etAppsSearch, if (settingsProvider().language == AppLanguage.AR) "بحث صوتي" else "Voice search", 32f) { keyboardController.dictateInto(etAppsSearch) }, appsLp)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            clipToPadding = false
            setPadding(0, 0, 0, dp(28f))
            isVerticalScrollBarEnabled = false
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
                typeface = CarType.regular(context)
            setTextColor(Color.parseColor(Cp.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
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
        val isAr = settingsProvider().language == AppLanguage.AR
        notificationsContainer = GlassNotificationsPanel(
            kit, isAr,
            onVoiceReply = { n -> startVoiceReply(n, isAr) },
            onTypeReply = { n -> openGlobalKeyboardReply(n, isAr) },
            onBanner = { showTransientBanner(it) },
        ).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
    }

    /**
     * Compact floating Heads-Up notification strip (max 84 dp tall, 2 lines max) positioned at the
     * top safe inset so it never obscures the speedometer or center map route.
     */
    private fun buildSafetyBannerOverlay() {
        safetyBannerCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = kit.floatingGlass(this, 22f)
            elevation = dpF(10f)
            setPadding(dp(18f), dp(8f), dp(8f), dp(8f))
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply {
                setMargins(dp(8f), 0, dp(8f), dp(8f))
            }
        }
        tvSafetyBanner = TextView(context).apply {
                typeface = CarType.regular(context)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnBannerAction = compactButton("") {
            val action = bannerAction ?: return@compactButton
            closeBanner()
            action.run()
        }.apply {
            visibility = View.GONE
            minHeight = dp(60f)
            minimumHeight = dp(60f)
            minWidth = dp(96f)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
        }
        val btnDismiss = kit.iconButton(R.drawable.ic_pd_close, 60f) { closeBanner() }.apply { contentDescription = if (kitArabic()) "إغلاق" else "Close" }
        safetyBannerCard.addView(tvSafetyBanner)
        safetyBannerCard.addView(btnBannerAction)
        safetyBannerCard.addView(btnDismiss)
        contentPaneRoot.addView(safetyBannerCard)
    }

    private fun kitArabic() = settingsProvider().language == AppLanguage.AR

    private fun cancelReply() {
        pendingReply?.let { mainHandler.removeCallbacks(it) }
        pendingReply = null
        reply = null
        voiceTargetKey = null
        voicePartialText = ""
        voiceDictation.stop()
        NotificationBridge.clearHeadsUp()
        mainHandler.post { syncUi() }
    }

    private fun closeBanner() {
        activeBannerText = null
        bannerAction = null
        safetyBannerCard.visibility = View.GONE
    }

    private fun selectTab(tab: InfotainmentTab) {
        val changed = activeTab != tab
        if (changed) {
            keyboardController.hide()
        }
        activeTab = tab
        fun vis(t: InfotainmentTab) = if (tab == t) View.VISIBLE else View.GONE
        cockpitContainer.visibility = vis(InfotainmentTab.COCKPIT)
        browser?.visibility = vis(InfotainmentTab.BROWSER)
        appsContainer.visibility = vis(InfotainmentTab.APPS)
        notificationsContainer.visibility = vis(InfotainmentTab.NOTIFICATIONS)
        mediaPanel.visibility = vis(InfotainmentTab.MEDIA)
        settingsPanel.visibility = vis(InfotainmentTab.SETTINGS)
        phonePanel.visibility = vis(InfotainmentTab.PHONE)
        weatherPanel.visibility = vis(InfotainmentTab.WEATHER)
        if (tab == InfotainmentTab.WEATHER && changed) weatherPanel.open(telemetryRepository.state.value.weather)
        if (tab == InfotainmentTab.PHONE) phonePanel.find("")
        if (tab != InfotainmentTab.COCKPIT) setMapFullscreen(false)
        if (tab != InfotainmentTab.BROWSER) browser?.exitVideo()
        if (tab == InfotainmentTab.SETTINGS) settingsPanel.refresh()
        if (tab == InfotainmentTab.MEDIA) mediaPanel.bind(dev.drivebridge.app.radio.RadioEngine.state.value, mediaController.state.value)

        dockTabItems.forEach { (t, item) -> styleDockActive(item, t == tab) }
        if (changed) openScreen(tab)
        syncUi()
    }

    /** A screen opens like an app in CarPlay: from slightly smaller and clear to full, with a soft spring. */
    private fun openScreen(tab: InfotainmentTab) {
        val v: View = when (tab) {
            InfotainmentTab.COCKPIT -> cockpitContainer
            InfotainmentTab.BROWSER -> browser ?: return
            InfotainmentTab.APPS -> appsContainer
            InfotainmentTab.NOTIFICATIONS -> notificationsContainer
            InfotainmentTab.MEDIA -> mediaPanel
            InfotainmentTab.SETTINGS -> settingsPanel
            InfotainmentTab.PHONE -> phonePanel
            InfotainmentTab.WEATHER -> weatherPanel
            else -> return
        }
        v.animate().cancel()
        if (!Motion.enabled || !isAttachedToWindow) {
            v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f
            return
        }
        v.alpha = 0f
        v.scaleX = 0.96f
        v.scaleY = 0.96f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Motion.ARRIVE_MS).setInterpolator(Motion.spring).start()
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
        showCarState(isAr)
        updateSearchChips()

        checkNight()
        if (videoLocked() && browser?.exitVideo() == true) showVideoLocked()
        applyBezelAndRailGeometry(railOnRight())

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
        if (System.currentTimeMillis() - issuesAt > 3_000L) { // asks the system, so not on every tick
            issuesAt = System.currentTimeMillis()
            // Always shown, like the owner's reference: faint when off or unknown.
            btGlyph.level = bluetoothLink()
            signalGlyph.level = signalBars()
        }
        val notifs = NotificationBridge.notifications.value
        messagesPill.visibility = if (notifs.isEmpty()) View.GONE else View.VISIBLE
        tvAmPm.setIfChanged(
            if (dev.drivebridge.app.dashboard.DashboardPrefs.current.clock24h) ""
            else if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < 12) (if (isAr) "ص" else "AM") else (if (isAr) "م" else "PM"),
        )
        messagesPill.contentDescription = if (isAr) "الرسائل: ${notifs.size}" else "Messages: ${notifs.size}"
        tvBellBadge.setIfChanged(if (notifs.size > 9) "9+" else notifs.size.toString())

        // 2. Status card: brand line, speed limit, drive status, tiles
        tvBrandSub.setIfChanged(
            when {
                telemetry.isDeadReckoning -> if (isAr) "تقدير السرعة (بدون GPS)" else "Dead reckoning"
                telemetry.hasGpsFix -> if (isAr) "دقة الموقع ${telemetry.accuracyMeters.roundToInt()} م" else "GPS ±${telemetry.accuracyMeters.roundToInt()}m"
                !telemetry.locationPermissionGranted -> if (isAr) "الموقع متوقف" else "Location off"
                else -> if (isAr) "جارٍ تحديد الموقع…" else "Finding GPS…"
            },
        )
        val lat = telemetry.latitude
        val lng = telemetry.longitude
        // Road speed limit, radar and trip come from the road-safety engine (OSM, cached, offline-capable).
        val road = dev.drivebridge.app.safety.RoadSafetyEngine.state.value
        tripMeters = road.tripMeters
        val limit = road.limitKmh
        val over = road.overLimit
        val guessed = road.limitSource == dev.drivebridge.app.safety.LimitSource.ESTIMATE
        listOf(speedLimitBadge, mapLimitBadge).forEach {
            it.limitKmh = limit
            it.estimated = guessed
            it.overLimit = over
        }
        overspeedFrame.active = over
        mapSpeedTv.setIfChanged("$displaySpeed")
        mapSpeedTv.setTextColor(if (over) Color.parseColor(dev.drivebridge.app.dashboard.Tokens.DANGER) else Color.WHITE)
        val ongoing = NotificationBridge.call.value?.takeIf { !it.ringing }
        tvDriveStatus.setIfChanged(
            when {
                over -> if (isAr) "خفّف السرعة: الحد $limit" else "Slow down: limit $limit"
                ongoing != null -> (if (isAr) "مكالمة: " else "Call: ") + "\u2068${ongoing.name}\u2069 · " + callClock(System.currentTimeMillis() - ongoing.sinceMs)
                speedKmh < 3 -> if (isAr) "السيارة متوقفة" else "Parked"
                road.roadName.isNotBlank() -> road.roadName
                else -> if (isAr) "قيادة آمنة" else "Driving safely"
            },
        )
        if (over != driveStatusOver) {
            driveStatusOver = over
            tvDriveStatus.setTextColor(Color.WHITE)
            tvDriveStatus.background = if (over) roundedBg("#C4001A", dpF(14f)) else null
        }
        // A widget without a value is hidden, never "--" (owner 1.27.0).
        val wx = telemetry.weather
        weatherCard.visibility = if (wx == null) View.GONE else View.VISIBLE
        if (wx != null) {
            tvTileTemp.setIfChanged("${wx.temperatureC.roundToInt()}°")
            tvWxCondition.setIfChanged(if (isAr) wx.conditionAr else wx.conditionEn)
            weatherGlyph.kind = wx.iconKey
            if (weatherDay != wx.isDay) { weatherDay = wx.isDay; weatherCard.background = skyBg(wx.isDay) }
        }
        tvTileTrip.setIfChanged(
            if (tripMeters < 1000) "${tripMeters.roundToInt()} ${if (isAr) "م" else "m"}"
            else String.format(Locale.US, "%.1f %s", tripMeters / 1000.0, if (isAr) "كم" else "km"),
        )
        batteryBar.percent = telemetry.batteryPercent
        batteryBar.charging = telemetry.isCharging
        batteryBar.visibility = if (telemetry.batteryPercent >= 0) View.VISIBLE else View.GONE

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
        naylHeader?.bind(displaySpeed, unitLabel, speedLimitBadge.limitKmh, speedLimitBadge.overLimit, speedLimitBadge.estimated, tvDriveStatus.text, telemetry.batteryPercent, telemetry.isCharging)
        liveMapView.updateLocation(dev.drivebridge.app.safety.RoadSafetyEngine.onRoad(telemetry), isAr)
        bindMapCameras(telemetry.latitude, telemetry.longitude)
        bindNavigation()
        waitingFor?.let { home ->
            if (telemetry.latitude != null) {
                waitingFor = null
                goSaved(home)
            }
        }
        waitingPlace?.let { p ->
            if (telemetry.latitude != null) {
                waitingPlace = null
                routeTo(p, isAr)
            }
        }

        // 4. Media card (phone media or internet radio) + media screen
        bindMediaCard(media, isAr)
        if (activeTab == InfotainmentTab.MEDIA) mediaPanel.bind(dev.drivebridge.app.radio.RadioEngine.state.value, mediaController.state.value)

        // 5. Active drawers
        if (activeTab == InfotainmentTab.APPS) {
            bindAppsDrawerIfChanged(appsRepository.apps.value, isAr)
        }
        if (activeTab == InfotainmentTab.NOTIFICATIONS) {
            notificationsContainer.bind(
                notifs,
                if (isAr) settings.customQuickRepliesAr else settings.customQuickRepliesEn,
                NotificationBridge.isNotificationAccessEnabled(context),
                if (isDictating || voicePartialText.isNotBlank()) voicePartialText else null,
            )
        }

        // 6. A call or a new message takes the drive card's place for a while (messages not over the keyboard or their own screen)
        bindAlertCard()

        // 7. Safety / Multi-display transient banner
        val now = System.currentTimeMillis()
        if (activeBannerText != null && now < bannerExpireAtMs && !keyboardController.state.value.isVisible) {
            safetyBannerCard.visibility = View.VISIBLE
            tvSafetyBanner.text = activeBannerText
            btnBannerAction.visibility = if (bannerAction != null) View.VISIBLE else View.GONE
            bannerAction?.let { btnBannerAction.setIfChanged(it.label) }
        } else if (media.lastSafetyPausedApp != null && !keyboardController.state.value.isVisible) {
            safetyBannerCard.visibility = View.VISIBLE
            tvSafetyBanner.text = if (isAr) {
                "سلامة القيادة: تم إيقاف ${media.lastSafetyPausedApp} تلقائيًا لتجاوز السرعة ${settings.drivingSafetySpeedKmh} كم/س"
            } else {
                "Driving Safety: Paused ${media.lastSafetyPausedApp} above ${settings.drivingSafetySpeedKmh} km/h"
            }
            btnBannerAction.visibility = View.GONE
        } else {
            if (activeBannerText != null && now >= bannerExpireAtMs) {
                activeBannerText = null
                bannerAction = null
            }
            safetyBannerCard.visibility = View.GONE
        }
    }


    /** Camera icons on the map (owner 1.25.2, like Radarbot): within 6 km, refreshed every 300 m or 20 s, and at once when the warned camera changes. */
    private fun bindMapCameras(lat: Double?, lng: Double?) {
        val on = dev.drivebridge.app.dashboard.DashboardPrefs.current.radarEnabled
        val alertId = dev.drivebridge.app.safety.RoadSafetyEngine.state.value.radar?.point?.id
        if (!on || lat == null || lng == null) {
            if (camsAt != null) liveMapView.setCameras(emptyList(), null)
            camsAt = null
            return
        }
        val now = System.currentTimeMillis()
        val moved = camsAt?.let { (a, b) -> FloatArray(1).also { android.location.Location.distanceBetween(a, b, lat, lng, it) }[0] } ?: Float.MAX_VALUE
        if (moved < 300f && now - camsAtMs < 20_000L && alertId == lastMapAlertId) return
        camsAt = lat to lng
        camsAtMs = now
        lastMapAlertId = alertId
        liveMapView.setCameras(dev.drivebridge.app.safety.RoadSafetyEngine.camerasNear(lat, lng, 6_000.0), alertId)
    }


    private fun bindAlertCard() {
        val call = NotificationBridge.call.value
        // Home: the alert takes the drive card's place. Any other screen (or the full-screen map): a wide bar at the
        // bottom of the screen area, and the screen makes room for it (owner 1.25.2: the card covered other screens).
        val here = activeTab == InfotainmentTab.COCKPIT && widgetsColumn.visibility == VISIBLE
        callCard.setWide(!here)
        radarCard.setWide(!here)
        messageCard.setWide(!here)
        messageCard.island = !here && reply == null
        // The call card stays for the whole call, ringing or talking (owner 2026-12-03: mic, volume and end always at hand).
        val showCall = call != null
        callCard.bind(if (showCall) call else null)
        // A camera ahead takes the place for its five seconds, but never from a call or a reply about to go.
        radarCard.bind(if (showCall || reply != null) null else dev.drivebridge.app.safety.RoadSafetyEngine.state.value)
        val radar = radarCard.visibility == VISIBLE
        val quiet = showCall || radar || ((keyboardController.state.value.isVisible || activeTab == InfotainmentTab.NOTIFICATIONS) && reply == null)
        if (quiet) messageCard.hide(keepTime = radar) else messageCard.bind(NotificationBridge.latestHeadsUp.value, reply)
        val card = listOf(callCard, radarCard, messageCard).firstOrNull { it.visibility == VISIBLE }
        // A camera covers only the speed widget, the size of it exactly, so the next turn under it stays in view
        // (owner 2026-12-07); calls and messages need the room of the whole drive card.
        val small = card === radarCard
        driveCard.visibility = if (card != null && here && !small) INVISIBLE else VISIBLE
        speedWidget.visibility = if (card != null && here && small) INVISIBLE else VISIBLE
        // The speed is shown once: in the drive card, or on the map while that card is covered or hidden.
        // Nayl: a camera card shows the speed itself, so the map pill is only for calls and messages.
        speedPill.visibility = if ((card != null && !(nayl() && small)) || mapFullscreen) VISIBLE else GONE
        if (card != null && here) placeAlertCard(card)
        // Nayl (owner round 4): a call on another screen is an island at the top too, with all its buttons.
        val island = !here && ((card === messageCard && messageCard.island) || (card === callCard && nayl()))
        if (card != null && island) { hideBar(); if (islandCard !== card) hideIsland(); showIsland(card) }
        else { hideIsland(); if (card != null && !here) showBar(card) else hideBar() }
    }

    private var islandUp = false
    private var islandCard: View? = null

    /**
     * Item 32: top centre, 8 dp down; slides down 24 dp with a fade (180 ms). Nothing else moves. A message is at most
     * 420 dp wide; a call keeps the wide bar's layout and height (every button) and is at most 680 dp wide.
     */
    private fun showIsland(card: View) {
        val root = contentPaneRoot
        if (root.width == 0) return
        val call = card === callCard
        val w = minOf(root.width - dp(32f), dp(if (call) 680f else 420f))
        setCardPlace(card, w, if (call) barHeight else dp(messageCard.islandHeightDp), (root.width - w) / 2, dp(8f))
        if (islandUp) return
        islandUp = true
        islandCard = card
        card.animate().cancel()
        if (Motion.enabled) {
            card.alpha = 0f
            card.translationY = -dp(24f).toFloat()
            card.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        } else { card.alpha = 1f; card.translationY = 0f }
    }

    /** Leaves upwards over 160 ms (a picture of it, as the card itself is already hidden). */
    private fun hideIsland() {
        if (!islandUp) return
        islandUp = false
        val old = islandCard ?: messageCard
        islandCard = null
        old.translationY = 0f
        if (!Motion.enabled || old.width == 0 || old.height == 0) return
        runCatching {
            val shot = android.graphics.Bitmap.createBitmap(old.width, old.height, android.graphics.Bitmap.Config.ARGB_8888)
            old.draw(android.graphics.Canvas(shot))
            val ghost = android.widget.ImageView(context).apply { setImageBitmap(shot) }
            val lp = old.layoutParams as LayoutParams
            contentPaneRoot.addView(ghost, LayoutParams(lp.width, lp.height, Gravity.TOP or Gravity.LEFT).apply { leftMargin = lp.leftMargin; topMargin = lp.topMargin })
            ghost.animate().translationY(-dp(24f).toFloat()).alpha(0f).setDuration(160).withEndAction { contentPaneRoot.removeView(ghost); shot.recycle() }.start()
        }
    }

    /** Exactly over the drive card on the home screen. */
    private fun placeAlertCard(card: View) {
        val root = contentPaneRoot
        val under = if (card === radarCard) speedWidget else driveCard
        if (under.width > 0) {
            drivePlace.set(0, 0, under.width, under.height)
            root.offsetDescendantRectToMyCoords(under, drivePlace)
        }
        if (drivePlace.isEmpty || root.width == 0) return
        card.translationY = 0f
        setCardPlace(card, drivePlace.width(), drivePlace.height(), drivePlace.left, drivePlace.top)
    }

    private fun setCardPlace(card: View, w: Int, h: Int, x: Int, y: Int) {
        val lp = card.layoutParams as LayoutParams
        if (lp.width != w || lp.height != h || lp.leftMargin != x || lp.topMargin != y) {
            lp.width = w
            lp.height = h
            lp.leftMargin = x
            lp.topMargin = y.coerceAtLeast(0)
            card.layoutParams = lp
        }
    }

    private val barHeight: Int get() = dp(92f)
    private val barGap: Int get() = dp(10f)

    private fun showBar(card: View) {
        val root = contentPaneRoot
        if (root.width == 0) return
        val h = barHeight
        setCardPlace(card, root.width, h, 0, root.height - h)
        if (barCard === card) return
        val first = barCard == null
        barCard = card
        card.animate().cancel()
        if (Motion.enabled) {
            card.alpha = 0f
            card.translationY = if (first) h.toFloat() else h * 0.35f
            card.animate().alpha(1f).translationY(0f).setDuration(Motion.ARRIVE_MS).setInterpolator(Motion.spring).start()
        } else {
            card.alpha = 1f
            card.translationY = 0f
        }
        resizeScreens(h + barGap)
    }

    private fun hideBar() {
        val old = barCard ?: return
        barCard = null
        // The bar's own view is already hidden (or back on the home card): a picture of it slides down instead.
        if (Motion.enabled && old.visibility != VISIBLE && old.width > 0 && old.height > 0) runCatching {
            val shot = android.graphics.Bitmap.createBitmap(old.width, old.height, android.graphics.Bitmap.Config.ARGB_8888)
            old.draw(android.graphics.Canvas(shot))
            val ghost = android.widget.ImageView(context).apply { setImageBitmap(shot) }
            val lp = old.layoutParams as LayoutParams
            contentPaneRoot.addView(ghost, LayoutParams(lp.width, lp.height, Gravity.TOP or Gravity.LEFT).apply { leftMargin = lp.leftMargin; topMargin = lp.topMargin })
            ghost.animate().translationY(lp.height.toFloat()).alpha(0f).setDuration(Motion.LEAVE_MS).setInterpolator(Motion.easeIn)
                .withEndAction { contentPaneRoot.removeView(ghost); shot.recycle() }.start()
        }
        resizeScreens(0)
    }

    /** The screens' room at the bottom, eased: they shrink for the bar and grow back after it. */
    private fun resizeScreens(target: Int) {
        if (target == barInset && barAnim == null) return
        barAnim?.cancel()
        val from = contentPaneRoot.paddingBottom
        barInset = target
        if (from == target || !Motion.enabled) {
            contentPaneRoot.setPadding(0, 0, 0, target)
            barAnim = null
            return
        }
        barAnim = android.animation.ValueAnimator.ofInt(from, target).apply {
            duration = Motion.RESIZE_MS
            interpolator = Motion.easeOut
            addUpdateListener { contentPaneRoot.setPadding(0, 0, 0, it.animatedValue as Int) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (barAnim === animation) barAnim = null }
            })
            start()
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

    private fun volumePercent(): String = runCatching {
        val max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        "${(cur * 100) / max}%"
    }.getOrDefault("--")

    private fun radioMode(): Boolean = dev.drivebridge.app.dashboard.DashboardPrefs.current.mediaSourceRadio

    private fun bindMediaCard(media: MediaPlaybackState, isAr: Boolean) {
        val r = dev.drivebridge.app.radio.RadioEngine.state.value
        val content = when {
            radioMode() -> NowPlayingCard.Content(
                title = r.station?.name ?: if (isAr) "راديو الإنترنت" else "Internet radio",
                subtitle = when {
                    r.isBuffering -> if (isAr) "جارٍ التحميل…" else "Buffering…"
                    r.error != null -> if (isAr) "توقف البث، اضغط تشغيل" else "Stream stopped, tap play"
                    r.nowPlaying.isNotBlank() -> r.nowPlaying
                    r.station == null -> if (isAr) "اختر محطة" else "Pick a station"
                    else -> ""
                },
                source = if (isAr) "بث مباشر" else "Live",
                playing = r.isPlaying, logoUrl = r.station?.logoUrl.orEmpty(), radio = true,
            )
            media.needsNotificationAccess -> NowPlayingCard.Content(
                title = if (isAr) "فعّل قراءة الإشعارات" else "Turn on notification access",
                subtitle = if (isAr) "للتحكم في الوسائط من هنا" else "To control media from here",
                source = "", playing = false, idle = true,
            )
            !media.hasActiveSession && media.lastTitle.isNotBlank() -> NowPlayingCard.Content(
                title = media.lastTitle, subtitle = media.lastArtist,
                source = media.lastApp, playing = false,
            )
            !media.hasActiveSession -> NowPlayingCard.Content(
                title = if (isAr) "لا يوجد تشغيل" else "Not playing",
                subtitle = if (isAr) "اختر تطبيقًا للبدء" else "Pick an app to start",
                source = "", playing = false, idle = true,
            )
            else -> NowPlayingCard.Content(
                title = media.title.ifBlank { media.appName },
                subtitle = media.artist.ifBlank { media.album },
                source = media.appName + if (media.sessions.size > 1) "  ${media.activeIndex + 1}/${media.sessions.size}" else "",
                playing = media.isPlaying, art = media.albumArt,
                progress = if (media.durationMs > 0L) media.estimatedPositionMs().toFloat() / media.durationMs else null,
            )
        }
        mediaCard.bind(content)
        // Nayl: the same bubble as over Android Auto, under the battery (owner 2026-12-08: a fixed player made the map small).
        naylMedia?.bind(dev.drivebridge.app.radio.RadioEngine.state.value, media)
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
                typeface = CarType.regular(context)
                text = if (appsSearchQuery.isNotBlank()) {
                    if (isAr) "لا توجد تطبيقات مطابقة لـ «$appsSearchQuery»" else "No installed apps match \"$appsSearchQuery\""
                } else {
                    if (isAr) "جارٍ تحميل التطبيقات المثبتة…" else "Loading installed apps…"
                }
                setTextColor(Color.parseColor("#9CB2C9"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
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

    private fun startVoiceReply(notif: CarNotification, isAr: Boolean) {
        voiceTargetKey = notif.key
        voicePartialText = ""
        pendingReply?.let { mainHandler.removeCallbacks(it) }
        pendingReply = null
        reply = ReplyState(notif.sender, "…")
        voiceDictation.startListening(
            arabicLocale = isAr,
            onListeningChanged = { listening ->
                isDictating = listening
                syncUi()
            },
            onPartialResult = { partial ->
                voicePartialText = partial
                if (voiceTargetKey != null) reply = ReplyState(notif.sender, partial)
                syncUi()
            },
            onFinalResult = { text ->
                val targetKey = voiceTargetKey
                voiceTargetKey = null
                voicePartialText = ""
                // Item 42: nothing goes by itself. The words land in the reply field (editable, mic to add more), sent with Send.
                reply = null
                syncUi()
                if (targetKey != null) openGlobalKeyboardReply(notif, isAr, initial = text)
            },
            onError = { err ->
                voiceTargetKey = null
                voicePartialText = ""
                reply = null
                showTransientBanner(err)
            },
        )
    }

    /** Read back first, then sent unless the driver cancels; never sent from a screen the driver cannot see. */
    private fun confirmReply(key: String, to: String, text: String, isAr: Boolean) {
        val waitMs = replyWaitMs(text)
        reply = ReplyState(to, text, System.currentTimeMillis() + waitMs, waitMs)
        syncUi()
        dev.drivebridge.app.safety.RoadSafetyEngine.readAloud(if (isAr) "سأرسل: $text" else "Sending: $text")
        lateinit var send: Runnable
        send = Runnable {
            if (pendingReply !== send) return@Runnable // cancelled
            val seen = isShown && messageCard.visibility == View.VISIBLE
            val ok = seen && NotificationBridge.sendDirectReply(context, key, text)
            cancelReply()
            showTransientBanner(
                when {
                    ok -> "${context.getString(R.string.car_reply_sent)}: $text"
                    !seen -> if (isAr) "لم يُرسل الرد لأن الشاشة تغيّرت" else "Reply not sent: the screen changed"
                    else -> context.getString(R.string.car_reply_failed)
                },
            )
        }
        pendingReply = send
        mainHandler.postDelayed(send, waitMs)
    }

    private fun openGlobalKeyboardReply(notif: CarNotification, isAr: Boolean, initial: String = "") {
        val hint = if (isAr) "رد على ${notif.sender}…" else "Reply to ${notif.sender}…"
        keyboardController.openCallbackSession(
            initialText = initial,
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
                typeface = CarType.regular(context)
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = CarType.bold(context)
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
        const val MAP_CONTROLS_MS = 5_000L
        /** The dock's width: icons only since 1.27.0 (was 86 with names). */
        const val DOCK_DP = 84f
        /** Height of the dock lying along the bottom in the Nayl style. */
        const val NAYL_BAR_DP = 72f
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
        typeface = CarType.bold(context)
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
        typeface = CarType.bold(context)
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
        val changed = speedVal != speedValue || unitStr != unitLabel || maxSpeed != maxScale || arabic != isArabic
        this.speedVal = speedValue
        this.unitStr = unitLabel
        this.maxSpeed = maxScale
        this.telemetry = telemetry
        this.odoKm = odometerKm
        this.lampsOn = headlampsOn
        this.arabic = isArabic
        if (changed) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Clean dial like the web design: 270° track, red top zone, cyan progress, one big number.
        val radius = minOf(w * 0.46f, h * 0.47f)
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

        speedPaint.typeface = CarType.bold(context)
        subPaint.typeface = CarType.regular(context)
        speedPaint.textSize = (radius * if (speedVal >= 100) 0.80f else 0.92f).coerceIn(44f, 120f)
        canvas.drawText("$speedVal", cx, cy + speedPaint.textSize * 0.28f, speedPaint)
        subPaint.textSize = (radius * 0.24f).coerceIn(17f, 28f)
        subPaint.color = Color.parseColor(Pd.TEXT_2)
        val unit = if (arabic && !unitStr.contains("mph", ignoreCase = true)) "كم/س" else unitStr
        canvas.drawText(unit, cx, cy + radius * 0.66f, subPaint)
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

    /** Turns OpenStreetMap's light tiles into a night map. */
    private val nightPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(
            floatArrayOf(
                -0.75f, 0f, 0f, 0f, 205f,
                0f, -0.72f, 0f, 0f, 210f,
                0f, 0f, -0.62f, 0f, 215f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }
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
        textSize = 22f
        typeface = CarType.regular(context)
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
        typeface = CarType.bold(context)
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
                    canvas.drawBitmap(bmp, null, dst, nightPaint)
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
            poiPaint.color = Color.parseColor(p.kind?.color ?: Pd.RED)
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
                if (isArabic) "صلاحية الموقع غير ممنوحة" else "Location permission is off"
            else ->
                if (isArabic) "جارٍ البحث عن إشارة GPS…" else "Acquiring live GPS fix…"
        }
        canvas.drawText(msg, w * 0.43f, h * 0.5f, textPaint)
    }

    companion object {
        private const val TILE_SIZE_PX = 256
    }
}
