package dev.drivebridge.app.video

import android.app.Presentation
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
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
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.drivebridge.app.R
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.FillMode
import kotlin.math.cos
import kotlin.math.sin

/**
 * Presentation rendering decoded Android Auto H.264 video onto the VirtualDisplay.
 */
class AaCarPresentation(
    outerContext: Context,
    display: Display,
    private val fillMode: FillMode,
    private val aaWidth: Int,
    private val aaHeight: Int,
    private val onVideoSurfaceReady: (Surface?) -> Unit,
) : Presentation(outerContext, display) {

    private var keyboardOverlay: TouchKeyboardView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
        }

        val metrics = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        val video = CarDisplay.videoRect(metrics.widthPixels, metrics.heightPixels, aaWidth, aaHeight, fillMode)
        val surfaceView = SurfaceView(context).apply {
            val lp = FrameLayout.LayoutParams(video.width(), video.height(), Gravity.CENTER)
            layoutParams = lp
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    onVideoSurfaceReady(holder.surface)
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    onVideoSurfaceReady(holder.surface)
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    onVideoSurfaceReady(null)
                }
            })
        }

        root.addView(surfaceView)

        // Car touches arrive as coordinates, not view clicks: the service hit-tests the same rect.
        val button = CarDisplay.switchButtonRect(metrics.widthPixels, metrics.heightPixels)
        val switchLabel = TextView(context).apply {
            text = context.getString(R.string.car_switch_to_dashboard)
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = button.height() / 4f
                setColor(Color.parseColor("#B30B1220"))
            }
        }
        root.addView(
            switchLabel,
            // Absolute LEFT so an Arabic (RTL) layout does not mirror it away from the hit-test rect.
            FrameLayout.LayoutParams(button.width(), button.height(), Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = button.left
                topMargin = button.top
            },
        )
        setContentView(root)
    }

    fun showTouchKeyboard(onKey: (String) -> Unit, onDismiss: () -> Unit) {
        val decor = window?.decorView as? ViewGroup ?: return
        if (keyboardOverlay == null) {
            keyboardOverlay = TouchKeyboardView(context, onKey = onKey, onClose = {
                hideTouchKeyboard()
                onDismiss()
            })
            decor.addView(
                keyboardOverlay,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM,
                )
            )
        }
        keyboardOverlay?.visibility = View.VISIBLE
    }

    fun hideTouchKeyboard() {
        keyboardOverlay?.visibility = View.GONE
    }
}

/**
 * Live Android Infotainment Presentation rendered on the car's VirtualDisplay.
 * Powered by real phone sensors, live OSM map tiles, Open-Meteo weather, MediaSession controls,
 * real installed Android apps, and smartwatch-style two-way notifications.
 */
class DashboardPresentation(
    outerContext: Context,
    display: Display,
    private val telemetryRepository: dev.drivebridge.app.telemetry.PhoneTelemetryRepository,
    private val mediaController: dev.drivebridge.app.media.MediaSessionController,
    private val appsRepository: dev.drivebridge.app.apps.InstalledAppsRepository,
    private val liveStateProvider: () -> LiveCarState,
    private val settingsProvider: () -> dev.drivebridge.app.settings.AppSettings,
    private val onSwitchDisplayMode: (DisplayMode) -> Unit,
    private val onLaunchApp: (packageName: String, allowPhoneFallback: Boolean) -> dev.drivebridge.app.apps.AppLaunchResult,
) : Presentation(outerContext, display) {

    var dashboardView: InfotainmentDashboardView? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = InfotainmentDashboardView(
            context = context,
            telemetryRepository = telemetryRepository,
            mediaController = mediaController,
            appsRepository = appsRepository,
            liveCarStateProvider = liveStateProvider,
            settingsProvider = settingsProvider,
            onSwitchDisplayMode = onSwitchDisplayMode,
            onLaunchApp = onLaunchApp,
        )
        dashboardView = view
        setContentView(view)
    }

    fun showTransientBanner(message: String, fallbackPkg: String? = null) {
        dashboardView?.showTransientBanner(message, fallbackPkg)
    }

    fun navigateBack(): Boolean = dashboardView?.navigateBack() == true
}

/**
 * Lightweight on-screen touch keyboard overlay for car screens lacking IME input.
 */
class TouchKeyboardView(
    context: Context,
    private val onKey: (String) -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#E60B1220"))
        setPadding(12, 12, 12, 12)

        val rows = listOf(
            listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
            listOf("A", "S", "D", "F", "G", "H", "J", "K", "L"),
            listOf("Z", "X", "C", "V", "B", "N", "M", "⌫"),
            listOf("SPACE", "DONE"),
        )

        rows.forEach { keys ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            keys.forEach { label ->
                val btn = Button(context).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    setBackgroundColor(Color.parseColor("#1D2A3F"))
                    textSize = 14f
                    setOnClickListener {
                        when (label) {
                            "DONE" -> onClose()
                            "SPACE" -> onKey(" ")
                            "⌫" -> onKey("\b")
                            else -> onKey(label)
                        }
                    }
                }
                val lp = LayoutParams(0, LayoutParams.WRAP_CONTENT, if (label == "SPACE") 3f else 1f).apply {
                    setMargins(4, 4, 4, 4)
                }
                row.addView(btn, lp)
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }
}

/**
 * Manages the VirtualDisplay feeding CarVideoEncoder and switches seamlessly between
 * [DisplayMode.ANDROID_AUTO], [DisplayMode.DASHBOARD] (Live Infotainment), and
 * [DisplayMode.APP_HOST] (hosting real installed Android apps on the VirtualDisplay).
 */
class CarDisplay(
    private val context: Context,
    private val logger: DiagnosticLogger,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var virtualDisplay: VirtualDisplay? = null
    private var activePresentation: Presentation? = null
    private var activeMode: DisplayMode = DisplayMode.ANDROID_AUTO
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
        val clampedDpi = densityDpi.coerceIn(100, 320)

        // Prefer PUBLIC + PRESENTATION so third-party apps can target this VirtualDisplay when permitted;
        // gracefully fall back to OWN_CONTENT_ONLY if the OS rejects PUBLIC.
        val publicFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        val privateFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY

        virtualDisplay = runCatching {
            dm.createVirtualDisplay(
                "DriveBridgeCarDisplay",
                width,
                height,
                clampedDpi,
                encoderSurface,
                publicFlags,
            ).also { isPublicVirtualDisplay = true }
        }.getOrElse { err ->
            logger.w("CarDisplay", "Public VirtualDisplay rejected (${err.message}); falling back to private display")
            isPublicVirtualDisplay = false
            dm.createVirtualDisplay(
                "DriveBridgeCarDisplay",
                width,
                height,
                clampedDpi,
                encoderSurface,
                privateFlags,
            )
        }
        logger.i(
            "CarDisplay",
            "VirtualDisplay #${virtualDisplay?.display?.displayId} created ${width}x${height} @ ${clampedDpi}dpi (public=$isPublicVirtualDisplay)",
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
        activeMode = mode
        val display = virtualDisplay?.display ?: return
        mainHandler.post {
            runCatching { activePresentation?.dismiss() }
            activePresentation = when (mode) {
                DisplayMode.ANDROID_AUTO -> AaCarPresentation(
                    outerContext = context,
                    display = display,
                    fillMode = fillMode,
                    aaWidth = aaWidth,
                    aaHeight = aaHeight,
                    onVideoSurfaceReady = onAaSurfaceReady,
                )
                DisplayMode.DASHBOARD -> {
                    onAaSurfaceReady(null)
                    DashboardPresentation(
                        outerContext = context,
                        display = display,
                        telemetryRepository = telemetryRepository,
                        mediaController = mediaController,
                        appsRepository = appsRepository,
                        liveStateProvider = liveStateProvider,
                        settingsProvider = settingsProvider,
                        onSwitchDisplayMode = onSwitchDisplayMode,
                        onLaunchApp = onLaunchApp,
                    )
                }
                DisplayMode.APP_HOST -> {
                    // Dismiss opaque presentation so the real Android app launched onto
                    // virtualDisplay.display.displayId is unobstructed on the car screen.
                    onAaSurfaceReady(null)
                    null
                }
            }
            if (activePresentation != null) {
                runCatching {
                    activePresentation?.show()
                    logger.i("CarDisplay", "Presentation active: $mode")
                }.onFailure { err ->
                    logger.e("CarDisplay", "Failed to show presentation $mode", err)
                }
            } else {
                logger.i("CarDisplay", "VirtualDisplay #${display.displayId} in APP_HOST mode")
            }
        }
    }

    /**
     * Converts raw CarbitLink touch coordinates (0 = DOWN, 1 = UP, 2 = MOVE) into standard Android
     * [android.view.MotionEvent]s dispatched to the active [DashboardPresentation] view hierarchy.
     */
    fun dispatchCarTouch(x: Int, y: Int, action: Int) {
        val motionAction = when (action) {
            0 -> android.view.MotionEvent.ACTION_DOWN
            1 -> android.view.MotionEvent.ACTION_UP
            2 -> android.view.MotionEvent.ACTION_MOVE
            else -> return
        }
        mainHandler.post {
            val decor = activePresentation?.window?.decorView ?: return@post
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
            runCatching { decor.dispatchTouchEvent(event) }
            event.recycle()
        }
    }

    fun showDashboardBanner(message: String, fallbackPackage: String? = null) {
        mainHandler.post {
            (activePresentation as? DashboardPresentation)?.showTransientBanner(message, fallbackPackage)
        }
    }

    fun handleBackKey(): Boolean {
        var handled = false
        val pres = activePresentation as? DashboardPresentation
        if (pres != null) {
            mainHandler.post { pres.navigateBack() }
            handled = true
        }
        return handled
    }

    fun stop() {
        mainHandler.post {
            runCatching { activePresentation?.dismiss() }
            activePresentation = null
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
