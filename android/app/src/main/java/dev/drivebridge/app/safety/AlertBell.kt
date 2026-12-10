package dev.drivebridge.app.safety

import android.media.AudioFormat
import android.media.AudioTrack
import dev.drivebridge.app.dashboard.DashboardPrefs
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * The alert sounds, made here (no recordings). Each alert has its own sound so the driver knows what it is without
 * looking (owner 2026-12-07: "I can't tell a message from a camera"): a glass bell for messages, a soft
 * siren-like wail for a speed camera, two quick firm beeps for over the limit. All soft, over the music without
 * lowering it. Main thread only.
 */
object AlertBell {
    enum class Kind { MESSAGE, CAMERA, OVERSPEED }

    private const val RATE = 44_100
    const val MS = 900

    private val sounds = HashMap<Kind, ShortArray>()
    private val tracks = HashMap<Kind, AudioTrack?>()

    private fun sound(kind: Kind) = sounds.getOrPut(kind) { pcm(kind) }

    private fun track(kind: Kind) = tracks.getOrPut(kind) {
        runCatching {
            val pcm = sound(kind)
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

    fun ring(kind: Kind = Kind.MESSAGE) {
        if (!DashboardPrefs.current.alertBell) return
        if (CarAudioKeepAlive.play(sound(kind), RATE, 0.55f) != null) return // linked: the steady car player
        runCatching {
            track(kind)?.run {
                AlertDucking.pin(this)
                stop()
                reloadStaticData()
                play()
            }
        }
    }

    internal fun pcm(kind: Kind = Kind.MESSAGE): ShortArray = when (kind) {
        Kind.MESSAGE -> bell()
        Kind.CAMERA -> siren()
        Kind.OVERSPEED -> beeps()
    }

    /** Three rising glass notes. */
    private fun bell(): ShortArray {
        val notes = listOf(0.0 to 1318.5, 0.11 to 1760.0, 0.22 to 2217.5) // E6, A6, C#7: start in seconds, Hz
        val n = RATE * MS / 1000
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val sum = notes.sumOf { (at, hz) ->
                val x = t - at
                if (x < 0) 0.0
                else min(1.0, x / 0.003) * (sin(2 * PI * hz * x) * exp(-x * 7) + 0.28 * sin(2 * PI * hz * 2.76 * x) * exp(-x * 16)) // a bell's overtone is not a whole multiple
            }
            (sum * 0.36 * fadeOut(i, n) * Short.MAX_VALUE).toInt().coerceIn(-32_767, 32_767).toShort()
        }
    }

    /** Two gentle wails up and down (700 → 1150 Hz), like a far police siren, soft round tone. 1.3 s. */
    private fun siren(): ShortArray {
        val n = RATE * 1_300 / 1000
        var phase = 0.0
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val sweep = 0.5 - 0.5 * cos(2 * PI * t / 0.65) // 0 → 1 → 0 every 0.65 s
            val hz = 700.0 + 450.0 * sweep
            phase += 2 * PI * hz / RATE
            val tone = sin(phase) + 0.18 * sin(2 * phase) + 0.06 * sin(3 * phase)
            val env = min(1.0, t / 0.04) * fadeOut(i, n, 0.3)
            (tone * env * 0.32 * Short.MAX_VALUE).toInt().coerceIn(-32_767, 32_767).toShort()
        }
    }

    /** Two short firm beeps, lower than the bell (A5), with soft edges: "slow down". 0.5 s. */
    private fun beeps(): ShortArray {
        val n = RATE * 500 / 1000
        val beep = 0.13
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val x = when {
                t < beep -> t
                t in 0.22..(0.22 + beep) -> t - 0.22
                else -> -1.0
            }
            if (x < 0) 0 else {
                val env = min(1.0, x / 0.008) * min(1.0, (beep - x) / 0.02)
                val tone = sin(2 * PI * 880.0 * x) + 0.3 * sin(2 * PI * 1760.0 * x) + 0.1 * sin(2 * PI * 2640.0 * x)
                (tone * env * 0.34 * Short.MAX_VALUE).toInt().coerceIn(-32_767, 32_767).toShort()
            }
        }
    }

    private fun fadeOut(i: Int, n: Int, seconds: Double = 0.03) = min(1.0, (n - 1 - i) / (RATE * seconds))
}
