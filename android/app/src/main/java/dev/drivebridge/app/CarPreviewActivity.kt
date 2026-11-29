package dev.drivebridge.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import dev.drivebridge.app.aa.AndroidAutoServer
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.ui.theme.DriveBridgeTheme
import dev.drivebridge.app.video.InfotainmentDashboardView
import kotlinx.coroutines.launch

/**
 * Local Car Preview Activity:
 * Lets the user test both the upgraded Live Android Infotainment Dashboard (real GNSS/IMU,
 * Open-Meteo weather, live OSM tiles, MediaSession, Notifications, and Installed Apps) AND
 * a live AndroidAutoServer projection directly on the phone screen without a car connected.
 */
class CarPreviewActivity : ComponentActivity() {

    private lateinit var app: DriveBridgeApp
    private lateinit var previewServer: AndroidAutoServer
    private var aaWidth = 800
    private var aaHeight = 480

    @Volatile
    private var latestSettings = AppSettings()

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as DriveBridgeApp
        app.telemetryRepository.acquire()
        app.mediaController.start()

        previewServer = AndroidAutoServer(
            context = this,
            identity = app.aaIdentity,
            connectionState = app.connectionState,
            logger = app.logger,
        )

        lifecycleScope.launch {
            app.settingsRepository.settingsFlow.collect { s ->
                latestSettings = s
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
                val snapshot by app.connectionState.snapshot.collectAsState()
                val perf by app.logger.perf.collectAsState()
                val liveCarState by app.carCareRepository.liveCarState.collectAsState()
                var previewMode by remember { mutableStateOf(DisplayMode.DASHBOARD) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    if (previewMode == DisplayMode.DASHBOARD) {
                        AndroidView(
                            factory = { ctx ->
                                InfotainmentDashboardView(
                                    context = ctx,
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
                                )
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 54.dp),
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

                    Surface(
                        color = DriveBridgeColors.BgCanvas.copy(alpha = 0.88f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Preview · ${previewMode.name} · ${snapshot.phase} · ${perf.aaDecodeFps} fps",
                                color = DriveBridgeColors.AccentTeal,
                                fontWeight = FontWeight.Bold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { previewMode = DisplayMode.DASHBOARD },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (previewMode == DisplayMode.DASHBOARD) DriveBridgeColors.AccentTeal else DriveBridgeColors.SurfaceElevated,
                                        contentColor = if (previewMode == DisplayMode.DASHBOARD) Color(0xFF031917) else Color.White,
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("Infotainment")
                                }
                                Button(
                                    onClick = { previewMode = DisplayMode.ANDROID_AUTO },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (previewMode == DisplayMode.ANDROID_AUTO) DriveBridgeColors.AccentTeal else DriveBridgeColors.SurfaceElevated,
                                        contentColor = if (previewMode == DisplayMode.ANDROID_AUTO) Color(0xFF031917) else Color.White,
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("Android Auto")
                                }
                                Button(onClick = { finish() }, shape = RoundedCornerShape(10.dp)) {
                                    Text("Close")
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
