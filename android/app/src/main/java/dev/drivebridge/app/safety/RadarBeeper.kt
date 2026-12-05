package dev.drivebridge.app.safety

import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Radarbot-like approach chime over the music: a soft two-note "taa-tin" that comes a little louder and closer together
 * as the camera nears, silent after it. Waits while a sentence is said (the camera sentence comes first). Main thread only.
 */
class RadarBeeper(private val speaking: () -> Boolean) {
    private val handler = Handler(Looper.getMainLooper())
    private val track by lazy { runCatching { buildTrack() }.getOrNull() }
    private var closeness: Float? = null

    private val beep = object : Runnable {
        override fun run() {
            val c = closeness ?: return
            if (CarAudioKeepAlive.running) { if (!speaking()) CarAudioKeepAlive.play(pcm, RATE, volume(c)) }
            else track?.let { t ->
                runCatching {
                    t.stop()
                    t.reloadStaticData()
                    if (!speaking()) {
                        t.setVolume(volume(c))
                        AlertDucking.pin(t)
                        t.play()
                    }
                }
            }
            handler.postDelayed(this, intervalMs(c))
        }
    }

    /** From the first warning ([leadM]) to the camera: faint and slow far away (even standing still), louder and faster near. */
    fun update(distanceM: Int, leadM: Int, speedKmh: Int) {
        if (distanceM > leadM) return stop()
        val first = closeness == null
        closeness = closeness(distanceM, leadM, speedKmh)
        if (first) handler.post(beep)
    }

    fun stop() {
        closeness = null
        handler.removeCallbacks(beep)
    }

    /** "Taa-tin": a longer low note then a short higher one, pure tones with a soft rise and a ringing fall (no click, no buzz). */
    private val pcm by lazy {
        val pcm = ShortArray(RATE * BEEP_MS / 1000)
        fun note(t: Double, hz: Double, decay: Double) = if (t < 0) 0.0 else min(1.0, t / 0.015) * exp(-t * decay) * (sin(2 * PI * hz * t) + 0.12 * sin(4 * PI * hz * t))
        for (i in pcm.indices) {
            val t = i.toDouble() / RATE
            val tail = min(1.0, (pcm.size - i) / (RATE * 0.03))
            pcm[i] = ((note(t, 784.0, 7.0) * 0.6 + note(t - 0.2, 1175.0, 9.0) * 0.5) * tail * 0.8 * Short.MAX_VALUE).toInt().toShort()
        }
        pcm
    }

    private fun buildTrack(): AudioTrack {
        return AudioTrack.Builder()
            .setAudioAttributes(AlertDucking.attributes)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
            .apply { write(pcm, 0, pcm.size) }
    }

    companion object {
        private const val RATE = 44_100
        const val BEEP_MS = 480

        /**
         * 0 at the first warning, 1 at the camera, by distance or by the seconds left at this speed, whichever is nearer:
         * fast, the rise comes earlier (owner 2026-12-02: Radarbot-like, "with the car's speed or the distance").
         */
        fun closeness(distanceM: Int, leadM: Int, speedKmh: Int): Float {
            val byDistance = 1f - distanceM.toFloat() / leadM
            val bySeconds = if (speedKmh < 5) 0f else 1f - distanceM / (speedKmh / 3.6f) / 30f
            return maxOf(byDistance, bySeconds).coerceIn(0f, 1f)
        }
        /** Faint far away, clearly louder near: the rise is the warning. */
        fun volume(closeness: Float) = 0.25f + 0.75f * closeness * sqrt(closeness) // 0.06 far away was lost under music (owner 2026-12-03)
        fun intervalMs(closeness: Float) = (2_200 - 1_700 * closeness).toLong()
    }
}
