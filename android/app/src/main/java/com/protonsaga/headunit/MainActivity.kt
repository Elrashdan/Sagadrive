package com.protonsaga.headunit

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Presentation
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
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
import androidx.activity.result.contract.ActivityResultContracts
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
    companion object {
        private const val ACTION_USB_PERMISSION = "com.protonsaga.headunit.USB_PERMISSION"
        private const val BUNDLE_VERSION = "3"
    }

    private var cockpitWebView: WebView? = null
    private var carPresentation: CarScreenPresentation? = null
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var obdClient: Elm327ObdClient
    private var locationManager: LocationManager? = null
    private var displayManager: DisplayManager? = null
    private var obdCollectJob: Job? = null
    private var notifCollectJob: Job? = null
    private var linkMonitorJob: Job? = null
    private var isCockpitMode: Boolean = false
    private val diagnosticLogs = mutableListOf<String>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        startNativeGpsUpdates()
        pushLinkStatusOnce()
    }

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
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    appendLog("USB accessory permission result: granted=$granted")
                    pushLinkStatusOnce()
                }
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            appendLog("External display added: id=$displayId")
            updateExternalCarDisplay()
            pushLinkStatusOnce()
        }
        override fun onDisplayRemoved(displayId: Int) {
            appendLog("External display removed: id=$displayId")
            updateExternalCarDisplay()
            pushLinkStatusOnce()
        }
        override fun onDisplayChanged(displayId: Int) = Unit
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
        // Always start in Portrait Phone Companion mode on smartphones; only auto-start Cockpit on tablets/car head units
        isCockpitMode = !isPhoneFormFactor()
        appendLog("Saga Drive Link v3.0 started · formFactor=${if (isPhoneFormFactor()) "phone" else "headunit"} · SDK=${Build.VERSION.SDK_INT}")

        applyScreenMode(if (isCockpitMode) "cockpit" else "companion")
        handleCarUsbConnectionIntent(intent)
        registerUsbReceiver()
        registerDisplayListener()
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

            // Prevent Android WebView from serving stale cached HTML/JS across APK upgrades!
            clearCache(true)
            clearHistory()
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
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
                    onRefreshLinkStatus = {
                        requestUsbPermissionIfAttached()
                        updateExternalCarDisplay()
                        pushLinkStatusOnce()
                    }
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
                    updateExternalCarDisplay()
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
        val startMode = if (isCockpitMode) "cockpit" else "companion"
        webView.loadUrl("https://appassets.androidplatform.net/index.html?mode=$startMode&v=$BUNDLE_VERSION")
    }

    private fun isPhoneFormFactor(): Boolean {
        val cfg = resources.configuration
        val isCarMode = (cfg.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_CAR
        val isLargeHeadUnit = cfg.smallestScreenWidthDp >= 600
        return !isCarMode && !isLargeHeadUnit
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

    private fun registerDisplayListener() {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        displayManager = dm
        dm.registerDisplayListener(displayListener, null)
    }

    private fun updateExternalCarDisplay() {
        val dm = displayManager ?: return
        val externalDisplays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        val targetDisplay = externalDisplays.firstOrNull()
        if (targetDisplay != null) {
            if (carPresentation?.display?.displayId != targetDisplay.displayId) {
                carPresentation?.dismiss()
                carPresentation = CarScreenPresentation(this, targetDisplay).also {
                    try {
                        it.show()
                        appendLog("Projected Car Cockpit onto secondary display: ${targetDisplay.name}")
                    } catch (e: Exception) {
                        appendLog("Secondary display presentation failed: ${e.message}")
                    }
                }
            }
        } else {
            carPresentation?.dismiss()
            carPresentation = null
        }
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        ContextCompat.registerReceiver(
            this,
            usbAccessoryReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun requestUsbPermissionIfAttached() {
        val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val accessory = usbManager.accessoryList?.firstOrNull() ?: return
        if (!usbManager.hasPermission(accessory)) {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            val pi = PendingIntent.getBroadcast(
                this,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                flags
            )
            usbManager.requestPermission(accessory, pi)
            appendLog("Requested USB permission for ${accessory.manufacturer} ${accessory.model}")
        }
    }

    private fun appendLog(entry: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        synchronized(diagnosticLogs) {
            if (diagnosticLogs.size >= 80) {
                diagnosticLogs.removeAt(0)
            }
            diagnosticLogs.add("[$ts] $entry")
        }
    }

    private fun getFormattedLogs(): String {
        val header = buildString {
            appendLine("=== Saga Drive Link v3.0 Diagnostics ===")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / SDK ${Build.VERSION.SDK_INT})")
            appendLine("Form Factor: ${if (isPhoneFormFactor()) "Phone Companion" else "Car Head Unit"}")
            val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager
            val acc = usbManager?.accessoryList?.firstOrNull()
            if (acc != null) {
                appendLine("USB Accessory: mfr=${acc.manufacturer}, model=${acc.model}, desc=${acc.description}, ver=${acc.version}, hasPerm=${usbManager.hasPermission(acc)}")
            } else {
                appendLine("USB Accessory: none attached")
            }
            val extDisplays = displayManager?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.size ?: 0
            appendLine("External Presentation Displays: $extDisplays")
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
            val hasExternalCarDisplay =
                (displayManager?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.isNotEmpty() == true)
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val btEnabled = btManager?.adapter?.isEnabled == true
            val locManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val gpsEnabled = locManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
            val notifGranted = NotificationManagerCompat.getEnabledListenerPackages(this@MainActivity)
                .contains(packageName)

            val payload = JSONObject().apply {
                put("serverRunning", serverRunning)
                put("cableConnected", cableConnected)
                put("carConnected", hasExternalCarDisplay || (cableConnected && serverRunning))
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

            val js = "window.onNativeLinkStatusUpdate && window.onNativeLinkStatusUpdate($payload);"
            cockpitWebView?.evaluateJavascript(js, null)
            carPresentation?.evaluateJs(js)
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

        val js = "window.onNativeGpsUpdate && window.onNativeGpsUpdate($payload);"
        runOnUiThread {
            cockpitWebView?.evaluateJavascript(js, null)
            carPresentation?.evaluateJs(js)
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
                    val fuelConsumption = sample.fuelConsumptionLPer100Km
                    if (fuelConsumption != null) {
                        put("fuelConsumptionLPer100Km", fuelConsumption.toDouble())
                    } else {
                        put("fuelConsumptionLPer100Km", JSONObject.NULL)
                    }
                    put("fuelRateLPerHour", sample.fuelRateLPerHour.toDouble())
                    put("isConnected", sample.isConnected)
                }.toString()
                val js = "window.onNativeObd2Update && window.onNativeObd2Update($payload);"
                cockpitWebView?.evaluateJavascript(js, null)
                carPresentation?.evaluateJs(js)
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
                val js = "window.onNativeNotificationsUpdate && window.onNativeNotificationsUpdate($jsonStr);"
                cockpitWebView?.evaluateJavascript(js, null)
                carPresentation?.evaluateJs(js)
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
            permissionLauncher.launch(missing.toTypedArray())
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
                requestUsbPermissionIfAttached()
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
        carPresentation?.dismiss()
        carPresentation = null
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {
            // ignore
        }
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

/**
 * Projects the landscape 7-inch Proton Saga Car Cockpit directly onto any connected secondary
 * car display (HDMI / Miracast / DisplayLink) while keeping the phone on SAGA DRIVE LINK!
 */
class CarScreenPresentation(
    outerContext: Context,
    display: Display
) : Presentation(outerContext, display) {
    private var presentationWebView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()

        val webView = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#090D16"))
            clearCache(true)
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setGeolocationEnabled(true)
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
            }
        }
        presentationWebView = webView
        setContentView(webView)
        webView.loadUrl("https://appassets.androidplatform.net/index.html?mode=cockpit&v=3")
    }

    fun evaluateJs(script: String) {
        presentationWebView?.post {
            presentationWebView?.evaluateJavascript(script, null)
        }
    }

    override fun onStop() {
        presentationWebView?.destroy()
        presentationWebView = null
        super.onStop()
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
            putExtra(Intent.EXTRA_SUBJECT, "Saga Drive Link v3.0 Diagnostics")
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
