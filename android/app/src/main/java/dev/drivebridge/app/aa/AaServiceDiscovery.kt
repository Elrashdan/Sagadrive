package dev.drivebridge.app.aa

import dev.drivebridge.app.settings.AppSettings

object AaChannels {
    const val CONTROL = 0
    const val INPUT = 1
    const val SENSOR = 2
    const val VIDEO = 3
    const val MEDIA_AUDIO = 4
    const val GUIDANCE_AUDIO = 5
    const val SYSTEM_AUDIO = 6
    const val MICROPHONE = 7
}

/**
 * Advertises DriveBridge head-unit capabilities in ServiceDiscoveryResponse:
 * - Video sink (800x480 / 1280x720 / custom, fps, dpi)
 * - Media, Guidance, and System PCM audio sinks
 * - 16 kHz mono microphone audio source
 * - Touchscreen input source
 * - Night mode, driving status, and location sensors
 */
object AaServiceDiscovery {

    /** What the video sink advertises: size, AA resolution tier, density and fps tier. */
    private class VideoSpec(val width: Int, val height: Int, val resolutionEnum: Int, val density: Int, val fpsEnum: Int)

    private fun videoSpec(settings: AppSettings): VideoSpec {
        val light = dev.drivebridge.app.dashboard.DashboardPrefs.current.aaLight
        val width = if (light) 800 else settings.effectiveWidth
        val height = if (light) 480 else settings.effectiveHeight
        val resolutionEnum = when {
            width >= 1920 && height >= 1080 -> 3 // VIDEO_1920x1080
            width >= 1280 && height >= 720 -> 2 // 720p
            else -> 1 // 480p
        }
        // 160 dpi on a 1280x720 picture drew everything tiny; 240 dpi is the normal 853x480 dp car layout.
        // 800x480: two thirds of the 720p density, so the size buttons give the same layout.
        val density = when {
            light -> dev.drivebridge.app.dashboard.DashboardPrefs.current.aaDpi * 2 / 3
            resolutionEnum == 2 -> dev.drivebridge.app.dashboard.DashboardPrefs.current.aaDpi
            else -> settings.effectiveDensityDpi(width, height)
        }
        // Always 30 (1=60fps, 2=30fps in AA proto). Owner 1.33.8 log: Android Auto sent 60 pictures a second
        // (in=300 per 5 s) that the phone decoded, while the car screen is encoded at 30 at most; the other half
        // only cost the phone (owner: the phone feels slow, sound breaks while he uses it).
        val fpsEnum = 2
        return VideoSpec(width, height, resolutionEnum, density, fpsEnum)
    }

    /** The Android Auto picture size we ask for: the video decoder must be built for this same size. */
    fun videoSize(settings: AppSettings): Pair<Int, Int> = videoSpec(settings).let { it.width to it.height }

    /** Diagnostics: the Android Auto picture we ask the phone for. */
    fun describe(settings: AppSettings): String = videoSpec(settings).run {
        val tier = when (resolutionEnum) { 3 -> "1920x1080"; 2 -> "1280x720"; else -> "800x480" }
        "video ${width}x$height (AA tier $tier) @ ${density}dpi, ${if (fpsEnum == 1) 60 else 30} fps, margins ${dev.drivebridge.app.video.AaStrip.marginW}x0"
    }

    /** Side margin for the beta strip beside Android Auto (0 when it is off or the car screen is not up yet). */
    private fun stripMargin(width: Int, height: Int): Int {
        val s = dev.drivebridge.app.video.AaStrip
        val on = dev.drivebridge.app.dashboard.DashboardPrefs.current.aaSideStrip
        val m = if (on) s.marginFor(width, height, s.displayW, s.displayH, s.stripWidth(s.displayW)) else 0
        if (m != s.marginW) { s.marginW = m; s.changed() }
        return m
    }

    fun buildResponse(settings: AppSettings): ByteArray {
        val spec = videoSpec(settings)
        val width = spec.width
        val height = spec.height
        val resolutionEnum = spec.resolutionEnum
        val density = spec.density
        val fpsEnum = spec.fpsEnum

        return ProtobufWriter().apply {
            // Service 1: Input Source (Touchscreen)
            writeMessageField(1) {
                writeInt32Field(1, AaChannels.INPUT)
                writeMessageField(4) {
                    writeMessageField(2) {
                        writeInt32Field(1, width)
                        writeInt32Field(2, height)
                        writeInt32Field(3, 1) // capacitive
                    }
                }
            }

            // Service 2: Sensor Source (Night mode = 10, Driving status = 13, Location = 1)
            writeMessageField(1) {
                writeInt32Field(1, AaChannels.SENSOR)
                writeMessageField(2) {
                    writeMessageField(1) { writeInt32Field(1, 1) }  // Location
                    writeMessageField(1) { writeInt32Field(1, 10) } // Night mode
                    writeMessageField(1) { writeInt32Field(1, 13) } // Driving status
                }
            }

            // Service 3: Video Sink (H.264)
            writeMessageField(1) {
                writeInt32Field(1, AaChannels.VIDEO)
                writeMessageField(3) {
                    writeInt32Field(1, 3) // MEDIA_CODEC_VIDEO_H264_BP
                    writeMessageField(4) {
                        writeInt32Field(1, resolutionEnum)
                        writeInt32Field(2, fpsEnum)
                        writeInt32Field(3, stripMargin(width, height)) // margin width: the beta side strip, else 0
                        writeInt32Field(4, 0) // margin height
                        writeInt32Field(5, density)
                    }
                }
            }

            // Service 4: Media Audio Sink (48 kHz stereo PCM)
            writeMessageField(1) {
                writeInt32Field(1, AaChannels.MEDIA_AUDIO)
                writeMessageField(3) {
                    writeInt32Field(1, 1) // PCM
                    writeInt32Field(2, 3) // AUDIO_STREAM_MEDIA
                    writeMessageField(3) {
                        writeInt32Field(1, 48000)
                        writeInt32Field(2, 16)
                        writeInt32Field(3, 2)
                    }
                }
            }

            // Service 5: Guidance Audio Sink (16 kHz mono PCM)
            writeMessageField(1) {
                writeInt32Field(1, AaChannels.GUIDANCE_AUDIO)
                writeMessageField(3) {
                    writeInt32Field(1, 1) // PCM
                    writeInt32Field(2, 1) // AUDIO_STREAM_GUIDANCE
                    writeMessageField(3) {
                        writeInt32Field(1, 16000)
                        writeInt32Field(2, 16)
                        writeInt32Field(3, 1)
                    }
                }
            }

            // Service 6: System Audio Sink (16 kHz mono PCM)
            writeMessageField(1) {
                writeInt32Field(1, AaChannels.SYSTEM_AUDIO)
                writeMessageField(3) {
                    writeInt32Field(1, 1) // PCM
                    writeInt32Field(2, 2) // AUDIO_STREAM_SYSTEM
                    writeMessageField(3) {
                        writeInt32Field(1, 16000)
                        writeInt32Field(2, 16)
                        writeInt32Field(3, 1)
                    }
                }
            }

            // Service 7: Microphone Audio Source (16 kHz mono PCM)
            writeMessageField(1) {
                writeInt32Field(1, AaChannels.MICROPHONE)
                writeMessageField(5) {
                    writeInt32Field(1, 1) // PCM
                    writeMessageField(2) {
                        writeInt32Field(1, 16000)
                        writeInt32Field(2, 16)
                        writeInt32Field(3, 1)
                    }
                }
            }

            // Head-unit metadata (legacy fields 2-10 + modern HeadUnitInfo field 17 for AA 12+/13+)
            writeStringField(2, "Dashvia")
            writeStringField(3, "Dashvia")
            writeStringField(4, "2025")
            writeStringField(5, "DB-1000")
            writeInt32Field(6, 0) // DRIVER_POSITION_LEFT (0 = LHD, 1 = RHD)
            writeStringField(7, "Dashvia")
            writeStringField(8, "Virtual Projection")
            writeStringField(9, "1.0.0")
            writeStringField(10, "1.0.0")
            writeStringField(14, "Dashvia") // display_name
            writeMessageField(17) {
                writeStringField(1, "Dashvia")
                writeStringField(2, "Dashvia")
                writeStringField(3, "2025")
                writeStringField(4, "DB-1000")
                writeStringField(5, "Dashvia")
                writeStringField(6, "Virtual Projection")
                writeStringField(7, "1.0.0")
                writeStringField(8, "1.0.0")
            }
        }.toByteArray()
    }
}
