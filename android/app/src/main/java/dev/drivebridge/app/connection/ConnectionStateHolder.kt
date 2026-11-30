package dev.drivebridge.app.connection

// Reactive connection state holder for USB/wireless car bridging.

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ConnectionPhase {
    IDLE,
    SEARCHING,
    FOUND_NEARBY,
    CONNECTING,
    NEEDS_TAP,
    CONNECTED,
    FAILED,
    NOT_FOUND,
    WIFI_OFF,
}

enum class WirelessPhase {
    IDLE,
    SCANNING,
    FOUND,
    CONNECTING,
    CONNECTED,
    PERMISSION_REQUIRED,
    WIFI_OFF,
    ERROR,
}

enum class DisplayMode {
    ANDROID_AUTO,
    DASHBOARD,
    APP_HOST,
}

enum class TransportKind {
    NONE,
    USB_ACCESSORY,
    TCP_SOCKET,
    ADB_USB,
    PREVIEW_LOCAL,
}

data class ConnectionSnapshot(
    val phase: ConnectionPhase = ConnectionPhase.IDLE,
    val wirelessPhase: WirelessPhase = WirelessPhase.IDLE,
    // Start on the dashboard; we switch to Android Auto only once its session is live (no black screen).
    val displayMode: DisplayMode = DisplayMode.DASHBOARD,
    val activeHostedAppPackage: String? = null,
    val transportKind: TransportKind = TransportKind.NONE,
    val aaServerReachable: Boolean = false,
    val usbCableAttached: Boolean = false,
    val carScreenLinked: Boolean = false,
    val connectedCarName: String = "",
    val detailAr: String = "",
    val detailEn: String = "",
    val errorAr: String? = null,
    val errorEn: String? = null,
    val carWidth: Int = 800,
    val carHeight: Int = 480,
    val reconnectAttempt: Int = 0,
    val lastUpdatedMs: Long = System.currentTimeMillis(),
)

class ConnectionStateHolder {
    private val _snapshot = MutableStateFlow(ConnectionSnapshot())
    val snapshot: StateFlow<ConnectionSnapshot> = _snapshot.asStateFlow()

    fun update(transform: (ConnectionSnapshot) -> ConnectionSnapshot) {
        _snapshot.update { current ->
            transform(current).copy(lastUpdatedMs = System.currentTimeMillis())
        }
    }

    fun setPhase(
        phase: ConnectionPhase,
        detailAr: String = "",
        detailEn: String = "",
        errorAr: String? = null,
        errorEn: String? = null,
    ) {
        update {
            it.copy(
                phase = phase,
                detailAr = detailAr,
                detailEn = detailEn,
                errorAr = errorAr,
                errorEn = errorEn,
            )
        }
    }

    fun setDisplayMode(mode: DisplayMode) {
        update { it.copy(displayMode = mode) }
    }

    fun setWirelessPhase(phase: WirelessPhase) {
        update { it.copy(wirelessPhase = phase) }
    }

    fun resetToIdle() {
        update {
            it.copy(
                phase = ConnectionPhase.IDLE,
                transportKind = TransportKind.NONE,
                carScreenLinked = false,
                errorAr = null,
                errorEn = null,
                reconnectAttempt = 0,
            )
        }
    }
}
