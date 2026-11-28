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
import dev.drivebridge.app.care.LiveCarState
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
import dev.drivebridge.app.connection.ConnectionPhase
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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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

    // A touch that started on the mode-switch button is not forwarded to Android Auto.
    private var swallowingTouch = false

    // Car-link auto-reconnect (like the original app: keep trying for 120 s).
    @Volatile private var carLinkWanted = false
    @Volatile private var carLinkLostSinceMs: Long? = null

    // Phone GPS, used on the dashboard when the car does not report speed.
    @Volatile private var gpsSpeedKmh = 0
    @Volatile private var gpsHeadingDeg = 0f
    // Full object, not a SAM lambda: on Android 8–10 the other callbacks are abstract (AbstractMethodError).
    private val locationListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            gpsSpeedKmh = if (loc.hasSpeed()) (loc.speed * 3.6f).roundToInt() else 0
            if (loc.hasBearing()) gpsHeadingDeg = loc.bearing
        }

        @Deprecated("Required on API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        app = application as DriveBridgeApp
        aaServer = AndroidAutoServer(
            context = this,
            identity = app.aaIdentity,
            connectionState = app.connectionState,
            logger = app.logger,
        )
        carVideoEncoder = CarVideoEncoder(app.logger)
        carDisplay = CarDisplay(this, app.logger)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_USB

        when (action) {
            ACTION_STOP -> {
                stopBridgeSession()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SWITCH_DISPLAY_MODE -> {
                val rawMode = intent?.getStringExtra(EXTRA_DISPLAY_MODE)
                val mode = runCatching { DisplayMode.valueOf(rawMode ?: "") }
                    .getOrDefault(DisplayMode.ANDROID_AUTO)
                applyDisplayMode(mode)
                return START_STICKY
            }

            UsbAccessoryReceiver.ACTION_INTERNAL_DETACHED -> {
                (activeTransport as? UsbAccessoryTransport)?.markDetached()
                app.connectionState.update {
                    it.copy(
                        usbCableAttached = false,
                        detailAr = "انفصل الكابل — جاري الانتظار 30 ثانية لإعادة التوصيل…",
                        detailEn = "USB cable detached — waiting 30s for reconnect…",
                    )
                }
                return START_STICKY
            }

            UsbAccessoryReceiver.ACTION_INTERNAL_PERMISSION_RESULT -> {
                val granted = intent?.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) == true
                val acc = extractAccessory(intent)
                if (granted && acc != null) {
                    startAsForeground()
                    startUsbBridge(acc)
                } else {
                    app.connectionState.setPhase(
                        phase = ConnectionPhase.NEEDS_TAP,
                        detailAr = "لم تُمنح صلاحية USB. أعد توصيل الكابل واضغط موافق.",
                        detailEn = "USB permission was denied. Replug the cable and tap Allow.",
                    )
                }
                return START_STICKY
            }

            ACTION_START_WIRELESS -> {
                val host = intent?.getStringExtra(EXTRA_HOST).orEmpty()
                val port = intent?.getIntExtra(EXTRA_PORT, 5555) ?: 5555
                val name = intent?.getStringExtra(EXTRA_CAR_NAME).orEmpty().ifBlank { host }
                if (host.isNotBlank()) {
                    startAsForeground()
                    startWirelessBridge(host, port, name)
                }
                return START_STICKY
            }

            ACTION_START_USB -> {
                startAsForeground()
                val acc = extractAccessory(intent) ?: findAttachedAccessory()
                if (acc != null) {
                    requestPermissionOrStartUsb(acc)
                } else {
                    app.connectionState.setPhase(
                        phase = ConnectionPhase.NOT_FOUND,
                        detailAr = "لم يتم اكتشاف شاشة سيارة عبر USB. وصّل كابل البيانات.",
                        detailEn = "No USB car screen detected. Plug in your USB data cable.",
                    )
                }
                return START_STICKY
            }
        }

        return START_STICKY
    }

    private fun startAsForeground() {
        acquireWakeLock()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIFICATION_ID, notification, serviceTypes)
        } else {
            startForeground(NOTIFICATION_ID, notification)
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
        val transport = UsbAccessoryTransport(this, accessory, app.logger)
        app.connectionState.update {
            it.copy(
                usbCableAttached = true,
                transportKind = TransportKind.USB_ACCESSORY,
                connectedCarName = accessory.model ?: "USB Car Screen",
            )
        }
        startPipelineWithTransport(transport)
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
        startPipelineWithTransport(transport)
    }

    private fun startPipelineWithTransport(transport: CarTransport) {
        stopBridgeSession(resetState = false)
        activeTransport = transport
        carLinkWanted = true
        carLinkLostSinceMs = null

        serviceScope.launch {
            val settings = app.settingsRepository.currentSettings()
            aaWidth = settings.effectiveWidth
            aaHeight = settings.effectiveHeight
            fillMode = settings.fillMode
            // Match the car screen once it has reported its size, so Fill/Crop has room to act.
            val snap = app.connectionState.snapshot.value
            displayWidth = if (snap.carScreenLinked) snap.carWidth else aaWidth
            displayHeight = if (snap.carScreenLinked) snap.carHeight else aaHeight
            val mode = snap.displayMode

            startCarSession(transport)

            val encoderSurface = carVideoEncoder.start(
                scope = serviceScope,
                width = displayWidth,
                height = displayHeight,
                fps = settings.fps,
                onEncodedFrame = { packet ->
                    activeCarSession?.sendEncodedVideo(
                        h264Data = packet.data,
                        isKeyFrame = packet.isKeyFrame || packet.isConfig,
                        ptsUs = packet.presentationTimeUs,
                    )
                },
            )

            if (encoderSurface != null) {
                carDisplay.start(
                    encoderSurface = encoderSurface,
                    width = displayWidth,
                    height = displayHeight,
                    densityDpi = settings.densityDpi,
                    mode = mode,
                    fillMode = fillMode,
                    aaWidth = aaWidth,
                    aaHeight = aaHeight,
                    liveStateProvider = ::dashboardState,
                    onAaSurfaceReady = { surface -> aaServer.attachVideoSurface(surface, aaWidth, aaHeight) },
                )
            }

            aaServer.setVideoProjected(mode == DisplayMode.ANDROID_AUTO)
            startGpsUpdates()
            aaServer.start(
                scope = serviceScope,
                settingsProvider = { app.settingsRepository.currentSettings() },
                locationProvider = { readLastKnownLatLng() },
            )
        }
    }

    private fun startCarSession(transport: CarTransport) {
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

    private fun onCarLinkClosed(transport: CarTransport, err: Throwable?) {
        if (!carLinkWanted || activeTransport !== transport) return
        val now = System.currentTimeMillis()
        val lostSince = carLinkLostSinceMs ?: now.also { carLinkLostSinceMs = it }
        if (now - lostSince >= CAR_RECONNECT_WINDOW_MS) {
            app.connectionState.setPhase(
                phase = ConnectionPhase.FAILED,
                detailAr = "انقطع الاتصال بشاشة السيارة: ${err?.message ?: "-"}",
                detailEn = "Car screen link closed: ${err?.message ?: "-"}",
                errorAr = err?.message,
                errorEn = err?.message,
            )
            return
        }
        val elapsedS = (now - lostSince) / 1000
        app.connectionState.setPhase(
            phase = ConnectionPhase.CONNECTING,
            detailAr = "انقطع الاتصال بشاشة السيارة — إعادة المحاولة (${elapsedS}ث / 120ث)",
            detailEn = "Car screen link lost — reconnecting (${elapsedS}s / 120s)",
        )
        serviceScope.launch {
            delay(3_000L)
            if (!carLinkWanted || activeTransport !== transport) return@launch
            activeCarSession?.stop()
            startCarSession(transport)
        }
    }

    /** Touch from the car screen, in car-display pixels. Actions: 0 = DOWN, 1 = UP, 2 = MOVE. */
    private fun routeCarTouch(x: Int, y: Int, action: Int) {
        if (action == 0 && CarDisplay.switchButtonRect(displayWidth, displayHeight).contains(x, y)) {
            swallowingTouch = true
            val current = app.connectionState.snapshot.value.displayMode
            applyDisplayMode(
                if (current == DisplayMode.ANDROID_AUTO) DisplayMode.DASHBOARD else DisplayMode.ANDROID_AUTO,
            )
            return
        }
        if (swallowingTouch) {
            if (action == 1) swallowingTouch = false
            return
        }
        // On the dashboard there is nothing behind the touch; never send it to a hidden Android Auto.
        if (app.connectionState.snapshot.value.displayMode != DisplayMode.ANDROID_AUTO) return
        val video = CarDisplay.videoRect(displayWidth, displayHeight, aaWidth, aaHeight, fillMode)
        if (video.width() <= 0 || video.height() <= 0) return
        val ax = ((x - video.left) * aaWidth / video.width()).coerceIn(0, aaWidth - 1)
        val ay = ((y - video.top) * aaHeight / video.height()).coerceIn(0, aaHeight - 1)
        aaServer.sendTouch(ax, ay, action)
    }

    private fun applyDisplayMode(mode: DisplayMode) {
        app.connectionState.setDisplayMode(mode)
        aaServer.setVideoProjected(mode == DisplayMode.ANDROID_AUTO)
        serviceScope.launch {
            fillMode = app.settingsRepository.currentSettings().fillMode
            carDisplay.switchMode(
                mode = mode,
                fillMode = fillMode,
                liveStateProvider = ::dashboardState,
                onAaSurfaceReady = { surface -> aaServer.attachVideoSurface(surface, aaWidth, aaHeight) },
            )
        }
    }

    /** Car data when the car reports it; otherwise the phone's GPS speed and heading. */
    private fun dashboardState(): LiveCarState {
        val car = app.carCareRepository.liveCarState.value
        return if (app.connectionState.snapshot.value.carScreenLinked) car
        else car.copy(speedKmh = gpsSpeedKmh, headingDeg = gpsHeadingDeg)
    }

    @SuppressLint("MissingPermission")
    private fun startGpsUpdates() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        runCatching {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, locationListener, Looper.getMainLooper())
        }.onFailure { app.logger.w("UsbLinkService", "GPS updates unavailable: ${it.message}") }
    }

    private fun stopGpsUpdates() {
        runCatching { (getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.removeUpdates(locationListener) }
        gpsSpeedKmh = 0
    }

    private fun stopBridgeSession(resetState: Boolean = true) {
        carLinkWanted = false
        stopGpsUpdates()
        aaServer.stop()
        carDisplay.stop()
        carVideoEncoder.stop()
        activeCarSession?.stop()
        activeCarSession = null
        activeTransport?.close()
        activeTransport = null
        if (resetState) {
            app.connectionState.resetToIdle()
            releaseWakeLock()
        }
    }

    private fun readLastKnownLatLng(): Pair<Double?, Double?> {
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

        val openAaIntent = packageManager.getLaunchIntentForPackage("com.google.android.projection.gearhead")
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
            .setContentText(getString(R.string.notif_text_connecting))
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
        stopBridgeSession()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "drivebridge_link_channel"
        const val NOTIFICATION_ID = 2025
        const val ACTION_START_USB = "dev.drivebridge.app.ACTION_START_USB"
        const val ACTION_START_WIRELESS = "dev.drivebridge.app.ACTION_START_WIRELESS"
        const val ACTION_SWITCH_DISPLAY_MODE = "dev.drivebridge.app.ACTION_SWITCH_DISPLAY_MODE"
        private const val CAR_RECONNECT_WINDOW_MS = 120_000L
        const val ACTION_STOP = "dev.drivebridge.app.ACTION_STOP"
        const val EXTRA_HOST = "extra_host"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_CAR_NAME = "extra_car_name"
        const val EXTRA_DISPLAY_MODE = "extra_display_mode"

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

        fun stop(context: Context) {
            val intent = Intent(context, UsbLinkForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
