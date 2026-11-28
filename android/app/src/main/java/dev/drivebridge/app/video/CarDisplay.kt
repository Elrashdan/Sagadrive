package dev.drivebridge.app.video

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
 * Custom Canvas automotive speedometer & cockpit dashboard Presentation,
 * optionally loading offline map tiles from assets/tiles/{z}/{x}/{y}.png.
 */
class DashboardPresentation(
    outerContext: Context,
    display: Display,
    private val liveStateProvider: () -> LiveCarState,
) : Presentation(outerContext, display) {

    private var canvasView: DashboardCanvasView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val refreshTick = object : Runnable {
        override fun run() {
            canvasView?.invalidate()
            handler.postDelayed(this, 120L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        canvasView = DashboardCanvasView(context, liveStateProvider)
        setContentView(canvasView!!)
    }

    override fun onStart() {
        super.onStart()
        handler.post(refreshTick)
    }

    override fun onStop() {
        handler.removeCallbacks(refreshTick)
        super.onStop()
    }
}

class DashboardCanvasView(
    context: Context,
    private val liveStateProvider: () -> LiveCarState,
) : View(context) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#070C14") }
    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#101927") }
    private val ringBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1D2C42")
        style = Paint.Style.STROKE
        strokeWidth = 22f
        strokeCap = Paint.Cap.ROUND
    }
    private val ringAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14E0C5")
        style = Paint.Style.STROKE
        strokeWidth = 22f
        strokeCap = Paint.Cap.ROUND
    }
    private val speedTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 112f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8CA3BD")
        textSize = 26f
        textAlign = Paint.Align.CENTER
    }
    private val mapGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B2A40")
        strokeWidth = 2f
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        strokeWidth = 7f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14E0C5")
        style = Paint.Style.FILL
    }

    private val offlineTile: Bitmap? = runCatching {
        context.assets.open("tiles/12/2398/1685.png").use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val state = liveStateProvider()

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Left cockpit panel: Speedometer Gauge
        val gaugeRadius = (minOf(w * 0.45f, h * 0.82f)) * 0.45f
        val cx = w * 0.27f
        val cy = h * 0.52f
        val arcRect = RectF(cx - gaugeRadius, cy - gaugeRadius, cx + gaugeRadius, cy + gaugeRadius)

        canvas.drawArc(arcRect, 140f, 260f, false, ringBgPaint)
        val sweep = (state.speedKmh.coerceIn(0, 220) / 220f) * 260f
        canvas.drawArc(arcRect, 140f, sweep, false, ringAccentPaint)

        canvas.drawText("${state.speedKmh}", cx, cy + 30f, speedTextPaint)
        canvas.drawText("km/h", cx, cy + 72f, labelPaint)

        val lampsText = if (state.headlampsOn) "LIGHTS ON" else "LIGHTS AUTO"
        canvas.drawText("ODO ${state.odometerKm} km · $lampsText", cx, h - 32f, labelPaint)

        // Right cockpit panel: Offline map tile or synthetic road grid
        val mapRect = RectF(w * 0.52f, 28f, w - 28f, h - 28f)
        canvas.drawRoundRect(mapRect, 28f, 28f, panelPaint)

        if (offlineTile != null) {
            val dst = Rect(
                mapRect.left.toInt() + 12,
                mapRect.top.toInt() + 12,
                mapRect.right.toInt() - 12,
                mapRect.bottom.toInt() - 12,
            )
            canvas.drawBitmap(offlineTile, null, dst, null)
        } else {
            val step = 48f
            var gx = mapRect.left + step
            while (gx < mapRect.right) {
                canvas.drawLine(gx, mapRect.top + 16f, gx, mapRect.bottom - 16f, mapGridPaint)
                gx += step
            }
            var gy = mapRect.top + step
            while (gy < mapRect.bottom) {
                canvas.drawLine(mapRect.left + 16f, gy, mapRect.right - 16f, gy, mapGridPaint)
                gy += step
            }
            val midX = mapRect.centerX()
            canvas.drawLine(midX, mapRect.bottom - 36f, midX, mapRect.top + 48f, routePaint)
            val rad = Math.toRadians(state.headingDeg.toDouble())
            val tipX = midX + (sin(rad) * 16.0).toFloat()
            val tipY = mapRect.centerY() - (cos(rad) * 16.0).toFloat()
            canvas.drawCircle(tipX, tipY, 13f, markerPaint)
        }
        canvas.drawText("DriveBridge Cockpit", mapRect.centerX(), mapRect.top + 42f, labelPaint)

        // Same rect the service hit-tests for car touches.
        val button = RectF(CarDisplay.switchButtonRect(width, height))
        canvas.drawRoundRect(button, button.height() / 4f, button.height() / 4f, switchBgPaint)
        val textY = button.centerY() - (switchTextPaint.descent() + switchTextPaint.ascent()) / 2f
        canvas.drawText(switchLabel, button.centerX(), textY, switchTextPaint)
    }

    private val switchLabel = context.getString(R.string.car_switch_to_aa)
    private val switchBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#14E0C5") }
    private val switchTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#031917")
        textSize = 24f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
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
 * AaCarPresentation and DashboardPresentation.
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

    fun start(
        encoderSurface: Surface,
        width: Int,
        height: Int,
        densityDpi: Int,
        mode: DisplayMode,
        fillMode: FillMode,
        aaWidth: Int,
        aaHeight: Int,
        liveStateProvider: () -> LiveCarState,
        onAaSurfaceReady: (Surface?) -> Unit,
    ) {
        stop()
        this.aaWidth = aaWidth
        this.aaHeight = aaHeight
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY

        virtualDisplay = dm.createVirtualDisplay(
            "DriveBridgeCarDisplay",
            width,
            height,
            densityDpi.coerceIn(100, 320),
            encoderSurface,
            flags,
        )
        logger.i("CarDisplay", "VirtualDisplay created ${width}x${height} @ ${densityDpi}dpi")
        switchMode(mode, fillMode, liveStateProvider, onAaSurfaceReady)
    }

    fun switchMode(
        mode: DisplayMode,
        fillMode: FillMode,
        liveStateProvider: () -> LiveCarState,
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
                        liveStateProvider = liveStateProvider,
                    )
                }
            }
            runCatching {
                activePresentation?.show()
                logger.i("CarDisplay", "Presentation active: $mode")
            }.onFailure { err ->
                logger.e("CarDisplay", "Failed to show presentation $mode", err)
            }
        }
    }

    fun stop() {
        mainHandler.post {
            runCatching { activePresentation?.dismiss() }
            activePresentation = null
        }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        logger.i("CarDisplay", "VirtualDisplay released")
    }

    companion object {
        /** Mode-switch button in the top-right corner of the car screen (display pixels). */
        fun switchButtonRect(displayWidth: Int, displayHeight: Int): Rect {
            val h = (displayHeight * 0.11f).toInt().coerceAtLeast(40)
            val w = (h * 2.6f).toInt()
            val margin = h / 4
            return Rect(displayWidth - w - margin, margin, displayWidth - margin, margin + h)
        }

        /**
         * Where the Android Auto picture lands on the car display for [fillMode]:
         * FILL stretches, FIT letterboxes, AUTO_CROP covers and crops the overflow.
         */
        fun videoRect(displayWidth: Int, displayHeight: Int, videoWidth: Int, videoHeight: Int, fillMode: FillMode): Rect {
            if (fillMode == FillMode.FILL || videoWidth <= 0 || videoHeight <= 0) {
                return Rect(0, 0, displayWidth, displayHeight)
            }
            val sx = displayWidth.toFloat() / videoWidth
            val sy = displayHeight.toFloat() / videoHeight
            val scale = if (fillMode == FillMode.FIT) minOf(sx, sy) else maxOf(sx, sy)
            val w = (videoWidth * scale).toInt()
            val h = (videoHeight * scale).toInt()
            val left = (displayWidth - w) / 2
            val top = (displayHeight - h) / 2
            return Rect(left, top, left + w, top + h)
        }
    }
}
