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
)

/**
 * Answers and ends calls from the car. Phone calls go through Android's call service; app calls use
 * the buttons of their own notification. The call's audio route stays with Android: no app may move
 * a phone call's voice onto the car's music connection.
 */
object CallControl {
    private val answerWords = listOf("answer", "accept", "رد", "إجابة", "اجابة", "قبول", "الرد")
    private val hangUpWords = listOf("decline", "reject", "hang up", "end call", "end", "رفض", "إنهاء", "انهاء", "قطع")
    private val speakerWords = listOf("speaker", "مكبر", "سماعة")

    fun read(sbn: StatusBarNotification, icon: Bitmap?): CarCall? {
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
        return CarCall(
            key = sbn.key, packageName = sbn.packageName, name = name, number = number,
            ringing = isRinging(x.getInt("android.callType", 0), x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER), answer != null),
            sinceMs = n.`when`.takeIf { it > 0 } ?: sbn.postTime, icon = icon,
            answer = answer, hangUp = hangUp, speaker = byWord(speakerWords),
        )
    }

    /**
     * Android's own call type first (CallStyle: 1 incoming, 2 ongoing), then the running call timer; a found
     * "Answer" button is only a hint. Field 2026-12-01: a ringing call was shown as answered.
     */
    fun isRinging(callType: Int, timerRunning: Boolean, hasAnswer: Boolean): Boolean = when (callType) {
        1 -> true
        2 -> false
        else -> !timerRunning && (hasAnswer || callType == 0) // an answered call shows its running timer
    }

    @Suppress("DEPRECATION")
    private fun Bundle.intent(key: String): PendingIntent? = runCatching { getParcelable<PendingIntent>(key) }.getOrNull()

    private fun telecom(context: Context): TelecomManager? =
        (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.takeIf {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        }

    private fun isPhoneCall(context: Context, call: CarCall): Boolean =
        call.packageName == "com.android.server.telecom" ||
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
