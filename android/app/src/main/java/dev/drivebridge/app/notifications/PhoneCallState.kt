package dev.drivebridge.app.notifications

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import java.util.concurrent.Executor

/**
 * The phone's own word on a SIM call: ringing, talking or none (needs READ_PHONE_STATE).
 * Samsung's call notification said "Hang Up" only and the sound mode stayed normal while it rang, so a ringing
 * call was shown as answered with no Answer button (owner 2026-12-05 21:15).
 */
object PhoneCallState {
    enum class State { UNKNOWN, IDLE, RINGING, TALKING }

    @Volatile var state = State.UNKNOWN
        private set

    private var callback: Any? = null

    fun allowed(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private fun of(s: Int) = when (s) {
        TelephonyManager.CALL_STATE_RINGING -> State.RINGING
        TelephonyManager.CALL_STATE_OFFHOOK -> State.TALKING
        else -> State.IDLE
    }

    /** Starts listening once (later calls do nothing); [onChange] runs on [executor]. */
    @Suppress("DEPRECATION")
    fun start(context: Context, executor: Executor, onChange: (State) -> Unit) {
        if (callback != null || !allowed(context)) return
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(s: Int) { state = of(s); onChange(state) }
                }
                tm.registerTelephonyCallback(executor, cb)
                callback = cb
            } else {
                val l = object : PhoneStateListener(executor) {
                    override fun onCallStateChanged(s: Int, number: String?) { state = of(s); onChange(state) }
                }
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                callback = l
            }
        }
    }

    @Suppress("DEPRECATION")
    fun stop(context: Context) {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        when (val cb = callback) {
            is TelephonyCallback -> if (Build.VERSION.SDK_INT >= 31) runCatching { tm.unregisterTelephonyCallback(cb) }
            is PhoneStateListener -> runCatching { tm.listen(cb, PhoneStateListener.LISTEN_NONE) }
        }
        callback = null
        state = State.UNKNOWN
    }
}
