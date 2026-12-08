package dev.drivebridge.app.aa

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaRecorder
import android.view.Surface
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.service.UsbLinkForegroundService
import dev.drivebridge.app.settings.AudioRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

class AaVideoDecoder(private val logger: DiagnosticLogger) {
    private var codec: MediaCodec? = null
    @Volatile private var drainThread: Thread? = null
    private var configured = false

    @Synchronized
    fun start(surface: Surface, width: Int, height: Int) {
        stop()
        runCatching {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
            val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            decoder.configure(format, surface, null, 0)
            decoder.start()
            codec = decoder
            configured = true
            startDrain(decoder)
            logger.i("AaVideoDecoder", "Started H.264 decoder ${width}x${height}")
        }.onFailure { err ->
            logger.e("AaVideoDecoder", "Failed to start H.264 decoder", err)
            stop()
        }
    }

    /**
     * Shows each picture as soon as it is decoded. Draining only when the next frame arrived left a
     * tap's result off the screen until Android Auto happened to send something else.
     */
    private fun startDrain(decoder: MediaCodec) {
        drainThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
            val info = MediaCodec.BufferInfo()
            while (drainThread === Thread.currentThread()) {
                val index = runCatching { decoder.dequeueOutputBuffer(info, 100_000L) }.getOrElse { return@Thread }
                if (index >= 0) {
                    runCatching { decoder.releaseOutputBuffer(index, true) }.onFailure { return@Thread }
                    logger.recordDecodedVideoFrame()
                    dev.drivebridge.app.diagnostics.AaLatency.pictureShown()
                }
            }
        }, "aa-video-drain").apply { start() }
    }

    private var dropped = 0

    @Synchronized
    fun decodeFrame(data: ByteArray, presentationTimeUs: Long, isCodecConfig: Boolean = false) {
        val decoder = codec ?: return
        if (!configured || data.isEmpty()) return

        runCatching {
            val inputIndex = decoder.dequeueInputBuffer(8_000L)
            if (inputIndex >= 0) {
                val inputBuf = decoder.getInputBuffer(inputIndex)
                if (inputBuf != null) {
                    inputBuf.clear()
                    val count = minOf(data.size, inputBuf.capacity())
                    inputBuf.put(data, 0, count)
                    val flags = if (isCodecConfig) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0
                    decoder.queueInputBuffer(inputIndex, 0, count, presentationTimeUs, flags)
                }
            } else if (++dropped % 50 == 1) {
                logger.w("AaVideoDecoder", "Decoder full: frame skipped ($dropped so far; the picture may smear until the next keyframe)")
            }
        }.onFailure { err ->
            logger.w("AaVideoDecoder", "Decode frame error: ${err.message}")
        }
    }

    @Synchronized
    fun stop() {
        configured = false
        drainThread?.let { t ->
            drainThread = null
            runCatching { t.join(200) } // never release a codec the drain thread is still inside
        }
        val decoder = codec
        codec = null
        if (decoder != null) {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
            logger.i("AaVideoDecoder", "Stopped H.264 decoder")
        }
    }
}

class AaAudioPlayer(
    private val context: Context,
    private val logger: DiagnosticLogger,
) {
    private val tracks = mutableMapOf<Int, AudioTrack>()
    private var currentRoute: AudioRoute = AudioRoute.BLUETOOTH_OR_SPEAKER
    private var spokeAt = -10_000L
    /** uptimeMillis of the last music from Android Auto. */
    var musicAt = 0L
        private set
    private var musicDucked = false
    @Volatile private var lastMusicType: Int? = null

    init {
        // The car's Bluetooth comes and goes (USB replug, calls): pin every track to it again when it is back.
        runCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.registerAudioDeviceCallback(object : android.media.AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                    if (added.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }) {
                        logger.i("AaAudio", "car Bluetooth back: music follows it")
                        synchronized(this@AaAudioPlayer) { applyRoutingToAllTracks() }
                    }
                }
                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                    if (removed.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }) synchronized(this@AaAudioPlayer) { applyRoutingToAllTracks() }
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
    }

    fun setAudioRoute(route: AudioRoute) {
        currentRoute = route
        applyRoutingToAllTracks()
    }

    @Synchronized
    fun writePcm(channelId: Int, pcmData: ByteArray) {
        if (pcmData.isEmpty()) return
        val track = tracks.getOrPut(channelId) { createTrackForChannel(channelId) ?: return }
        // The car's Bluetooth dropped (hand brake, reverse camera): drop Android Auto's sound rather than play it from
        // the phone (owner 2026-12-08); it plays to the car again as soon as Bluetooth is back.
        if (currentRoute == AudioRoute.BLUETOOTH_OR_SPEAKER && dev.drivebridge.app.safety.AlertDucking.holdForCar()) {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) runCatching { track.pause(); track.flush() }
            return
        }
        runCatching {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
            }
            val now = android.os.SystemClock.uptimeMillis()
            if (channelId == AaChannels.GUIDANCE_AUDIO) spokeAt = now
            // The head unit mixes: music goes down while Maps speaks (or one of our alerts does).
            val duck = dev.drivebridge.app.safety.AlertDucking.active || now - spokeAt < 400
            if (channelId == AaChannels.MEDIA_AUDIO) {
                track.setVolume(if (duck) dev.drivebridge.app.safety.AlertDucking.VOLUME else 1f)
                // Where music goes silent (owner: Spotify muted for good after a nav sentence): did Android Auto stop sending, or do we play it quietly?
                if (duck != musicDucked) { musicDucked = duck; logger.i("AaAudio", "music ${if (duck) "lowered" else "back to full"}") }
                if (now - musicAt > 2_000 && musicAt > 0) logger.i("AaAudio", "music arrives again after ${(now - musicAt) / 1000} s, track ${track.playState}, routed to ${track.routedDevice?.type}")
                musicAt = now
            }
            track.write(pcmData, 0, pcmData.size, AudioTrack.WRITE_NON_BLOCKING)
        }.onFailure { err ->
            logger.w("AaAudioPlayer", "PCM write failed on channel $channelId: ${err.message}")
        }
    }

    private fun createTrackForChannel(channelId: Int): AudioTrack? {
        val isMedia = channelId == AaChannels.MEDIA_AUDIO
        val sampleRate = if (isMedia) 48000 else 16000
        val channelMask = if (isMedia) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        // Not NAVIGATION_GUIDANCE (the phone hands it to Android Auto: owner 1.20.3, no guidance voice) and not MEDIA
        // (Android Auto captured our music player back into itself: silent music, owner logs 1.24.5 / 1.24.8).
        val usage = dev.drivebridge.app.safety.AlertDucking.CAR_USAGE

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            channelMask,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(if (isMedia) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SPEECH)
                        .apply { with(dev.drivebridge.app.safety.AlertDucking) { noCapture() } } // what Android Auto sent us must not go back into it
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMask)
                        .build()
                )
                // Music arrives in bursts and a full buffer drops sound: room for 400 ms of it.
                .setBufferSizeInBytes(if (isMedia) maxOf(minBuf * 2, 48_000 * 4 * 2 / 5) else minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also { t ->
                    applyRouting(t)
                    logger.i("AaAudio", "sound channel $channelId started (${if (isMedia) "music" else "voice"})")
                    // Where the music really goes (type 8 = car Bluetooth, 2 = phone speaker, 25 = back into Android Auto).
                    t.addOnRoutingChangedListener({ r ->
                        val type = r.routedDevice?.type
                        val what = if (isMedia) "music" else "voice channel $channelId"
                        if (type == dev.drivebridge.app.safety.AlertDucking.TYPE_CAPTURED) {
                            logger.w("AaAudio", "$what captured by Android Auto (remote-submix, usage $usage): the car will not hear it")
                        } else if (isMedia && type != lastMusicType) { // the same route was reported 25 times in 3 s
                            lastMusicType = type
                            logger.i("AaAudio", "music goes to ${r.routedDevice?.productName} (type $type)")
                        }
                    }, null)
                }
        }.onFailure { err ->
            logger.e("AaAudioPlayer", "Failed to create AudioTrack for ch=$channelId", err)
        }.getOrNull()
    }

    private fun applyRoutingToAllTracks() {
        tracks.values.forEach { applyRouting(it) }
    }

    private fun applyRouting(track: AudioTrack) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val preferred: AudioDeviceInfo? = when (currentRoute) {
            AudioRoute.ALWAYS_SPEAKER -> outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }
            // No car Bluetooth right now: no pin at all, so Android moves the sound back to the car by itself when it
            // returns. Pinning the speaker kept music on the phone after the car came back (owner logs 2026-12-05 20:45).
            AudioRoute.BLUETOOTH_OR_SPEAKER -> outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            }
        }
        runCatching { track.preferredDevice = preferred }
    }

    @Synchronized
    fun stopAll() {
        tracks.values.forEach { track ->
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        tracks.clear()
    }
}

/**
 * Mic credit window: at most [reset]'s max_unacked chunks wait for the phone's ACK; up to
 * [MAX_WAITING] more wait here (oldest dropped). Returns the chunks that may go out now.
 */
class MicWindow {
    private var limit = 2
    private var inFlight = 0
    private val waiting = ArrayDeque<ByteArray>()

    @Synchronized fun reset(maxUnacked: Int) { limit = maxUnacked; inFlight = 0; waiting.clear() }

    @Synchronized fun offer(chunk: ByteArray): ByteArray? {
        if (inFlight < limit) { inFlight++; return chunk }
        if (waiting.size >= MAX_WAITING) waiting.removeFirst()
        waiting.addLast(chunk)
        return null
    }

    @Synchronized fun ack(count: Int): List<ByteArray> {
        inFlight = (inFlight - count.coerceAtLeast(1)).coerceAtLeast(0)
        val out = ArrayList<ByteArray>()
        while (inFlight < limit && waiting.isNotEmpty()) { inFlight++; out += waiting.removeFirst() }
        return out
    }

    private companion object { const val MAX_WAITING = 4 }
}

class AaMicCapture(private val logger: DiagnosticLogger) {
    @Volatile private var recorder: AudioRecord? = null
    private var captureJob: Job? = null

    @SuppressLint("MissingPermission")
    private fun open(source: Int): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(2 * CHUNK_BYTES)
        val audioRecord = runCatching {
            AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2)
        }.onFailure { err ->
            logger.e("AaMicCapture", "Unable to initialize AudioRecord", err)
        }.getOrNull() ?: return null
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            logger.w("AaMicCapture", "AudioRecord not initialized (check RECORD_AUDIO permission)")
            return null
        }
        return audioRecord
    }

    fun start(scope: CoroutineScope, onPcmChunk: (ByteArray) -> Unit) {
        stop()
        val first = open(MediaRecorder.AudioSource.VOICE_RECOGNITION) ?: return
        recorder = first
        first.startRecording()
        captureJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(CHUNK_BYTES) // 128 ms, what working head units send
            logger.i("Microphone", "Android Auto: recording, allowed=${UsbLinkForegroundService.micReady}")
            var audioRecord = first
            var peak = 0
            val startedAt = System.currentTimeMillis()
            var bytes = 0L
            var switched = false
            var reportAt = startedAt + 2_000L
            try {
                while (isActive && recorder === audioRecord) {
                    val read = audioRecord.read(buffer, 0, buffer.size)
                    if (read < 0) break
                    if (read > 0) onPcmChunk(buffer.copyOf(read))
                    bytes += read.coerceAtLeast(0)
                    for (i in 0 until read - 1 step 2) peak = maxOf(peak, kotlin.math.abs((buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)))
                    // Owner log 6-12-2026 21:25: right after the dashboard's voice search Android Auto heard nothing, and the
                    // "microphone" gave pure zeros faster than real time (79 chunks in 2 s): a dead input, not a quiet car.
                    // Once per opening: the plain MIC source instead.
                    val ms = System.currentTimeMillis() - startedAt
                    if (!switched && peak == 0 && ms >= 700 && bytes / 32.0 > ms * 1.5) {
                        switched = true
                        val other = open(MediaRecorder.AudioSource.MIC)
                        logger.w("Microphone", "Android Auto: pure silence, ${bytes / 32} ms of sound in $ms ms: switching to the MIC source = ${other != null}")
                        if (other != null) {
                            runCatching { audioRecord.stop() }
                            runCatching { audioRecord.release() }
                            audioRecord = other
                            recorder = other
                            other.startRecording()
                        }
                    }
                    if (System.currentTimeMillis() >= reportAt) {
                        reportAt = System.currentTimeMillis() + 5_000L
                        val silenced = android.os.Build.VERSION.SDK_INT >= 29 && audioRecord.activeRecordingConfiguration?.isClientSilenced == true
                        // Loudness only, so a log can tell "no sound reached us" from "Android Auto did not listen".
                        logger.i("Microphone", "Android Auto: peak=$peak of 32767, silencedByAndroid=$silenced")
                        peak = 0
                    }
                }
            } finally {
                // Released here, never under a read in progress.
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                logger.i("Microphone", "Android Auto: recording ended")
            }
        }
    }

    fun stop() {
        recorder = null
        captureJob?.cancel()
        captureJob = null
    }

    private companion object {
        const val CHUNK_BYTES = 4096
        const val SAMPLE_RATE = 16000
    }
}

/**
 * Computes night mode from geographic coordinates using NOAA sunrise/sunset approximation,
 * falling back to local wall-clock hours (18:30–06:00) when location is unavailable.
 */
object NightModeCalculator {
    fun isNightNow(latitude: Double?, longitude: Double?): Boolean {
        val cal = Calendar.getInstance()
        val localHour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
        if (latitude == null || longitude == null) {
            return localHour < 6.0 || localHour >= 18.5
        }
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val tzOffsetHours = TimeZone.getDefault().getOffset(cal.timeInMillis) / 3_600_000.0
        val declRad = Math.toRadians(23.44 * sin(Math.toRadians((360.0 / 365.0) * (dayOfYear - 81))))
        val latRad = Math.toRadians(latitude.coerceIn(-65.0, 65.0))
        val cosH = (cos(Math.toRadians(90.833)) / (cos(latRad) * cos(declRad))) -
            (tan(latRad) * tan(declRad))
        if (cosH >= 1.0) return true
        if (cosH <= -1.0) return false
        val halfDayHours = Math.toDegrees(acos(cosH)) / 15.0
        val solarNoon = 12.0 - (longitude / 15.0) + tzOffsetHours
        val sunrise = solarNoon - halfDayHours
        val sunset = solarNoon + halfDayHours
        return localHour < sunrise || localHour >= sunset
    }
}
