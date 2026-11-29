package dev.drivebridge.app.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class NetworkKind {
    OFFLINE,
    WIFI,
    CELLULAR,
    OTHER,
}

data class TelemetryState(
    val speedKmh: Int = 0,
    val speedMph: Int = 0,
    val preciseSpeedKmh: Float = 0f,
    val longitudinalAccelMps2: Float = 0f,
    val gForce: Float = 0f,
    val yawRateDegPerSec: Float = 0f,
    val isDeadReckoning: Boolean = false,
    val hasGpsFix: Boolean = false,
    val locationPermissionGranted: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double = 0.0,
    val bearingDeg: Float = 0f,
    val accuracyMeters: Float = 0f,
    val lastLocationTimeMs: Long = 0L,
    val weather: WeatherSnapshot? = null,
    val formattedTime: String = "",
    val formattedDate: String = "",
    val batteryPercent: Int = -1,
    val isCharging: Boolean = false,
    val networkKind: NetworkKind = NetworkKind.OFFLINE,
    val isOnline: Boolean = false,
    val activeConsumers: Int = 0,
) {
    fun displaySpeed(useMph: Boolean): Int = if (useMph) speedMph else speedKmh
    fun speedUnitLabel(useMph: Boolean): String = if (useMph) "mph" else "km/h"
}

/**
 * Real hardware sensor, GNSS, weather, clock, battery, and network telemetry repository.
 * Lifecycle-managed via reference-counted [acquire] / [release] so [UsbLinkForegroundService],
 * [DashboardScreen], and [CarPreviewActivity] share a single live [StateFlow] without duplicated
 * sensor or GPS registrations.
 */
class PhoneTelemetryRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val logger: DiagnosticLogger,
) {
    private val appContext = context.applicationContext
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val kalmanFilter = SpeedKalmanFilter()
    private val weatherService = WeatherService(settingsRepository, logger)

    private val _state = MutableStateFlow(
        TelemetryState(
            formattedTime = formatClock(System.currentTimeMillis()),
            formattedDate = formatDate(System.currentTimeMillis()),
        )
    )
    val state: StateFlow<TelemetryState> = _state.asStateFlow()

    @Volatile
    var latestLocation: Location? = null
        private set

    private val lock = Any()
    private var consumerCount = 0
    private var running = false

    private var fusedClient: FusedLocationProviderClient? = null
    private var usingFusedLocation = false
    private var receiversRegistered = false
    private var networkCallbackRegistered = false

    @Volatile private var lastAccelX = 0f
    @Volatile private var lastAccelY = 0f
    @Volatile private var lastAccelZ = 0f
    @Volatile private var lastGyroZ = 0f
    @Volatile private var lastUiEmitMs = 0L

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    lastAccelX = event.values[0]
                    lastAccelY = event.values[1]
                    lastAccelZ = event.values[2]
                }
                Sensor.TYPE_GYROSCOPE -> {
                    lastGyroZ = event.values[2]
                }
            }
            val now = System.currentTimeMillis()
            val fused = kalmanFilter.onImuSample(
                ax = lastAccelX,
                ay = lastAccelY,
                az = lastAccelZ,
                gyroYawRadPerSec = lastGyroZ,
                nowMs = now,
            )
            // Throttle UI StateFlow emissions to ~12 Hz to keep Compose/Canvas smooth without churn.
            if (now - lastUiEmitMs >= 80L) {
                lastUiEmitMs = now
                publishFusion(fused)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val fusedLocationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            handleLocation(loc)
        }
    }

    // Full object (not SAM) for API 26–28 compatibility.
    private val legacyLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        @Deprecated("Required on API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> updateClockState()
                Intent.ACTION_BATTERY_CHANGED -> updateBatteryFromIntent(intent)
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = updateNetworkState()
        override fun onLost(network: Network) = updateNetworkState()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            updateNetworkState()
    }

    fun acquire() {
        val shouldStart = synchronized(lock) {
            consumerCount++
            _state.update { it.copy(activeConsumers = consumerCount) }
            if (!running) {
                running = true
                true
            } else {
                false
            }
        }
        if (shouldStart) {
            startInternal()
        } else {
            refreshLocationPermissionAndStartIfNeeded()
        }
    }

    fun release() {
        val shouldStop = synchronized(lock) {
            consumerCount = (consumerCount - 1).coerceAtLeast(0)
            _state.update { it.copy(activeConsumers = consumerCount) }
            if (consumerCount == 0 && running) {
                running = false
                true
            } else {
                false
            }
        }
        if (shouldStop) {
            stopInternal()
        }
    }

    fun refreshLocationPermissionAndStartIfNeeded() {
        val granted = hasLocationPermission()
        _state.update { it.copy(locationPermissionGranted = granted) }
        if (running && granted) {
            startLocationUpdates()
        }
    }

    private fun startInternal() {
        kalmanFilter.reset()
        updateClockState()
        updateBatterySnapshot()
        updateNetworkState()
        registerSystemReceivers()
        registerNetworkCallback()
        registerImuSensors()

        val granted = hasLocationPermission()
        _state.update { it.copy(locationPermissionGranted = granted) }
        if (granted) {
            startLocationUpdates()
        }

        repoScope.launch {
            val cached = weatherService.loadCached()
            if (cached != null) {
                _state.update { it.copy(weather = cached) }
            }
        }
        logger.i("Telemetry", "Live hardware telemetry started (locationPermission=$granted)")
    }

    private fun stopInternal() {
        stopLocationUpdates()
        unregisterImuSensors()
        unregisterSystemReceivers()
        unregisterNetworkCallback()
        logger.i("Telemetry", "Live hardware telemetry stopped")
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun registerImuSensors() {
        val sm = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val linearAccel = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (linearAccel != null) {
            sm.registerListener(sensorListener, linearAccel, SensorManager.SENSOR_DELAY_GAME)
        }
        if (gyro != null) {
            sm.registerListener(sensorListener, gyro, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    private fun unregisterImuSensors() {
        val sm = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        runCatching { sm.unregisterListener(sensorListener) }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (!hasLocationPermission()) return
        stopLocationUpdates()

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .setWaitForAccurateLocation(false)
            .build()

        val fusedStarted = runCatching {
            val client = LocationServices.getFusedLocationProviderClient(appContext)
            fusedClient = client
            client.requestLocationUpdates(request, fusedLocationCallback, Looper.getMainLooper())
            client.lastLocation.addOnSuccessListener { loc ->
                if (loc != null && latestLocation == null) {
                    handleLocation(loc)
                }
            }
            usingFusedLocation = true
            true
        }.getOrElse { err ->
            logger.w("Telemetry", "FusedLocationProvider unavailable, falling back to LocationManager: ${err.message}")
            usingFusedLocation = false
            false
        }

        if (!fusedStarted) {
            val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            runCatching {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1_000L,
                    0f,
                    legacyLocationListener,
                    Looper.getMainLooper(),
                )
            }
            runCatching {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    3_000L,
                    5f,
                    legacyLocationListener,
                    Looper.getMainLooper(),
                )
            }
            runCatching {
                val last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (last != null && latestLocation == null) handleLocation(last)
            }
        }
    }

    private fun stopLocationUpdates() {
        if (usingFusedLocation) {
            runCatching { fusedClient?.removeLocationUpdates(fusedLocationCallback) }
            usingFusedLocation = false
        }
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        runCatching { lm?.removeUpdates(legacyLocationListener) }
    }

    private fun handleLocation(loc: Location) {
        latestLocation = loc
        val now = System.currentTimeMillis()
        val rawSpeedMps = if (loc.hasSpeed()) loc.speed else 0f
        val acc = if (loc.hasAccuracy()) loc.accuracy else 15f
        val fused = kalmanFilter.onGnssSample(rawSpeedMps, acc, now)

        _state.update { cur ->
            cur.copy(
                speedKmh = fused.speedKmh.roundToInt(),
                speedMph = fused.speedMph.roundToInt(),
                preciseSpeedKmh = fused.speedKmh,
                longitudinalAccelMps2 = fused.longitudinalAccelMps2,
                gForce = fused.gForce,
                yawRateDegPerSec = fused.yawRateDegPerSec,
                isDeadReckoning = fused.isDeadReckoning,
                hasGpsFix = true,
                locationPermissionGranted = true,
                latitude = loc.latitude,
                longitude = loc.longitude,
                altitudeMeters = if (loc.hasAltitude()) loc.altitude else cur.altitudeMeters,
                bearingDeg = if (loc.hasBearing() && rawSpeedMps > 0.7f) loc.bearing else cur.bearingDeg,
                accuracyMeters = acc,
                lastLocationTimeMs = loc.time.takeIf { it > 0L } ?: now,
            )
        }

        // Refresh real weather asynchronously from Open-Meteo (rate-limited to 10 min).
        repoScope.launch {
            val freshWeather = weatherService.fetchIfNeeded(loc.latitude, loc.longitude)
            if (freshWeather != null) {
                _state.update { it.copy(weather = freshWeather) }
            }
        }
    }

    private fun publishFusion(fused: SpeedFusionSnapshot) {
        _state.update { cur ->
            cur.copy(
                speedKmh = fused.speedKmh.roundToInt(),
                speedMph = fused.speedMph.roundToInt(),
                preciseSpeedKmh = fused.speedKmh,
                longitudinalAccelMps2 = fused.longitudinalAccelMps2,
                gForce = fused.gForce,
                yawRateDegPerSec = fused.yawRateDegPerSec,
                isDeadReckoning = fused.isDeadReckoning,
            )
        }
    }

    private fun registerSystemReceivers() {
        if (receiversRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                systemReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiversRegistered = true
        }
    }

    private fun unregisterSystemReceivers() {
        if (!receiversRegistered) return
        runCatching { appContext.unregisterReceiver(systemReceiver) }
        receiversRegistered = false
    }

    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }
    }

    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(networkCallback) }
        networkCallbackRegistered = false
    }

    private fun updateClockState() {
        val now = System.currentTimeMillis()
        _state.update {
            it.copy(
                formattedTime = formatClock(now),
                formattedDate = formatDate(now),
            )
        }
    }

    private fun updateBatterySnapshot() {
        val sticky = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (sticky != null) {
            updateBatteryFromIntent(sticky)
            return
        }
        val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (pct in 0..100) {
            _state.update { it.copy(batteryPercent = pct, isCharging = bm.isCharging) }
        }
    }

    private fun updateBatteryFromIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else -1
        _state.update { it.copy(batteryPercent = pct, isCharging = charging) }
    }

    private fun updateNetworkState() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val kind = when {
            !online -> NetworkKind.OFFLINE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.CELLULAR
            else -> NetworkKind.OTHER
        }
        _state.update { it.copy(networkKind = kind, isOnline = online) }
    }

    private fun formatClock(nowMs: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs))

    private fun formatDate(nowMs: Long): String =
        SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(nowMs))
}
