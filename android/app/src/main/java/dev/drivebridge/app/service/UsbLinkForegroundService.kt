package dev.drivebridge.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.link.CarbitLink
import dev.drivebridge.app.link.CarbitWire
import dev.drivebridge.app.video.CarScreenGeometry
import dev.drivebridge.app.video.CarTouchFilter
import dev.drivebridge.app.video.CarTouchOwner
import org.json.JSONObject
import java.io.IOException
import dev.drivebridge.app.settings.FillMode
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.drivebridge.app.DriveBridgeApp
import dev.drivebridge.app.MainActivity
import dev.drivebridge.app.R
import dev.drivebridge.app.aa.AndroidAutoServer
import dev.drivebridge.app.connection.CarState
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.carState
import dev.drivebridge.app.connection.words
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.connection.TransportKind
import dev.drivebridge.app.link.CarSession
import dev.drivebridge.app.link.CarTransport
import dev.drivebridge.app.link.ReferenceCarProtocol
import dev.drivebridge.app.link.SocketTransport
import dev.drivebridge.app.link.UsbAccessoryReceiver
import dev.drivebridge.app.link.UsbAccessoryTransport
import dev.drivebridge.app.video.CarDisplay
import dev.drivebridge.app.video.CarVideoEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class UsbLinkForegroundService : Service() {

    /** One failing background task is logged; it never takes the whole app (and the car screen) down. */
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, err ->
            app.logger.e("UsbLinkService", "Background task failed", err)
        },
    )
    private lateinit var app: DriveBridgeApp
    private lateinit var aaServer: AndroidAutoServer
    private lateinit var carVideoEncoder: CarVideoEncoder
    private lateinit var carDisplay: CarDisplay

    private var wakeLock: PowerManager.WakeLock? = null
    private var activeTransport: CarTransport? = null
    private var activeCarSession: CarSession? = null

    // Current pipeline geometry: the car display (virtual display) and the Android Auto video inside it.
    @Volatile private var displayWidth = 800
    @Volatile private var displayHeight = 480
    @Volatile private var aaWidth = 800
    @Volatile private var aaHeight = 480
    @Volatile private var fillMode = FillMode.AUTO_CROP
    @Volatile private var densityDpi = 160
    @Volatile private var settingsFps = 30

    // Carbit screens: the link object and the car's own touch coordinate space (CONFIG_CAPTURE size).
    private val pipelineLock = Any()
    @Volatile private var carbitMode = false
    @Volatile private var activeCarbit: CarbitLink? = null
    @Volatile private var carTouchWidth = 0
    @Volatile private var carTouchHeight = 0

    /** What the driver last picked in this car session; null until they pick. */
    @Volatile private var chosenMode: DisplayMode? = null
    private val touchFilter = CarTouchFilter()

    private val touchOwner = CarTouchOwner()

    // Car-link auto-reconnect: long enough for the car to re-enumerate USB, short enough not to drain the phone.
    @Volatile private var carLinkWanted = false
    @Volatile private var carLinkLostSinceMs: Long? = null

    // Cached settings snapshot for synchronous car-display & driving-safety checks.
    @Volatile private var cachedSettings: dev.drivebridge.app.settings.AppSettings = dev.drivebridge.app.settings.AppSettings()
    @Volatile private var telemetryAcquired = false

    override fun onCreate() {
        super.onCreate()
        app = application as DriveBridgeApp
        running = true
        aaServer = AndroidAutoServer(
            context = this,
            identity = app.aaIdentity,
            connectionState = app.connectionState,
            logger = app.logger,
        )
        // Show Android Auto on the car only while its session is really live; otherwise keep the
        // dashboard up instead of an empty black Android Auto surface.
        aaServer.onSessionLiveChanged = { live ->
            dev.drivebridge.app.safety.AlertDucking.aaLive = live
            val mode = app.connectionState.snapshot.value.displayMode
            // A driver who chose the dashboard stays on it, even if Android Auto drops and returns.
            if (live && mode == DisplayMode.DASHBOARD && chosenMode != DisplayMode.DASHBOARD) showDisplayMode(DisplayMode.ANDROID_AUTO)
            if (!live && mode == DisplayMode.ANDROID_AUTO) showDisplayMode(DisplayMode.DASHBOARD)
        }
        carVideoEncoder = CarVideoEncoder(app.logger)
        carDisplay = CarDisplay(this, app.logger)
        createNotificationChannel()

        // Item 28: the notification says the one car state, updated when it changes (it said "connecting" for good).
        serviceScope.launch {
            var last: CarState? = null
            app.connectionState.snapshot.collect { snap ->
                val st = snap.carState()
                if (st == last) return@collect
                last = st
                app.logger.i("Link", "state: ${st.words(false)}${snap.aaDropped?.let { " (side: $it)" }.orEmpty()}")
                if (activeTransport != null) runCatching {
                    getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
                }
            }
        }

        serviceScope.launch {
            app.settingsRepository.settingsFlow.collect { s ->
                cachedSettings = s
                app.installedAppsRepository.refreshInstalledApps(s.pinnedAppPackages)
            }
        }

        // Enforce driving-safety video pause using real fused GPS speed.
        serviceScope.launch {
            app.telemetryRepository.state.collect { tel ->
                val settings = cachedSettings
                val pausedApp = app.mediaController.enforceDrivingSafetyVideoPause(
                    speedKmh = tel.speedKmh,
                    lockEnabled = settings.drivingSafetyVideoLock && !dev.drivebridge.app.dashboard.DashboardPrefs.current.youtubeUnlock,
                    thresholdKmh = settings.drivingSafetySpeedKmh,
                )
                if (pausedApp != null) {
                    val activeHosted = app.connectionState.snapshot.value.activeHostedAppPackage
                    if (activeHosted != null &&
                        dev.drivebridge.app.media.MediaSessionController.isVideoPackage(activeHosted) &&
                        app.connectionState.snapshot.value.displayMode == DisplayMode.APP_HOST
                    ) {
                        showDisplayMode(DisplayMode.DASHBOARD)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android restarting a killed service delivers no intent. Going foreground from there is
        // forbidden (Android 12+) and crashed the app in a loop; the next cable attach starts us again.
        val action = intent?.action
        if (action == null) {
            if (activeTransport == null) stopSelf(startId)
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_STOP -> {
                // Off the main thread: saying goodbye to Android Auto waits for the phone.
                serviceScope.launch {
                    stopBridgeSession()
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_RETRY_AA -> {
                // The car screen's button after a drop (item 30): restart only the Android Auto session.
                app.logger.i("AndroidAutoServer", "car screen asked to restart Android Auto")
                if (activeTransport != null) startAndroidAuto()
                return START_NOT_STICKY
            }

            ACTION_REFRESH_TYPES -> {
                if (activeTransport != null) runCatching { goForeground(buildNotification()) }
                return START_NOT_STICKY
            }

            ACTION_SWITCH_DISPLAY_MODE -> {
                val rawMode = intent?.getStringExtra(EXTRA_DISPLAY_MODE)
                val mode = runCatching { DisplayMode.valueOf(rawMode ?: "") }
                    .getOrDefault(DisplayMode.ANDROID_AUTO)
                applyDisplayMode(mode)
                return START_NOT_STICKY
            }

            ACTION_LAUNCH_CAR_APP -> {
                val pkg = intent?.getStringExtra(EXTRA_APP_PACKAGE).orEmpty()
                val allowFallback = intent?.getBooleanExtra(EXTRA_ALLOW_PHONE_FALLBACK, false) == true
                if (pkg.isNotBlank()) {
                    launchAppForCar(pkg, allowFallback)
                }
                return START_NOT_STICKY
            }

            UsbAccessoryReceiver.ACTION_INTERNAL_DETACHED -> {
                (activeTransport as? UsbAccessoryTransport)?.markDetached()
                app.connectionState.update {
                    it.copy(
                        usbCableAttached = false,
                        detailAr = "انفصل الكابل — في انتظار إعادة التوصيل…",
                        detailEn = "USB cable detached — waiting for it to come back…",
                    )
                }
                return START_NOT_STICKY
            }

            UsbAccessoryReceiver.ACTION_INTERNAL_PERMISSION_RESULT -> {
                val granted = intent?.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) == true
                val acc = extractAccessory(intent)
                if (granted && acc != null) {
                    if (startAsForeground()) startUsbBridge(acc)
                } else {
                    app.connectionState.setPhase(
                        phase = ConnectionPhase.NEEDS_TAP,
                        detailAr = "لم تُمنح صلاحية USB. أعد توصيل الكابل واضغط موافق.",
                        detailEn = "USB permission was denied. Replug the cable and tap Allow.",
                    )
                }
                return START_NOT_STICKY
            }

            ACTION_START_WIRELESS -> {
                val host = intent?.getStringExtra(EXTRA_HOST).orEmpty()
                val port = intent?.getIntExtra(EXTRA_PORT, 5555) ?: 5555
                val name = intent?.getStringExtra(EXTRA_CAR_NAME).orEmpty().ifBlank { host }
                if (host.isNotBlank() && startAsForeground()) {
                    startWirelessBridge(host, port, name)
                }
                return START_NOT_STICKY
            }

            ACTION_START_USB -> {
                if (!startAsForeground()) return START_NOT_STICKY
                val acc = extractAccessory(intent) ?: findAttachedAccessory()
                if (acc != null) {
                    requestPermissionOrStartUsb(acc)
                } else {
                    if (activeTransport == null) {
                        releaseWakeLock()
                        stopSelf(startId)
                    }
                    app.connectionState.setPhase(
                        phase = ConnectionPhase.NOT_FOUND,
                        detailAr = "لم يتم اكتشاف شاشة سيارة عبر USB. وصّل كابل البيانات.",
                        detailEn = "No USB car screen detected. Plug in your USB data cable.",
                    )
                }
                return START_NOT_STICKY
            }
        }

        return START_NOT_STICKY
    }

    /** False when Android refuses (e.g. started from the background): the service then stops itself. */
    private fun startAsForeground(): Boolean {
        val notification = buildNotification()
        val ok = runCatching { goForeground(notification) }
            .onFailure { app.logger.w("UsbLinkService", "Foreground start refused: ${it.javaClass.simpleName}: ${it.message}") }
            .isSuccess
        if (ok) acquireWakeLock() else stopSelf()
        return ok
    }

    /** The microphone and location types need the app on screen when asked; [ACTION_REFRESH_TYPES] asks again then. */
    private fun goForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification)
            return
        }
        fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
        val link = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val located = if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) link or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else link
        val mic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && granted(Manifest.permission.RECORD_AUDIO)) located or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else located
        val wanted = listOf(mic, located, link).distinct()
        for ((i, types) in wanted.withIndex()) {
            try {
                startForeground(NOTIFICATION_ID, notification, types)
            } catch (err: SecurityException) {
                if (i == wanted.lastIndex) throw err
                continue
            }
            val had = micReady
            micReady = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0
            app.logger.i("Microphone", "Service types: location=${types != link} microphone=$micReady")
            if (had != micReady) getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
            return
        }
    }

    private fun requestPermissionOrStartUsb(accessory: UsbAccessory) {
        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        if (usbManager.hasPermission(accessory)) {
            startUsbBridge(accessory)
        } else {
            app.connectionState.setPhase(
                phase = ConnectionPhase.NEEDS_TAP,
                detailAr = "وافق على نافذة إذن USB ثم اختر DriveBridge (دائماً).",
                detailEn = "Approve the USB permission prompt and select DriveBridge (Always).",
            )
            val permIntent = Intent(this, UsbAccessoryReceiver::class.java).apply {
                action = UsbAccessoryReceiver.ACTION_USB_PERMISSION
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getBroadcast(this, 1001, permIntent, flags)
            usbManager.requestPermission(accessory, pi)
        }
    }

    private fun startUsbBridge(accessory: UsbAccessory) {
        if (accessory.manufacturer == QDLINK_MANUFACTURER) {
            // Neusoft "QDriveLink" screens speak a different protocol that is not implemented yet.
            app.logger.w("UsbLinkService", "QDLink head unit (${accessory.model}) is not supported yet")
            app.connectionState.setPhase(
                phase = ConnectionPhase.FAILED,
                detailAr = "شاشة QDLink (Neusoft) غير مدعومة حالياً. هذا التطبيق يدعم شاشات Carbit.",
                detailEn = "QDLink (Neusoft) screens are not supported yet. This app supports Carbit screens.",
            )
            return
        }
        // Android re-delivers USB_ACCESSORY_ATTACHED (activity recreate, re-enumeration, Connect button).
        // Tearing down a healthy session for that is what made the car screen drop and restart.
        val current = activeTransport
        if (current is UsbAccessoryTransport && activeCarbit != null && current.isAlive) {
            app.logger.i("UsbLinkService", "Start ignored: car session already running on ${current.name}")
            return
        }
        val transport = UsbAccessoryTransport(this, accessory, app.logger)
        app.connectionState.update {
            it.copy(
                usbCableAttached = true,
                transportKind = TransportKind.USB_ACCESSORY,
                connectedCarName = accessory.model ?: "USB Car Screen",
            )
        }
        startPipelineWithTransport(transport, carbit = true)
    }

    private fun startWirelessBridge(host: String, port: Int, name: String) {
        val transport = SocketTransport(host, port, app.logger)
        app.connectionState.update {
            it.copy(
                transportKind = TransportKind.TCP_SOCKET,
                connectedCarName = name,
            )
        }
        serviceScope.launch {
            app.wirelessManager.rememberCar(name, host, port)
        }
        // shortcut: wireless still uses the reference protocol; Carbit wireless framing is not implemented.
        startPipelineWithTransport(transport, carbit = false)
    }

    private fun startPipelineWithTransport(transport: CarTransport, carbit: Boolean) {
        // The screen came back within the reconnect window (reverse camera, owner log 1.24.5 15:42–15:46): Android
        // Auto is still up, so the music keeps playing and the car returns to the same screen.
        val keepAa = carbit && carLinkLostSinceMs != null && aaServer.isRunning
        if (keepAa) app.logger.i("UsbLinkService", "Car screen back: keeping Android Auto running")
        stopBridgeSession(resetState = false, keepAa = keepAa)
        activeTransport = transport
        carbitMode = carbit
        carLinkWanted = true
        carLinkLostSinceMs = null
        aaStartedForLink = keepAa
        if (!keepAa) chosenMode = null
        app.connectionState.update { if (keepAa) it else it.copy(displayMode = DisplayMode.DASHBOARD, activeHostedAppPackage = null) }

        serviceScope.launch {
            val settings = app.settingsRepository.currentSettings()
            val light = dev.drivebridge.app.dashboard.DashboardPrefs.current.aaLight // same size AaServiceDiscovery asks for
            aaWidth = if (light) 800 else settings.effectiveWidth
            aaHeight = if (light) 480 else settings.effectiveHeight
            fillMode = settings.fillMode
            densityDpi = settings.densityDpi
            settingsFps = settings.fps

            if (carbit) {
                // A Carbit screen reports its size in CONFIG_CAPTURE; the encoder starts then.
                startCarLink(transport)
            } else {
                val snap = app.connectionState.snapshot.value
                displayWidth = if (snap.carScreenLinked) snap.carWidth else aaWidth
                displayHeight = if (snap.carScreenLinked) snap.carHeight else aaHeight
                startCarLink(transport)
                startVideoPipeline(displayWidth, displayHeight, settings.fps, DEFAULT_BITRATE_BPS)
            }

            startTelemetryAndMedia()
            // Carbit screens: Android Auto starts only after the car link is up (see onCaptureConfig),
            // like Saga Link. Connecting to the phone's AA server during the USB handshake is avoided.
            if (!carbit) startAndroidAuto()
        }
    }

    @Volatile private var aaStartedForLink = false

    private fun startAndroidAuto() {
        aaStartedForLink = true
        aaServer.start(
            scope = serviceScope,
            settingsProvider = { app.settingsRepository.currentSettings() },
            locationProvider = { readLastKnownLatLng() },
        )
    }

    /** (Re)builds encoder + virtual display at the car's encode size; the car screen shows this display. */
    private fun startVideoPipeline(width: Int, height: Int, fps: Int, bitrateBps: Int) {
        synchronized(pipelineLock) {
            carDisplay.stop()
            carVideoEncoder.stop()
            val encoderSurface = carVideoEncoder.start(
                scope = serviceScope,
                width = width,
                height = height,
                fps = fps,
                bitrateBps = bitrateBps,
                onEncodedFrame = { packet ->
                    activeCarbit?.submitFrame(packet.data, packet.isConfig, packet.isKeyFrame)
                    activeCarSession?.sendEncodedVideo(
                        h264Data = packet.data,
                        isKeyFrame = packet.isKeyFrame || packet.isConfig,
                        ptsUs = packet.presentationTimeUs,
                    )
                },
            ) ?: return
            carDisplay.start(
                encoderSurface = encoderSurface,
                width = width,
                height = height,
                fps = fps,
                densityDpi = densityDpi,
                mode = app.connectionState.snapshot.value.displayMode,
                fillMode = fillMode,
                aaWidth = aaWidth,
                aaHeight = aaHeight,
                telemetryRepository = app.telemetryRepository,
                mediaController = app.mediaController,
                appsRepository = app.installedAppsRepository,
                liveStateProvider = ::dashboardState,
                settingsProvider = { cachedSettings },
                onSwitchDisplayMode = ::applyDisplayMode,
                onLaunchApp = ::launchAppForCar,
                onAaSurfaceReady = { surface -> aaServer.attachVideoSurface(surface, aaWidth, aaHeight) },
            )
        }
    }

    private fun startCarLink(transport: CarTransport) {
        if (carbitMode) startCarbitLink(transport) else startReferenceSession(transport)
    }

    private fun startCarbitLink(transport: CarTransport) {
        lateinit var link: CarbitLink
        link = CarbitLink(transport, app.logger, object : CarbitLink.Listener {
            override fun onCaptureConfig(config: CarbitWire.CaptureConfig) {
                carLinkLostSinceMs = null
                carTouchWidth = config.width
                carTouchHeight = config.height
                displayWidth = config.encodeWidth
                displayHeight = config.encodeHeight
                app.connectionState.update {
                    it.copy(carScreenLinked = true, carWidth = config.width, carHeight = config.height)
                }
                startVideoPipeline(
                    width = config.encodeWidth,
                    height = config.encodeHeight,
                    fps = if (config.wantFps > 0) config.wantFps else settingsFps,
                    bitrateBps = if (config.bitRate > 0) config.bitRate else DEFAULT_BITRATE_BPS,
                )
                if (!aaStartedForLink) {
                    aaStartedForLink = true
                    serviceScope.launch {
                        delay(2_000L) // let the car settle on the dashboard first
                        if (activeCarbit === link && carLinkWanted) startAndroidAuto()
                    }
                }
            }

            override fun onStartVideo(): Boolean {
                synchronized(pipelineLock) {
                    if (carVideoEncoder.inputSurface == null) {
                        app.logger.i("UsbLinkService", "REQ_DATA_START before encoder ready; initializing ${displayWidth}x${displayHeight}")
                        startVideoPipeline(displayWidth, displayHeight, settingsFps, DEFAULT_BITRATE_BPS)
                    }
                    carVideoEncoder.requestKeyFrame()
                    return carVideoEncoder.inputSurface != null
                }
            }

            override fun onTouch(action: Int, x: Int, y: Int) {
                val cw = carTouchWidth
                val ch = carTouchHeight
                if (cw <= 0 || ch <= 0) return
                dev.drivebridge.app.diagnostics.TouchAudit.carTouch(app.logger, action, x, y, cw, ch, displayWidth, displayHeight)
                routeCarTouch(x * displayWidth / cw, y * displayHeight / ch, action)
            }

            override fun onKey(code: Int) {
                when (code) {
                    CarbitWire.KEY_HOME -> applyDisplayMode(DisplayMode.DASHBOARD)
                    CarbitWire.KEY_BACK -> {
                        val mode = app.connectionState.snapshot.value.displayMode
                        if (mode == DisplayMode.DASHBOARD) {
                            carDisplay.handleBackKey()
                        } else {
                            applyDisplayMode(DisplayMode.DASHBOARD)
                        }
                    }
                }
            }

            override fun onClientInfo(info: JSONObject) {
                val name = info.optString("carBrand").ifBlank { info.optString("HUName") }
                app.logger.i("UsbLinkService", "Head unit: ${info.optString("HUName")} touch=${info.optBoolean("supportScreenTouch")}")
                app.logger.i("UsbLinkService", "Head unit info (all fields): $info")
                dev.drivebridge.app.safety.CarAudioKeepAlive.start(app) { app.logger.i("CarAudio", it) }
                dev.drivebridge.app.safety.CarBluetoothLog.linkStarted(app) { app.logger.i("Bluetooth", it) }
                app.connectionState.update {
                    it.copy(carScreenLinked = true, connectedCarName = name.ifBlank { it.connectedCarName })
                }
            }

            override fun requestKeyFrame() = carVideoEncoder.requestKeyFrame()

            override fun gpsJson(): JSONObject {
                val loc = app.telemetryRepository.latestLocation ?: return JSONObject().put("status", false)
                val tel = app.telemetryRepository.state.value
                return JSONObject()
                    .put("status", true)
                    .put("longitude", loc.longitude)
                    .put("latitude", loc.latitude)
                    .put("speed", (tel.preciseSpeedKmh / 3.6f).toDouble())
                    .put("altitude", loc.altitude)
                    .put("course", tel.bearingDeg.toDouble())
                    .put("time", loc.time)
                    .put("province", "").put("city", "").put("district", "")
                    .put("road", "").put("number", "").put("poiname", "")
            }

            override fun isOnline(): Boolean {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
                return cm.getNetworkCapabilities(cm.activeNetwork)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }

            override fun onClosed(reason: String) {
                if (activeCarbit === link) onCarLinkClosed(transport, IOException(reason))
            }
        })
        activeCarbit = link
        link.start()
    }

    private fun startReferenceSession(transport: CarTransport) {
        val session = CarSession(
            transport = transport,
            protocol = ReferenceCarProtocol(),
            logger = app.logger,
            // CarSession scales car touches into these coordinates: the car display, not the AA video.
            aaWidth = displayWidth,
            aaHeight = displayHeight,
            onTouchForAa = { x, y, action -> routeCarTouch(x, y, action) },
            onCarInfo = { info, live ->
                app.carCareRepository.updateLiveCarState(live)
                app.connectionState.update {
                    it.copy(
                        carScreenLinked = true,
                        carWidth = info.screenWidth,
                        carHeight = info.screenHeight,
                    )
                }
            },
            onOpened = {
                carLinkLostSinceMs = null
                carVideoEncoder.requestKeyFrame() // the car needs an IDR to start decoding
            },
            onSessionClosed = { err -> onCarLinkClosed(transport, err) },
        )
        activeCarSession = session
        session.start(serviceScope)
    }

    private fun stopCarLink() {
        val link = activeCarbit
        activeCarbit = null
        link?.stop("closed by app")
        activeCarSession?.stop()
        activeCarSession = null
    }

    private fun onCarLinkClosed(transport: CarTransport, err: Throwable?) {
        if (!carLinkWanted || activeTransport !== transport) return
        val now = System.currentTimeMillis()
        val lostSince = carLinkLostSinceMs ?: now.also { carLinkLostSinceMs = it }
        // Owner 2026-12-07: car switched off, the app still said "connected" and kept giving alerts for a minute.
        // The screen AND the car's Bluetooth gone together = the car is off (the reverse camera keeps Bluetooth).
        val carOff = now - lostSince >= CAR_OFF_WINDOW_MS && !dev.drivebridge.app.safety.AlertDucking.bluetoothOutputPresent()
        if (carOff || now - lostSince >= CAR_RECONNECT_WINDOW_MS) {
            // The car is off or unplugged: release GPS, microphone, wake lock and the notification.
            // Plugging the cable back in starts everything again.
            app.logger.i("UsbLinkService", "Car gone for ${(now - lostSince) / 1000}s (${err?.message})${if (carOff) ", car Bluetooth gone too: car is off" else ""} — stopping")
            serviceScope.launch {
                stopBridgeSession()
                stopSelf()
            }
            return
        }
        // Android Auto stays up while the car screen is away (the reverse camera drops the link for a few seconds):
        // ending it stopped the music, which then took tries to bring back (owner 1.24.5). It ends with the window.
        val elapsedS = (now - lostSince) / 1000
        app.connectionState.setPhase(
            phase = ConnectionPhase.CONNECTING,
            detailAr = "انقطع الاتصال بشاشة السيارة — إعادة المحاولة (${elapsedS} ث)",
            detailEn = "Car screen link lost — reconnecting (${elapsedS}s)",
        )
        serviceScope.launch {
            delay(3_000L)
            if (!carLinkWanted || activeTransport !== transport) return@launch
            stopCarLink()
            transport.close()
            startCarLink(transport)
        }
    }

    /** Touch from the car screen, in car-display pixels. Actions: 0 = DOWN, 1 = UP, 2 = MOVE. */
    private fun routeCarTouch(rawX: Int, rawY: Int, action: Int) {
        val owner = touchOwner.of(action) {
            when {
                // Every button, app icon, quick reply and dock control of the dashboard responds natively.
                app.connectionState.snapshot.value.displayMode == DisplayMode.DASHBOARD -> CarTouchOwner.Owner.DASHBOARD
                CarScreenGeometry.switchButton(displayWidth, displayHeight).contains(rawX, rawY) -> CarTouchOwner.Owner.SWITCH
                app.connectionState.snapshot.value.displayMode != DisplayMode.ANDROID_AUTO -> CarTouchOwner.Owner.NOBODY
                carDisplay.aaOverlayHit(rawX, rawY) -> CarTouchOwner.Owner.OVERLAY
                else -> CarTouchOwner.Owner.ANDROID_AUTO
            }
        }
        // Android Auto's screens are almost all lists: a tap that slides a little must not become a scroll.
        val (x, y) = touchFilter.accept(action, rawX, rawY, if (owner == CarTouchOwner.Owner.ANDROID_AUTO) AA_TAP_SLOP_PX else 18) ?: return
        when (owner) {
            CarTouchOwner.Owner.DASHBOARD, CarTouchOwner.Owner.OVERLAY -> carDisplay.dispatchCarTouch(x, y, action)
            CarTouchOwner.Owner.SWITCH -> if (action == 0) applyDisplayMode(DisplayMode.DASHBOARD)
            CarTouchOwner.Owner.ANDROID_AUTO -> {
                val point = CarScreenGeometry.displayToVideo(x, y, displayWidth, displayHeight, aaWidth, aaHeight, fillMode)
                aaServer.sendTouch(point.x, point.y, action)
            }
            CarTouchOwner.Owner.NOBODY -> Unit
        }
    }

    private fun launchAppForCar(
        packageName: String,
        allowPhoneFallback: Boolean,
    ): dev.drivebridge.app.apps.AppLaunchResult {
        val currentSpeed = app.telemetryRepository.state.value.speedKmh
        val result = app.installedAppsRepository.launchApp(
            packageName = packageName,
            virtualDisplayId = carDisplay.virtualDisplayId,
            virtualDisplayIsPublic = carDisplay.isPublicVirtualDisplay,
            currentSpeedKmh = currentSpeed,
            settings = cachedSettings,
            allowPhoneFallback = allowPhoneFallback,
        )
        if (result is dev.drivebridge.app.apps.AppLaunchResult.LaunchedOnCarDisplay) {
            app.connectionState.update { it.copy(activeHostedAppPackage = packageName) }
            showDisplayMode(DisplayMode.APP_HOST)
        }
        return result
    }

    /** The driver asked for [mode] (dock, switch button, car key, phone). */
    private fun applyDisplayMode(mode: DisplayMode) {
        chosenMode = mode
        if (mode == DisplayMode.ANDROID_AUTO && !aaServer.isLive) {
            // Never show an empty black screen: connect first, the switch happens when the session is live.
            app.connectionState.update { it.copy(displayMode = DisplayMode.DASHBOARD) }
            carDisplay.showDashboardBanner(
                if (cachedSettings.language == dev.drivebridge.app.settings.AppLanguage.AR) "جارٍ الاتصال بـ Android Auto… تأكد من تشغيل خادم الوحدة الرئيسية على الهاتف"
                else "Connecting to Android Auto… make sure its head unit server is running on the phone",
            )
            if (activeTransport != null && !aaServer.isRunning) startAndroidAuto()
            return
        }
        showDisplayMode(mode)
    }

    private fun showDisplayMode(mode: DisplayMode) {
        app.connectionState.update {
            it.copy(
                displayMode = mode,
                activeHostedAppPackage = if (mode == DisplayMode.APP_HOST) it.activeHostedAppPackage else null,
            )
        }
        serviceScope.launch {
            val s = app.settingsRepository.currentSettings()
            cachedSettings = s
            fillMode = s.fillMode
            carDisplay.switchMode(
                mode = mode,
                fillMode = fillMode,
                telemetryRepository = app.telemetryRepository,
                mediaController = app.mediaController,
                appsRepository = app.installedAppsRepository,
                liveStateProvider = ::dashboardState,
                settingsProvider = { cachedSettings },
                onSwitchDisplayMode = ::applyDisplayMode,
                onLaunchApp = ::launchAppForCar,
                onAaSurfaceReady = { surface -> aaServer.attachVideoSurface(surface, aaWidth, aaHeight) },
            )
        }
    }

    /**
     * Carbit screens do not send vehicle speed, so speed and heading come from our fused
     * GNSS + IMU [PhoneTelemetryRepository] unless a car protocol reported an ECU speed.
     */
    private fun dashboardState(): LiveCarState {
        val car = app.carCareRepository.liveCarState.value
        val tel = app.telemetryRepository.state.value
        return car.copy(
            speedKmh = if (car.speedKmh > 0) car.speedKmh else tel.speedKmh,
            headingDeg = tel.bearingDeg,
        )
    }

    private fun startTelemetryAndMedia() {
        if (!telemetryAcquired) {
            app.telemetryRepository.acquire()
            telemetryAcquired = true
        }
        app.mediaController.start()
        serviceScope.launch {
            app.installedAppsRepository.refreshInstalledApps(cachedSettings.pinnedAppPackages)
        }
    }

    private fun stopTelemetryAndMedia() {
        if (telemetryAcquired) {
            app.telemetryRepository.release()
            telemetryAcquired = false
        }
        app.mediaController.stop()
    }

    private fun stopBridgeSession(resetState: Boolean = true, keepAa: Boolean = false) {
        dev.drivebridge.app.safety.CarAudioKeepAlive.stop()
        carLinkWanted = false
        stopTelemetryAndMedia()
        if (!keepAa) aaServer.stop()
        carDisplay.stop()
        carVideoEncoder.stop()
        stopCarLink()
        activeTransport?.close()
        activeTransport = null
        if (resetState) {
            app.connectionState.resetToIdle()
            releaseWakeLock()
        }
    }

    private fun readLastKnownLatLng(): Pair<Double?, Double?> {
        val tel = app.telemetryRepository.state.value
        if (tel.latitude != null && tel.longitude != null) {
            return tel.latitude to tel.longitude
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null to null
        }
        return runCatching {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val loc = lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            loc?.latitude to loc?.longitude
        }.getOrDefault(null to null)
    }

    private fun findAttachedAccessory(): UsbAccessory? {
        val usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        return usbManager.accessoryList?.firstOrNull()
    }

    private fun extractAccessory(intent: Intent?): UsbAccessory? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openHomeIntent = Intent(this, MainActivity::class.java)
        val openHomePi = PendingIntent.getActivity(
            this,
            100,
            openHomeIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val openAaIntent = dev.drivebridge.app.aa.AndroidAutoLauncher.settingsIntent(this)
            ?: Intent(this, MainActivity::class.java)
        val openAaPi = PendingIntent.getActivity(
            this,
            101,
            openAaIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val disconnectIntent = Intent(this, UsbLinkForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val disconnectPi = PendingIntent.getService(
            this,
            102,
            disconnectIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_drivebridge)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(if (micReady) app.connectionState.snapshot.value.carState().words(resources.configuration.locales[0].language == "ar") else getString(R.string.notif_text_mic))
            .setOngoing(true)
            .setContentIntent(openHomePi)
            .addAction(0, getString(R.string.action_open_aa), openAaPi)
            .addAction(0, getString(R.string.action_disconnect), disconnectPi)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DriveBridge::CarLinkWakeLock").apply {
            acquire(4 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        running = false
        micReady = true
        stopBridgeSession()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "drivebridge_link_channel"
        const val NOTIFICATION_ID = 2025
        const val ACTION_REFRESH_TYPES = "dev.drivebridge.app.ACTION_REFRESH_TYPES"
        const val ACTION_RETRY_AA = "dev.drivebridge.app.ACTION_RETRY_AA"

        /** False = started in the background, where Android gives the service a silent microphone. */
        @Volatile var micReady = true
            private set
        @Volatile private var running = false

        /** The app is on screen: the car service may get the microphone and location now. */
        fun onAppVisible(context: Context) {
            if (running) runCatching { context.startService(Intent(context, UsbLinkForegroundService::class.java).setAction(ACTION_REFRESH_TYPES)) }
        }

        const val ACTION_START_USB = "dev.drivebridge.app.ACTION_START_USB"
        const val ACTION_START_WIRELESS = "dev.drivebridge.app.ACTION_START_WIRELESS"
        const val ACTION_SWITCH_DISPLAY_MODE = "dev.drivebridge.app.ACTION_SWITCH_DISPLAY_MODE"
        const val ACTION_LAUNCH_CAR_APP = "dev.drivebridge.app.ACTION_LAUNCH_CAR_APP"
        private const val AA_TAP_SLOP_PX = 30
        // 60 s: a reverse in a car park kept the screen away 22 s and the app gave up 1 s before it came back (owner log 1.24.5 15:44).
        private const val CAR_RECONNECT_WINDOW_MS = 60_000L
        private const val CAR_OFF_WINDOW_MS = 9_000L
        private const val QDLINK_MANUFACTURER = "Neusoft"
        private const val DEFAULT_BITRATE_BPS = 3_500_000
        const val ACTION_STOP = "dev.drivebridge.app.ACTION_STOP"
        const val EXTRA_HOST = "extra_host"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_CAR_NAME = "extra_car_name"
        const val EXTRA_DISPLAY_MODE = "extra_display_mode"
        const val EXTRA_APP_PACKAGE = "extra_app_package"
        const val EXTRA_ALLOW_PHONE_FALLBACK = "extra_allow_phone_fallback"

        fun startUsb(context: Context, accessory: UsbAccessory? = null) {
            val intent = Intent(context, UsbLinkForegroundService::class.java).apply {
                action = ACTION_START_USB
                if (accessory != null) putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startWireless(context: Context, host: String, port: Int, name: String) {
            val intent = Intent(context, UsbLinkForegroundService::class.java).apply {
                action = ACTION_START_WIRELESS
                putExtra(EXTRA_HOST, host)
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_CAR_NAME, name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun switchDisplayMode(context: Context, mode: DisplayMode) {
            val intent = Intent(context, UsbLinkForegroundService::class.java).apply {
                action = ACTION_SWITCH_DISPLAY_MODE
                putExtra(EXTRA_DISPLAY_MODE, mode.name)
            }
            runCatching { context.startService(intent) }
        }

        fun launchCarApp(context: Context, packageName: String, allowPhoneFallback: Boolean = false) {
            val intent = Intent(context, UsbLinkForegroundService::class.java).apply {
                action = ACTION_LAUNCH_CAR_APP
                putExtra(EXTRA_APP_PACKAGE, packageName)
                putExtra(EXTRA_ALLOW_PHONE_FALLBACK, allowPhoneFallback)
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, UsbLinkForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
