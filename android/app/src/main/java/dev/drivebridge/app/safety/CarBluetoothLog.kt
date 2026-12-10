package dev.drivebridge.app.safety

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock

/**
 * One log line on the car's Bluetooth: at each screen link and whenever car audio comes or goes. Owner 2026-12-08: the
 * phone stopped joining the car's Bluetooth by itself since testing began. Suspect: "Calls" (HFP) off for the car in the
 * phone's Bluetooth settings (every call log lists only phone devices), and head units that reconnect through HFP first
 * give up when the phone refuses it. An app cannot connect Bluetooth profiles itself (system-only API), so this only
 * shows the facts: is call Bluetooth there, did audio come, how long after the screen link.
 */
object CarBluetoothLog {
    @Volatile private var linkAt = 0L

    fun summary(ctx: Context): String = runCatching {
        val a = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return "no Bluetooth"
        if (!a.isEnabled) return "Bluetooth off"
        if (Build.VERSION.SDK_INT >= 31 && ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
            return "Bluetooth on, nearby-devices permission not given"
        fun state(p: Int) = when (a.getProfileConnectionState(p)) {
            BluetoothProfile.STATE_CONNECTED -> "connected"
            BluetoothProfile.STATE_CONNECTING -> "connecting"
            else -> "not connected"
        }
        val paired = a.bondedDevices.orEmpty().joinToString { it.name ?: it.address.takeLast(5) }
        "audio ${state(BluetoothProfile.A2DP)}, calls ${state(BluetoothProfile.HEADSET)}; paired: [$paired]"
    }.getOrDefault("unknown")

    fun linkStarted(ctx: Context, log: (String) -> Unit) {
        linkAt = SystemClock.uptimeMillis()
        log("screen linked; car Bluetooth: ${summary(ctx)}")
    }

    fun changed(ctx: Context, came: Boolean, name: String?, log: (String) -> Unit) {
        val after = if (linkAt > 0) ", ${(SystemClock.uptimeMillis() - linkAt) / 1000} s after the screen link" else ""
        log("car audio ${if (came) "connected" else "gone"}: ${name ?: "?"}$after; ${summary(ctx)}")
    }
}
