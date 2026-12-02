package dev.drivebridge.app.safety

import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Soft beeps over the music, only near the camera: louder and closer together as it approaches. Main thread only. */
class RadarBeeper(private val speaking: () -> Boolean) {
    private val handler = Handler(Looper.getMainLooper())
    private val track by lazy { runCatching { buildTrack() }.getOrNull() }
    private var closeness: Float? = null

    private val beep = object : Runnable {
        override fun run() {
            val c = closeness ?: return
            track?.let { t ->
                runCatching {
                    t.stop()
                    t.reloadStaticData()
                    t.setVolume(volume(c) * if (speaking()) 0.4f else 1f)
                    t.play()
                }
            }
            handler.postDelayed(this, intervalMs(c))
        }
    }

    fun update(distanceM: Int, fromM: Int) {
        if (distanceM > fromM) return stop()
        val first = closeness == null
        closeness = closeness(distanceM, fromM)
        if (first) handler.post(beep)
    }

    fun stop() {
        closeness = null
        handler.removeCallbacks(beep)
    }

    /** A small bell: one clean note that rings off. */
    private fun buildTrack(): AudioTrack {
        val pcm = ShortArray(RATE * BEEP_MS / 1000)
        for (i in pcm.indices) {
            val t = i.toDouble() / RATE
            val attack = min(1.0, t / 0.004) // no click
            val tail = min(1.0, (pcm.size - i) / (RATE * 0.02))
            pcm[i] = ((sin(2 * PI * 1175 * t) + 0.25 * sin(2 * PI * 2350 * t)) * 0.7 * attack * tail * exp(-t * 14) * Short.MAX_VALUE).toInt().toShort()
        }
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
        private const val BEEP_MS = 220

        /** Where the beeps begin: about 8 s before the camera, at least 150 m, never before the first warning. */
        fun beepFromM(speedKmh: Int, leadM: Int) = min(leadM, maxOf(150, (speedKmh / 3.6 * 8).toInt()))

        /** 0 where the beeps begin, 1 at the camera. */
        fun closeness(distanceM: Int, fromM: Int) = (1f - distanceM.toFloat() / fromM).coerceIn(0f, 1f)
        fun volume(closeness: Float) = 0.12f + 0.48f * closeness
        fun intervalMs(closeness: Float) = (1_400 - 900 * closeness).toLong()
    }
}
