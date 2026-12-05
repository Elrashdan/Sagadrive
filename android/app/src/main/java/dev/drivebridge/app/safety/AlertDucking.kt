package dev.drivebridge.app.safety

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import dev.drivebridge.app.radio.RadioEngine

/**
 * Halves the app's own radio and Android Auto music while a sentence is spoken. No audio focus on purpose:
 * asking for it made other apps pause (Android pauses speech such as Quran instead of lowering it).
 */
object AlertDucking {
    const val VOLUME = 0.5f

    /**
     * The usage of everything we play to the car (our sounds and Android Auto's own music, guidance and voice).
     * Not MEDIA: while Android Auto runs it captures MEDIA players into "remote-submix" and sends them to the head unit,
     * which is us, so Android Auto's music came back into Android Auto and the car heard nothing. Owner logs 1.24.5 and
     * 1.24.8: every silent session had our player moved to remote-submix (type 25), every working one stayed on the car's
     * Bluetooth (type 8); ALLOW_CAPTURE_BY_NONE (1.24.7) and preferredDevice do not stop it (Android Auto may capture
     * anyway, and its route wins). NAVIGATION_GUIDANCE is captured too (1.9, 1.21.1). ACCESSIBILITY follows the media
     * route and the media volume, and Android Auto does not ask for it. Not proven in the car yet: the log's
     * "captured by Android Auto" line says if it still happens.
     */
    const val CAR_USAGE = AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY

    /** Android's "remote-submix" output: sound taken by Android Auto (or a screen recorder) instead of played. */
    const val TYPE_CAPTURED = 25

    val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(CAR_USAGE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .apply { noCapture() }
        .build()

    /**
     * Our sounds go to the car's Bluetooth, never back into Android Auto's capture. Owner log 1.24.5: in every silent
     * session our player was moved to "remote-submix" (Android Auto taking phone media); the one that worked never was.
     */
    fun AudioAttributes.Builder.noCapture(): AudioAttributes.Builder =
        if (android.os.Build.VERSION.SDK_INT >= 29) setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE) else this

    private var audio: AudioManager? = null

    fun init(ctx: Context) { audio = ctx.getSystemService(AudioManager::class.java) }

    /**
     * Straight to the car's Bluetooth. While Android Auto runs, the phone sends every app's media sound into Android
     * Auto ("remote-submix"), which passes it on only for apps that take audio focus: our alerts were silent while
     * WhatsApp and Gemini were heard (owner log 1.21.3). Our player of Android Auto's own music was always pinned like this.
     */
    fun pin(t: AudioTrack) {
        val out = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
        runCatching { t.preferredDevice = out }
    }

    @Volatile var active = false
        private set

    fun set(on: Boolean) {
        if (on == active) return
        active = on
        RadioEngine.setVolume(if (on) VOLUME else 1f)
    }
}
