package dev.drivebridge.app.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.view.Surface
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class EncodedVideoPacket(
    val data: ByteArray,
    val presentationTimeUs: Long,
    val isConfig: Boolean,
    val isKeyFrame: Boolean,
)

/**
 * Hardware-accelerated MediaCodec H.264 Baseline encoder producing frames for the car display.
 * Automatically retries configure() without profile/bitrate hints if a device codec rejects them.
 */
class CarVideoEncoder(private val logger: DiagnosticLogger) {
    private var codec: MediaCodec? = null
    private var drainJob: Job? = null

    @Volatile
    var inputSurface: Surface? = null
        private set

    fun start(
        scope: CoroutineScope,
        width: Int,
        height: Int,
        fps: Int,
        bitrateBps: Int = 3_500_000,
        onEncodedFrame: (EncodedVideoPacket) -> Unit,
    ): Surface? {
        stop()

        val alignedW = (width / 16).coerceAtLeast(30) * 16
        val alignedH = (height / 16).coerceAtLeast(20) * 16
        val safeFps = fps.coerceIn(15, 60)

        val encoder = try {
            configureEncoder(alignedW, alignedH, safeFps, bitrateBps, includeProfileHints = true)
        } catch (primaryErr: Throwable) {
            logger.w(
                "CarVideoEncoder",
                "Primary H.264 Baseline configure failed (${primaryErr.message}); retrying without profile hints"
            )
            try {
                configureEncoder(alignedW, alignedH, safeFps, bitrateBps, includeProfileHints = false)
            } catch (fallbackErr: Throwable) {
                logger.e("CarVideoEncoder", "H.264 encoder configure failed completely", fallbackErr)
                return null
            }
        }

        return runCatching {
            val surface = encoder.createInputSurface()
            encoder.start()
            codec = encoder
            inputSurface = surface
            logger.i("CarVideoEncoder", "Started H.264 encoder ${alignedW}x${alignedH}@${safeFps}fps")

            drainJob = scope.launch(Dispatchers.IO) {
                // The codec may be stopped at any point in here (car unplugged): that ends the loop, not the app.
                try {
                val info = MediaCodec.BufferInfo()
                while (isActive) {
                    val outIndex = try {
                        encoder.dequeueOutputBuffer(info, 15_000L)
                    } catch (err: Throwable) {
                        if (isActive) logger.w("CarVideoEncoder", "Encoder dequeue ended: ${err.message}")
                        break
                    }
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val format = encoder.outputFormat
                        val csd0 = format.getByteBuffer("csd-0")
                        val csd1 = format.getByteBuffer("csd-1")
                        if (csd0 != null) {
                            val sps = ByteArray(csd0.remaining()).also { csd0.duplicate().get(it) }
                            val pps = csd1?.let { buf -> ByteArray(buf.remaining()).also { buf.duplicate().get(it) } }
                            val combined = if (pps != null) sps + pps else sps
                            if (combined.isNotEmpty()) {
                                logger.i("CarVideoEncoder", "Output format changed; emitting SPS/PPS (${combined.size}B)")
                                onEncodedFrame(
                                    EncodedVideoPacket(
                                        data = combined,
                                        presentationTimeUs = 0L,
                                        isConfig = true,
                                        isKeyFrame = false,
                                    ),
                                )
                            }
                        }
                    } else if (outIndex >= 0) {
                        val outBuf = encoder.getOutputBuffer(outIndex)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size)
                            outBuf.get(bytes)
                            val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            val isKey = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                            if (!isConfig) {
                                logger.recordEncodedCarFrame()
                            }
                            onEncodedFrame(
                                EncodedVideoPacket(
                                    data = bytes,
                                    presentationTimeUs = info.presentationTimeUs,
                                    isConfig = isConfig,
                                    isKeyFrame = isKey,
                                )
                            )
                        }
                        encoder.releaseOutputBuffer(outIndex, false)
                    }
                }
                } catch (err: IllegalStateException) { // includes MediaCodec.CodecException and cancellation
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    logger.i("CarVideoEncoder", "Encoder drain ended: ${err.message}")
                }
            }
            surface
        }.onFailure { err ->
            logger.e("CarVideoEncoder", "Failed to start encoder surface", err)
            runCatching { encoder.release() }
            stop()
        }.getOrNull()
    }

    private fun configureEncoder(
        width: Int,
        height: Int,
        fps: Int,
        bitrateBps: Int,
        includeProfileHints: Boolean,
    ): MediaCodec {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 3)
            // Keep feeding the car while the dashboard is static, otherwise it only gets empty
            // NO_FRAME replies to its frame requests.
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            // The phone panel runs at 120 Hz and the virtual display follows it: the field log shows 120
            // frames/s going to the car. Drop the excess before encoding.
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps.toFloat())
            if (includeProfileHints) {
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
                setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31)
                // No forced CBR (Saga Link uses the encoder default): CBR pads static dashboard
                // frames up to the full bitrate for nothing.
            }
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            return encoder
        } catch (err: Throwable) {
            runCatching { encoder.release() }
            throw err
        }
    }

    /** Ask for an IDR frame now, e.g. after the car link reconnects mid-stream. */
    fun requestKeyFrame() {
        runCatching {
            codec?.setParameters(android.os.Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    fun stop() {
        drainJob?.let { job ->
            job.cancel()
            // Let it leave the codec before the codec goes away.
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(150L) { job.join() } }
        }
        drainJob = null
        val surface = inputSurface
        inputSurface = null
        val encoder = codec
        codec = null
        if (encoder != null) {
            runCatching { encoder.signalEndOfInputStream() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            logger.i("CarVideoEncoder", "Stopped H.264 encoder")
        }
        runCatching { surface?.release() }
    }
}
