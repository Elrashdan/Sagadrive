package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

enum class InfotainmentTab {
    COCKPIT,
    APPS,
    NOTIFICATIONS,
}

/**
 * Full, live Android Infotainment cockpit view rendered inside [DashboardPresentation] on the
 * VirtualDisplay AND directly inside [CarPreviewActivity] for car-free testing.
 *
 * Every data point (GNSS/IMU speed, G-force, live OSM map tiles, Open-Meteo weather, clock,
 * battery, network, MediaSession playback, installed apps, and two-way notifications) is powered
 * strictly by real Android APIs with zero mocked/simulated data.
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
) : FrameLayout(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tileCache = MapTileCache(context)
    private val voiceDictation = VoiceDictationHelper(context)

    private var activeTab: InfotainmentTab = InfotainmentTab.COCKPIT
    private var lastRenderedNotificationsHash: Int = 0
    private var lastRenderedAppsHash: Int = 0
    private var lastHeadsUpKey: String? = null
    private var voiceTargetKey: String? = null
    private var voicePartialText: String = ""
    private var isDictating: Boolean = false
    private var keyboardReplyTarget: CarNotification? = null
    private var keyboardDraft: String = ""
    private var activeBannerText: String? = null
    private var bannerFallbackPkg: String? = null
    private var bannerExpireAtMs: Long = 0L

    // Top status bar widgets
    private lateinit var tvClock: TextView
    private lateinit var tvWeather: TextView
    private lateinit var tvStatusPills: TextView

    // Tab content containers
    private lateinit var cockpitContainer: LinearLayout
    private lateinit var appsContainer: ScrollView
    private lateinit var appsGrid: GridLayout
    private lateinit var appsCapabilityHint: TextView
    private lateinit var notificationsContainer: ScrollView
    private lateinit var notificationsList: LinearLayout

    // Cockpit widgets
    private lateinit var speedGaugeView: LiveSpeedGaugeView
    private lateinit var liveMapView: LiveOsmMapView
    private lateinit var ivAlbumArt: ImageView
    private lateinit var tvMediaApp: TextView
    private lateinit var tvMediaTitle: TextView
    private lateinit var tvMediaArtist: TextView
    private lateinit var pbMediaProgress: ProgressBar
    private lateinit var btnMediaPlayPause: Button
    private lateinit var btnMediaSwitch: Button

    // Heads-up & safety banners
    private lateinit var headsUpCard: LinearLayout
    private lateinit var tvHeadsUpSender: TextView
    private lateinit var tvHeadsUpBody: TextView
    private lateinit var headsUpQuickReplyRow: LinearLayout
    private lateinit var safetyBannerCard: LinearLayout
    private lateinit var tvSafetyBanner: TextView
    private lateinit var btnSafetyPhoneFallback: Button

    // Keyboard reply overlay
    private lateinit var keyboardReplyContainer: LinearLayout
    private lateinit var tvKeyboardDraft: TextView

    // Persistent bottom dock widgets
    private lateinit var btnDockHome: Button
    private lateinit var btnDockApps: Button
    private lateinit var btnDockNotifs: Button
    private lateinit var btnDockAa: Button
    private lateinit var tvDockSpeedClock: TextView
    private lateinit var btnDockMiniPlay: Button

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

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.post(refreshTick)
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(refreshTick)
        voiceDictation.stop()
        super.onDetachedFromWindow()
    }

    fun showTransientBanner(message: String, fallbackPackageName: String? = null, durationMs: Long = 6_500L) {
        activeBannerText = message
        bannerFallbackPkg = fallbackPackageName
        bannerExpireAtMs = System.currentTimeMillis() + durationMs
        mainHandler.post { syncUi() }
    }

    fun navigateBack(): Boolean {
        if (keyboardReplyContainer.visibility == View.VISIBLE) {
            closeKeyboardReply()
            return true
        }
        if (activeTab != InfotainmentTab.COCKPIT) {
            selectTab(InfotainmentTab.COCKPIT)
            return true
        }
        return false
    }

    private fun buildLayout() {
        val mainCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // 1. Top Status Bar (Clock, Live Weather, Battery, Network, GPS)
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0C1524"))
            setPadding(18, 8, 18, 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        tvClock = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvWeather = TextView(context).apply {
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 14f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
        }
        tvStatusPills = TextView(context).apply {
            setTextColor(Color.parseColor("#B5C7DC"))
            textSize = 13f
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
        }
        topBar.addView(tvClock)
        topBar.addView(tvWeather)
        topBar.addView(tvStatusPills)
        mainCol.addView(topBar)

        // 2. Center Content Host (switches between Cockpit, Apps Drawer, Notifications Drawer)
        val centerFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        buildCockpitPanel()
        buildAppsPanel()
        buildNotificationsPanel()

        centerFrame.addView(cockpitContainer)
        centerFrame.addView(appsContainer)
        centerFrame.addView(notificationsContainer)
        mainCol.addView(centerFrame)

        // 3. Persistent Docked Car Navigation Bar
        mainCol.addView(buildBottomDock())
        addView(mainCol)

        // 4. Floating Overlays: Heads-up Notification Banner, Driving Safety Banner, Parked Keyboard
        buildHeadsUpOverlay()
        buildSafetyBannerOverlay()
        buildKeyboardReplyOverlay()

        selectTab(InfotainmentTab.COCKPIT)
    }

    private fun buildCockpitPanel() {
        cockpitContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(12, 10, 12, 10)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // Left: Speedometer + G-Force + Dynamics Canvas
        speedGaugeView = LiveSpeedGaugeView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.92f).apply {
                marginEnd = 10
            }
        }
        cockpitContainer.addView(speedGaugeView)

        // Right Column: Live OSM Map (top) + Real Media Controller (bottom)
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.28f)
        }

        // Map Card with Zoom Controls
        val mapCard = FrameLayout(context).apply {
            background = roundedBg("#101A2A", 18f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.25f,
            ).apply {
                bottomMargin = 8
            }
        }
        liveMapView = LiveOsmMapView(context, tileCache).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        mapCard.addView(liveMapView)

        val zoomCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.BOTTOM).apply {
                setMargins(0, 0, 10, 10)
            }
        }
        zoomCol.addView(compactButton("+") { liveMapView.adjustZoom(1) })
        zoomCol.addView(compactButton("−") { liveMapView.adjustZoom(-1) }.apply {
            (layoutParams as? LinearLayout.LayoutParams)?.topMargin = 4
        })
        mapCard.addView(zoomCol)
        rightCol.addView(mapCard)

        // Real Media Session Card
        val mediaCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#101A2A", 18f)
            setPadding(12, 10, 12, 10)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                0.85f,
            )
        }
        val mediaTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        ivAlbumArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg("#1C2C43", 12f)
            layoutParams = LinearLayout.LayoutParams(60, 60).apply { marginEnd = 10 }
        }
        val mediaMeta = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvMediaApp = TextView(context).apply {
            setTextColor(Color.parseColor("#14E0C5"))
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tvMediaTitle = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tvMediaArtist = TextView(context).apply {
            setTextColor(Color.parseColor("#9CB2C9"))
            textSize = 12f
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
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 8).apply {
                topMargin = 4
                bottomMargin = 6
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
        btnMediaPlayPause = compactButton("▶") { mediaController.playPause() }
        val btnNext = compactButton("⏭") { mediaController.next() }
        btnMediaSwitch = compactButton("⇄") { mediaController.switchToNextSession() }
        listOf(btnPrev, btnMediaPlayPause, btnNext, btnMediaSwitch).forEach { b ->
            b.layoutParams = LinearLayout.LayoutParams(0, 44, 1f).apply { setMargins(4, 0, 4, 0) }
            mediaControls.addView(b)
        }
        mediaCard.addView(mediaControls)
        rightCol.addView(mediaCard)

        cockpitContainer.addView(rightCol)
    }

    private fun buildAppsPanel() {
        appsContainer = ScrollView(context).apply {
            visibility = View.GONE
            setPadding(14, 10, 14, 10)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        appsCapabilityHint = TextView(context).apply {
            setTextColor(Color.parseColor("#9CB2C9"))
            textSize = 12f
            setPadding(8, 4, 8, 8)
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
        appsContainer.addView(wrapper)
    }

    private fun buildNotificationsPanel() {
        notificationsContainer = ScrollView(context).apply {
            visibility = View.GONE
            setPadding(14, 10, 14, 10)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        notificationsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        notificationsContainer.addView(notificationsList)
    }

    private fun buildBottomDock(): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B1422"))
            setPadding(10, 6, 10, 6)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                62,
            )
        }
        btnDockHome = dockButton(context.getString(R.string.car_dock_home)) {
            selectTab(InfotainmentTab.COCKPIT)
        }
        btnDockApps = dockButton(context.getString(R.string.car_dock_apps)) {
            selectTab(InfotainmentTab.APPS)
        }
        btnDockNotifs = dockButton(context.getString(R.string.car_dock_notifications)) {
            selectTab(InfotainmentTab.NOTIFICATIONS)
        }
        val btnBack = dockButton("◀") { navigateBack() }

        tvDockSpeedClock = TextView(context).apply {
            setTextColor(Color.parseColor("#14E0C5"))
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg("#132238", 12f)
            setPadding(10, 6, 10, 6)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply {
                setMargins(4, 2, 4, 2)
            }
        }

        btnDockMiniPlay = dockButton("▶") { mediaController.playPause() }
        val btnMiniNext = dockButton("⏭") { mediaController.next() }
        btnDockAa = dockButton(context.getString(R.string.car_dock_aa), accent = true) {
            onSwitchDisplayMode(DisplayMode.ANDROID_AUTO)
        }

        listOf(btnDockHome, btnDockApps, btnDockNotifs, btnBack).forEach { b ->
            b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.9f).apply {
                setMargins(3, 2, 3, 2)
            }
            dock.addView(b)
        }
        dock.addView(tvDockSpeedClock)
        btnDockMiniPlay.layoutParams = LinearLayout.LayoutParams(54, LinearLayout.LayoutParams.MATCH_PARENT).apply {
            setMargins(3, 2, 3, 2)
        }
        btnMiniNext.layoutParams = LinearLayout.LayoutParams(54, LinearLayout.LayoutParams.MATCH_PARENT).apply {
            setMargins(3, 2, 3, 2)
        }
        btnDockAa.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
            setMargins(3, 2, 3, 2)
        }
        dock.addView(btnDockMiniPlay)
        dock.addView(btnMiniNext)
        dock.addView(btnDockAa)
        return dock
    }

    private fun buildHeadsUpOverlay() {
        headsUpCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedBg("#F2142238", 16f, strokeColor = "#14E0C5")
            setPadding(14, 10, 14, 10)
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ).apply {
                setMargins(18, 44, 18, 0)
            }
        }
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvHeadsUpSender = TextView(context).apply {
            setTextColor(Color.parseColor("#14E0C5"))
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = compactButton("✕") {
            NotificationBridge.clearHeadsUp()
            headsUpCard.visibility = View.GONE
        }
        headerRow.addView(tvHeadsUpSender)
        headerRow.addView(btnClose)
        tvHeadsUpBody = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 4, 0, 6)
        }
        headsUpQuickReplyRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }
        headsUpCard.addView(headerRow)
        headsUpCard.addView(tvHeadsUpBody)
        headsUpCard.addView(headsUpQuickReplyRow)
        addView(headsUpCard)
    }

    private fun buildSafetyBannerOverlay() {
        safetyBannerCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = roundedBg("#F22B1418", 14f, strokeColor = "#F97316")
            setPadding(14, 10, 14, 10)
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply {
                setMargins(18, 0, 18, 72)
            }
        }
        tvSafetyBanner = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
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
        addView(safetyBannerCard)
    }

    private fun buildKeyboardReplyOverlay() {
        keyboardReplyContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#F008111E"))
            setPadding(12, 10, 12, 10)
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            )
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 0, 4, 8)
        }
        tvKeyboardDraft = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            background = roundedBg("#16263D", 10f)
            setPadding(12, 8, 12, 8)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            }
        }
        val btnSend = compactButton(context.getString(R.string.car_send_reply), accent = true) {
            val target = keyboardReplyTarget
            if (target != null && keyboardDraft.isNotBlank()) {
                val ok = NotificationBridge.sendDirectReply(context, target.key, keyboardDraft)
                showTransientBanner(
                    if (ok) context.getString(R.string.car_reply_sent)
                    else context.getString(R.string.car_reply_failed),
                )
            }
            closeKeyboardReply()
        }
        val btnCancel = compactButton("✕") { closeKeyboardReply() }
        topRow.addView(tvKeyboardDraft)
        topRow.addView(btnSend)
        topRow.addView(btnCancel)
        keyboardReplyContainer.addView(topRow)

        val keyboard = TouchKeyboardView(
            context = context,
            onKey = { key ->
                when (key) {
                    "\b" -> if (keyboardDraft.isNotEmpty()) keyboardDraft = keyboardDraft.dropLast(1)
                    else -> keyboardDraft += key
                }
                tvKeyboardDraft.text = keyboardDraft
            },
            onClose = { closeKeyboardReply() },
        )
        keyboardReplyContainer.addView(keyboard)
        addView(keyboardReplyContainer)
    }

    private fun selectTab(tab: InfotainmentTab) {
        activeTab = tab
        cockpitContainer.visibility = if (tab == InfotainmentTab.COCKPIT) View.VISIBLE else View.GONE
        appsContainer.visibility = if (tab == InfotainmentTab.APPS) View.VISIBLE else View.GONE
        notificationsContainer.visibility = if (tab == InfotainmentTab.NOTIFICATIONS) View.VISIBLE else View.GONE

        styleDockActive(btnDockHome, tab == InfotainmentTab.COCKPIT)
        styleDockActive(btnDockApps, tab == InfotainmentTab.APPS)
        styleDockActive(btnDockNotifs, tab == InfotainmentTab.NOTIFICATIONS)
        syncUi()
    }

    private fun syncUi() {
        val telemetry = telemetryRepository.state.value
        val media = mediaController.state.value
        val settings = settingsProvider()
        val liveCar = liveCarStateProvider()
        val isAr = settings.language == AppLanguage.AR

        // Effective speed combines car ECU (if reported) with fused GNSS+IMU telemetry.
        val speedKmh = if (liveCar.speedKmh > 0) liveCar.speedKmh else telemetry.speedKmh
        val displaySpeed = if (settings.useMph) (speedKmh * 0.621371f).roundToInt() else speedKmh
        val unitLabel = telemetry.speedUnitLabel(settings.useMph)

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
        tvStatusPills.text = "$gpsLabel  ·  $netLabel  ·  $batLabel"

        // 2. Bottom dock speed/clock & media pills
        tvDockSpeedClock.text = "$displaySpeed $unitLabel · ${telemetry.formattedTime}"
        btnDockMiniPlay.text = if (media.isPlaying) "⏸" else "▶"
        val notifs = NotificationBridge.notifications.value
        val notifBase = context.getString(R.string.car_dock_notifications)
        btnDockNotifs.text = if (notifs.isNotEmpty()) "$notifBase (${notifs.size})" else notifBase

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
            bindNotificationsDrawerIfChanged(notifs, settings, telemetry, isAr)
        }

        // 6. Heads-up notification banner
        bindHeadsUp(NotificationBridge.latestHeadsUp.value, settings, isAr)

        // 7. Safety / Multi-display transient banner
        val now = System.currentTimeMillis()
        if (activeBannerText != null && now < bannerExpireAtMs) {
            safetyBannerCard.visibility = View.VISIBLE
            tvSafetyBanner.text = activeBannerText
            btnSafetyPhoneFallback.visibility = if (bannerFallbackPkg != null) View.VISIBLE else View.GONE
        } else if (media.lastSafetyPausedApp != null) {
            safetyBannerCard.visibility = View.VISIBLE
            tvSafetyBanner.text = if (isAr) {
                "سلامة القيادة: تم إيقاف ${media.lastSafetyPausedApp} تلقائياً لتجاوز السرعة ${settings.drivingSafetySpeedKmh} كم/س"
            } else {
                "Driving Safety: Paused ${media.lastSafetyPausedApp} above ${settings.drivingSafetySpeedKmh} km/h"
            }
            btnSafetyPhoneFallback.visibility = View.GONE
        } else {
            activeBannerText = null
            bannerFallbackPkg = null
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
        val hash = apps.size * 31 + apps.take(12).sumOf { it.packageName.hashCode() } + if (isAr) 1 else 0
        if (hash == lastRenderedAppsHash && appsGrid.childCount > 0) return
        lastRenderedAppsHash = hash

        appsCapabilityHint.text = if (isAr) {
            "التطبيقات المثبتة فعلياً على هاتفك (${apps.size}) — تُفتح على الشاشة الافتراضية أو عبر الهاتف مع حماية سلامة القيادة"
        } else {
            "Real installed Android apps (${apps.size}) — launches onto VirtualDisplay with driving-safety protection"
        }

        appsGrid.removeAllViews()
        if (apps.isEmpty()) {
            val emptyTv = TextView(context).apply {
                text = if (isAr) "جاري تحميل التطبيقات المثبتة…" else "Loading installed apps…"
                setTextColor(Color.parseColor("#9CB2C9"))
                setPadding(12, 16, 12, 16)
            }
            appsGrid.addView(emptyTv)
            return
        }

        // Render pinned apps first + up to 24 total installed apps for fast touch scrolling on car screens.
        apps.take(24).forEach { appItem ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = roundedBg(if (appItem.isPinned) "#14263D" else "#101A2A", 14f)
                setPadding(8, 10, 8, 10)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(6, 6, 6, 6)
                }
                setOnClickListener { handleAppTap(appItem, isAr) }
            }
            val iconView = ImageView(context).apply {
                setImageBitmap(appItem.icon)
                layoutParams = LinearLayout.LayoutParams(48, 48)
            }
            val titleView = TextView(context).apply {
                text = appItem.label
                setTextColor(Color.WHITE)
                textSize = 12f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(2, 6, 2, 0)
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
        telemetry: TelemetryState,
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
                    textSize = 14f
                    setPadding(14, 18, 14, 18)
                    background = roundedBg("#182334", 14f)
                }
            )
            return
        }

        if (isDictating || voicePartialText.isNotBlank()) {
            notificationsList.addView(
                TextView(context).apply {
                    text = if (isAr) "🎙 جاري الاستماع: $voicePartialText" else "🎙 Listening: $voicePartialText"
                    setTextColor(Color.parseColor("#14E0C5"))
                    textSize = 14f
                    setPadding(12, 10, 12, 10)
                    background = roundedBg("#102636", 12f)
                }
            )
        }

        if (items.isEmpty()) {
            notificationsList.addView(
                TextView(context).apply {
                    text = if (isAr) "لا توجد رسائل جديدة حالياً." else "No active messages right now."
                    setTextColor(Color.parseColor("#9CB2C9"))
                    textSize = 14f
                    setPadding(14, 24, 14, 24)
                }
            )
            return
        }

        val quickReplies = if (isAr) settings.customQuickRepliesAr else settings.customQuickRepliesEn
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        items.forEach { notif ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg("#101A2A", 14f)
                setPadding(12, 10, 12, 10)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = 8 }
            }

            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            if (notif.appIcon != null) {
                topRow.addView(
                    ImageView(context).apply {
                        setImageBitmap(notif.appIcon)
                        layoutParams = LinearLayout.LayoutParams(34, 34).apply { marginEnd = 8 }
                    }
                )
            }
            topRow.addView(
                TextView(context).apply {
                    text = "${notif.sender} · ${notif.appName}"
                    setTextColor(Color.parseColor("#14E0C5"))
                    textSize = 13f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            topRow.addView(
                TextView(context).apply {
                    text = timeFmt.format(Date(notif.timestampMs))
                    setTextColor(Color.parseColor("#8CA3BD"))
                    textSize = 11f
                }
            )
            card.addView(topRow)

            card.addView(
                TextView(context).apply {
                    text = notif.message
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    setPadding(0, 6, 0, 8)
                }
            )

            // Action row: Voice Reply, Parked Keyboard, Mark Read, Dismiss
            val actionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
            }
            if (notif.canDirectReply) {
                actionRow.addView(compactButton(if (isAr) "🎙 صوتي" else "🎙 Voice", accent = true) {
                    startVoiceReply(notif, isAr)
                })
                actionRow.addView(compactButton(if (isAr) "⌨ كتابة" else "⌨ Type") {
                    if (telemetry.speedKmh > 5) {
                        showTransientBanner(
                            if (isAr) "الكتابة متاحة فقط عند التوقف للسلامة — استخدم الرد الصوتي أو السريع"
                            else "Keyboard typing is available only while parked — use Voice or Quick Reply",
                        )
                    } else {
                        openKeyboardReply(notif)
                    }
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
                    setPadding(0, 6, 0, 0)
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
                            layoutParams = LinearLayout.LayoutParams(0, 40, 1f).apply { setMargins(2, 0, 2, 0) }
                            textSize = 11f
                        }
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
                compactButton(if (isAr) "🎙 رد صوتي" else "🎙 Voice", accent = true) {
                    startVoiceReply(headsUp, isAr)
                }
            )
            val quick = (if (isAr) settings.customQuickRepliesAr else settings.customQuickRepliesEn).firstOrNull()
            if (!quick.isNullOrBlank()) {
                headsUpQuickReplyRow.addView(
                    compactButton(quick) {
                        val ok = NotificationBridge.sendDirectReply(context, headsUp.key, quick)
                        showTransientBanner(
                            if (ok) context.getString(R.string.car_reply_sent)
                            else context.getString(R.string.car_reply_failed),
                        )
                    }
                )
            }
        }
        headsUpQuickReplyRow.addView(
            compactButton(if (isAr) "✓ مقروء" else "✓ Read") {
                NotificationBridge.markAsRead(context, headsUp.key)
            }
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

    private fun openKeyboardReply(notif: CarNotification) {
        keyboardReplyTarget = notif
        keyboardDraft = ""
        tvKeyboardDraft.text = ""
        keyboardReplyContainer.visibility = View.VISIBLE
    }

    private fun closeKeyboardReply() {
        keyboardReplyTarget = null
        keyboardDraft = ""
        keyboardReplyContainer.visibility = View.GONE
    }

    private fun dockButton(label: String, accent: Boolean = false, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(if (accent) Color.parseColor("#041A17") else Color.WHITE)
            background = roundedBg(if (accent) "#14E0C5" else "#162438", 12f)
            setPadding(8, 4, 8, 4)
            setOnClickListener { onClick() }
        }

    private fun styleDockActive(btn: Button, active: Boolean) {
        btn.background = roundedBg(if (active) "#1F3B5C" else "#132033", 12f, strokeColor = if (active) "#14E0C5" else null)
        btn.setTextColor(if (active) Color.parseColor("#14E0C5") else Color.WHITE)
    }

    private fun compactButton(label: String, accent: Boolean = false, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setTextColor(if (accent) Color.parseColor("#041A17") else Color.WHITE)
            background = roundedBg(if (accent) "#14E0C5" else "#1B2C45", 10f)
            setPadding(12, 6, 12, 6)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(4, 2, 4, 2) }
            setOnClickListener { onClick() }
        }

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
 * Hardware-fused Speedometer + G-Force / Driving Dynamics gauge view.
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
        strokeWidth = 18f
        strokeCap = Paint.Cap.ROUND
    }
    private val ringAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14E0C5")
        style = Paint.Style.STROKE
        strokeWidth = 18f
        strokeCap = Paint.Cap.ROUND
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 86f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CB2C9")
        textSize = 20f
        textAlign = Paint.Align.CENTER
    }
    private val metricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        textSize = 17f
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

        val radius = minOf(w * 0.38f, h * 0.34f)
        val cx = w * 0.5f
        val cy = h * 0.44f
        val arcRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.drawArc(arcRect, 140f, 260f, false, ringBgPaint)
        val sweep = (speedVal.coerceIn(0, maxSpeed) / maxSpeed.toFloat()) * 260f
        canvas.drawArc(arcRect, 140f, sweep, false, ringAccentPaint)

        speedPaint.textSize = (radius * 0.72f).coerceIn(48f, 92f)
        canvas.drawText("$speedVal", cx, cy + speedPaint.textSize * 0.32f, speedPaint)
        canvas.drawText(unitStr, cx, cy + radius * 0.62f, subPaint)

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
        canvas.drawText(gText, cx, barTop - 10f, metricPaint)

        val footer = if (odoKm > 0) {
            "ODO $odoKm km · ${if (lampsOn) "LIGHTS ON" else "AUTO"}"
        } else if (telemetry.isDeadReckoning) {
            if (arabic) "تقدير حركي مؤقت (IMU)" else "IMU Dead-Reckoning"
        } else {
            if (arabic) "GNSS + IMU مدمج" else "Fused GNSS + IMU"
        }
        canvas.drawText(footer, cx, h - 14f, subPaint)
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
        val cy = h * 0.52f

        canvas.save()
        // Clip inside rounded map panel and apply heading-up rotation.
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

        // Draw heading-up car navigation chevron at center.
        val chevron = Path().apply {
            moveTo(cx, cy - 16f)
            lineTo(cx + 12f, cy + 12f)
            lineTo(cx, cy + 5f)
            lineTo(cx - 12f, cy + 12f)
            close()
        }
        canvas.drawPath(chevron, markerPaint)
        canvas.drawPath(chevron, markerStrokePaint)

        // Coordinate + Zoom badge
        val badge = String.format(Locale.US, "%.4f, %.4f · Z%d", lat, lng, zoomLevel)
        val badgeW = badgeTextPaint.measureText(badge) + 24f
        canvas.drawRoundRect(RectF(10f, 10f, 10f + badgeW, 38f), 10f, 10f, badgeBgPaint)
        canvas.drawText(badge, 22f, 29f, badgeTextPaint)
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
        canvas.drawText(msg, w * 0.5f, h * 0.52f, textPaint)
    }

    companion object {
        private const val TILE_SIZE_PX = 256
    }
}
