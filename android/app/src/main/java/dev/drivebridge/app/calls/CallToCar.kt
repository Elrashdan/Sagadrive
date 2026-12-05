package dev.drivebridge.app.calls

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import dev.drivebridge.app.safety.CarAudioKeepAlive
import rikka.shizuku.Shizuku
import java.io.FileInputStream
import kotlin.math.abs

/**
 * Test (owner 2026-12-03): the call stays on the phone (car calls off), the caller's voice is recorded through Shizuku
 * (shell may record VOICE_DOWNLINK) and played in the car on the music link with our other sounds; the driver talks into
 * the phone's own mic. shortcut: no echo cancelling for the car speakers, and Android may silence the music link in a
 * call; the log says which, then decide whether to keep it.
 */
object CallToCar {
    private const val RATE = 16_000
    private var conn: ServiceConnection? = null
    private var args: Shizuku.UserServiceArgs? = null
    private var service: IMicRoute? = null
    @Volatile private var reading: ParcelFileDescriptor? = null

    fun start(ctx: Context, log: (String) -> Unit) {
        if (conn != null) return
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return log("call voice: Shizuku is not running")
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return log("call voice: Shizuku has not allowed the app")
        val a = Shizuku.UserServiceArgs(ComponentName(ctx.packageName, MicRouteService::class.java.name))
            .daemon(false).processNameSuffix("mic").version(PhoneMic.SERVICE_VERSION)
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (conn !== this) return
                val s = IMicRoute.Stub.asInterface(binder)
                service = s
                val (read, write) = ParcelFileDescriptor.createPipe()
                val answer = runCatching { s.startDownlink(write) }.getOrElse { "error ${it.message}" }
                runCatching { write.close() }
                log("call voice: $answer")
                if (!answer.startsWith("ok")) return runCatching { read.close() }.let { }
                reading = read
                Thread({ relay(read, log) }, "call-to-car").start()
            }

            override fun onServiceDisconnected(name: ComponentName?) { service = null }
        }
        conn = c
        args = a
        runCatching { Shizuku.bindUserService(a, c) }.onFailure { log("call voice: bind failed ${it.message}"); conn = null }
    }

    fun stop() {
        runCatching { service?.stopDownlink() }
        reading = null
        val c = conn ?: return
        conn = null
        service = null
        args?.let { a -> runCatching { Shizuku.unbindUserService(a, c, true) } }
    }

    /** Pipe → car player. Logs the loudest sample after 3 s and at the end: 0 means Samsung handed us silence. */
    private fun relay(pfd: ParcelFileDescriptor, log: (String) -> Unit) {
        val bytes = ByteArray(RATE / 50 * 2)
        var loudest = 0
        var samples = 0L
        var told = false
        runCatching {
            FileInputStream(pfd.fileDescriptor).use { input ->
                while (reading === pfd) {
                    val n = input.read(bytes)
                    if (n <= 0) break
                    val pcm = ShortArray(n / 2) { i -> ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }
                    pcm.forEach { loudest = maxOf(loudest, abs(it.toInt())) }
                    samples += pcm.size
                    CarAudioKeepAlive.stream(pcm, RATE)
                    if (!told && samples > RATE * 3) { told = true; log("call voice: 3 s in, loudest $loudest of 32767") }
                }
            }
        }
        runCatching { pfd.close() }
        log("call voice ended: ${samples / RATE} s, loudest $loudest")
    }
}
