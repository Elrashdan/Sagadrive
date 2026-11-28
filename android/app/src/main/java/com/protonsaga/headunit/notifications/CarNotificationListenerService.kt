package com.protonsaga.headunit.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

data class HeadUnitNotification(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val sender: String,
    val message: String,
    val timestamp: Long,
    val canDirectReply: Boolean,
    val replyAction: Notification.Action? = null,
    val remoteInput: RemoteInput? = null
)

/**
 * Captures incoming WhatsApp, SMS, and Telegram messages for hands-free Proton Saga 2025 Cockpit
 * display, TTS Read-Aloud, Voice-to-Text Direct Reply (RemoteInput), and Voice Note recording.
 */
class CarNotificationListenerService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg !in SUPPORTED_PACKAGES) return

        val extras = sbn.notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (sender.isEmpty() || text.isEmpty()) return

        val (replyAction, remoteInput) = findDirectReplyAction(sbn.notification)
        val item = HeadUnitNotification(
            key = sbn.key,
            packageName = pkg,
            appLabel = mapAppLabel(pkg),
            sender = sender,
            message = text,
            timestamp = sbn.postTime,
            canDirectReply = replyAction != null && remoteInput != null,
            replyAction = replyAction,
            remoteInput = remoteInput
        )

        val current = _notifications.value.filterNot { it.key == sbn.key }
        _notifications.value = (listOf(item) + current).take(25)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        _notifications.value = _notifications.value.filterNot { it.key == sbn.key }
    }

    fun readNotificationAloud(item: HeadUnitNotification, isArabic: Boolean) {
        if (!ttsReady) return
        val engine = tts ?: return
        engine.language = if (isArabic) Locale("ar", "EG") else Locale.US
        val spoken = if (isArabic) {
            "رسالة جديدة من ${item.sender} عبر ${item.appLabel}: ${item.message}"
        } else {
            "New ${item.appLabel} message from ${item.sender}: ${item.message}"
        }
        engine.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, item.key)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun findDirectReplyAction(notification: Notification): Pair<Notification.Action?, RemoteInput?> {
        val actions = notification.actions ?: return Pair(null, null)
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val input = inputs.firstOrNull { it.allowFreeFormInput }
            if (input != null) {
                return Pair(action, input)
            }
        }
        return Pair(null, null)
    }

    private fun mapAppLabel(pkg: String): String = when (pkg) {
        "com.whatsapp", "com.whatsapp.w4b" -> "WhatsApp"
        "org.telegram.messenger" -> "Telegram"
        else -> "Messages"
    }

    companion object {
        private val SUPPORTED_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging"
        )

        private val _notifications = MutableStateFlow<List<HeadUnitNotification>>(emptyList())
        val notifications: StateFlow<List<HeadUnitNotification>> = _notifications.asStateFlow()

        /**
         * Dispatches a Voice-to-Text reply directly into WhatsApp/SMS/Telegram via Android RemoteInput
         * without leaving the Proton Saga 2025 Cockpit screen.
         */
        fun sendVoiceToTextReply(context: Context, item: HeadUnitNotification, replyText: String): Boolean {
            val action = item.replyAction ?: return false
            val remoteInput = item.remoteInput ?: return false
            val replyIntent = Intent()
            val bundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), replyIntent, bundle)
            return try {
                action.actionIntent.send(context, 0, replyIntent)
                true
            } catch (_: PendingIntent.CanceledException) {
                false
            }
        }
    }
}

/**
 * Records compact AAC/M4A voice-note replies hands-free for sharing back to messaging apps.
 */
class VoiceNoteReplyRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    fun startRecording(): File {
        stopRecording()
        val file = File(context.cacheDir, "saga_voice_reply_${System.currentTimeMillis()}.m4a")
        outputFile = file
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mediaRecorder.apply {
            setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64000)
            setAudioSamplingRate(22050)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mediaRecorder
        return file
    }

    fun stopRecording(): File? {
        return try {
            recorder?.stop()
            recorder?.release()
            recorder = null
            outputFile
        } catch (_: Exception) {
            recorder?.release()
            recorder = null
            null
        }
    }
}
