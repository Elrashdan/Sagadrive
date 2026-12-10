package dev.drivebridge.app.video

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import dev.drivebridge.app.R
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.FillMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The one window on the car screen: Android Auto's video at the bottom, its floating controls above
 * it, and the dashboard on top. Switching only hides or shows the dashboard, so it is instant and
 * Android Auto's video surface (and its decoder) is never torn down.
 */
class CarPresentation(
    outerContext: Context,
    display: Display,
    private val fillMode: FillMode,
    private val aaWidth: Int,
    private val aaHeight: Int,
    private val settingsProvider: () -> dev.drivebridge.app.settings.AppSettings,
    private val onVideoSurfaceReady: (Surface?) -> Unit,
    private val buildDashboard: (Context, InfotainmentTab) -> InfotainmentDashboardView,
) : Presentation(outerContext, display) {

    private val dashboardHost = FrameLayout(context)
    private val aaChrome = FrameLayout(context)
    private var overlayLayer: AaOverlayLayer? = null
    private var videoView: SurfaceView? = null
    @Volatile private var sideStrip: AaSideStripView? = null
    private var dashboardView: InfotainmentDashboardView? = null
    private var watchJob: Job? = null
    private var builtDock = DashboardPrefs.current.dockSide
    private var builtScale = DashboardPrefs.current.textScale
    private var builtRevision = DashboardPrefs.current.uiRevision
    private var builtStyle = DashboardPrefs.current.dashStyle
    private var builtLang: dev.drivebridge.app.settings.AppLanguage? = null
    private var mode = DisplayMode.DASHBOARD

    private fun match() = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val metrics = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }

        AaStrip.displayW = metrics.widthPixels
        AaStrip.displayH = metrics.heightPixels
        AaStrip.wantPx = CarScreenGeometry.computeDashboardUiScale(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi).rawDp(AaStrip.STRIP_DP)
        AaStrip.stripPx = if (DashboardPrefs.current.aaSideStrip) AaStrip.stripWidth(metrics.widthPixels) else 0
        root.addView(SurfaceView(context).apply {
            videoView = this
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = onVideoSurfaceReady(holder.surface)
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) = onVideoSurfaceReady(null)
            })
        })

        // Car touches arrive as coordinates, not view clicks: the service hit-tests the same rect.
        val button = CarDisplay.switchButtonRect(metrics.widthPixels, metrics.heightPixels)
        aaChrome.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_pd_dashboard)
                setColorFilter(Color.WHITE)
                contentDescription = context.getString(R.string.car_switch_to_dashboard)
                val pad = button.height() / 4
                setPadding(pad, pad, pad, pad)
                background = GradientDrawable().apply {
                    cornerRadius = button.height() / 2f
                    setColor(Color.parseColor("#B30B1220"))
                    setStroke(2, Color.parseColor("#40FFFFFF"))
                }
            },
            // Absolute LEFT so an Arabic (RTL) layout does not mirror it away from the hit-test rect.
            FrameLayout.LayoutParams(button.width(), button.height(), Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = button.left
                topMargin = button.top
            },
        )
        root.addView(aaChrome, match())
        root.addView(dashboardHost, match())
        setContentView(root)
        layoutVideo()

        buildOverlay()
        rebuildDashboard(InfotainmentTab.COCKPIT)
        show(mode)

        // Dock side, text size or language changed (car Settings or phone): rebuild in place.
        watchJob = CoroutineScope(Dispatchers.Main).launch {
            launch {
                // The beta strip beside Android Auto: switched, or Android Auto restarted with its new margin.
                AaStrip.version.collect { layoutVideo() }
            }
            launch {
                DashboardPrefs.state.collect { p ->
                    val strip = if (p.aaSideStrip) AaStrip.stripWidth(AaStrip.displayW) else 0
                    if (strip != AaStrip.stripPx) { AaStrip.stripPx = strip; AaStrip.changed() }
                    if (p.dockSide != builtDock || p.textScale != builtScale || p.uiRevision != builtRevision || p.dashStyle != builtStyle) {
                        builtStyle = p.dashStyle
                        builtDock = p.dockSide
                        builtScale = p.textScale
                        builtRevision = p.uiRevision
                        rebuildDashboard(InfotainmentTab.SETTINGS)
                    }
                }
            }
            while (true) {
                delay(1_000L)
                if (settingsProvider().language != builtLang) rebuildDashboard(InfotainmentTab.COCKPIT)
            }
        }
    }

    override fun onStop() {
        watchJob?.cancel()
        watchJob = null
        super.onStop()
    }

    private fun buildOverlay() {
        val metrics = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        val scale = CarScreenGeometry.computeDashboardUiScale(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        overlayLayer?.let { aaChrome.removeView(it) }
        overlayLayer = AaOverlayLayer(context, settingsProvider().language == dev.drivebridge.app.settings.AppLanguage.AR, scale)
            .also { aaChrome.addView(it, match()); if (AaStrip.stripPx > 0) it.visibility = View.GONE }
    }

    private fun rebuildDashboard(initialTab: InfotainmentTab) {
        val lang = settingsProvider().language
        if (builtLang != null && builtLang != lang) buildOverlay()
        builtLang = lang
        // Text size from the dashboard settings scales every sp on the car screen.
        val cfg = android.content.res.Configuration(context.resources.configuration).apply {
            fontScale = DashboardPrefs.current.textScale
            setLocale(java.util.Locale(if (lang == dev.drivebridge.app.settings.AppLanguage.AR) "ar" else "en"))
        }
        val scaled = android.view.ContextThemeWrapper(context, context.theme).apply { applyOverrideConfiguration(cfg) }
        dashboardHost.removeAllViews()
        dashboardView = buildDashboard(scaled, initialTab).also { dashboardHost.addView(it, match()) }
    }

    /**
     * Places the Android Auto picture, and the beta strip on its right when it is on: the picture then fills the room
     * left of the strip ([CarDisplay.videoRect] and the touch mapping use the same numbers).
     */
    private fun layoutVideo() {
        val v = videoView ?: return
        val metrics = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        val box = CarDisplay.videoRect(metrics.widthPixels, metrics.heightPixels, aaWidth, aaHeight, fillMode)
        v.layoutParams = FrameLayout.LayoutParams(box.width(), box.height(), Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = box.left
            topMargin = box.top
        }
        sideStrip?.let { aaChrome.removeView(it) }
        sideStrip = null
        val strip = AaStrip.stripPx
        if (strip > 0) {
            val scale = CarScreenGeometry.computeDashboardUiScale(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
            val button = CarDisplay.switchButtonRect(metrics.widthPixels, metrics.heightPixels)
            sideStrip = AaSideStripView(context, settingsProvider().language == dev.drivebridge.app.settings.AppLanguage.AR, scale, button.bottom + button.top)
                .also { aaChrome.addView(it, 0, FrameLayout.LayoutParams(strip, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.LEFT).apply { leftMargin = metrics.widthPixels - strip }) }
        }
        // Nothing of ours on top of Android Auto while the strip is on.
        overlayLayer?.visibility = if (strip > 0) View.GONE else View.VISIBLE
    }

    /** Dashboard or Android Auto, instantly. */
    fun show(mode: DisplayMode) {
        this.mode = mode
        dashboardHost.visibility = if (mode == DisplayMode.DASHBOARD) View.VISIBLE else View.GONE
        aaChrome.visibility = if (mode == DisplayMode.ANDROID_AUTO) View.VISIBLE else View.GONE
    }

    /** Called from the car-link thread: does this touch belong to a control floating over Android Auto? */
    fun overlayHit(x: Int, y: Int): Boolean {
        val strip = AaStrip.stripPx
        if (strip > 0 && sideStrip != null) return x >= AaStrip.displayW - strip
        return overlayLayer?.takeIf { it.visibility == View.VISIBLE }?.hitTest(x, y) == true
    }

    fun showTransientBanner(message: String, fallbackPkg: String? = null) {
        dashboardView?.showTransientBanner(message, fallbackPkg)
    }

    fun navigateBack(): Boolean = dashboardView?.navigateBack() == true
}

/**
 * Manages the VirtualDisplay feeding CarVideoEncoder and what it shows: [DisplayMode.ANDROID_AUTO],
 * [DisplayMode.DASHBOARD], or [DisplayMode.APP_HOST] (a real Android app on the VirtualDisplay).
 */
class CarDisplay(
    private val context: Context,
    private val logger: DiagnosticLogger,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var virtualDisplay: VirtualDisplay? = null
    @Volatile private var presentation: CarPresentation? = null
    private var aaWidth: Int = 800
    private var aaHeight: Int = 480
    private var touchDownTimeMs: Long = 0L

    @Volatile
    var isPublicVirtualDisplay: Boolean = false
        private set

    val virtualDisplayId: Int?
        get() = virtualDisplay?.display?.displayId

    fun start(
        encoderSurface: Surface,
        width: Int,
        height: Int,
        fps: Int,
        densityDpi: Int,
        mode: DisplayMode,
        fillMode: FillMode,
        aaWidth: Int,
        aaHeight: Int,
        telemetryRepository: dev.drivebridge.app.telemetry.PhoneTelemetryRepository,
        mediaController: dev.drivebridge.app.media.MediaSessionController,
        appsRepository: dev.drivebridge.app.apps.InstalledAppsRepository,
        liveStateProvider: () -> LiveCarState,
        settingsProvider: () -> dev.drivebridge.app.settings.AppSettings,
        onSwitchDisplayMode: (DisplayMode) -> Unit,
        onLaunchApp: (packageName: String, allowPhoneFallback: Boolean) -> dev.drivebridge.app.apps.AppLaunchResult,
        onAaSurfaceReady: (Surface?) -> Unit,
    ) {
        stop()
        this.aaWidth = aaWidth
        this.aaHeight = aaHeight
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val resolvedDpi = settingsProvider().effectiveDensityDpi(width, height).coerceIn(120, 320)
        val clampedDpi = if (densityDpi > 0) resolvedDpi else CarScreenGeometry.recommendedDensityDpi(width, height)

        // Prefer PUBLIC + PRESENTATION so third-party apps can target this VirtualDisplay when permitted;
        // gracefully fall back to OWN_CONTENT_ONLY if the OS rejects PUBLIC.
        val publicFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        val privateFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY

        // Android 14+: the display is drawn only as often as the car is sent frames. It followed the
        // phone's 120 Hz panel before, so the GPU drew up to 4x the frames the encoder kept (phone sluggish).
        fun create(flags: Int) = if (android.os.Build.VERSION.SDK_INT >= 34) {
            dm.createVirtualDisplay(
                android.hardware.display.VirtualDisplayConfig.Builder("DriveBridgeCarDisplay", width, height, clampedDpi)
                    .setSurface(encoderSurface).setFlags(flags).setRequestedRefreshRate(fps.toFloat()).build(),
                null,
                null,
            )
        } else {
            dm.createVirtualDisplay("DriveBridgeCarDisplay", width, height, clampedDpi, encoderSurface, flags)
        }
        // Owner 2026-12-09 (item 51): a public display needs CAPTURE_VIDEO_OUTPUT, a system-only permission, so it was
        // refused every time before the private one was made. The private one is the same drawing and encoding path
        // (we only show our own content on it), so it is now made first; public stays only as a fallback.
        virtualDisplay = runCatching {
            create(privateFlags).also { isPublicVirtualDisplay = false }
        }.getOrElse { err ->
            logger.w("CarDisplay", "Private VirtualDisplay refused (${err.message}); trying a public one")
            create(publicFlags).also { isPublicVirtualDisplay = true }
        }
        logger.i(
            "CarDisplay",
            "VirtualDisplay #${virtualDisplay?.display?.displayId} created ${width}x${height} @ ${clampedDpi}dpi ${virtualDisplay?.display?.refreshRate?.toInt()} Hz (public=$isPublicVirtualDisplay)" +
                " = dashboard canvas ${width * 160 / clampedDpi}x${height * 160 / clampedDpi} dp (designed for about 853x480 dp)",
        )
        switchMode(
            mode = mode,
            fillMode = fillMode,
            telemetryRepository = telemetryRepository,
            mediaController = mediaController,
            appsRepository = appsRepository,
            liveStateProvider = liveStateProvider,
            settingsProvider = settingsProvider,
            onSwitchDisplayMode = onSwitchDisplayMode,
            onLaunchApp = onLaunchApp,
            onAaSurfaceReady = onAaSurfaceReady,
        )
    }

    fun switchMode(
        mode: DisplayMode,
        fillMode: FillMode,
        telemetryRepository: dev.drivebridge.app.telemetry.PhoneTelemetryRepository,
        mediaController: dev.drivebridge.app.media.MediaSessionController,
        appsRepository: dev.drivebridge.app.apps.InstalledAppsRepository,
        liveStateProvider: () -> LiveCarState,
        settingsProvider: () -> dev.drivebridge.app.settings.AppSettings,
        onSwitchDisplayMode: (DisplayMode) -> Unit,
        onLaunchApp: (packageName: String, allowPhoneFallback: Boolean) -> dev.drivebridge.app.apps.AppLaunchResult,
        onAaSurfaceReady: (Surface?) -> Unit,
    ) {
        val display = virtualDisplay?.display ?: return
        mainHandler.post {
            if (mode == DisplayMode.APP_HOST) {
                // Nothing of ours may cover the real Android app on this display.
                runCatching { presentation?.dismiss() }
                presentation = null
                logger.i("CarDisplay", "VirtualDisplay #${display.displayId} in APP_HOST mode")
                return@post
            }
            val current = presentation ?: CarPresentation(
                outerContext = context,
                display = display,
                fillMode = fillMode,
                aaWidth = aaWidth,
                aaHeight = aaHeight,
                settingsProvider = settingsProvider,
                onVideoSurfaceReady = onAaSurfaceReady,
                buildDashboard = { ctx, tab ->
                    InfotainmentDashboardView(
                        context = ctx,
                        initialTab = tab,
                        telemetryRepository = telemetryRepository,
                        mediaController = mediaController,
                        appsRepository = appsRepository,
                        liveCarStateProvider = liveStateProvider,
                        settingsProvider = settingsProvider,
                        onSwitchDisplayMode = onSwitchDisplayMode,
                        onLaunchApp = onLaunchApp,
                    )
                },
            )
            runCatching {
                if (presentation == null) {
                    current.show()
                    presentation = current
                }
                current.show(mode)
                logger.i("CarDisplay", "Showing $mode")
            }.onFailure { err -> logger.e("CarDisplay", "Failed to show $mode", err) }
        }
    }

    /** Car touch (0 = DOWN, 1 = UP, 2 = MOVE, car-display pixels) → Android touch on our window. */
    fun dispatchCarTouch(x: Int, y: Int, action: Int) {
        val motionAction = when (action) {
            0 -> android.view.MotionEvent.ACTION_DOWN
            1 -> android.view.MotionEvent.ACTION_UP
            2 -> android.view.MotionEvent.ACTION_MOVE
            else -> return
        }
        mainHandler.post {
            val decor = presentation?.window?.decorView ?: return@post
            val now = android.os.SystemClock.uptimeMillis()
            if (motionAction == android.view.MotionEvent.ACTION_DOWN) {
                touchDownTimeMs = now
            }
            val event = android.view.MotionEvent.obtain(
                if (touchDownTimeMs > 0L) touchDownTimeMs else now,
                now,
                motionAction,
                x.toFloat(),
                y.toFloat(),
                0,
            )
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            runCatching { decor.dispatchTouchEvent(event) }
            event.recycle()
        }
    }

    /** True when a car touch lands on a control drawn over Android Auto. Thread-safe. */
    fun aaOverlayHit(x: Int, y: Int): Boolean = presentation?.overlayHit(x, y) == true

    fun showDashboardBanner(message: String, fallbackPackage: String? = null) {
        mainHandler.post { presentation?.showTransientBanner(message, fallbackPackage) }
    }

    fun handleBackKey(): Boolean {
        val pres = presentation ?: return false
        mainHandler.post { pres.navigateBack() }
        return true
    }

    fun stop() {
        mainHandler.post {
            runCatching { presentation?.dismiss() }
            presentation = null
        }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        isPublicVirtualDisplay = false
        logger.i("CarDisplay", "VirtualDisplay released")
    }

    companion object {
        fun switchButtonRect(displayWidth: Int, displayHeight: Int): Rect =
            CarScreenGeometry.switchButton(displayWidth, displayHeight).toRect()

        fun videoRect(displayWidth: Int, displayHeight: Int, videoWidth: Int, videoHeight: Int, fillMode: FillMode): Rect =
            CarScreenGeometry.videoBox(displayWidth, displayHeight, videoWidth, videoHeight, fillMode).toRect()

        private fun CarScreenGeometry.Box.toRect() = Rect(left, top, right, bottom)
    }
}
