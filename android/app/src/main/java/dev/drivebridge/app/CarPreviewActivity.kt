package dev.drivebridge.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import dev.drivebridge.app.aa.AndroidAutoServer
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.settings.AppLanguage
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.ui.theme.DriveBridgeTheme
import dev.drivebridge.app.video.CarScreenGeometry
import dev.drivebridge.app.video.InfotainmentDashboardView
import dev.drivebridge.app.video.keyboard.DashboardKeyboardController
import dev.drivebridge.app.video.keyboard.KeyboardLanguage
import dev.drivebridge.app.video.keyboard.ProvideDashboardKeyboard
import kotlinx.coroutines.launch

/**
 * Local Car Preview Activity:
 * Locks the preview viewport to the exact 7-inch head-unit aspect ratio (`800×480`, `1024×600`,
 * or `1280×720`) with black letterboxing, a toggleable 1:1 touch-coordinate + bezel/rail guide
 * overlay, and wraps the Compose root in [ProvideDashboardKeyboard] (`InterceptPlatformTextInput`)
 * so every Compose, EditText, and WebView input uses the global Arabic/English pop-up keyboard.
 */
class CarPreviewActivity : ComponentActivity() {

    private lateinit var app: DriveBridgeApp
    private lateinit var previewServer: AndroidAutoServer
    private lateinit var keyboardController: DashboardKeyboardController
    private var aaWidth = 800
    private var aaHeight = 480

    @Volatile
    private var latestSettings = AppSettings()

    @OptIn(ExperimentalComposeUiApi::class)
    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as DriveBridgeApp
        app.telemetryRepository.acquire()
        app.mediaController.start()
        latestSettings = kotlinx.coroutines.runBlocking { app.settingsRepository.currentSettings() } // the dashboard is built once, in this language

        keyboardController = DashboardKeyboardController(defaultLanguage = KeyboardLanguage.AR)

        previewServer = AndroidAutoServer(
            context = this,
            identity = app.aaIdentity,
            connectionState = app.connectionState,
            logger = app.logger,
        )

        lifecycleScope.launch {
            app.settingsRepository.settingsFlow.collect { s ->
                latestSettings = s
                aaWidth = s.effectiveWidth
                aaHeight = s.effectiveHeight
                keyboardController.updatePreferences(
                    defaultLanguage = if (s.language == AppLanguage.EN) KeyboardLanguage.EN else KeyboardLanguage.AR,
                    arabicIndicDigits = s.keyboardArabicIndicDigits,
                )
                app.installedAppsRepository.refreshInstalledApps(s.pinnedAppPackages)
            }
        }

        lifecycleScope.launch {
            val s = app.settingsRepository.currentSettings()
            latestSettings = s
            aaWidth = s.effectiveWidth
            aaHeight = s.effectiveHeight
            previewServer.start(
                scope = lifecycleScope,
                settingsProvider = { app.settingsRepository.currentSettings() },
                locationProvider = {
                    val tel = app.telemetryRepository.state.value
                    tel.latitude to tel.longitude
                },
            )
        }

        setContent {
            DriveBridgeTheme {
                val settings by app.settingsRepository.settingsFlow.collectAsState(initial = latestSettings)
                val snapshot by app.connectionState.snapshot.collectAsState()
                val perf by app.logger.perf.collectAsState()
                val liveCarState by app.carCareRepository.liveCarState.collectAsState()
                var previewMode by remember { mutableStateOf(DisplayMode.DASHBOARD) }
                var showCoordsOverlay by remember { mutableStateOf(false) }
                var lastTouchCarX by remember { mutableStateOf<Int?>(null) }
                var lastTouchCarY by remember { mutableStateOf<Int?>(null) }
                var previewFrameSize by remember { mutableStateOf(IntSize(800, 480)) }

                val carW = settings.effectiveWidth.coerceAtLeast(480)
                val carH = settings.effectiveHeight.coerceAtLeast(320)
                val carAspect = carW.toFloat() / carH.toFloat()
                val normalizedDpi = settings.effectiveDensityDpi(carW, carH)
                val uiScale = remember(carW, carH, normalizedDpi, settings.uiScaleMultiplier) {
                    CarScreenGeometry.computeDashboardUiScale(carW, carH, normalizedDpi, settings.uiScaleMultiplier)
                }

                ProvideDashboardKeyboard(controller = keyboardController) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    ) {
                        // Top Preview Toolbar (outside the 7-inch car viewport so aspect ratio is pure 1:1)
                        Surface(
                            color = DriveBridgeColors.BgCanvas,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val coordTag = if (showCoordsOverlay && lastTouchCarX != null && lastTouchCarY != null) {
                                    " · (${lastTouchCarX},${lastTouchCarY})"
                                } else {
                                    ""
                                }
                                Text(
                                    text = "${carW}×${carH}@${normalizedDpi}dpi · ${previewMode.name} · ${snapshot.phase.name} · ${perf.aaDecodeFps}fps$coordTag",
                                    color = DriveBridgeColors.AccentTeal,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { previewMode = DisplayMode.DASHBOARD },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (previewMode == DisplayMode.DASHBOARD) DriveBridgeColors.AccentTeal else DriveBridgeColors.SurfaceElevated,
                                            contentColor = if (previewMode == DisplayMode.DASHBOARD) Color(0xFF031917) else Color.White,
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text("Infotainment", fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = { previewMode = DisplayMode.ANDROID_AUTO },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (previewMode == DisplayMode.ANDROID_AUTO) DriveBridgeColors.AccentTeal else DriveBridgeColors.SurfaceElevated,
                                            contentColor = if (previewMode == DisplayMode.ANDROID_AUTO) Color(0xFF031917) else Color.White,
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text("Android Auto", fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = { showCoordsOverlay = !showCoordsOverlay },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (showCoordsOverlay) DriveBridgeColors.AccentAmber else DriveBridgeColors.SurfaceElevated,
                                            contentColor = if (showCoordsOverlay) Color.Black else Color.White,
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text("1:1 Coords", fontSize = 12.sp)
                                    }
                                    Button(onClick = { finish() }, shape = RoundedCornerShape(10.dp)) {
                                        Text("Close", fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        // Aspect-Ratio-Locked 7-Inch Head-Unit Frame with Black Letterboxing
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(Color.Black),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(carAspect) // the largest frame that fits both ways
                                    .background(DriveBridgeColors.BgCanvas)
                                    .onSizeChanged { previewFrameSize = it }
                                    .pointerInteropFilter { ev ->
                                        if (showCoordsOverlay && ev.actionMasked in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE)) {
                                            val bw = previewFrameSize.width.coerceAtLeast(1)
                                            val bh = previewFrameSize.height.coerceAtLeast(1)
                                            // Do not consume touches; normalize into exact carW x carH space when debug overlay is active
                                            lastTouchCarX = ((ev.x / bw) * carW).toInt().coerceIn(0, carW)
                                            lastTouchCarY = ((ev.y / bh) * carH).toInt().coerceIn(0, carH)
                                        }
                                        false
                                    },
                            ) {
                                if (previewMode == DisplayMode.DASHBOARD) {
                                    AndroidView(
                                        factory = { phone -> dev.drivebridge.app.video.CarPreviewFrame(phone) { ctx ->
                                            InfotainmentDashboardView(
                                                context = ctx,
                                                carSize = 1024 to 592,
                                                telemetryRepository = app.telemetryRepository,
                                                mediaController = app.mediaController,
                                                appsRepository = app.installedAppsRepository,
                                                liveCarStateProvider = {
                                                    val tel = app.telemetryRepository.state.value
                                                    liveCarState.copy(
                                                        speedKmh = if (liveCarState.speedKmh > 0) liveCarState.speedKmh else tel.speedKmh,
                                                        headingDeg = tel.bearingDeg,
                                                    )
                                                },
                                                settingsProvider = { latestSettings },
                                                onSwitchDisplayMode = { mode ->
                                                    previewMode = if (mode == DisplayMode.ANDROID_AUTO) {
                                                        DisplayMode.ANDROID_AUTO
                                                    } else {
                                                        DisplayMode.DASHBOARD
                                                    }
                                                },
                                                onLaunchApp = { pkg, allowFallback ->
                                                    app.installedAppsRepository.launchApp(
                                                        packageName = pkg,
                                                        virtualDisplayId = null,
                                                        virtualDisplayIsPublic = false,
                                                        currentSpeedKmh = app.telemetryRepository.state.value.speedKmh,
                                                        settings = latestSettings,
                                                        allowPhoneFallback = allowFallback || true,
                                                    )
                                                },
                                                keyboardController = keyboardController,
                                            )
                                        } },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    AndroidView(
                                        factory = { ctx ->
                                            SurfaceView(ctx).apply {
                                                holder.addCallback(object : SurfaceHolder.Callback {
                                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                                        previewServer.attachVideoSurface(holder.surface, aaWidth, aaHeight)
                                                    }

                                                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                                        previewServer.attachVideoSurface(holder.surface, aaWidth, aaHeight)
                                                    }

                                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                                        previewServer.attachVideoSurface(null, aaWidth, aaHeight)
                                                    }
                                                })
                                                setOnTouchListener { v, event ->
                                                    val vw = v.width.coerceAtLeast(1)
                                                    val vh = v.height.coerceAtLeast(1)
                                                    val x = ((event.x / vw) * aaWidth).toInt().coerceIn(0, aaWidth)
                                                    val y = ((event.y / vh) * aaHeight).toInt().coerceIn(0, aaHeight)
                                                    if (showCoordsOverlay) {
                                                        lastTouchCarX = x
                                                        lastTouchCarY = y
                                                    }
                                                    val aaAction = when (event.actionMasked) {
                                                        MotionEvent.ACTION_DOWN -> 0
                                                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1
                                                        MotionEvent.ACTION_MOVE -> 2
                                                        else -> -1
                                                    }
                                                    if (aaAction >= 0) {
                                                        previewServer.sendTouch(x, y, aaAction)
                                                    }
                                                    true
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                                // Optional 1:1 Safe-Inset & 68 dp Side-Rail Verification Overlay
                                if (showCoordsOverlay) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val sx = size.width / carW.toFloat()
                                        val sy = size.height / carH.toFloat()
                                        val insetX = uiScale.bezelInsetPx * sx
                                        val insetY = uiScale.bezelInsetPx * sy
                                        val railW = uiScale.railWidthPx * sx

                                        // 10 dp bezel safe margin guide
                                        drawRect(
                                            color = Color(0xCC14E0C5),
                                            topLeft = Offset(insetX, insetY),
                                            size = Size(size.width - insetX * 2f, size.height - insetY * 2f),
                                            style = Stroke(width = 2f),
                                        )
                                        // 68 dp rail boundary guide
                                        val railLeft = if (settings.isRailOnRight()) {
                                            size.width - insetX - railW
                                        } else {
                                            insetX
                                        }
                                        drawRect(
                                            color = Color(0xCCF59E0B),
                                            topLeft = Offset(railLeft, insetY),
                                            size = Size(railW, size.height - insetY * 2f),
                                            style = Stroke(width = 2f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        previewServer.stop()
        app.telemetryRepository.release()
        super.onDestroy()
    }
}
