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
    /** The Android Auto session answers: set on each frame from the phone, cleared after 25 s of silence or when it ends. */
    val aaAlive: Boolean = false,
    /** Which side ended a session that was alive ("link", "session", "Android Auto app"); null once it is alive again. */
    val aaDropped: String? = null,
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

/** The one state every screen shows (owner 2026-12-09, items 28-29): car screen, notification and dashboard cards. */
enum class CarState { DISCONNECTED, CONNECTING, CONNECTED, NOT_RUNNING, DROPPED }

/** Worked out only from the live signals: the car link, and whether the Android Auto session answers. */
fun ConnectionSnapshot.carState(): CarState {
    val linkUp = carScreenLinked || phase == ConnectionPhase.CONNECTED
    return when {
        aaAlive && linkUp -> CarState.CONNECTED
        !linkUp -> if (phase == ConnectionPhase.SEARCHING || phase == ConnectionPhase.CONNECTING || phase == ConnectionPhase.FOUND_NEARBY) CarState.CONNECTING else CarState.DISCONNECTED
        aaDropped != null -> CarState.DROPPED
        // The first try after the link came up; later tries are "not running", never an endless "connecting".
        phase == ConnectionPhase.CONNECTING && reconnectAttempt <= 1 -> CarState.CONNECTING
        else -> CarState.NOT_RUNNING
    }
}

fun CarState.words(ar: Boolean): String = when (this) {
    CarState.DISCONNECTED -> if (ar) "غير متصل" else "Not connected"
    CarState.CONNECTING -> if (ar) "جارٍ الاتصال" else "Connecting"
    CarState.CONNECTED -> if (ar) "متصل" else "Connected"
    CarState.NOT_RUNNING -> if (ar) "Android Auto لا يعمل" else "Android Auto not running"
    CarState.DROPPED -> if (ar) "انقطع Android Auto" else "Android Auto dropped"
}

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
