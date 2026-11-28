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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import dev.drivebridge.app.aa.AndroidAutoServer
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.ui.theme.DriveBridgeTheme
import kotlinx.coroutines.launch

/**
 * Debug Car Preview Activity:
 * Runs a real AndroidAutoServer session directly on the phone screen and renders
 * decoded H.264 video + forwards touch events so you can test without the car.
 */
class CarPreviewActivity : ComponentActivity() {

    private lateinit var app: DriveBridgeApp
    private lateinit var previewServer: AndroidAutoServer
    private var aaWidth = 800
    private var aaHeight = 480

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as DriveBridgeApp
        previewServer = AndroidAutoServer(
            context = this,
            identity = app.aaIdentity,
            connectionState = app.connectionState,
            logger = app.logger,
        )

        lifecycleScope.launch {
            val s = app.settingsRepository.currentSettings()
            aaWidth = s.effectiveWidth
            aaHeight = s.effectiveHeight
            previewServer.start(
                scope = lifecycleScope,
                settingsProvider = { app.settingsRepository.currentSettings() },
            )
        }

        setContent {
            DriveBridgeTheme {
                val snapshot by app.connectionState.snapshot.collectAsState()
                val perf by app.logger.perf.collectAsState()

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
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

                    Surface(
                        color = DriveBridgeColors.BgCanvas.copy(alpha = 0.82f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Car Preview · ${snapshot.phase} · ${perf.aaDecodeFps} fps",
                                color = DriveBridgeColors.AccentTeal,
                                fontWeight = FontWeight.Bold,
                            )
                            Button(onClick = { finish() }, shape = RoundedCornerShape(10.dp)) {
                                Text("Close")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        previewServer.stop()
        super.onDestroy()
    }
}
