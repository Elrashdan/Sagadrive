package dev.drivebridge.app.safety

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import dev.drivebridge.app.radio.RadioEngine

/**
 * Halves the app's own radio and Android Auto music while a sentence is spoken. Other apps' music is lowered with a
 * short "may duck" focus only without Android Auto and never over speech (Quran paused when focus was always asked).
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
    private var app: dev.drivebridge.app.DriveBridgeApp? = null

    fun init(ctx: Context) {
        audio = ctx.getSystemService(AudioManager::class.java)
        app = ctx.applicationContext as? dev.drivebridge.app.DriveBridgeApp
        btOut = bluetoothOutputPresent()
        runCatching {
            audio?.registerAudioDeviceCallback(object : android.media.AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                    btOut = bluetoothOutputPresent(); if (btOut) btSeen = true
                    logCar(ctx, added, true)
                }
                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                    btOut = bluetoothOutputPresent()
                    logCar(ctx, removed, false)
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
    }

    private fun logCar(ctx: Context, devices: Array<out AudioDeviceInfo>, came: Boolean) {
        val car = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP } ?: return
        CarBluetoothLog.changed(ctx, came, car.productName?.toString()) { app?.logger?.i("Bluetooth", it) }
        // Item 27: every silent hold measured, with the spread so far this link.
        val now = android.os.SystemClock.uptimeMillis()
        if (!came) { goneAt = now; return }
        if (goneAt == 0L || !btSeen) return
        gaps += now - goneAt
        goneAt = 0L
        app?.logger?.i("Bluetooth", "music held silent ${secs(gaps.last())} s; this link: ${gapSpread(gaps)}")
    }

    private var goneAt = 0L
    private val gaps = ArrayList<Long>()

    /** "n gaps, shortest a s, median b s, longest c s". */
    internal fun gapSpread(ms: List<Long>): String {
        if (ms.isEmpty()) return "no gaps"
        val s = ms.sorted()
        return "${s.size} gaps, shortest ${secs(s.first())} s, median ${secs(s[s.size / 2])} s, longest ${secs(s.last())} s"
    }

    private fun secs(ms: Long) = "%.1f".format(java.util.Locale.ROOT, ms / 1000.0)

    @Volatile private var btOut = true
    @Volatile private var btSeen = false

    /**
     * True while the car's Bluetooth is gone after it was there during this link: then our sounds and Android Auto's
     * wait instead of playing from the phone. Owner 2026-12-08: the head unit drops its Bluetooth ~7 s when the hand
     * brake goes up or the reverse camera shows (log 23:27:17–25, three times), and the sound jumped to the phone.
     * A car with no Bluetooth audio at all never holds (btSeen stays false).
     */
    fun holdForCar(): Boolean {
        if (btOut) btSeen = true
        return btSeen && !btOut
    }

    /** The car link ended: the next link starts without the "seen" mark. */
    fun linkEnded() { btSeen = false; gaps.clear(); goneAt = 0L }

    /**
     * True while an Android Auto session runs: then the phone's music reaches the car through our own Android Auto
     * player, which lowers itself. Without it (dashboard only) other apps play straight to the car's Bluetooth and
     * nothing lowered them (owner, 1.25.1: "sometimes it lowers the music, sometimes not").
     */
    @Volatile var aaLive = false

    private var focus: android.media.AudioFocusRequest? = null

    /**
     * Without Android Auto: a short "may duck" focus so Android lowers other apps' music under the sentence. Not when
     * something spoken plays (Quran, podcasts): Android does not lower speech, the app pauses instead (why 1.9 dropped
     * focus). Never while Android Auto runs (its own focus answers once left music silent, 1.21.9).
     */
    private fun duckOthers(on: Boolean) {
        val am = audio ?: return
        if (android.os.Build.VERSION.SDK_INT < 26) return
        if (!on) {
            focus?.let { runCatching { am.abandonAudioFocusRequest(it) } }
            focus = null
            return
        }
        if (aaLive || focus != null) return
        val speech = runCatching {
            am.activePlaybackConfigurations.any { it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_SPEECH && it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }
        }.getOrDefault(false)
        if (speech) {
            app?.logger?.i("Safety", "alert: other app plays speech, not lowered (it would pause)")
            return
        }
        val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(false)
            .build()
        val r = runCatching { am.requestAudioFocus(req) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        if (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = req
        app?.logger?.i("Safety", "alert: other apps' music lowered = ${r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED}")
    }

    /** True while the phone has a car (or other) Bluetooth speaker to play to. Unknown (not started): assume yes. */
    fun bluetoothOutputPresent(): Boolean {
        val a = audio ?: return true
        return a.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
    }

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
        runCatching { duckOthers(on) }
    }
}
