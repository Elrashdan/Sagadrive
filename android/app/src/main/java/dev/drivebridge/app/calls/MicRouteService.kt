package dev.drivebridge.app.calls

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.FileOutputStream
import java.lang.reflect.InvocationTargetException
import kotlin.system.exitProcess

/**
 * Started by Shizuku in a shell-user process, where Android's hidden audio calls are allowed. Asks the audio service to
 * take calls' microphone from the phone while their sound still goes to the car over Bluetooth (owner 2026-12-02).
 * shortcut: whether the phone's audio chip accepts car speakers + phone mic in a call is up to the maker; tested only in the car.
 */
class MicRouteService : IMicRoute.Stub() {
    override fun destroy() = exitProcess(0)

    override fun usePhoneMic(address: String?): String = audio { a ->
        val mic = Class.forName("android.media.AudioDeviceAttributes")
            .getConstructor(Int::class.java, Int::class.java, String::class.java)
            .newInstance(ROLE_INPUT, TYPE_BUILTIN_MIC, address.orEmpty())
        val set = a.javaClass.getMethod("setPreferredDevicesForCapturePreset", Int::class.java, List::class.java)
        PRESETS.joinToString(" ") { p -> "$p=" + runCatching { set.invoke(a, p, listOf(mic)) }.fold({ "$it" }, ::why) }
    }

    override fun clear(): String = audio { a ->
        val clear = a.javaClass.getMethod("clearPreferredDevicesForCapturePreset", Int::class.java)
        PRESETS.joinToString(" ") { p -> "$p=" + runCatching { clear.invoke(a, p) }.fold({ "$it" }, ::why) }
    }

    @Volatile private var recording: AudioRecord? = null

    override fun startDownlink(out: ParcelFileDescriptor): String = try {
        stopDownlink()
        val (rec, how) = record()
        rec.startRecording()
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { rec.release(); error("did not start ($how)") }
        recording = rec
        Thread({
            val buf = ShortArray(RATE / 50)
            val bytes = ByteArray(buf.size * 2)
            runCatching {
                FileOutputStream(out.fileDescriptor).use { os ->
                    while (recording === rec) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n <= 0) break
                        for (i in 0 until n) { bytes[2 * i] = buf[i].toInt().toByte(); bytes[2 * i + 1] = (buf[i].toInt() shr 8).toByte() }
                        os.write(bytes, 0, n * 2)
                    }
                }
            }
            runCatching { rec.stop() }
            rec.release()
            runCatching { out.close() }
        }, "call-downlink").start()
        "ok $how"
    } catch (e: Throwable) {
        runCatching { out.close() }
        "error " + why(e)
    }

    override fun stopDownlink() { recording = null }

    /** Plain constructor first; Android 12+ may want the shell's own identity on it (scrcpy does the same). */
    private fun record(): Pair<AudioRecord, String> {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5)
        val plain = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_DOWNLINK, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }
        plain.getOrNull()?.let { if (it.state == AudioRecord.STATE_INITIALIZED) return it to "plain" else it.release() }
        if (Build.VERSION.SDK_INT < 31) error("plain: ${plain.exceptionOrNull()?.let(::why) ?: "not initialized"}")
        val rec = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_DOWNLINK)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(size)
            .setContext(shellContext())
            .build()
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); error("shell identity: not initialized") }
        return rec to "shell identity"
    }

    private fun shellContext(): Context {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getMethod("currentActivityThread").invoke(null) ?: at.getMethod("systemMain").invoke(null)
        val sys = at.getMethod("getSystemContext").invoke(thread) as Context
        return object : ContextWrapper(sys) {
            override fun getPackageName() = "com.android.shell"
            override fun getOpPackageName() = "com.android.shell"
            override fun getAttributionSource(): AttributionSource =
                AttributionSource.Builder(android.os.Process.myUid()).setPackageName("com.android.shell").build()
        }
    }

    private fun audio(block: (Any) -> String): String = try {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "audio") as IBinder
        "ok " + block(Class.forName("android.media.IAudioService\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!)
    } catch (e: Throwable) {
        "error " + why(e)
    }

    private fun why(e: Throwable): String = ((e as? InvocationTargetException)?.targetException ?: e).let { "${it.javaClass.simpleName}: ${it.message}" }

    private companion object {
        const val ROLE_INPUT = 1 // AudioDeviceAttributes.ROLE_INPUT
        const val TYPE_BUILTIN_MIC = 15 // AudioDeviceInfo.TYPE_BUILTIN_MIC
        val PRESETS = listOf(7, 4)
        const val RATE = 16_000 // MediaRecorder.AudioSource VOICE_COMMUNICATION (calls, WhatsApp), VOICE_CALL
    }
}
