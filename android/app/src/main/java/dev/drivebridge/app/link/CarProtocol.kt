package dev.drivebridge.app.link

import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.diagnostics.SniffDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class CarTouchAction(val wireCode: Int, val aaCode: Int) {
    DOWN(0, 0),
    UP(1, 1),
    MOVE(2, 2),
}

data class CarTouchEvent(
    val x: Int,
    val y: Int,
    val action: CarTouchAction,
    val pointerId: Int = 0,
)

data class CarInfoPacket(
    val screenWidth: Int,
    val screenHeight: Int,
    val featuresMask: Int,
    val speedKmh: Int,
    val headlampsOn: Boolean,
    val odometerKm: Int,
)

sealed class IncomingCarEvent {
    data class Touch(val event: CarTouchEvent) : IncomingCarEvent()
    data class CarInfo(val info: CarInfoPacket) : IncomingCarEvent()
    data object Heartbeat : IncomingCarEvent()
    data class AppStatus(val code: Int) : IncomingCarEvent()
}

/**
 * Pluggable car head-unit wire protocol interface.
 * Implement this interface to adapt a vendor-specific screen protocol captured via ProtocolSniffer.
 */
interface CarProtocol {
    val protocolName: String
    fun encodeVideoFrame(h264Data: ByteArray, isKeyFrame: Boolean, ptsUs: Long): ByteArray
    fun encodeHeartbeat(timestampMs: Long): ByteArray
    fun encodeAppStatus(statusCode: Int): ByteArray
    fun decodeIncoming(streamBuffer: ByteArrayOutputStream): List<IncomingCarEvent>
}

/**
 * Clean documented DriveBridge reference protocol:
 *   [0..3] Magic: 0x44 0x42 0x52 0x47 ("DBRG")
 *   [4]    Type:  0x01=VIDEO_FRAME, 0x02=TOUCH, 0x03=CAR_INFO, 0x04=HEARTBEAT, 0x05=APP_STATUS
 *   [5..8] Payload Length (4-byte big-endian unsigned int)
 *   [9..]  Payload bytes
 */
class ReferenceCarProtocol : CarProtocol {
    override val protocolName: String = "DriveBridge-Ref-v1"

    override fun encodeVideoFrame(h264Data: ByteArray, isKeyFrame: Boolean, ptsUs: Long): ByteArray {
        val payload = ByteBuffer.allocate(9 + h264Data.size).order(ByteOrder.BIG_ENDIAN).apply {
            put(if (isKeyFrame) 1.toByte() else 0.toByte())
            putLong(ptsUs)
            put(h264Data)
        }.array()
        return wrapPacket(TYPE_VIDEO_FRAME, payload)
    }

    override fun encodeHeartbeat(timestampMs: Long): ByteArray {
        val payload = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(timestampMs).array()
        return wrapPacket(TYPE_HEARTBEAT, payload)
    }

    override fun encodeAppStatus(statusCode: Int): ByteArray {
        val payload = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(statusCode).array()
        return wrapPacket(TYPE_APP_STATUS, payload)
    }

    override fun decodeIncoming(streamBuffer: ByteArrayOutputStream): List<IncomingCarEvent> {
        val raw = streamBuffer.toByteArray()
        if (raw.size < HEADER_SIZE) return emptyList()

        val events = mutableListOf<IncomingCarEvent>()
        var offset = 0

        while (offset + HEADER_SIZE <= raw.size) {
            if (raw[offset] != MAGIC[0] ||
                raw[offset + 1] != MAGIC[1] ||
                raw[offset + 2] != MAGIC[2] ||
                raw[offset + 3] != MAGIC[3]
            ) {
                offset += 1
                continue
            }

            val type = raw[offset + 4].toInt() and 0xFF
            val len = ByteBuffer.wrap(raw, offset + 5, 4).order(ByteOrder.BIG_ENDIAN).int
            if (len < 0 || len > 4_000_000) {
                offset += 4
                continue
            }
            if (offset + HEADER_SIZE + len > raw.size) {
                break // Wait for more bytes
            }

            val payload = raw.copyOfRange(offset + HEADER_SIZE, offset + HEADER_SIZE + len)
            offset += HEADER_SIZE + len

            parsePayload(type, payload)?.let { events.add(it) }
        }

        val remaining = raw.copyOfRange(offset, raw.size)
        streamBuffer.reset()
        if (remaining.isNotEmpty()) {
            streamBuffer.write(remaining)
        }
        return events
    }

    private fun parsePayload(type: Int, payload: ByteArray): IncomingCarEvent? {
        return when (type) {
            TYPE_TOUCH -> {
                if (payload.size < 10) return null
                val bb = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
                val actionCode = bb.get().toInt() and 0xFF
                val pointerId = bb.get().toInt() and 0xFF
                val x = bb.int
                val y = bb.int
                val action = CarTouchAction.entries.firstOrNull { it.wireCode == actionCode }
                    ?: CarTouchAction.MOVE
                IncomingCarEvent.Touch(CarTouchEvent(x = x, y = y, action = action, pointerId = pointerId))
            }
            TYPE_CAR_INFO -> {
                if (payload.size < 20) return null
                val bb = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
                val w = bb.int.coerceIn(320, 3840)
                val h = bb.int.coerceIn(240, 2160)
                val features = bb.int
                val speed = bb.short.toInt() and 0xFFFF
                val lamps = bb.get().toInt() != 0
                bb.get() // reserved
                val odo = bb.int
                IncomingCarEvent.CarInfo(
                    CarInfoPacket(
                        screenWidth = w,
                        screenHeight = h,
                        featuresMask = features,
                        speedKmh = speed,
                        headlampsOn = lamps,
                        odometerKm = odo,
                    )
                )
            }
            TYPE_HEARTBEAT -> IncomingCarEvent.Heartbeat
            TYPE_APP_STATUS -> {
                val code = if (payload.size >= 4) {
                    ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN).int
                } else {
                    0
                }
                IncomingCarEvent.AppStatus(code)
            }
            else -> null
        }
    }

    private fun wrapPacket(type: Int, payload: ByteArray): ByteArray {
        return ByteBuffer.allocate(HEADER_SIZE + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
            put(MAGIC)
            put(type.toByte())
            putInt(payload.size)
            put(payload)
        }.array()
    }

    companion object {
        private val MAGIC = byteArrayOf(0x44, 0x42, 0x52, 0x47) // "DBRG"
        private const val HEADER_SIZE = 9
        const val TYPE_VIDEO_FRAME = 0x01
        const val TYPE_TOUCH = 0x02
        const val TYPE_CAR_INFO = 0x03
        const val TYPE_HEARTBEAT = 0x04
        const val TYPE_APP_STATUS = 0x05
    }
}

/**
 * Coordinates sending encoded video frames over CarTransport and dispatching scaled touch +
 * car telemetry events back to Android Auto and Car Care.
 */
class CarSession(
    private val transport: CarTransport,
    private val protocol: CarProtocol,
    private val logger: DiagnosticLogger,
    private var aaWidth: Int,
    private var aaHeight: Int,
    private val onTouchForAa: (x: Int, y: Int, aaAction: Int) -> Unit,
    private val onCarInfo: (CarInfoPacket, LiveCarState) -> Unit,
    private val onSessionClosed: (Throwable?) -> Unit,
    private val onOpened: () -> Unit = {},
) {
    private var readJob: Job? = null
    private var heartbeatJob: Job? = null

    @Volatile
    private var carScreenWidth: Int = aaWidth

    @Volatile
    private var carScreenHeight: Int = aaHeight

    fun updateAaResolution(width: Int, height: Int) {
        aaWidth = width.coerceAtLeast(320)
        aaHeight = height.coerceAtLeast(240)
    }

    fun start(scope: CoroutineScope) {
        readJob = scope.launch(Dispatchers.IO) {
            try {
                transport.open()
                onOpened()
                sendPacket(protocol.encodeAppStatus(1))
                val rxBuffer = ByteArray(16384)
                val accumulator = ByteArrayOutputStream()

                heartbeatJob = launch(Dispatchers.IO) {
                    while (isActive && transport.isAlive) {
                        delay(5_000L)
                        sendPacket(protocol.encodeHeartbeat(System.currentTimeMillis()))
                    }
                }

                while (isActive && transport.isAlive) {
                    val count = transport.read(rxBuffer)
                    if (count < 0) break
                    if (count == 0) continue

                    logger.recordSniff(SniffDirection.RX, transport.name, rxBuffer, count)
                    accumulator.write(rxBuffer, 0, count)
                    val events = protocol.decodeIncoming(accumulator)
                    events.forEach { handleEvent(it) }
                }
                onSessionClosed(null)
            } catch (err: Throwable) {
                logger.w("CarSession", "Transport loop ended (${transport.name}): ${err.message}")
                onSessionClosed(err)
            } finally {
                heartbeatJob?.cancel()
            }
        }
    }

    fun sendEncodedVideo(h264Data: ByteArray, isKeyFrame: Boolean, ptsUs: Long) {
        if (!transport.isAlive) return
        val packet = protocol.encodeVideoFrame(h264Data, isKeyFrame, ptsUs)
        sendPacket(packet)
    }

    private fun sendPacket(packet: ByteArray) {
        runCatching {
            transport.write(packet)
            logger.recordSniff(SniffDirection.TX, transport.name, packet)
        }.onFailure { err ->
            logger.w("CarSession", "Write failed on ${transport.name}: ${err.message}")
        }
    }

    private fun handleEvent(event: IncomingCarEvent) {
        when (event) {
            is IncomingCarEvent.Touch -> {
                val scaledX = ((event.event.x.toFloat() / carScreenWidth.coerceAtLeast(1)) * aaWidth)
                    .toInt()
                    .coerceIn(0, aaWidth)
                val scaledY = ((event.event.y.toFloat() / carScreenHeight.coerceAtLeast(1)) * aaHeight)
                    .toInt()
                    .coerceIn(0, aaHeight)
                onTouchForAa(scaledX, scaledY, event.event.action.aaCode)
            }
            is IncomingCarEvent.CarInfo -> {
                carScreenWidth = event.info.screenWidth
                carScreenHeight = event.info.screenHeight
                val live = LiveCarState(
                    speedKmh = event.info.speedKmh,
                    odometerKm = event.info.odometerKm,
                    headlampsOn = event.info.headlampsOn,
                )
                onCarInfo(event.info, live)
            }
            IncomingCarEvent.Heartbeat -> Unit
            is IncomingCarEvent.AppStatus -> {
                logger.d("CarSession", "Car screen app status code=${event.code}")
            }
        }
    }

    fun stop() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        readJob?.cancel()
        readJob = null
        transport.close()
    }
}
