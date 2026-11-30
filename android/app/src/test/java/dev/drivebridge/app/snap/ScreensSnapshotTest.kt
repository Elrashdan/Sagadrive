package dev.drivebridge.app.snap

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import dev.drivebridge.app.apps.InstalledAppsRepository
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.ConnectionSnapshot
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.connection.TransportKind
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.settings.SettingsRepository
import dev.drivebridge.app.telemetry.PhoneTelemetryRepository
import dev.drivebridge.app.ui.screens.HomeScreen
import dev.drivebridge.app.ui.theme.DriveBridgeTheme
import dev.drivebridge.app.video.InfotainmentDashboardView
import org.junit.Rule
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import org.junit.Test

class CarSnapshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_7.copy(screenWidth = 1024, screenHeight = 592, xdpi = 200, ydpi = 200, density = Density.create(200), locale = "ar", softButtons = false, orientation = com.android.resources.ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.NoActionBar",
    )

    private fun clearRadar() {
        val f = dev.drivebridge.app.safety.RoadSafetyEngine::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(dev.drivebridge.app.safety.RoadSafetyEngine) as kotlinx.coroutines.flow.MutableStateFlow<dev.drivebridge.app.safety.RoadSafetyState>).value = dev.drivebridge.app.safety.RoadSafetyState(limitKmh = 80)
    }

    @org.junit.Before fun reset() = clearRadar()

    private fun dash(lang: dev.drivebridge.app.settings.AppLanguage = dev.drivebridge.app.settings.AppLanguage.AR): InfotainmentDashboardView {
        val ctx = paparazzi.context
        ctx.applicationInfo.flags = ctx.applicationInfo.flags or android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL
        val logger = DiagnosticLogger(ctx)
        return InfotainmentDashboardView(
            context = ctx,
            telemetryRepository = PhoneTelemetryRepository(ctx, SettingsRepository(ctx), logger),
            mediaController = MediaSessionController(ctx, logger),
            appsRepository = InstalledAppsRepository(ctx, logger),
            liveCarStateProvider = { LiveCarState() },
            settingsProvider = { AppSettings(language = lang) },
            onSwitchDisplayMode = {},
            onLaunchApp = { _, _ -> throw IllegalStateException() },
        )
    }

    private fun InfotainmentDashboardView.tab(name: String) {
        val m = InfotainmentDashboardView::class.java.getDeclaredMethod("selectTab", dev.drivebridge.app.video.InfotainmentTab::class.java)
        m.isAccessible = true
        m.invoke(this, dev.drivebridge.app.video.InfotainmentTab.valueOf(name))
    }

    @Test
    fun dashboard() = paparazzi.snapshot(dash())

    @Test
    fun appsGrid() = paparazzi.snapshot(dash().apply { tab("APPS") })

    @Test fun settings() = paparazzi.snapshot(dash().apply { tab("SETTINGS") })
    @Test fun media() = paparazzi.snapshot(dash().apply { tab("MEDIA") })
    @Test fun notifications() = paparazzi.snapshot(dash().apply { tab("NOTIFICATIONS") })

    private fun injectRadar() {
        val f = dev.drivebridge.app.safety.RoadSafetyEngine::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val flow = f.get(dev.drivebridge.app.safety.RoadSafetyEngine) as kotlinx.coroutines.flow.MutableStateFlow<dev.drivebridge.app.safety.RoadSafetyState>
        flow.value = dev.drivebridge.app.safety.RoadSafetyState(
            speedKmh = 92, limitKmh = 80, overLimit = true,
            radar = dev.drivebridge.app.safety.RadarAlert(dev.drivebridge.app.safety.RadarPoint("x", 30.0, 31.0, 80, false), 430, 80),
        )
    }

    @Test fun dashboardRadar() {
        injectRadar()
        paparazzi.snapshot(dash())
    }

    @Test fun aaOverlay() {
        injectRadar()
        val rf = dev.drivebridge.app.radio.RadioEngine::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val rflow = rf.get(dev.drivebridge.app.radio.RadioEngine) as kotlinx.coroutines.flow.MutableStateFlow<dev.drivebridge.app.radio.RadioState>
        rflow.value = dev.drivebridge.app.radio.RadioState(station = dev.drivebridge.app.radio.RadioStation("p", "نجوم إف إم"), isPlaying = true, sessionActive = true)
        val ctx = paparazzi.context
        val scale = dev.drivebridge.app.video.CarScreenGeometry.computeDashboardUiScale(1024, 592, 200)
        val layer = dev.drivebridge.app.video.AaOverlayLayer(ctx, true, scale)
        val root = android.widget.FrameLayout(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#2B3A2E"))
            addView(layer, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        val sync = dev.drivebridge.app.video.AaOverlayLayer::class.java.getDeclaredMethod("sync").apply { isAccessible = true }
        repeat(2) {
            root.measure(android.view.View.MeasureSpec.makeMeasureSpec(1024, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(592, android.view.View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1024, 592)
            sync.invoke(layer)
        }
        // Touch routing over Android Auto: only touches ON an overlay go to it, the rest go to AA.
        val rects = dev.drivebridge.app.video.AaOverlayLayer::class.java.getDeclaredField("rects").apply { isAccessible = true }.get(layer)
        val cap = (layer.getChildAt(0))
        org.junit.Assert.assertTrue("capsule takes its own touches: rects=$rects cap=${cap.left},${cap.top} ${cap.width}x${cap.height} t=${cap.translationX},${cap.translationY} vis=${cap.visibility}", layer.hitTest(512, 34))
        org.junit.Assert.assertFalse("map area stays with Android Auto", layer.hitTest(512, 300))
        org.junit.Assert.assertFalse("left edge stays with Android Auto", layer.hitTest(20, 300))
        paparazzi.snapshot(root)
    }

    /**
     * Exactly the car's path: the head unit reports car pixels (1024x600) → UsbLinkForegroundService
     * scales them to the encoder size (1024x592) → CarDisplay.dispatchCarTouch builds a MotionEvent
     * and dispatches it to the dashboard window's root.
     */
    private fun carTouch(root: android.view.View, encX: Int, encY: Int, action: Int, downTime: Long) {
        val cw = 1024; val ch = 600; val dw = 1024; val dh = 592
        val carX = (encX * cw + dw - 1) / dw
        val carY = (encY * ch + dh - 1) / dh
        val x = carX * dw / cw
        val y = carY * dh / ch
        val ev = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
        root.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun centerIn(root: android.view.View, v: android.view.View): Pair<Int, Int> {
        var x = v.width / 2f
        var y = v.height / 2f
        var cur: android.view.View? = v
        while (cur != null && cur !== root) {
            x += cur.left + cur.translationX - cur.scrollX
            y += cur.top + cur.translationY - cur.scrollY
            cur = cur.parent as? android.view.View
        }
        return x.toInt() to y.toInt()
    }

    private fun anyPressed(v: android.view.View): Boolean =
        v.isPressed || (v is android.view.ViewGroup && (0 until v.childCount).any { anyPressed(v.getChildAt(it)) })

    @Test
    fun carTouchesReachDashboardControls() {
        val d = dash()
        d.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1024, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(592, android.view.View.MeasureSpec.EXACTLY),
        )
        d.layout(0, 0, 1024, 592)
        @Suppress("UNCHECKED_CAST")
        val items = InfotainmentDashboardView::class.java.getDeclaredField("dockTabItems").apply { isAccessible = true }
            .get(d) as Map<dev.drivebridge.app.video.InfotainmentTab, android.view.View>
        for ((tab, v) in items) {
            val (cx, cy) = centerIn(d, v)
            org.junit.Assert.assertTrue("$tab is on screen at ($cx,$cy)", cx in 0 until 1024 && cy in 0 until 592)
            val down = android.os.SystemClock.uptimeMillis()
            carTouch(d, cx, cy, android.view.MotionEvent.ACTION_DOWN, down)
            org.junit.Assert.assertTrue("car touch DOWN at ($cx,$cy) presses $tab", anyPressed(v))
            carTouch(d, cx, cy, android.view.MotionEvent.ACTION_CANCEL, down)
            org.junit.Assert.assertFalse("CANCEL releases $tab", anyPressed(v))
        }
        // A tap on empty map must not press any dock control.
        val down = android.os.SystemClock.uptimeMillis()
        carTouch(d, 400, 300, android.view.MotionEvent.ACTION_DOWN, down)
        org.junit.Assert.assertFalse(items.values.any { anyPressed(it) })
        carTouch(d, 400, 300, android.view.MotionEvent.ACTION_UP, down)
    }

    @Test
    fun dashboardEnglish() = paparazzi.snapshot(dash(dev.drivebridge.app.settings.AppLanguage.EN))

    @Test
    fun keyboard() = paparazzi.snapshot(dash().apply {
        keyboardController.openCallbackSession(hint = "إلى فين؟", onSubmit = {})
        val kb = dev.drivebridge.app.video.keyboard.DashboardKeyboardPopupView::class.java
        val field = InfotainmentDashboardView::class.java.getDeclaredField("keyboardPopupView").apply { isAccessible = true }
        val popup = field.get(this)
        val m = kb.declaredMethods.first { it.name == "renderState" && it.parameterCount == 2 }
        m.isAccessible = true
        m.invoke(popup, keyboardController.state.value, true)
        (popup as android.view.View).findViewWithTag<android.view.View>("x")
    })
}

class PhoneSnapshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(locale = "ar", softButtons = false))

    private fun home(s: ConnectionSnapshot) = paparazzi.snapshot {
        DriveBridgeTheme {
            Box(Modifier.fillMaxSize().background(dev.drivebridge.app.ui.theme.DriveBridgeColors.BgCanvas)) {
                HomeScreen(true, s, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
    }

    private fun shell(tab: dev.drivebridge.app.ui.screens.PhoneTab, content: @androidx.compose.runtime.Composable () -> Unit) = paparazzi.snapshot {
        DriveBridgeTheme {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
                androidx.compose.material3.Scaffold(containerColor = dev.drivebridge.app.ui.theme.DriveBridgeColors.BgCanvas, bottomBar = { dev.drivebridge.app.ui.screens.PhoneTabBar(true, tab) {} }) { p ->
                    Box(Modifier.fillMaxSize().then(androidx.compose.ui.Modifier.padding(p))) { content() }
                }
            }
        }
    }

    @Test fun settingsTab() = shell(dev.drivebridge.app.ui.screens.PhoneTab.SETTINGS) {
        dev.drivebridge.app.ui.screens.SettingsScreen(AppSettings(), dev.drivebridge.app.aa.IdentityLoadResult.Invalid("x", "y"), null, true, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }

    @Test fun dashboardTab() = shell(dev.drivebridge.app.ui.screens.PhoneTab.DASHBOARD) {
        dev.drivebridge.app.ui.screens.DashboardTabScreen(true, {}, {}, {})
    }

    @Test fun homeTab() = shell(dev.drivebridge.app.ui.screens.PhoneTab.HOME) {
        HomeScreen(true, ConnectionSnapshot(aaServerReachable = true), {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }

    @Test fun ready() = home(ConnectionSnapshot(aaServerReachable = true))
    @Test fun readyEnglish() = paparazzi.snapshot {
        DriveBridgeTheme {
            Box(Modifier.fillMaxSize().background(dev.drivebridge.app.ui.theme.DriveBridgeColors.BgCanvas)) {
                HomeScreen(false, ConnectionSnapshot(aaServerReachable = true, usbCableAttached = true), {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
    }
    @Test fun connected() = home(ConnectionSnapshot(phase = ConnectionPhase.CONNECTED, aaServerReachable = true, usbCableAttached = true, carScreenLinked = true, transportKind = TransportKind.USB_ACCESSORY, displayMode = DisplayMode.ANDROID_AUTO, connectedCarName = "JSBD36-PROT", carWidth = 1024, carHeight = 600))
    @Test fun attention() = home(ConnectionSnapshot(phase = ConnectionPhase.NEEDS_TAP, usbCableAttached = true, carScreenLinked = false, transportKind = TransportKind.USB_ACCESSORY, detailAr = "Android Auto مش بيرد. افتح Android Auto ← القائمة ⋮ ← Stop ثم Start head unit server.", detailEn = ""))
}

