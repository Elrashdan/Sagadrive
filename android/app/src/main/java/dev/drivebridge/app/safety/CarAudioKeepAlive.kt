package dev.drivebridge.app.safety

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper

/**
 * The one player for all of our sounds while the car is linked: silence between them (keeps Bluetooth awake, so the
 * start of a sound is not eaten), our sentences, chimes and bell mixed in. Pinned to the car's Bluetooth.
 * One steady player on purpose: opening and closing a pinned player per sound made the phone re-route its outputs
 * seven times and Android Auto stopped Spotify for good (owner log 1.21.9, 22:53:13–17).
 * Paused while the phone rings or talks: held on the car's music link, it fought the call's route (owner log 1.22.0,
 * 07:46–07:48: re-routed ~150 times, the caller not heard in the car). Our sounds are skipped during a call.
 */
object CarAudioKeepAlive {
    const val RATE = 24_000
    private const val CHUNK = RATE / 50 // 20 ms

    private class Sound(val pcm: ShortArray, val volume: Float, val done: (() -> Unit)?) {
        var at = 0
        val queuedAt = android.os.SystemClock.uptimeMillis()
    }

    /** A sentence waiting for the car's Bluetooth is still worth saying for this long; older ones are dropped. */
    private const val HOLD_KEEP_MS = 10_000L
    @Volatile private var held = false

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val sounds = ArrayList<Sound>()
    @Volatile private var track: AudioTrack? = null
    @Volatile private var inCall = false
    private var audio: AudioManager? = null
    private var appCtx: Context? = null
    private var relaying = false
    /** The caller's voice in the "call through the app" test: 0.5 s of room, oldest dropped (keeps the delay short). */
    private val ring = ShortArray(RATE / 2)
    private var ringHead = 0
    private var ringSize = 0
    private var lastRoute: String? = null

    val running get() = track != null

    @Synchronized fun start(ctx: Context, log: (String) -> Unit) {
        if (track != null) return
        audio = ctx.getSystemService(AudioManager::class.java)
        appCtx = ctx.applicationContext
        val t = runCatching {
            val min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack.Builder()
                .setAudioAttributes(AlertDucking.attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(min, CHUNK * 2 * 4))
                .build().apply { AlertDucking.pin(this); play() }
        }.onFailure { log("car player failed: ${it.message}") }.getOrNull() ?: return
        // Where the sound goes (and when Bluetooth comes or goes): the line to check when the car stays silent.
        t.addOnRoutingChangedListener({ r ->
            val to = "${r.routedDevice?.productName ?: "?"} (type ${r.routedDevice?.type ?: "?"})"
            if (to != lastRoute) {
                lastRoute = to
                log(if (r.routedDevice?.type == AlertDucking.TYPE_CAPTURED) "phone sound goes to $to: captured by Android Auto, the car will not hear it"
                    else "phone sound goes to $to")
            }
        }, main)
        track = t
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
            val out = ShortArray(CHUNK)
            var n = 0
            while (track === t) {
                if (n++ % 25 == 0) followCall(t, log) // every 0.5 s
                if (inCall) { n = 0; Thread.sleep(500); continue }
                followCar(t, log)
                if (held) { Thread.sleep(100); continue }
                mix(out)
                if (t.write(out, 0, out.size) < 0) break // released
            }
        }, "car-audio").start()
    }

    private fun followCall(t: AudioTrack, log: (String) -> Unit) {
        val mode = audio?.mode
        val viaApp = dev.drivebridge.app.dashboard.DashboardPrefs.current.callViaApp
        // Test: car calls off, the app plays the caller's voice, so the player keeps going through the call.
        val relay = viaApp && mode == AudioManager.MODE_IN_CALL
        if (relay != relaying) {
            relaying = relay
            main.post {
                if (relay) appCtx?.let { dev.drivebridge.app.calls.CallToCar.start(it, log) } else dev.drivebridge.app.calls.CallToCar.stop()
                log(if (relay) "call: playing the caller in the car (test)" else "call: relay off")
            }
        }
        val call = !viaApp && (mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION)
        if (call == inCall) return
        inCall = call
        runCatching { if (call) { t.pause(); t.flush() } else t.play() }
        if (call) finishAll()
        main.post { log(if (call) "call: car player paused" else "call over: car player back") }
    }

    /** Car Bluetooth gone mid-link: pause (nothing from the phone speaker); back: pin to it again and say what is still fresh. */
    private fun followCar(t: AudioTrack, log: (String) -> Unit) {
        val hold = AlertDucking.holdForCar()
        if (hold == held) return
        held = hold
        if (hold) runCatching { t.pause(); t.flush() }
        else {
            val now = android.os.SystemClock.uptimeMillis()
            val stale = synchronized(sounds) { sounds.filter { it.at == 0 && now - it.queuedAt > HOLD_KEEP_MS }.also { sounds.removeAll(it.toSet()) } }
            stale.forEach { s -> s.done?.let { main.post(it) } }
            AlertDucking.pin(t)
            runCatching { t.play() }
        }
        main.post { log(if (hold) "car Bluetooth gone: our sounds wait for it" else "car Bluetooth back: our sounds play again") }
    }

    private fun finishAll() {
        val left = synchronized(sounds) { sounds.toList().also { sounds.clear() } }
        left.forEach { s -> s.done?.let { main.post(it) } }
    }

    @Synchronized fun stop() {
        val t = track ?: return
        track = null
        inCall = false
        held = false
        AlertDucking.linkEnded()
        lastRoute = null
        if (relaying) { relaying = false; main.post { dev.drivebridge.app.calls.CallToCar.stop() } }
        runCatching { t.pause(); t.flush() }
        t.release()
        finishAll()
    }

    /** Mixes [pcm] (mono 16-bit at [rate]) in now; [done] on the main thread when it has played (or was skipped for a call). Null when the car player is not running. */
    fun play(pcm: ShortArray, rate: Int, volume: Float = 1f, done: (() -> Unit)? = null): Any? {
        if (track == null) return null
        if (inCall) { done?.let { main.post(it) }; return Unit }
        // Car Bluetooth gone: chimes and the bell (no done) are dropped, a sentence waits (up to HOLD_KEEP_MS).
        if (held && done == null) return Unit
        val s = Sound(resample(pcm, rate, RATE), volume, done)
        synchronized(sounds) { sounds += s }
        return s
    }

    /** Live sound (the caller's voice), played in arrival order. */
    fun stream(pcm: ShortArray, rate: Int) {
        if (track == null) return
        val s = resample(pcm, rate, RATE)
        synchronized(sounds) {
            for (v in s) {
                if (ringSize == ring.size) { ringHead = (ringHead + 1) % ring.size; ringSize-- }
                ring[(ringHead + ringSize) % ring.size] = v
                ringSize++
            }
        }
    }

    /** Stops a sound from [play] without calling its done. */
    fun cancel(handle: Any?) { synchronized(sounds) { sounds.remove(handle) } }

    private fun mix(out: ShortArray) {
        val finished = ArrayList<Sound>()
        synchronized(sounds) {
            for (i in out.indices) {
                var sum = 0f
                if (ringSize > 0) { sum += ring[ringHead]; ringHead = (ringHead + 1) % ring.size; ringSize-- }
                for (s in sounds) if (s.at < s.pcm.size) sum += s.pcm[s.at++] * s.volume
                out[i] = sum.toInt().coerceIn(-32_767, 32_767).toShort()
            }
            sounds.removeAll { s -> (s.at >= s.pcm.size).also { if (it) finished += s } }
        }
        finished.forEach { s -> s.done?.let { main.post(it) } }
    }

    /** Linear resampling: our chimes are made at 44.1 kHz, the speech engine writes 16–24 kHz. */
    internal fun resample(pcm: ShortArray, from: Int, to: Int): ShortArray {
        if (from == to || pcm.isEmpty()) return pcm
        val n = (pcm.size.toLong() * to / from).toInt()
        return ShortArray(n) { i ->
            val x = i.toDouble() * from / to
            val a = x.toInt().coerceAtMost(pcm.size - 1)
            val b = (a + 1).coerceAtMost(pcm.size - 1)
            (pcm[a] + (pcm[b] - pcm[a]) * (x - a)).toInt().toShort()
        }
    }
}
