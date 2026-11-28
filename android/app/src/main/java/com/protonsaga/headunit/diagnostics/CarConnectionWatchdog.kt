package com.protonsaga.headunit.diagnostics

import android.bluetooth.BluetoothManager
import android.content.Context
import android.hardware.usb.UsbManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ConnectionProblemCode {
    USB_ACCESSORY_NOT_DETECTED,
    CARBITLINK_DEFAULT_CONFLICT,
    BLUETOOTH_DISABLED,
    GPS_PROVIDER_DISABLED,
    NETWORK_OFFLINE,
    NOTIFICATION_ACCESS_MISSING
}

data class DetectedConnectionProblem(
    val code: ConnectionProblemCode,
    val critical: Boolean,
    val title: String,
    val remediation: String
)

/**
 * Background watchdog that periodically checks USB AOA Car Link, Bluetooth OBD2 readiness,
 * GPS provider, Internet availability, and Notification Listener access to surface actionable fixes.
 */
class CarConnectionWatchdog(private val context: Context) {

    private val _problems = MutableStateFlow<List<DetectedConnectionProblem>>(emptyList())
    val problems: StateFlow<List<DetectedConnectionProblem>> = _problems.asStateFlow()

    private var watchdogJob: Job? = null

    fun start(scope: CoroutineScope) {
        if (watchdogJob?.isActive == true) return
        watchdogJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                _problems.value = runDiagnosticsSnapshot()
                delay(4000L)
            }
        }
    }

    fun stop() {
        watchdogJob?.cancel()
        watchdogJob = null
    }

    fun runDiagnosticsSnapshot(): List<DetectedConnectionProblem> {
        val found = mutableListOf<DetectedConnectionProblem>()

        // 1. USB Accessory (Proton Saga 7-inch Head Unit / CarbitLink / Android Auto)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val accessories = usbManager?.accessoryList
        if (accessories.isNullOrEmpty()) {
            found += DetectedConnectionProblem(
                code = ConnectionProblemCode.USB_ACCESSORY_NOT_DETECTED,
                critical = false,
                title = "Car USB Accessory Not Detected",
                remediation = "Verify a data-capable USB cable is plugged into the Proton Saga front USB port, or switch to Wireless Head Unit Reloaded."
            )
        }

        // 2. Bluetooth (ELM327 OBD2 + Car Audio HFP)
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        if (btManager?.adapter?.isEnabled != true) {
            found += DetectedConnectionProblem(
                code = ConnectionProblemCode.BLUETOOTH_DISABLED,
                critical = true,
                title = "Bluetooth Disabled",
                remediation = "Enable Bluetooth to connect ELM327 OBD2 telemetry and Proton Saga hands-free audio."
            )
        }

        // 3. GPS Location Provider
        val locManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gpsEnabled = locManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        if (!gpsEnabled) {
            found += DetectedConnectionProblem(
                code = ConnectionProblemCode.GPS_PROVIDER_DISABLED,
                critical = true,
                title = "GPS Location Turned Off",
                remediation = "Turn on High-Accuracy GPS for live map tracking, Overpass road speed limits, and speed camera alerts."
            )
        }

        // 4. Internet Connectivity
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        if (!hasInternet) {
            found += DetectedConnectionProblem(
                code = ConnectionProblemCode.NETWORK_OFFLINE,
                critical = false,
                title = "No Internet Connection",
                remediation = "Maps and Overpass limits are running in cached fallback mode until mobile data or Wi-Fi reconnects."
            )
        }

        // 5. Notification Listener Access (for WhatsApp/SMS read-aloud & voice reply)
        val enabledListeners = NotificationManagerCompat.getEnabledListenerPackages(context)
        if (!enabledListeners.contains(context.packageName)) {
            found += DetectedConnectionProblem(
                code = ConnectionProblemCode.NOTIFICATION_ACCESS_MISSING,
                critical = false,
                title = "Notification Access Not Granted",
                remediation = "Allow Notification Access so incoming messages can be read aloud and answered by voice."
            )
        }

        return found
    }
}
