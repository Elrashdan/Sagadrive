package dev.drivebridge.app.safety

import android.media.AudioFormat
import android.media.AudioTrack
import dev.drivebridge.app.dashboard.DashboardPrefs
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** A soft three-note glass bell for messages and warnings, made here. Plays over the music without lowering it. Main thread only. */
object AlertBell {
    private const val RATE = 44_100
    const val MS = 900

    private val sound by lazy { pcm() }
    private val track by lazy {
        runCatching {
            val pcm = sound
            AudioTrack.Builder()
                .setAudioAttributes(AlertDucking.attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
                .apply {
                    write(pcm, 0, pcm.size)
                    setVolume(0.55f)
                }
        }.getOrNull()
    }

    fun ring() {
        if (!DashboardPrefs.current.alertBell) return
        if (CarAudioKeepAlive.play(sound, RATE, 0.55f) != null) return // linked: the steady car player
        runCatching {
            track?.run {
                AlertDucking.pin(this)
                stop()
                reloadStaticData()
                play()
            }
        }
    }

    internal fun pcm(): ShortArray {
        val notes = listOf(0.0 to 1318.5, 0.11 to 1760.0, 0.22 to 2217.5) // E6, A6, C#7: start in seconds, Hz
        val n = RATE * MS / 1000
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val sum = notes.sumOf { (at, hz) ->
                val x = t - at
                if (x < 0) 0.0
                else min(1.0, x / 0.003) * (sin(2 * PI * hz * x) * exp(-x * 7) + 0.28 * sin(2 * PI * hz * 2.76 * x) * exp(-x * 16)) // a bell's overtone is not a whole multiple
            }
            (sum * 0.36 * min(1.0, (n - 1 - i) / (RATE * 0.03)) * Short.MAX_VALUE).toInt().coerceIn(-32_767, 32_767).toShort()
        }
    }
}
