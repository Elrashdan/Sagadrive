package com.protonsaga.headunit

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import com.protonsaga.headunit.notifications.CarNotificationListenerService
import com.protonsaga.headunit.obd.Elm327ObdClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private var cockpitWebView: WebView? = null
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var obdClient: Elm327ObdClient
    private var locationManager: LocationManager? = null
    private var obdCollectJob: Job? = null
    private var notifCollectJob: Job? = null
    private var linkMonitorJob: Job? = null
    private var isCockpitMode: Boolean = false
    private val diagnosticLogs = ArrayDeque<String>(60)

    private val usbAccessoryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> {
                    appendLog("USB_ACCESSORY_ATTACHED broadcast received")
                    handleCarUsbConnectionIntent(intent)
                    pushLinkStatusOnce()
                }
                UsbManager.ACTION_USB_ACCESSORY_DETACHED -> {
                    appendLog("USB_ACCESSORY_DETACHED broadcast received")
                    pushLinkStatusOnce()
                }
            }
        }
    }

    private val nativeLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            pushGpsToWebView(location)
        }
        override fun onProviderEnabled(provider: String) {
            appendLog("Location provider enabled: $provider")
            pushLinkStatusOnce()
        }
        override fun onProviderDisabled(provider: String) {
            appendLog("Location provider disabled: $provider")
            pushLinkStatusOnce()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        obdClient = Elm327ObdClient(activityScope)
        isCockpitMode = !isPhoneFormFactor()
        appendLog("App started · formFactor=${if (isPhoneFormFactor()) "phone" else "headunit"} · SDK=${Build.VERSION.SDK_INT}")

        applyScreenMode(if (isCockpitMode) "cockpit" else "companion")
        handleCarUsbConnectionIntent(intent)
        registerUsbReceiver()
        requestCarPermissions()

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        val webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#060E0D"))

            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.setGeolocationEnabled(true)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true

            addJavascriptInterface(
                ProtonAndroidBridge(
                    context = this@MainActivity,
                    isPhoneDevice = { isPhoneFormFactor() },
                    onSetScreenMode = { mode -> runOnUiThread { applyScreenMode(mode) } },
                    onConnectObd = { mac -> connectRealObd2(mac) },
                    onDisconnectObd = { obdClient.disconnect() },
                    onGetLogs = { getFormattedLogs() },
                    onLogEvent = { msg -> appendLog(msg) },
                    onRefreshLinkStatus = { pushLinkStatusOnce() }
                ),
                "ProtonAndroidBridge"
            )

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    startNativeGpsUpdates()
                    startNativeStreams()
                    startLinkMonitor()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, true, false)
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                    request?.grant(request.resources)
                }
            }
        }

        cockpitWebView = webView
        setContentView(webView)
        webView.loadUrl("https://appassets.androidplatform.net/index.html")
    }

    private fun isPhoneFormFactor(): Boolean {
        val cfg = resources.configuration
        val isCarMode = (cfg.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_CAR
        val isTabletOrHeadUnit = cfg.smallestScreenWidthDp >= 600
        return !isCarMode && !isTabletOrHeadUnit
    }

    private fun applyScreenMode(mode: String) {
        if (mode == "cockpit") {
            isCockpitMode = true
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            enableImmersiveMode()
            appendLog("Switched display mode -> Car Cockpit (Landscape)")
        } else {
            isCockpitMode = false
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            disableImmersiveMode()
            appendLog("Switched display mode -> Phone Companion (Portrait)")
        }
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbAccessoryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbAccessoryReceiver, filter)
        }
    }

    private fun appendLog(entry: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        synchronized(diagnosticLogs) {
            if (diagnosticLogs.size >= 60) {
                diagnosticLogs.removeFirst()
            }
            diagnosticLogs.addLast("[$ts] $entry")
        }
    }

    private fun getFormattedLogs(): String {
        val header = buildString {
            appendLine("=== Proton Saga Drive Link Diagnostics ===")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / SDK ${Build.VERSION.SDK_INT})")
            appendLine("Form Factor: ${if (isPhoneFormFactor()) "Phone Companion" else "Car Head Unit"}")
            val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager
            val acc = usbManager?.accessoryList?.firstOrNull()
            if (acc != null) {
                appendLine("USB Accessory: mfr=${acc.manufacturer}, model=${acc.model}, desc=${acc.description}, ver=${acc.version}")
            } else {
                appendLine("USB Accessory: none attached")
            }
            appendLine("-----------------------------------------")
        }
        val body = synchronized(diagnosticLogs) { diagnosticLogs.joinToString("\n") }
        return header + body
    }

    private fun startLinkMonitor() {
        linkMonitorJob?.cancel()
        linkMonitorJob = activityScope.launch {
            while (isActive) {
                pushLinkStatusOnce()
                delay(2500L)
            }
        }
    }

    private fun pushLinkStatusOnce() {
        activityScope.launch {
            val serverRunning = withContext(Dispatchers.IO) { probeAndroidAutoHeadUnitServer() }
            val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager
            val accessory = usbManager?.accessoryList?.firstOrNull()
            val cableConnected = accessory != null
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val btEnabled = btManager?.adapter?.isEnabled == true
            val locManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val gpsEnabled = locManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
            val notifGranted = NotificationManagerCompat.getEnabledListenerPackages(this@MainActivity)
                .contains(packageName)

            val payload = JSONObject().apply {
                put("serverRunning", serverRunning)
                put("cableConnected", cableConnected)
                put("carConnected", cableConnected && (serverRunning || isCockpitMode))
                put("usbAccessoryConnected", cableConnected)
                put("accessoryManufacturer", accessory?.manufacturer ?: "")
                put("accessoryModel", accessory?.model ?: "")
                put("accessoryDescription", accessory?.description ?: "")
                put("bluetoothEnabled", btEnabled)
                put("gpsEnabled", gpsEnabled)
                put("notificationAccessGranted", notifGranted)
                put("isPhoneFormFactor", isPhoneFormFactor())
                put("screenMode", if (isCockpitMode) "cockpit" else "companion")
            }.toString()

            cockpitWebView?.evaluateJavascript(
                "window.onNativeLinkStatusUpdate && window.onNativeLinkStatusUpdate($payload);",
                null
            )
        }
    }

    private fun probeAndroidAutoHeadUnitServer(): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", 5277), 300)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startNativeGpsUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return

        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        locationManager = lm

        try {
            val lastGps = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (lastGps != null) {
                pushGpsToWebView(lastGps)
            }
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    1f,
                    nativeLocationListener
                )
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    3000L,
                    5f,
                    nativeLocationListener
                )
            }
        } catch (_: Exception) {
            // Ignore provider errors
        }
    }

    private fun pushGpsToWebView(location: Location) {
        val speedKmh = if (location.hasSpeed() && location.speed >= 0f) {
            (location.speed * 3.6f).roundToInt()
        } else {
            0
        }
        val payload = JSONObject().apply {
            put("lat", location.latitude)
            put("lng", location.longitude)
            put("speedKmh", speedKmh)
            put("heading", if (location.hasBearing()) location.bearing.toDouble() else 0.0)
            put("accuracy", location.accuracy.roundToInt())
        }.toString()

        runOnUiThread {
            cockpitWebView?.evaluateJavascript(
                "window.onNativeGpsUpdate && window.onNativeGpsUpdate($payload);",
                null
            )
        }
    }

    private fun startNativeStreams() {
        obdCollectJob?.cancel()
        obdCollectJob = activityScope.launch {
            obdClient.telemetry.collectLatest { sample ->
                val payload = JSONObject().apply {
                    put("speedKmh", sample.speedKmh)
                    put("rpm", sample.rpm)
                    put("coolantTempC", sample.coolantTempC)
                    put("batteryVoltage", sample.batteryVoltage.toDouble())
                    put("throttlePct", sample.throttlePct)
                    if (sample.fuelConsumptionLPer100Km != null) {
                        put("fuelConsumptionLPer100Km", sample.fuelConsumptionLPer100Km.toDouble())
                    } else {
                        put("fuelConsumptionLPer100Km", JSONObject.NULL)
                    }
                    put("fuelRateLPerHour", sample.fuelRateLPerHour.toDouble())
                    put("isConnected", sample.isConnected)
                }.toString()
                cockpitWebView?.evaluateJavascript(
                    "window.onNativeObd2Update && window.onNativeObd2Update($payload);",
                    null
                )
            }
        }

        notifCollectJob?.cancel()
        notifCollectJob = activityScope.launch {
            CarNotificationListenerService.notifications.collectLatest { items ->
                val arr = JSONArray()
                for (item in items) {
                    arr.put(
                        JSONObject().apply {
                            put("id", item.key)
                            put("app", when (item.packageName) {
                                "com.whatsapp", "com.whatsapp.w4b" -> "whatsapp"
                                "org.telegram.messenger" -> "telegram"
                                else -> "messages"
                            })
                            put("sender", item.sender)
                            put("message", item.message)
                            put("receivedAt", item.timestamp)
                            put("canDirectReply", item.canDirectReply)
                        }
                    )
                }
                val jsonStr = arr.toString()
                cockpitWebView?.evaluateJavascript(
                    "window.onNativeNotificationsUpdate && window.onNativeNotificationsUpdate($jsonStr);",
                    null
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectRealObd2(macAddress: String) {
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
        val device = btManager.adapter?.bondedDevices?.firstOrNull {
            it.address.equals(macAddress, ignoreCase = true)
        } ?: return
        appendLog("Connecting ELM327 OBD2: ${device.name} ($macAddress)")
        obdClient.connect(device, autoReconnect = true)
    }

    private fun requestCarPermissions() {
        val needed = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed += Manifest.permission.BLUETOOTH_CONNECT
            needed += Manifest.permission.BLUETOOTH_SCAN
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }

        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 2025)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2025) {
            startNativeGpsUpdates()
            pushLinkStatusOnce()
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun disableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, true)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCarUsbConnectionIntent(intent)
        pushLinkStatusOnce()
    }

    private fun handleCarUsbConnectionIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
            val accessory: UsbAccessory? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY)
            }
            if (accessory != null) {
                appendLog(
                    "USB Car Accessory Attached -> mfr=${accessory.manufacturer}, model=${accessory.model}, desc=${accessory.description}"
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isCockpitMode) {
            enableImmersiveMode()
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(usbAccessoryReceiver)
        } catch (_: Exception) {
            // ignore
        }
        try {
            locationManager?.removeUpdates(nativeLocationListener)
        } catch (_: Exception) {
            // ignore
        }
        obdClient.disconnect()
        activityScope.cancel()
        cockpitWebView?.destroy()
        cockpitWebView = null
        super.onDestroy()
    }
}

class ProtonAndroidBridge(
    private val context: Context,
    private val isPhoneDevice: () -> Boolean,
    private val onSetScreenMode: (String) -> Unit,
    private val onConnectObd: (String) -> Unit,
    private val onDisconnectObd: () -> Unit,
    private val onGetLogs: () -> String,
    private val onLogEvent: (String) -> Unit,
    private val onRefreshLinkStatus: () -> Unit
) {
    @JavascriptInterface
    fun isNativeAndroid(): Boolean = true

    @JavascriptInterface
    fun isPhoneFormFactor(): Boolean = isPhoneDevice()

    @JavascriptInterface
    fun setScreenMode(mode: String) {
        onSetScreenMode(mode)
    }

    @JavascriptInterface
    fun refreshLinkStatus() {
        onRefreshLinkStatus()
    }

    @JavascriptInterface
    fun getDiagnosticLogs(): String = onGetLogs()

    @JavascriptInterface
    fun shareDiagnosticLogs(extraText: String) {
        val fullLogs = onGetLogs() + if (extraText.isNotBlank()) "\n$extraText" else ""
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Proton Saga Drive Link Diagnostics")
            putExtra(Intent.EXTRA_TEXT, fullLogs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, "Send Saga Drive Logs").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    @JavascriptInterface
    fun getHardwareStatus(): String {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val accessory = usbManager?.accessoryList?.firstOrNull()
        val usbConnected = accessory != null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btEnabled = btManager?.adapter?.isEnabled == true
        val locManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gpsEnabled = locManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        val notifGranted = NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)

        return JSONObject().apply {
            put("usbAccessoryConnected", usbConnected)
            put("cableConnected", usbConnected)
            put("accessoryManufacturer", accessory?.manufacturer ?: "")
            put("accessoryModel", accessory?.model ?: "")
            put("bluetoothEnabled", btEnabled)
            put("gpsEnabled", gpsEnabled)
            put("notificationAccessGranted", notifGranted)
            put("isPhoneFormFactor", isPhoneDevice())
        }.toString()
    }

    @SuppressLint("MissingPermission")
    @JavascriptInterface
    fun listPairedBluetoothDevices(): String {
        val arr = JSONArray()
        try {
            val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val bonded = btManager?.adapter?.bondedDevices ?: emptySet()
            for (dev in bonded) {
                arr.put(
                    JSONObject().apply {
                        put("id", dev.address)
                        put("name", dev.name ?: "Bluetooth Device")
                        put("mac", dev.address)
                        put("protocol", "Bluetooth Classic SPP")
                        put("rssi", -60)
                    }
                )
            }
        } catch (_: Exception) {
            // Missing BLUETOOTH_CONNECT permission
        }
        return arr.toString()
    }

    @JavascriptInterface
    fun connectObd2(macAddress: String) {
        onConnectObd(macAddress)
    }

    @JavascriptInterface
    fun disconnectObd2() {
        onDisconnectObd()
    }

    @JavascriptInterface
    fun replyToNotification(key: String, text: String): Boolean {
        val item = CarNotificationListenerService.notifications.value.firstOrNull { it.key == key }
            ?: return false
        return CarNotificationListenerService.sendVoiceToTextReply(context, item, text)
    }

    @JavascriptInterface
    fun launchAndroidAuto(): Boolean {
        onLogEvent("User tapped Launch Android Auto")
        return launchFullAndroidAuto(context)
    }

    @JavascriptInterface
    fun launchCarbitLink(): Boolean {
        onLogEvent("User tapped Launch CarbitLink")
        return launchCarbitLinkEasyConnection(context)
    }

    @JavascriptInterface
    fun launchPackage(packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    @JavascriptInterface
    fun openNotificationListenerSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    @JavascriptInterface
    fun openBluetoothSettings() {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    @JavascriptInterface
    fun dispatchMediaKeyCode(keyCode: Int) {
        dispatchMediaKey(context, keyCode)
    }

    @JavascriptInterface
    fun adjustVolume(raise: Boolean) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
    }
}

fun launchFullAndroidAuto(context: Context): Boolean {
    val priorityPackages = listOf(
        "com.google.android.projection.gearhead",
        "gb.xxy.hr",
        "gb.xxy.trial"
    )
    val pm = context.packageManager
    for (pkg in priorityPackages) {
        val intent = pm.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return true
        }
    }
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    return false
}

fun launchCarbitLinkEasyConnection(context: Context): Boolean {
    val carbitPackages = listOf(
        "net.easyconn",
        "com.carbitlink.easyconnection",
        "net.easyconn.carman.neutral.pad",
        "com.carbit.carlink"
    )
    val pm = context.packageManager
    for (pkg in carbitPackages) {
        val intent = pm.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
            return true
        }
    }
    return false
}

fun dispatchMediaKey(context: Context, keyCode: Int) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
}
