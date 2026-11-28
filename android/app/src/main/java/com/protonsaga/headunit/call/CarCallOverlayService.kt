package com.protonsaga.headunit.call

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.telecom.TelecomManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CallRoutingTarget {
    DASHBOARD_OVERLAY,
    ANDROID_AUTO_HFP
}

data class ActiveCallOverlayState(
    val isActive: Boolean = false,
    val isRinging: Boolean = false,
    val callerName: String = "",
    val callerNumber: String = "",
    val routeTarget: CallRoutingTarget = CallRoutingTarget.DASHBOARD_OVERLAY
)

/**
 * Foreground keep-alive call handler that prevents the stock head unit Bluetooth phone app
 * from force-closing or backgrounding the Proton Saga Cockpit launcher during calls.
 * Routes audio cleanly through either the in-app Dashboard Overlay (Bluetooth SCO/HFP)
 * or hands off cleanly to Android Auto projection without killing the launcher process.
 */
class CarCallOverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "proton_saga_call_keepalive"
        private const val NOTIFICATION_ID = 2025

        private val _callState = MutableStateFlow(ActiveCallOverlayState())
        val callState: StateFlow<ActiveCallOverlayState> = _callState.asStateFlow()

        fun setPreferredRoute(target: CallRoutingTarget) {
            _callState.value = _callState.value.copy(routeTarget = target)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startKeepAliveForeground()
        return START_STICKY
    }

    private fun startKeepAliveForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Proton Saga Call & Dashboard Keep-Alive",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)

            val notification = Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle("Proton Saga 2025 Cockpit")
                .setContentText("Active Call Overlay & Anti-Kill Protection")
                .setOngoing(true)
                .build()
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun answerCall(context: Context, route: CallRoutingTarget) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager

        // Request transient communication audio focus so system UI does not kill launcher
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            audioManager.requestAudioFocus(focusReq)
        }

        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        if (route == CallRoutingTarget.ANDROID_AUTO_HFP) {
            // Keep dashboard alive in background while handing call UI to Android Auto / HUR
            val aaIntent = context.packageManager.getLaunchIntentForPackage("gb.xxy.hr")
                ?: context.packageManager.getLaunchIntentForPackage("com.google.android.projection.gearhead")
            aaIntent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            if (aaIntent != null) {
                context.startActivity(aaIntent)
            }
        } else {
            // Answer directly through TelecomManager while keeping Dashboard Overlay on top
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                telecomManager?.acceptRingingCall()
            }
        }

        _callState.value = _callState.value.copy(
            isActive = true,
            isRinging = false,
            routeTarget = route
        )
    }

    @SuppressLint("MissingPermission")
    fun endCall(context: Context) {
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            telecomManager?.endCall()
        }
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.mode = AudioManager.MODE_NORMAL
        _callState.value = ActiveCallOverlayState(routeTarget = _callState.value.routeTarget)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
