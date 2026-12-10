package dev.drivebridge.app.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/** A phone or app call (WhatsApp, Telegram…) read from its notification. */
data class CarCall(
    val key: String,
    val packageName: String,
    val name: String,
    val number: String,
    val ringing: Boolean,
    val sinceMs: Long,
    val icon: Bitmap?,
    val answer: PendingIntent?,
    val hangUp: PendingIntent?,
    val speaker: PendingIntent?,
    /** The notification's tap: opens the phone's call screen. */
    val open: PendingIntent? = null,
)

/**
 * Answers and ends calls from the car. Phone calls go through Android's call service; app calls use
 * the buttons of their own notification. The call's audio route stays with Android: no app may move
 * a phone call's voice onto the car's music connection.
 */
object CallControl {
    /** Log line: the buttons in the phone app's call notification (once per call). */
    fun logButtons(context: Context, call: CarCall) {
        val n = latest[call.key] ?: return
        val log = (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger ?: return
        log.i("Call", "call notification buttons (${call.packageName}): ${NotificationSpeaker.buttons(context, n)}")
    }

    private val answerWords = listOf("answer", "accept", "رد", "إجابة", "اجابة", "قبول", "الرد")
    private val hangUpWords = listOf("decline", "reject", "hang up", "end call", "end", "رفض", "إنهاء", "انهاء", "قطع")
    private val speakerWords = listOf("speaker", "مكبر", "سماعة")

    /** [audioMode] = AudioManager.getMode(): the phone's own word on ringing vs talking. */
    fun read(sbn: StatusBarNotification, icon: Bitmap?, audioMode: Int = AudioManager.MODE_NORMAL): CarCall? {
        val n = sbn.notification ?: return null
        if (n.category != Notification.CATEGORY_CALL) return null
        val x = n.extras ?: Bundle.EMPTY
        val actions = n.actions.orEmpty()
        fun byWord(words: List<String>) = actions.firstOrNull { a ->
            val title = a.title?.toString()?.trim()?.lowercase().orEmpty()
            words.any { title == it || title.startsWith("$it ") || (it.length > 4 && title.contains(it)) }
        }?.actionIntent
        val answer = x.intent(Notification.EXTRA_ANSWER_INTENT) ?: byWord(answerWords)
        val hangUp = x.intent(Notification.EXTRA_DECLINE_INTENT) ?: x.intent(Notification.EXTRA_HANG_UP_INTENT) ?: byWord(hangUpWords)
        if (answer == null && hangUp == null) return null // a missed call, not a live one
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val person = if (Build.VERSION.SDK_INT >= 31) runCatching {
            @Suppress("DEPRECATION") x.getParcelable<Person>(Notification.EXTRA_CALL_PERSON)?.name?.toString()
        }.getOrNull() else null
        val name = listOf(person, title, text).firstOrNull { !it.isNullOrBlank() } ?: return null
        val number = listOf(text, title).firstOrNull { it != name && it.count(Char::isDigit) >= 5 }.orEmpty()
        latest[sbn.key] = n
        return CarCall(
            key = sbn.key, packageName = sbn.packageName, name = name, number = number,
            ringing = isRinging(x.getInt("android.callType", 0), x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER), answer != null, audioMode),
            sinceMs = n.`when`.takeIf { it > 0 } ?: sbn.postTime, icon = icon,
            answer = answer, hangUp = hangUp, speaker = byWord(speakerWords), open = n.contentIntent,
        )
    }

    /**
     * Android's own call type first (CallStyle: 1 incoming, 2 ongoing), then the running call timer; a found
     * "Answer" button is only a hint. Field 2026-12-01 and 12-03 (Samsung): a ringing call was shown as answered, so
     * the phone's sound mode wins: ringtone = ringing, in a call = answered.
     */
    fun isRinging(callType: Int, timerRunning: Boolean, hasAnswer: Boolean, audioMode: Int = AudioManager.MODE_NORMAL): Boolean = when {
        audioMode == AudioManager.MODE_RINGTONE -> true
        audioMode == AudioManager.MODE_IN_CALL || audioMode == AudioManager.MODE_IN_COMMUNICATION -> false
        else -> when (callType) {
        1 -> true
        2 -> false
        else -> !timerRunning && (hasAnswer || callType == 0) // an answered call shows its running timer
        }
    }

    /** The newest notification of each live call: its own views hold the Speaker button (see NotificationSpeaker). */
    private val latest = java.util.concurrent.ConcurrentHashMap<String, Notification>()

    /** Forget calls that are gone ([live] = keys still shown). */
    fun keep(live: Set<String>) { latest.keys.retainAll(live) }

    @Suppress("DEPRECATION")
    private fun Bundle.intent(key: String): PendingIntent? = runCatching { getParcelable<PendingIntent>(key) }.getOrNull()

    private fun telecom(context: Context): TelecomManager? =
        (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.takeIf {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        }

    /** Samsung's ringing/talking screen posts as com.samsung.android.incallui, not the dialer: its End button did nothing from the car (owner 2026-12-03). */
    internal fun isPhoneCall(context: Context, call: CarCall): Boolean =
        call.packageName == "com.android.server.telecom" || call.packageName.endsWith(".incallui") ||
            call.packageName == (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage

    @SuppressLint("MissingPermission") // telecom() is null without the permission
    @Suppress("DEPRECATION")
    fun answer(context: Context, call: CarCall): Boolean {
        val tm = if (isPhoneCall(context, call)) telecom(context) else null
        if (tm != null && runCatching { tm.acceptRingingCall() }.isSuccess) return true
        return send(context, call.answer)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun hangUp(context: Context, call: CarCall): Boolean {
        val tm = if (isPhoneCall(context, call)) telecom(context) else null
        if (tm != null && Build.VERSION.SDK_INT >= 28 && runCatching { tm.endCall() }.getOrDefault(false)) return true
        return send(context, call.hangUp)
    }

    @Volatile private var wantSpeaker: Boolean? = null
    @Volatile private var wantAt = 0L
    private const val PRESS_MS = 4_000L

    /** True for 4 s after a speaker tap: a press on the phone's call screen takes ~2 s, more taps undid it (owner 2026-12-03). */
    fun speakerBusy() = wantSpeaker != null && android.os.SystemClock.uptimeMillis() - wantAt < PRESS_MS

    /** What the speaker button shows: the tap's choice while it is being carried out, then the phone's real state. */
    fun speakerShown(context: Context): Boolean = wantSpeaker?.takeIf { speakerBusy() } ?: speakerOn(context)

    fun speakerOn(context: Context): Boolean {
        val a = context.getSystemService(AudioManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        return runCatching { if (Build.VERSION.SDK_INT >= 31) a.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else a.isSpeakerphoneOn }.getOrDefault(false)
    }

    /**
     * Phone speaker ↔ earpiece during a call, without Shizuku (owner 2026-12-03: at least hear the caller out loud).
     * Android's communication device first, then the old speakerphone switch, then the call notification's own Speaker button.
     */
    @Suppress("DEPRECATION")
    fun setSpeaker(context: Context, call: CarCall, on: Boolean): Boolean {
        wantSpeaker = on
        wantAt = android.os.SystemClock.uptimeMillis()
        return applySpeaker(context, call, on).also { if (!it) wantSpeaker = null }
    }

    private fun applySpeaker(context: Context, call: CarCall, on: Boolean): Boolean {
        val a = context.getSystemService(AudioManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 31) {
            if (on) a.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { runCatching { a.setCommunicationDevice(it) } }
            else a.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }?.let { runCatching { a.setCommunicationDevice(it) } }
        }
        if (speakerOn(context) == on) return true
        runCatching { a.isSpeakerphoneOn = on }
        if (speakerOn(context) == on) return true
        if (send(context, call.speaker)) return true // a toggle of its own: only when the others did nothing
        // Android 12+ refuses both above for a SIM call (only the phone app may). Press the Speaker button that the phone
        // app put in its own call notification (no Accessibility: that one made InstaPay refuse to run, owner 2026-12-08).
        val log = (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger
        val n = latest[call.key]
        if (n != null && NotificationSpeaker.press(context, n) { log?.i("Call", it) }) return true
        // The optional Accessibility switch (owner 2026-12-10): press Speaker on the phone's call screen.
        if (dev.drivebridge.app.calls.CallPressService.pressSpeaker(call.open) { log?.i("Call", it) }) return true
        // Last resort: the phone's call screen, where Speaker is one tap.
        log?.i("Call", "speaker: phone refused the switch; opened its call screen = ${send(context, call.open)}")
        return false
    }

    /** Car keypad during a call ("press 1"): false when the optional Accessibility switch is off. */
    fun pressDigit(context: Context, call: CarCall, digit: Char): Boolean {
        val log = (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger
        return dev.drivebridge.app.calls.CallPressService.pressDigit(digit, call.open) { log?.i("Call", it) }
    }

    /** The car's speakers for the call: the Shizuku test of 1.23 (car calls off, the app plays the caller). */
    fun carSpeakerOn() = dev.drivebridge.app.dashboard.DashboardPrefs.current.callViaApp

    /** False when it needs Shizuku and Shizuku is not running (it stops when Wireless debugging goes off). */
    fun setCarSpeaker(on: Boolean): Boolean {
        if (on && !runCatching { rikka.shizuku.Shizuku.pingBinder() }.getOrDefault(false)) return false
        dev.drivebridge.app.dashboard.DashboardPrefs.update { it.copy(callViaApp = on) }
        return true
    }

    /** Call volume, from the car's card. Returns the new level as "n/max". */
    fun volume(context: Context, up: Boolean): String {
        val a = context.getSystemService(AudioManager::class.java) ?: return ""
        a.adjustStreamVolume(AudioManager.STREAM_VOICE_CALL, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
        return "${a.getStreamVolume(AudioManager.STREAM_VOICE_CALL)}/${a.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)}"
    }

    fun send(context: Context, intent: PendingIntent?): Boolean {
        intent ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                intent.send(context, 0, null, null, null, null, options.toBundle())
            } else intent.send()
        }.isSuccess
    }
}
