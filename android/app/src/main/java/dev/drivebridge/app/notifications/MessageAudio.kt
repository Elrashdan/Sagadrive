package dev.drivebridge.app.notifications

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.drivebridge.app.safety.RoadSafetyEngine
import dev.drivebridge.app.safety.VoicePack

/** "Read aloud" on a message: a WhatsApp voice note plays itself when its folder was picked; anything else is read. */
object MessageAudio {
    fun play(ctx: Context, n: CarNotification) {
        val app = ctx.applicationContext
        fun read() = RoadSafetyEngine.readAloud(MessageSpeech.spoken(n.sender, n.message, RoadSafetyEngine.isArabic(n.message)))
        if (!VoiceNotes.looksLikeVoice(n.packageName, n.message) || VoiceNotes.folder(app) == null) return read()
        val log = (app as? dev.drivebridge.app.DriveBridgeApp)?.logger
        Thread {
            val uri = VoiceNotes.find(app, n.timestampMs)
            val sound = uri?.let { runCatching { VoicePack.decode(app, it) }.onFailure { e -> log?.w("Messages", "voice note not decoded: ${e.javaClass.simpleName}") }.getOrNull() }
            log?.i("Messages", if (sound == null) "voice note: none found near the message's time, reading the text"
                else "voice note: playing ${sound.first.size / sound.second} s at ${sound.second} Hz")
            Handler(Looper.getMainLooper()).post { if (sound == null || sound.first.isEmpty() || !RoadSafetyEngine.playRecording(sound.first, sound.second)) read() }
        }.start()
    }
}
