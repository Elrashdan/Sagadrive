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

    /** Called (on the Android Auto reader thread) when a keyframe should be asked of the phone. */
    var onNeedKeyframe: (() -> Unit)? = null

    private val gate = KeyframeGate()
    private val stats = VideoStats()
    private var statsAt = 0L
    private var behindReported = false

    @Synchronized
    fun start(surface: Surface, width: Int, height: Int) {
        stop()
        val maxInput = maxOf(width * height * 3 / 2, MIN_INPUT_BYTES)
        // Low-latency keys of the phone makers' decoders (MediaTek, Qualcomm, others): unknown keys are
        // ignored, but if a decoder refuses to start with them it starts again without.
        val decoder = startCodec(surface, width, height, maxInput, vendorKeys = true)
            ?: startCodec(surface, width, height, maxInput, vendorKeys = false)
            ?: return
        codec = decoder
        configured = true
        gate.reset()
        stats.clear()
        statsAt = now()
        behindReported = false
        startDrain(decoder)
    }

    private fun startCodec(surface: Surface, width: Int, height: Int, maxInput: Int, vendorKeys: Boolean): MediaCodec? {
        var decoder: MediaCodec? = null
        return runCatching {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                // Without it a big keyframe could be larger than an input slot and was cut short (broken picture).
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxInput)
                if (vendorKeys) VENDOR_LOW_LATENCY_KEYS.forEach { setInteger(it, 1) }
            }
            val d = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            decoder = d
            d.configure(format, surface, null, 0)
            d.start()
            logger.i(
                "AaVideoDecoder",
                "Started H.264 decoder ${d.name} ${width}x${height}, input up to ${maxInput / 1024} KB" +
                    if (vendorKeys) ", maker low-latency keys on" else ", without maker low-latency keys",
            )
            d
        }.onFailure { err ->
            logger.w("AaVideoDecoder", "H.264 decoder did not start${if (vendorKeys) " with maker low-latency keys" else ""}: ${err.message}")
            runCatching { decoder?.release() }
        }.getOrNull()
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
                    stats.decoded.incrementAndGet()
                }
            }
        }, "aa-video-drain").apply { start() }
    }

    /**
     * A new decoder needs a keyframe before its pictures are right: frames that arrive first are held.
     * [alreadyRequested] = the caller is asking the phone for one itself.
     */
    @Synchronized
    fun expectKeyframe(alreadyRequested: Boolean) {
        if (!configured) return
        if (gate.onLost(now(), alreadyRequested)) askKeyframe()
    }

    @Synchronized
    fun decodeFrame(data: ByteArray, presentationTimeUs: Long, isCodecConfig: Boolean = false) {
        val decoder = codec ?: return
        if (!configured || data.isEmpty()) return
        val now = now()
        if (!isCodecConfig) {
            stats.received++
            when (val d = gate.onFrame(H264Nal.hasIdr(data), now)) {
                is KeyframeGate.Decision.Hold -> {
                    stats.held++
                    if (d.requestKeyframe) askKeyframe()
                    reportStats(now)
                    return
                }
                is KeyframeGate.Decision.Feed -> d.repairedAfterMs?.let { ms ->
                    stats.maxWaitMs = maxOf(stats.maxWaitMs, ms)
                    logger.i(
                        "AaVideo",
                        if (d.gaveUp) "no keyframe in $ms ms: showing the damaged stream again"
                        else "picture repaired by a keyframe after $ms ms (the last good picture stayed up meanwhile)",
                    )
                }
            }
        }

        runCatching {
            // Waiting here holds the phone back (it sends the next frame after our ACK): slower, but nothing is lost.
            val inputIndex = decoder.dequeueInputBuffer(INPUT_WAIT_US)
            if (inputIndex < 0) {
                if (!isCodecConfig) {
                    stats.busyDrops++
                    lost(now, "the decoder had no free slot for ${INPUT_WAIT_US / 1000} ms")
                }
                return@runCatching
            }
            val inputBuf = decoder.getInputBuffer(inputIndex)
            if (inputBuf == null || data.size > inputBuf.capacity()) {
                // Never cut a frame short: give the slot back empty and wait for a keyframe instead.
                decoder.queueInputBuffer(inputIndex, 0, 0, presentationTimeUs, 0)
                stats.tooBigDrops++
                lost(now, "a frame of ${data.size / 1024} KB did not fit the ${(inputBuf?.capacity() ?: 0) / 1024} KB slot")
                return@runCatching
            }
            inputBuf.clear()
            inputBuf.put(data)
            val flags = if (isCodecConfig) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0
            decoder.queueInputBuffer(inputIndex, 0, data.size, presentationTimeUs, flags)
            if (!isCodecConfig) stats.fed++
        }.onFailure { err ->
            logger.w("AaVideoDecoder", "Decode frame error: ${err.message}")
        }
        reportStats(now)
    }

    private fun lost(now: Long, why: String) {
        val first = !gate.waiting
        if (gate.onLost(now)) askKeyframe()
        if (first) logger.w("AaVideo", "lost a frame ($why): holding the last good picture until a keyframe")
    }

    private fun askKeyframe() {
        stats.keyframeAsks++
        runCatching { onNeedKeyframe?.invoke() }
    }

    private fun reportStats(now: Long) {
        val window = now - statsAt
        if (window < STATS_EVERY_MS) return
        if (stats.received > 0) {
            logger.i("AaVideo", stats.line((window / 1000).toInt()))
            if (stats.decoderBehind && !behindReported) {
                behindReported = true
                logger.w(
                    "AaVideo",
                    "the phone's decoder is not keeping up with Android Auto (${stats.busyDrops} of ${stats.received} frames found it busy): " +
                        "the lighter Android Auto size in car Settings may help",
                )
            }
        }
        stats.clear()
        statsAt = now
    }

    private fun now() = android.os.SystemClock.uptimeMillis()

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

    companion object {
        /** How long a frame waits for a free decoder slot (was 8 ms, then the frame was silently lost). */
        const val INPUT_WAIT_US = 40_000L
        const val MIN_INPUT_BYTES = 512 * 1024
        const val STATS_EVERY_MS = 5_000L
        val VENDOR_LOW_LATENCY_KEYS = listOf(
            "vendor.low-latency.enable", // MediaTek
            "vendor.qti-ext-dec-low-latency.enable", // Qualcomm
            "vendor.rtc-ext-dec-low-latency.enable", // other makers' decoders
        )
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

    private val losses = mutableMapOf<Int, AudioLoss>()
    private val lossReportedAt = mutableMapOf<Int, Long>()

    /**
     * Sound that never played: a full track refuses part of a write (it was dropped without a word before), and an
     * empty one underruns (a gap). Logged at most every 10 s per channel, only when something was lost.
     */
    private fun noteLoss(channelId: Int, track: AudioTrack, asked: Int, written: Int, now: Long) {
        val isMedia = channelId == AaChannels.MEDIA_AUDIO
        val loss = losses.getOrPut(channelId) { AudioLoss(AudioLoss.bytesPerMs(if (isMedia) 48_000 else 16_000, if (isMedia) 2 else 1)) }
        loss.onWrite(asked, written)
        if (written < 0) logger.w("AaAudio", "channel $channelId write refused (error $written)")
        runCatching { loss.onUnderrunCount(track.underrunCount) }
        val last = lossReportedAt.getOrPut(channelId) { now }
        if (now - last < 10_000) return
        lossReportedAt[channelId] = now
        if (loss.hasNews) {
            val what = if (isMedia) "music" else "voice channel $channelId"
            logger.w("AaAudio", "$what ${(now - last) / 1000}s: ${loss.droppedMs} ms dropped (track full), ${loss.newUnderruns} gaps (track ran empty)")
        }
        loss.clear()
    }

    fun setAudioRoute(route: AudioRoute) {
        currentRoute = route
        applyRoutingToAllTracks()
    }

    @Synchronized
    fun writePcm(channelId: Int, pcmData: ByteArray) {
        if (pcmData.isEmpty()) return
        val track = tracks.getOrPut(channelId) { createTrackForChannel(channelId) ?: return }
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
            val written = track.write(pcmData, 0, pcmData.size, AudioTrack.WRITE_NON_BLOCKING)
            noteLoss(channelId, track, pcmData.size, written, now)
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
                        } else if (isMedia) {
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
            AudioRoute.BLUETOOTH_OR_SPEAKER -> outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            } ?: outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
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
        losses.clear()
        lossReportedAt.clear()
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
    fun start(scope: CoroutineScope, onPcmChunk: (ByteArray) -> Unit) {
        stop()
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(2 * CHUNK_BYTES)

        val audioRecord = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        }.onFailure { err ->
            logger.e("AaMicCapture", "Unable to initialize AudioRecord", err)
        }.getOrNull() ?: return

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            logger.w("AaMicCapture", "AudioRecord not initialized (check RECORD_AUDIO permission)")
            return
        }

        recorder = audioRecord
        audioRecord.startRecording()
        captureJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(CHUNK_BYTES) // 128 ms, what working head units send
            logger.i("Microphone", "Android Auto: recording, allowed=${UsbLinkForegroundService.micReady}")
            var peak = 0
            var reportAt = System.currentTimeMillis() + 2_000L
            try {
                while (isActive && recorder === audioRecord) {
                    val read = audioRecord.read(buffer, 0, buffer.size)
                    if (read < 0) break
                    if (read > 0) onPcmChunk(buffer.copyOf(read))
                    for (i in 0 until read - 1 step 2) peak = maxOf(peak, kotlin.math.abs((buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)))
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

    private companion object { const val CHUNK_BYTES = 4096 }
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
