package dev.drivebridge.app.link

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Wire formats spoken by Carbit-based head units (e.g. the Proton Saga phone-link screen).
 * All integers are little-endian. Pure JVM so it is unit-tested.
 *
 * Layering, as seen on the USB accessory (AOA) link:
 *  1. ADB packets (24-byte header). The head unit is the ADB host; the phone answers as the device.
 *  2. The head unit OPENs three ADB streams:
 *       tcp:10920  MIRROR data    — the car pulls H.264 frames
 *       tcp:10921  MIRROR control — capture config, touches, keys, heartbeat
 *       tcp:10922  PXC            — JSON side channel (client info, GPS, network status)
 */
object CarbitWire {

    // ---------------------------------------------------------------- ADB
    fun adbCommand(name: String): Int =
        name[0].code or (name[1].code shl 8) or (name[2].code shl 16) or (name[3].code shl 24)

    val CNXN = adbCommand("CNXN")
    val OPEN = adbCommand("OPEN")
    val OKAY = adbCommand("OKAY")
    val CLSE = adbCommand("CLSE")
    val WRTE = adbCommand("WRTE")

    const val ADB_HEADER_SIZE = 24
    const val ADB_VERSION = 0x01000000
    const val ADB_VERSION_SKIP_CHECKSUM = 0x01000001
    const val ADB_DEFAULT_MAX_DATA = 4096
    const val ADB_MAX_DATA_LIMIT = 256 * 1024
    const val MAX_ADB_PAYLOAD_SIZE = 1024 * 1024
    const val MIN_CAPTURE_CONFIG_BYTES = 24

    /** Null-terminated device banner sent in our CNXN reply (matching host::4XV4\0 framing). */
    // Exactly what Saga Link sends (no trailing NUL).
    val DEVICE_BANNER: ByteArray = "device::ro.product.name=jadbd".toByteArray(Charsets.US_ASCII)

    const val SERVICE_MIRROR_DATA = "tcp:10920"
    const val SERVICE_MIRROR_CONTROL = "tcp:10921"
    const val SERVICE_PXC = "tcp:10922"

    class AdbPacket(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    /** Never advertise a higher ADB protocol version than the head unit offered. */
    fun negotiateAdbVersion(hostVersion: Int): Int =
        if (hostVersion == ADB_VERSION_SKIP_CHECKSUM) ADB_VERSION_SKIP_CHECKSUM else ADB_VERSION

    /** Respect the head unit's maxdata within safe bounds. */
    fun negotiateMaxData(hostMaxData: Int): Int =
        if (hostMaxData > 0) hostMaxData.coerceIn(ADB_DEFAULT_MAX_DATA, ADB_MAX_DATA_LIMIT) else ADB_DEFAULT_MAX_DATA

    /** Encodes only the 24-byte ADB packet header (sent as its own USB-AOA transfer before payload). */
    fun encodeAdbHeader(command: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        var checksum = 0
        for (b in payload) checksum += b.toInt() and 0xFF
        return ByteBuffer.allocate(ADB_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(arg0).putInt(arg1).putInt(payload.size)
            .putInt(checksum).putInt(command.inv()).array()
    }

    fun encodeAdb(command: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val header = encodeAdbHeader(command, arg0, arg1, payload)
        if (payload.isEmpty()) return header
        return header + payload
    }

    /**
     * Appends every complete packet in [buffer] to [out] and returns the unconsumed tail.
     * Bytes are skipped one at a time until a header whose magic equals ~command (resync).
     */
    fun decodeAdb(buffer: ByteArray, out: MutableList<AdbPacket>): ByteArray {
        var offset = 0
        while (buffer.size - offset >= ADB_HEADER_SIZE) {
            val bb = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
            val command = bb.getInt(offset)
            if (bb.getInt(offset + 20) != command.inv()) {
                offset++
                continue
            }
            val length = bb.getInt(offset + 12)
            if (length < 0 || length > MAX_ADB_PAYLOAD_SIZE) {
                offset++
                continue
            }
            val end = offset + ADB_HEADER_SIZE + length
            if (end > buffer.size) break
            out += AdbPacket(
                command,
                bb.getInt(offset + 4),
                bb.getInt(offset + 8),
                buffer.copyOfRange(offset + ADB_HEADER_SIZE, end),
            )
            offset = end
        }
        return buffer.copyOfRange(offset, buffer.size)
    }

    // ---------------------------------------------------------------- MIRROR
    // Message = [u16 type][u16 bodyLength][u32 0][body]
    const val MIRROR_HEADER_SIZE = 8
    const val REQ_CONFIG_CAPTURE = 0x10
    const val RLY_CONFIG_CAPTURE = 0x11
    const val REQ_SCREEN_EVENT = 0x20
    const val REQ_GET_VERSION = 0x30
    const val RLY_GET_VERSION = 0x31
    const val REQ_HEARTBEAT = 0x40
    const val RLY_HEARTBEAT = 0x41
    const val REQ_DATA_START = 0x70
    const val RLY_DATA_START = 0x71
    const val REQ_DATA_NEXT = 0x72
    const val RLY_UNSUPPORTED = 0x7F02
    const val RLY_INIT_FAILED = 0x7F05
    const val CODEC_H264 = 2
    const val MIRROR_VERSION = 5002

    const val KEY_HOME = 1042
    const val KEY_BACK = 1044

    fun mirrorMessage(type: Int, body: ByteArray? = null): ByteArray {
        val length = body?.size ?: 0
        return ByteBuffer.allocate(MIRROR_HEADER_SIZE + length).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(type.toShort()).putShort(length.toShort()).putInt(0)
            .apply { if (body != null) put(body) }
            .array()
    }

    /** Appends complete (type, body) messages to [out]; returns the unconsumed tail. */
    fun decodeMirror(buffer: ByteArray, out: MutableList<Pair<Int, ByteArray>>): ByteArray {
        var offset = 0
        while (buffer.size - offset >= MIRROR_HEADER_SIZE) {
            val bb = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
            val type = bb.getShort(offset).toInt() and 0xFFFF
            val length = bb.getShort(offset + 2).toInt() and 0xFFFF
            val end = offset + MIRROR_HEADER_SIZE + length
            if (end > buffer.size) break
            out += type to buffer.copyOfRange(offset + MIRROR_HEADER_SIZE, end)
            offset = end
        }
        return buffer.copyOfRange(offset, buffer.size)
    }

    /** One encoded H.264 access unit on the data stream: [u32 length][bytes]. */
    fun videoFrame(data: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).put(data).array()

    /** Sent when the car asked for a frame and none is ready in time. */
    val NO_FRAME = ByteArray(4)

    data class CaptureConfig(
        val width: Int,
        val height: Int,
        val wantFps: Int,
        val wantEncoder: Int,
        val bitRate: Int,
        val orientation: Int,
        val displayId: Int,
        val supportExtendProtocol: Int,
        val align: Int = 16,
    ) {
        val encodeWidth: Int get() = (width and (align - 1).inv()).coerceAtLeast(align)
        val encodeHeight: Int get() = (height and (align - 1).inv()).coerceAtLeast(align)

        /** wantFps == 0 means the car pulls frames one by one with REQ_DATA_NEXT. */
        val pullMode: Boolean get() = wantFps == 0
    }

    // [u16 w][u16 h][i32 fps][i32 encoder][i32 -][u16 -][u16 -][i32 bitrate] then optionally
    // [u8 -][u8 -][u8 orientation][u8 displayId][u8 -][u8 extendProtocol]
    fun parseCaptureConfig(body: ByteArray): CaptureConfig? {
        if (body.size < MIN_CAPTURE_CONFIG_BYTES) return null
        val bb = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
        val width = bb.short.toInt() and 0xFFFF
        val height = bb.short.toInt() and 0xFFFF
        if (width <= 0 || height <= 0) return null
        val fps = bb.int
        val encoder = bb.int.let { if (it == 0) 1 else it }
        bb.int
        bb.short
        bb.short
        val bitRate = bb.int
        var orientation = 0
        var displayId = 0
        var extend = 0
        if (bb.remaining() >= 6) {
            bb.get()
            bb.get()
            orientation = bb.get().toInt()
            displayId = bb.get().toInt()
            bb.get()
            extend = bb.get().toInt()
        }
        return CaptureConfig(width, height, fps, encoder, bitRate, orientation, displayId, extend)
    }

    fun captureConfigReply(config: CaptureConfig): ByteArray {
        val extended = config.supportExtendProtocol != 0
        val bb = ByteBuffer.allocate(if (extended) 9 else 8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(CODEC_H264)
            .putShort(config.encodeWidth.toShort())
            .putShort(config.encodeHeight.toShort())
        if (extended) bb.put(config.supportExtendProtocol.toByte())
        return mirrorMessage(RLY_CONFIG_CAPTURE, bb.array())
    }

    fun versionReply(): ByteArray = mirrorMessage(
        RLY_GET_VERSION,
        ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(MIRROR_VERSION).putInt(1).array(),
    )

    sealed class ScreenEvent {
        /** [action]: 0 = DOWN, 1 = UP, 2 = MOVE (same codes as Android Auto / MotionEvent). */
        data class Touch(val action: Int, val x: Int, val y: Int) : ScreenEvent()
        data class Key(val code: Int) : ScreenEvent()
    }

    // [s16 kind][s16 x][s16 y][s16 -][u16 key] — kind: 1 = UP, 2 = DOWN, 3 = MOVE, 4 = KEY
    fun parseScreenEvent(body: ByteArray): ScreenEvent? {
        if (body.size < 10) return null
        val bb = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
        val kind = bb.short.toInt()
        val x = bb.short.toInt()
        val y = bb.short.toInt()
        bb.short
        val key = bb.short.toInt() and 0xFFFF
        return when (kind) {
            1 -> ScreenEvent.Touch(1, x, y)
            2 -> ScreenEvent.Touch(0, x, y)
            3 -> ScreenEvent.Touch(2, x, y)
            4 -> ScreenEvent.Key(key)
            else -> null
        }
    }

    // ---------------------------------------------------------------- PXC
    // Message = [i32 cmd][i32 totalLength incl. 16-byte header][i32 cmd ^ totalLength][i32 extra][body]
    const val PXC_HEADER_SIZE = 16
    const val PXC_CLIENT_INFO = 0x10010
    const val PXC_QUERY_GPS = 0x10430
    const val PXC_CHECK_NETWORK = 0x10750
    const val PXC_P2C_CHANNEL = 0x20000
    const val PXC_HEARTBEAT = 0x70000000

    class PxcMessage(val command: Int, val extra: Int, val body: ByteArray)

    fun pxcMessage(command: Int, body: ByteArray = ByteArray(0), extra: Int = 0): ByteArray {
        val length = PXC_HEADER_SIZE + body.size
        return ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(length).putInt(length xor command).putInt(extra).put(body).array()
    }

    /**
     * Appends complete messages to [out]; returns the unconsumed tail, or null when the stream is
     * corrupt (bad header check) and the buffered bytes must be dropped.
     */
    fun decodePxc(buffer: ByteArray, out: MutableList<PxcMessage>): ByteArray? {
        var offset = 0
        while (buffer.size - offset >= PXC_HEADER_SIZE) {
            val bb = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
            val command = bb.getInt(offset)
            val length = bb.getInt(offset + 4)
            if ((command xor length) != bb.getInt(offset + 8) || length < PXC_HEADER_SIZE) return null
            if (buffer.size - offset < length) break
            out += PxcMessage(command, bb.getInt(offset + 12), buffer.copyOfRange(offset + PXC_HEADER_SIZE, offset + length))
            offset += length
        }
        return buffer.copyOfRange(offset, buffer.size)
    }

    /** Car → phone commands that are notifications and must not be answered. */
    fun pxcNeedsReply(command: Int): Boolean =
        command != 0x40010 && command != 0x30030 && command != 0x30020 && command != 0x30040 &&
            command != 0x102B0 && (command and 0xFF000000.toInt()) != 0x60000000
}
