package dev.drivebridge.app.aa

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Minimal hand-written Protobuf wire encoder/decoder + Android Auto message builders/parsers.
 */
object AaMessageType {
    const val VERSION_REQUEST = 0x0001
    const val VERSION_RESPONSE = 0x0002
    const val SSL_HANDSHAKE = 0x0003
    const val AUTH_COMPLETE = 0x0004
    const val SERVICE_DISCOVERY_REQUEST = 0x0005
    const val SERVICE_DISCOVERY_RESPONSE = 0x0006
    const val CHANNEL_OPEN_REQUEST = 0x0007
    const val CHANNEL_OPEN_RESPONSE = 0x0008
    const val PING_REQUEST = 0x000B
    const val PING_RESPONSE = 0x000C
    const val NAV_FOCUS_REQUEST = 0x000D
    const val NAV_FOCUS_NOTIFICATION = 0x000E
    const val SHUTDOWN_REQUEST = 0x000F
    const val SHUTDOWN_RESPONSE = 0x0010
    const val AUDIO_FOCUS_REQUEST = 0x0012
    const val AUDIO_FOCUS_NOTIFICATION = 0x0013

    // Media / Video / Audio / Input / Sensor sub-messages
    const val MEDIA_DATA_WITH_TIMESTAMP = 0x0000
    const val MEDIA_DATA = 0x0001
    const val MEDIA_SETUP_REQUEST = 0x8000
    const val MEDIA_START_INDICATION = 0x8001
    const val MEDIA_STOP_INDICATION = 0x8002
    const val MEDIA_SETUP_RESPONSE = 0x8003
    const val MEDIA_ACK = 0x8004
    const val MEDIA_MIC_REQUEST = 0x8005
    const val MEDIA_MIC_RESPONSE = 0x8006
    const val VIDEO_FOCUS_REQUEST = 0x8007
    const val VIDEO_FOCUS_INDICATION = 0x8008

    const val INPUT_EVENT_INDICATION = 0x8001
    const val INPUT_BINDING_REQUEST = 0x8002
    const val INPUT_BINDING_RESPONSE = 0x8003

    const val SENSOR_START_REQUEST = 0x8001
    const val SENSOR_START_RESPONSE = 0x8002
    const val SENSOR_EVENT_INDICATION = 0x8003
}

class ProtobufWriter {
    private val out = ByteArrayOutputStream()

    fun writeVarintField(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, 0)
        writeRawVarint64(value)
    }

    fun writeInt32Field(fieldNumber: Int, value: Int) {
        writeVarintField(fieldNumber, value.toLong() and 0xFFFFFFFFL)
    }

    fun writeBoolField(fieldNumber: Int, value: Boolean) {
        writeVarintField(fieldNumber, if (value) 1L else 0L)
    }

    fun writeStringField(fieldNumber: Int, value: String) {
        writeBytesField(fieldNumber, value.toByteArray(StandardCharsets.UTF_8))
    }

    fun writeBytesField(fieldNumber: Int, value: ByteArray) {
        writeTag(fieldNumber, 2)
        writeRawVarint64(value.size.toLong())
        out.write(value)
    }

    fun writeMessageField(fieldNumber: Int, builder: ProtobufWriter.() -> Unit) {
        val nested = ProtobufWriter().apply(builder).toByteArray()
        writeBytesField(fieldNumber, nested)
    }

    private fun writeTag(fieldNumber: Int, wireType: Int) {
        writeRawVarint64(((fieldNumber shl 3) or wireType).toLong())
    }

    private fun writeRawVarint64(inputValue: Long) {
        var v = inputValue
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
        out.write(v.toInt() and 0x7F)
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

data class ProtobufField(
    val fieldNumber: Int,
    val wireType: Int,
    val varint: Long = 0L,
    val bytes: ByteArray = ByteArray(0),
)

class ProtobufReader(private val data: ByteArray) {
    private var pos = 0

    fun readAllFields(): List<ProtobufField> {
        val result = mutableListOf<ProtobufField>()
        while (pos < data.size) {
            val tag = readRawVarint64().toInt()
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x07
            when (wireType) {
                0 -> result.add(ProtobufField(fieldNumber, wireType, varint = readRawVarint64()))
                1 -> {
                    val end = (pos + 8).coerceAtMost(data.size)
                    result.add(ProtobufField(fieldNumber, wireType, bytes = data.copyOfRange(pos, end)))
                    pos = end
                }
                2 -> {
                    val len = readRawVarint64().toInt().coerceAtLeast(0)
                    val end = (pos + len).coerceAtMost(data.size)
                    result.add(ProtobufField(fieldNumber, wireType, bytes = data.copyOfRange(pos, end)))
                    pos = end
                }
                5 -> {
                    val end = (pos + 4).coerceAtMost(data.size)
                    result.add(ProtobufField(fieldNumber, wireType, bytes = data.copyOfRange(pos, end)))
                    pos = end
                }
                else -> break
            }
        }
        return result
    }

    private fun readRawVarint64(): Long {
        var shift = 0
        var result = 0L
        while (pos < data.size && shift < 64) {
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        return result
    }
}

object AaProtobuf {
    fun buildVersionRequest(major: Int = 1, minor: Int = 6): ByteArray = byteArrayOf(
        ((major ushr 8) and 0xFF).toByte(),
        (major and 0xFF).toByte(),
        ((minor ushr 8) and 0xFF).toByte(),
        (minor and 0xFF).toByte(),
    )

    fun parseVersionResponse(body: ByteArray): Triple<Int, Int, Int> {
        if (body.size < 6) return Triple(1, 0, -1)
        val major = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
        val minor = ((body[2].toInt() and 0xFF) shl 8) or (body[3].toInt() and 0xFF)
        val status = ((body[4].toInt() and 0xFF) shl 8) or (body[5].toInt() and 0xFF)
        return Triple(major, minor, status)
    }

    fun buildAuthComplete(status: Int = 0): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, status)
    }.toByteArray()

    fun buildChannelOpenResponse(status: Int = 0): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, status)
    }.toByteArray()

    /** aasdk AVInputOpenResponse: session and value are both required; with one missing the phone drops the answer. */
    fun buildMicResponse(sessionId: Int = MIC_SESSION): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, 0) // status OK
        writeInt32Field(2, sessionId)
    }.toByteArray()

    /** Working head units number mic sessions from 1; the phone's ACKs carry this id. */
    const val MIC_SESSION = 1

    fun buildPingRequest(timestamp: Long = System.currentTimeMillis()): ByteArray = ProtobufWriter().apply {
        writeVarintField(1, timestamp)
    }.toByteArray()

    fun buildPingResponse(timestamp: Long): ByteArray = ProtobufWriter().apply {
        writeVarintField(1, timestamp)
    }.toByteArray()

    fun parsePingTimestamp(body: ByteArray): Long {
        return ProtobufReader(body).readAllFields().firstOrNull { it.fieldNumber == 1 }?.varint
            ?: System.currentTimeMillis()
    }

    fun buildAudioFocusNotification(focusState: Int = 1, unsolicited: Boolean = false): ByteArray =
        ProtobufWriter().apply {
            writeInt32Field(1, focusState)
            writeBoolField(2, unsolicited)
        }.toByteArray()

    fun buildNavFocusNotification(focusType: Int = 2): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, focusType)
    }.toByteArray()

    fun buildMediaSetupResponse(status: Int = 2, maxUnacked: Int = 1, configIndex: Int = 0): ByteArray =
        ProtobufWriter().apply {
            writeInt32Field(1, status)
            writeInt32Field(2, maxUnacked)
            writeInt32Field(3, configIndex)
        }.toByteArray()

    fun buildMediaAck(sessionId: Int, ackCount: Int = 1): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, sessionId)
        writeInt32Field(2, ackCount)
    }.toByteArray()

    fun parseMediaStartSessionId(body: ByteArray): Int {
        return ProtobufReader(body).readAllFields().firstOrNull { it.fieldNumber == 1 }?.varint?.toInt() ?: 0
    }

    fun buildVideoFocusIndication(focusMode: Int = 1, unrequested: Boolean = false): ByteArray =
        ProtobufWriter().apply {
            writeInt32Field(1, focusMode)
            writeBoolField(2, unrequested)
        }.toByteArray()

    fun buildInputBindingResponse(status: Int = 0): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, status)
    }.toByteArray()

    /**
     * Touch action values in AA InputEventIndication:
     * 0 = DOWN, 1 = UP, 2 = MOVE
     */
    fun buildTouchEventIndication(
        x: Int,
        y: Int,
        action: Int,
        pointerId: Int = 0,
        timestampMicros: Long = System.nanoTime() / 1000L,
    ): ByteArray = ProtobufWriter().apply {
        writeVarintField(1, timestampMicros)
        writeMessageField(3) {
            writeMessageField(1) {
                writeInt32Field(1, x)
                writeInt32Field(2, y)
                writeInt32Field(3, pointerId)
            }
            writeInt32Field(2, pointerId)
            writeInt32Field(3, action)
        }
    }.toByteArray()

    fun buildSensorStartResponse(status: Int = 0): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, status)
    }.toByteArray()

    fun buildNightModeSensorEvent(isNight: Boolean): ByteArray = ProtobufWriter().apply {
        writeMessageField(10) {
            writeBoolField(1, isNight)
        }
    }.toByteArray()

    fun buildDrivingStatusSensorEvent(status: Int = 0): ByteArray = ProtobufWriter().apply {
        writeMessageField(13) {
            writeInt32Field(1, status)
        }
    }.toByteArray()

    fun buildShutdownResponse(): ByteArray = ProtobufWriter().toByteArray()

    fun buildShutdownRequest(reason: Int = 1): ByteArray = ProtobufWriter().apply {
        writeInt32Field(1, reason)
    }.toByteArray()
}
