package dev.drivebridge.app.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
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
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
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
    private val speedEstimator = SpeedEstimator()
    private var speedTicker: Job? = null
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

    @Volatile private var lastGpsMs = 0L
    private var headingFrom: Location? = null

    private val lock = Any()
    private var consumerCount = 0
    private var running = false

    private var fusedClient: FusedLocationProviderClient? = null
    private var usingFusedLocation = false
    private var receiversRegistered = false
    private var networkCallbackRegistered = false

    private val fusedLocationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            // Its speed is smoothed (seen swinging 25-145 km/h while the GPS chip said a steady 115), so
            // it only fills in until the satellite fix arrives or when that is lost.
            if (System.currentTimeMillis() - lastGpsMs > GPS_FRESH_MS) handleLocation(loc)
        }
    }

    // Full object (not SAM) for API 26–28 compatibility.
    private val legacyLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (location.provider == LocationManager.GPS_PROVIDER) lastGpsMs = System.currentTimeMillis()
            handleLocation(location)
        }

        @Deprecated("Required on API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        // A request made while location was off can stay asleep after it is turned on: ask again.
        override fun onProviderEnabled(provider: String) {
            if (running && provider == LocationManager.GPS_PROVIDER) startLocationUpdates()
        }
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
        speedEstimator.reset()
        updateClockState()
        updateBatterySnapshot()
        updateNetworkState()
        registerSystemReceivers()
        registerNetworkCallback()
        speedTicker = repoScope.launch {
            while (isActive) {
                publishSpeed()
                delay(100L)
            }
        }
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
        speedTicker?.cancel()
        speedTicker = null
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

        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        // The GPS chip itself: true Doppler speed and heading, with no smoothing delay.
        runCatching {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                500L,
                0f,
                legacyLocationListener,
                Looper.getMainLooper(),
            )
        }
        if (!fusedStarted) {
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
        // Some fixes carry no heading: then it is the direction the car has actually moved.
        val from = headingFrom
        val moved = from?.distanceTo(loc) ?: 0f
        val course = if (from != null && moved in 8f..200f) (from.bearingTo(loc) + 360f) % 360f else null
        if (from == null || moved > 8f) headingFrom = loc
        latestLocation = loc
        val now = System.currentTimeMillis()
        val rawSpeedMps = if (loc.hasSpeed()) loc.speed else 0f
        val acc = if (loc.hasAccuracy()) loc.accuracy else 15f
        speedEstimator.onFix(rawSpeedMps, now)
        publishSpeed()

        _state.update { cur ->
            cur.copy(
                hasGpsFix = true,
                locationPermissionGranted = true,
                latitude = loc.latitude,
                longitude = loc.longitude,
                altitudeMeters = if (loc.hasAltitude()) loc.altitude else cur.altitudeMeters,
                // A heading of exactly 0 means "not measured" on some devices.
                bearingDeg = if (loc.hasBearing() && loc.bearing != 0f && rawSpeedMps > 0.7f) loc.bearing else course ?: cur.bearingDeg,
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

    /** 10 times a second, but collectors only wake when the displayed number changes. */
    private fun publishSpeed() {
        val now = System.currentTimeMillis()
        val kmh = speedEstimator.kmhAt(now)
        _state.update {
            it.copy(
                speedKmh = kmh.roundToInt(),
                speedMph = (kmh * 0.621371f).roundToInt(),
                preciseSpeedKmh = kmh.roundToInt().toFloat(),
                isDeadReckoning = speedEstimator.isDeadReckoning(now),
                formattedTime = formatClock(now),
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

    /** 12-hour clock by default; the 24-hour switch is in the dashboard settings. */
    private fun formatClock(nowMs: Long): String =
        SimpleDateFormat(DashboardPrefs.clockPattern, Locale.US).format(Date(nowMs))

    private fun formatDate(nowMs: Long): String =
        SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(nowMs))

    private companion object {
        const val GPS_FRESH_MS = 3_000L
    }
}
