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

    // Root shell (Horizontal: Content Pane + 68 dp Vertical Rail)
    private lateinit var rootRow: LinearLayout
    private lateinit var contentPaneRoot: FrameLayout
    private lateinit var sideRail: LinearLayout

    // Top status bar widgets
    private lateinit var tvClock: TextView
    private lateinit var tvWeather: TextView
    private lateinit var tvStatusPills: TextView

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
    private lateinit var liveMapView: LiveOsmMapView
    private lateinit var etMapSearch: EditText
    private lateinit var ivAlbumArt: ImageView
    private lateinit var tvMediaApp: TextView
    private lateinit var tvMediaTitle: TextView
    private lateinit var tvMediaArtist: TextView
    private lateinit var pbMediaProgress: ProgressBar
    private lateinit var btnMediaPlayPause: Button
    private lateinit var btnMediaSwitch: Button

    // Heads-up, safety banner & global bilingual pop-up keyboard
    private lateinit var headsUpCard: LinearLayout
    private lateinit var tvHeadsUpSender: TextView
    private lateinit var tvHeadsUpBody: TextView
    private lateinit var headsUpQuickReplyRow: LinearLayout
    private lateinit var safetyBannerCard: LinearLayout
    private lateinit var tvSafetyBanner: TextView
    private lateinit var btnSafetyPhoneFallback: Button
    private lateinit var keyboardPopupView: DashboardKeyboardPopupView

    // Persistent 68 dp side rail widgets
    private lateinit var btnRailHome: Button
    private lateinit var btnRailBrowser: Button
    private lateinit var btnRailApps: Button
    private lateinit var btnRailNotifs: Button
    private lateinit var btnRailAa: Button
    private lateinit var tvRailClockSpeed: TextView

    private val refreshTick = object : Runnable {
        override fun run() {
            syncUi()
            mainHandler.postDelayed(this, 160L)
        }
    }

    init {
        setBackgroundColor(Color.parseColor("#060B13"))
        buildLayout()
    }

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
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.post(refreshTick)
    }

    override fun onDetachedFromWindow() {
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

        rootRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // Content Pane (everything except the 68 dp side rail; hosts the pop-up keyboard too)
        contentPaneRoot = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }

        val mainCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // 1. Compact Automotive Top Status Bar (Clock, Weather, GPS/Network/Battery)
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg("#0C1524", dpF(12f))
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(8f)
            }
        }
        tvClock = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
        }
        tvWeather = TextView(context).apply {
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
        }
        tvStatusPills = TextView(context).apply {
            setTextColor(Color.parseColor("#B5C7DC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.END
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f)
        }
        topBar.addView(tvClock)
        topBar.addView(tvWeather)
        topBar.addView(tvStatusPills)
        mainCol.addView(topBar)

        // 2. Center Active Pane Host (Cockpit 60/40, Browser, Apps, Notifications)
        val centerFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        buildCockpitPanel()
        buildBrowserPanel()
        buildAppsPanel()
        buildNotificationsPanel()

        centerFrame.addView(cockpitContainer)
        centerFrame.addView(browserContainer)
        centerFrame.addView(appsContainer)
        centerFrame.addView(notificationsContainer)
        mainCol.addView(centerFrame)

        contentPaneRoot.addView(mainCol)

        // 3. Floating Overlays inside content pane (never blocking the 68 dp side rail!)
        buildHeadsUpOverlay()
        buildSafetyBannerOverlay()

        // 4. Global Bilingual Pop-Up Keyboard Overlay (respects rail & bezel safe margins)
        keyboardPopupView = DashboardKeyboardPopupView(
            context = context,
            controller = keyboardController,
            voiceDictation = voiceDictation,
            uiScale = uiScale,
        ).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        contentPaneRoot.addView(keyboardPopupView)

        // 5. Persistent 68 dp Vertical Side Navigation Rail
        sideRail = buildSideRail()

        lastRailOnRight = settingsProvider().isRailOnRight()
        attachContentAndRailOrder(lastRailOnRight)
        addView(rootRow)

        selectTab(InfotainmentTab.COCKPIT)
    }

    private fun attachContentAndRailOrder(railOnRight: Boolean) {
        rootRow.removeAllViews()
        val railLp = LinearLayout.LayoutParams(
            uiScale.railWidthPx,
            LinearLayout.LayoutParams.MATCH_PARENT,
        ).apply {
            if (railOnRight) marginStart = uiScale.spacingPx else marginEnd = uiScale.spacingPx
        }
        sideRail.layoutParams = railLp
        if (railOnRight) {
            rootRow.addView(contentPaneRoot)
            rootRow.addView(sideRail)
        } else {
            rootRow.addView(sideRail)
            rootRow.addView(contentPaneRoot)
        }
    }

    private fun applyBezelAndRailGeometry(railOnRight: Boolean) {
        val inset = uiScale.bezelInsetPx
        setPadding(inset, inset, inset, inset)
        if (railOnRight != lastRailOnRight) {
            lastRailOnRight = railOnRight
            attachContentAndRailOrder(railOnRight)
        } else if (::sideRail.isInitialized) {
            val lp = sideRail.layoutParams as? LinearLayout.LayoutParams
            if (lp != null && lp.width != uiScale.railWidthPx) {
                lp.width = uiScale.railWidthPx
                sideRail.layoutParams = lp
            }
        }
    }

    /**
     * 60/40 landscape home cockpit split:
     * - 60% Live OSM Map pane with integrated Destination Search input (global keyboard wired)
     * - 40% Right/left telemetry stack: top Speedometer + G-Force; bottom Live MediaSession player
     */
    private fun buildCockpitPanel() {
        cockpitContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // 60% Primary Pane: Live OSM Map + Quick Map Search Bar + Zoom Controls
        val mapCard = FrameLayout(context).apply {
            background = roundedBg("#101A2A", dpF(16f))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.5f).apply {
                marginEnd = uiScale.spacingPx
            }
        }
        liveMapView = LiveOsmMapView(context, tileCache).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        mapCard.addView(liveMapView)

        // Map Search Bar (opens global bilingual pop-up keyboard in SEARCH mode)
        etMapSearch = EditText(context).apply {
            hint = context.getString(R.string.car_map_search_hint)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            showSoftInputOnFocus = false
            background = roundedBg("#DD0B1525", dpF(12f), strokeColor = "#253D5E")
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(42f),
                Gravity.TOP,
            ).apply {
                setMargins(dp(10f), dp(10f), dp(10f), 0)
            }
        }
        keyboardController.attachEditText(
            editText = etMapSearch,
            inputMode = KeyboardInputMode.SEARCH,
            actionKind = KeyboardActionKind.SEARCH,
            hint = context.getString(R.string.car_map_search_hint),
            onSubmit = { query ->
                val trimmed = query.trim()
                if (trimmed.isNotEmpty()) {
                    openBrowserWithQuery("https://www.google.com/maps/search/?api=1&query=${Uri.encode(trimmed)}")
                }
            },
        )
        mapCard.addView(etMapSearch)

        val zoomCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.BOTTOM).apply {
                setMargins(0, 0, dp(10f), dp(10f))
            }
        }
        val zoomSize = dp(48f)
        zoomCol.addView(compactButton("+") { liveMapView.adjustZoom(1) }.apply {
            layoutParams = LinearLayout.LayoutParams(zoomSize, zoomSize).apply { bottomMargin = dp(6f) }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        })
        zoomCol.addView(compactButton("−") { liveMapView.adjustZoom(-1) }.apply {
            layoutParams = LinearLayout.LayoutParams(zoomSize, zoomSize)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        })
        mapCard.addView(zoomCol)
        cockpitContainer.addView(mapCard)

        // 40% Secondary Stack: Top Speedometer + Dynamics, Bottom MediaSession Player
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
        }

        speedGaugeView = LiveSpeedGaugeView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.18f,
            ).apply {
                bottomMargin = uiScale.spacingPx
            }
        }
        rightCol.addView(speedGaugeView)

        val mediaCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#101A2A", dpF(16f))
            setPadding(uiScale.cardPaddingPx, dp(8f), uiScale.cardPaddingPx, dp(8f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                0.88f,
            )
        }
        val mediaTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        ivAlbumArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg("#1C2C43", dpF(10f))
            layoutParams = LinearLayout.LayoutParams(dp(52f), dp(52f)).apply { marginEnd = dp(8f) }
        }
        val mediaMeta = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvMediaApp = TextView(context).apply {
            setTextColor(Color.parseColor("#14E0C5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tvMediaTitle = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tvMediaArtist = TextView(context).apply {
            setTextColor(Color.parseColor("#9CB2C9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaMeta.addView(tvMediaApp)
        mediaMeta.addView(tvMediaTitle)
        mediaMeta.addView(tvMediaArtist)
        mediaTop.addView(ivAlbumArt)
        mediaTop.addView(mediaMeta)
        mediaCard.addView(mediaTop)

        pbMediaProgress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6f)).apply {
                topMargin = dp(4f)
                bottomMargin = dp(6f)
            }
        }
        mediaCard.addView(pbMediaProgress)

        val mediaControls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val btnPrev = compactButton("⏮") { mediaController.previous() }
        btnMediaPlayPause = compactButton("▶", accent = true) { mediaController.playPause() }
        val btnNext = compactButton("⏭") { mediaController.next() }
        btnMediaSwitch = compactButton("⇄") { mediaController.switchToNextSession() }
        val ctrlH = dp(48f).coerceAtLeast(44)
        listOf(btnPrev, btnMediaPlayPause, btnNext, btnMediaSwitch).forEach { b ->
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            b.layoutParams = LinearLayout.LayoutParams(0, ctrlH, 1f).apply { setMargins(dp(4f), 0, dp(4f), 0) }
            mediaControls.addView(b)
        }
        mediaCard.addView(mediaControls)
        rightCol.addView(mediaCard)

        cockpitContainer.addView(rightCol)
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
            keyboardController.attachWebView(this)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    pbBrowserLoading.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                    pbBrowserLoading.progress = newProgress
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
        selectTab(InfotainmentTab.BROWSER)
        navigateBrowserInput(url)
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
            background = roundedBg("#101A2A", dpF(12f), strokeColor = "#243957")
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46f),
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
        appsCapabilityHint = TextView(context).apply {
            setTextColor(Color.parseColor("#9CB2C9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(6f), dp(2f), dp(6f), dp(6f))
        }
        appsGrid = GridLayout(context).apply {
            columnCount = 4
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
     * Persistent 68 dp Vertical Navigation Rail (Right edge by default) with >= 64 dp touch targets.
     */
    private fun buildSideRail(): LinearLayout {
        val rail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = roundedBg("#0B1422", dpF(16f), strokeColor = "#1C2E47")
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
        }

        tvRailClockSpeed = TextView(context).apply {
            setTextColor(Color.parseColor("#14E0C5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
            background = roundedBg("#132238", dpF(10f))
            setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(6f)
            }
        }
        rail.addView(tvRailClockSpeed)

        btnRailHome = railButton("🧭\n${context.getString(R.string.car_dock_home)}") {
            selectTab(InfotainmentTab.COCKPIT)
        }
        btnRailBrowser = railButton("🌐\n${context.getString(R.string.car_dock_browser)}") {
            selectTab(InfotainmentTab.BROWSER)
            if (webView.url.isNullOrBlank()) {
                webView.loadUrl("https://www.google.com")
            }
        }
        btnRailApps = railButton("▦\n${context.getString(R.string.car_dock_apps)}") {
            selectTab(InfotainmentTab.APPS)
        }
        btnRailNotifs = railButton("💬\n${context.getString(R.string.car_dock_notifications)}") {
            selectTab(InfotainmentTab.NOTIFICATIONS)
        }
        btnRailAa = railButton("🚗\nAA", accent = true) {
            keyboardController.hide()
            onSwitchDisplayMode(DisplayMode.ANDROID_AUTO)
        }

        listOf(btnRailHome, btnRailBrowser, btnRailApps, btnRailNotifs, btnRailAa).forEach { b ->
            b.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply {
                setMargins(0, dp(3f), 0, dp(3f))
            }
            rail.addView(b)
        }
        return rail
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
            background = roundedBg("#F2142238", dpF(14f), strokeColor = "#14E0C5")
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
        browserContainer.visibility = if (tab == InfotainmentTab.BROWSER) View.VISIBLE else View.GONE
        appsContainer.visibility = if (tab == InfotainmentTab.APPS) View.VISIBLE else View.GONE
        notificationsContainer.visibility = if (tab == InfotainmentTab.NOTIFICATIONS) View.VISIBLE else View.GONE

        styleRailActive(btnRailHome, tab == InfotainmentTab.COCKPIT)
        styleRailActive(btnRailBrowser, tab == InfotainmentTab.BROWSER)
        styleRailActive(btnRailApps, tab == InfotainmentTab.APPS)
        styleRailActive(btnRailNotifs, tab == InfotainmentTab.NOTIFICATIONS)
        syncUi()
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

        // 1. Top status bar
        tvClock.text = "${telemetry.formattedTime}  ·  ${telemetry.formattedDate}"
        tvWeather.text = telemetry.weather?.let { w ->
            val cond = if (isAr) w.conditionAr else w.conditionEn
            "${w.temperatureC.roundToInt()}°C · $cond · ${w.windSpeedKmh.roundToInt()} km/h"
        } ?: if (isAr) "الطقس: بانتظار GPS" else "Weather: waiting for GPS"

        val netLabel = when (telemetry.networkKind) {
            NetworkKind.WIFI -> "Wi-Fi"
            NetworkKind.CELLULAR -> "4G/5G"
            NetworkKind.OTHER -> "NET"
            NetworkKind.OFFLINE -> if (isAr) "غير متصل" else "Offline"
        }
        val batLabel = if (telemetry.batteryPercent >= 0) {
            "${if (telemetry.isCharging) "⚡" else ""}${telemetry.batteryPercent}%"
        } else "--%"
        val gpsLabel = when {
            telemetry.isDeadReckoning -> "DR"
            telemetry.hasGpsFix -> "GPS ±${telemetry.accuracyMeters.roundToInt()}m"
            !telemetry.locationPermissionGranted -> if (isAr) "بدون موقع" else "No GPS perm"
            else -> "GPS…"
        }
        tvStatusPills.text = "$gpsLabel · $netLabel · $batLabel"

        // 2. Side rail live readout & unread badge
        tvRailClockSpeed.text = "$displaySpeed\n${telemetry.formattedTime}"
        val notifs = NotificationBridge.notifications.value
        val notifBase = context.getString(R.string.car_dock_notifications)
        btnRailNotifs.text = if (notifs.isNotEmpty()) "💬 (${notifs.size})\n$notifBase" else "💬\n$notifBase"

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

    private fun bindMediaCard(media: MediaPlaybackState, isAr: Boolean) {
        when {
            media.needsNotificationAccess -> {
                tvMediaApp.text = if (isAr) "التحكم بالميديا" else "Media Control"
                tvMediaTitle.text = if (isAr) "فعّل صلاحية الإشعارات" else "Enable Notification Access"
                tvMediaArtist.text = if (isAr) "للتحكم بـ Spotify وYouTube من الشاشة" else "Required to control Spotify & YouTube"
                ivAlbumArt.setImageBitmap(null)
                pbMediaProgress.progress = 0
                btnMediaPlayPause.text = "▶"
                btnMediaSwitch.visibility = View.GONE
            }
            !media.hasActiveSession -> {
                tvMediaApp.text = if (isAr) "المشغل النشط" else "Active Media"
                tvMediaTitle.text = if (isAr) "لا يوجد تشغيل حالياً" else "Nothing playing"
                tvMediaArtist.text = if (isAr) "افتح Spotify أو YouTube أو Anghami" else "Start Spotify, YouTube, or Podcasts"
                ivAlbumArt.setImageBitmap(null)
                pbMediaProgress.progress = 0
                btnMediaPlayPause.text = "▶"
                btnMediaSwitch.visibility = View.GONE
            }
            else -> {
                tvMediaApp.text = if (media.sessions.size > 1) {
                    "${media.appName} (${media.activeIndex + 1}/${media.sessions.size})"
                } else {
                    media.appName
                }
                tvMediaTitle.text = media.title.ifBlank { media.appName }
                tvMediaArtist.text = media.artist.ifBlank { media.album }
                ivAlbumArt.setImageBitmap(media.albumArt)
                val pos = media.estimatedPositionMs()
                val progress = if (media.durationMs > 0L) ((pos * 1000L) / media.durationMs).toInt().coerceIn(0, 1000) else 0
                pbMediaProgress.progress = progress
                btnMediaPlayPause.text = if (media.isPlaying) "⏸" else "▶"
                btnMediaSwitch.visibility = if (media.sessions.size > 1) View.VISIBLE else View.GONE
            }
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

        appsCapabilityHint.text = if (isAr) {
            "التطبيقات المثبتة فعلياً (${filtered.size}) — تُفتح على الشاشة الافتراضية أو عبر الهاتف مع حماية سلامة القيادة"
        } else {
            "Real installed Android apps (${filtered.size}) — launches onto VirtualDisplay with driving-safety protection"
        }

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

        filtered.take(24).forEach { appItem ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = roundedBg(if (appItem.isPinned) "#14263D" else "#101A2A", dpF(14f))
                setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(5f), dp(5f), dp(5f), dp(5f))
                }
                setOnClickListener { handleAppTap(appItem, isAr) }
            }
            val iconView = ImageView(context).apply {
                setImageBitmap(appItem.icon)
                layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
            }
            val titleView = TextView(context).apply {
                text = appItem.label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(dp(2f), dp(6f), dp(2f), 0)
            }
            card.addView(iconView)
            card.addView(titleView)
            appsGrid.addView(card)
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
                background = roundedBg("#101A2A", dpF(14f))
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

    private fun railButton(label: String, accent: Boolean = false, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(if (accent) Color.parseColor("#041A17") else Color.WHITE)
            background = roundedBg(if (accent) "#14E0C5" else "#132033", dpF(12f))
            setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(58f)
            setOnClickListener { onClick() }
        }

    private fun styleRailActive(btn: Button, active: Boolean) {
        btn.background = roundedBg(
            fillHex = if (active) "#1F3B5C" else "#132033",
            radiusPx = dpF(12f),
            strokeColor = if (active) "#14E0C5" else null,
        )
        btn.setTextColor(if (active) Color.parseColor("#14E0C5") else Color.WHITE)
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

        canvas.drawRoundRect(RectF(0f, 0f, w, h), 18f, 18f, panelPaint)

        val radius = minOf(w * 0.36f, h * 0.33f)
        val cx = w * 0.5f
        val cy = h * 0.42f
        val arcRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.drawArc(arcRect, 140f, 260f, false, ringBgPaint)
        val sweep = (speedVal.coerceIn(0, maxSpeed) / maxSpeed.toFloat()) * 260f
        canvas.drawArc(arcRect, 140f, sweep, false, ringAccentPaint)

        speedPaint.textSize = (radius * 0.78f).coerceIn(56f, 84f)
        canvas.drawText("$speedVal", cx, cy + speedPaint.textSize * 0.32f, speedPaint)
        canvas.drawText(unitStr, cx, cy + radius * 0.65f, subPaint)

        // Live G-Force & longitudinal acceleration bar
        val barTop = h * 0.78f
        val barLeft = w * 0.12f
        val barRight = w * 0.88f
        val barMid = (barLeft + barRight) * 0.5f
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + 10f), 5f, 5f, barBgPaint)

        val normAccel = (telemetry.longitudinalAccelMps2 / 6.0f).coerceIn(-1f, 1f)
        val halfW = (barRight - barLeft) * 0.5f
        if (abs(normAccel) > 0.03f) {
            val fillRect = if (normAccel >= 0f) {
                RectF(barMid, barTop, barMid + halfW * normAccel, barTop + 10f)
            } else {
                RectF(barMid + halfW * normAccel, barTop, barMid, barTop + 10f)
            }
            canvas.drawRoundRect(fillRect, 5f, 5f, if (normAccel >= 0f) barAccelPaint else barBrakePaint)
        }

        val gText = String.format(Locale.US, "%.2f G · %d° · %dm", telemetry.gForce, telemetry.bearingDeg.roundToInt(), telemetry.altitudeMeters.roundToInt())
        canvas.drawText(gText, cx, barTop - 8f, metricPaint)

        val footer = if (odoKm > 0) {
            "ODO $odoKm km · ${if (lampsOn) "LIGHTS" else "AUTO"}"
        } else if (telemetry.isDeadReckoning) {
            if (arabic) "تقدير حركي مؤقت (IMU)" else "IMU Dead-Reckoning"
        } else {
            if (arabic) "GNSS + IMU مدمج" else "Fused GNSS + IMU"
        }
        canvas.drawText(footer, cx, h - 10f, subPaint)
    }
}

/**
 * Live OSM Slippy-Map tile canvas with heading-up rotation, auto-follow on real GNSS coordinates,
 * and offline asset tile fallback.
 */
private class LiveOsmMapView(
    context: Context,
    private val tileCache: MapTileCache,
) : View(context) {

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

    fun updateLocation(state: TelemetryState, arabic: Boolean) {
        telemetry = state
        isArabic = arabic
        invalidate()
    }

    fun adjustZoom(delta: Int) {
        zoomLevel = (zoomLevel + delta).coerceIn(11, 18)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRoundRect(RectF(0f, 0f, w, h), 18f, 18f, bgPaint)

        val lat = telemetry.latitude
        val lng = telemetry.longitude
        if (lat == null || lng == null) {
            drawEmptyGpsState(canvas, w, h)
            return
        }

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
        canvas.rotate(-telemetry.bearingDeg, cx, cy)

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
        canvas.restore()

        val chevron = Path().apply {
            moveTo(cx, cy - 16f)
            lineTo(cx + 12f, cy + 12f)
            lineTo(cx, cy + 5f)
            lineTo(cx - 12f, cy + 12f)
            close()
        }
        canvas.drawPath(chevron, markerPaint)
        canvas.drawPath(chevron, markerStrokePaint)

        val badge = String.format(Locale.US, "%.4f, %.4f · Z%d", lat, lng, zoomLevel)
        val badgeW = badgeTextPaint.measureText(badge) + 24f
        canvas.drawRoundRect(RectF(10f, h - 42f, 10f + badgeW, h - 12f), 10f, 10f, badgeBgPaint)
        canvas.drawText(badge, 22f, h - 22f, badgeTextPaint)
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
