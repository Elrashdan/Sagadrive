package dev.drivebridge.app.link

import android.os.Build
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.diagnostics.SniffDirection
import dev.drivebridge.app.link.CarbitWire.CaptureConfig
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Phone side of a Carbit head-unit link (Proton Saga phone-link screen) over a [CarTransport]
 * (USB accessory). See [CarbitWire] for the byte formats.
 *
 * Flow: we answer the car's ADB CNXN, it opens the MIRROR control/data and PXC streams, sends
 * CONFIG_CAPTURE with its screen size, then pulls H.264 frames from us and pushes touches/keys.
 */
class CarbitLink(
    private val transport: CarTransport,
    private val logger: DiagnosticLogger,
    private val listener: Listener,
) {
    interface Listener {
        /** The car told us its screen size and encoder wishes; build the encoder for [CaptureConfig.encodeWidth]x[CaptureConfig.encodeHeight]. */
        fun onCaptureConfig(config: CaptureConfig)

        /** The car is about to start pulling video; return false if no encoder is running. */
        fun onStartVideo(): Boolean

        /** Touch in car-screen pixels (CaptureConfig.width x height). Action: 0 DOWN, 1 UP, 2 MOVE. */
        fun onTouch(action: Int, x: Int, y: Int)

        fun onKey(code: Int)
        fun onClientInfo(info: JSONObject)
        fun requestKeyFrame()

        /** Phone GPS for the car's PXC query, as the JSON object the head unit expects. */
        fun gpsJson(): JSONObject
        fun isOnline(): Boolean

        /** Called once when the link ends for any reason. */
        fun onClosed(reason: String)
    }

    private val running = AtomicBoolean(false)
    private val writeLock = Any()
    private val streams = ConcurrentHashMap<Int, Stream>()
    private val nextLocalId = AtomicInteger(1)
    private val timers = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "carbit-timers").apply { isDaemon = true } }
    // Link threads run at display priority (like Saga Link) so the busy dashboard UI cannot starve
    // the USB replies the car is waiting for.
    private val writerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(LINK_THREAD_PRIORITY); r.run() }, "carbit-writer").apply { isDaemon = true }
    }

    // Saga-style counters, logged every 5 s so a field log shows exactly where video stops.
    private val statRequests = java.util.concurrent.atomic.AtomicLong()
    private val statSent = java.util.concurrent.atomic.AtomicLong()
    private val statEmpty = java.util.concurrent.atomic.AtomicLong()
    private val statEncoded = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var lastCarRxMs = 0L
    private var statsTask: ScheduledFuture<*>? = null
    private var readThread: Thread? = null
    private var heartbeat: ScheduledFuture<*>? = null

    @Volatile private var maxData = CarbitWire.ADB_DEFAULT_MAX_DATA

    // Video delivery state, guarded by frameLock.
    private val frameLock = Any()
    @Volatile private var config: CaptureConfig? = null
    private var dataStream: Stream? = null
    private var codecConfig: ByteArray? = null
    private var codecConfigSent = false
    private var waitingForKeyFrame = true
    private var pendingRequests = 0
    private var lastFrameBytes = 0
    private var lastFrameAtMs = 0L
    private var framesSent = 0L
    private val pullQueue = ArrayDeque<ByteArray>()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        readThread = Thread({ runLink() }, "carbit-link").apply { start() }
    }

    fun stop(reason: String) {
        if (!running.compareAndSet(true, false)) return
        streams.values.toList().forEach { it.closedByRemote() }
        heartbeat?.cancel(false)
        statsTask?.cancel(false)
        logStats()
        timers.shutdownNow()
        writerExecutor.shutdownNow()
        transport.close()
        readThread?.interrupt()
        logger.i(TAG, "Carbit link stopped: $reason")
        listener.onClosed(reason)
    }

    /** Encoder output. Codec config (SPS/PPS) is kept and sent ahead of the first frame on each data stream. */
    fun submitFrame(data: ByteArray, isConfig: Boolean, isKeyFrame: Boolean) {
        synchronized(frameLock) {
            if (isConfig) {
                codecConfig = data
                codecConfigSent = false
                return
            }
            statEncoded.incrementAndGet()
            val stream = dataStream ?: return
            if (waitingForKeyFrame) {
                if (!isKeyFrame) {
                    listener.requestKeyFrame()
                    return
                }
                waitingForKeyFrame = false
            }
            if (config?.pullMode != false) {
                if (pendingRequests > 0) {
                    pendingRequests--
                    sendFrameLocked(stream, data)
                    return
                }
                if (pullQueue.size >= MAX_PULL_QUEUE) {
                    // The car is slower than the encoder: drop to the next keyframe instead of lagging.
                    if (!isKeyFrame) {
                        waitingForKeyFrame = true
                        listener.requestKeyFrame()
                        return
                    }
                    pullQueue.clear()
                }
                pullQueue.add(data)
            } else {
                if (stream.backlogAgeMs() > MAX_PUSH_LAG_MS) {
                    if (!isKeyFrame) {
                        waitingForKeyFrame = true
                        listener.requestKeyFrame()
                        return
                    }
                    stream.clearBacklog()
                }
                sendFrameLocked(stream, data)
            }
        }
    }

    // ------------------------------------------------------------------ ADB transport

    private fun runLink() {
        runCatching { android.os.Process.setThreadPriority(LINK_THREAD_PRIORITY) }
        statsTask = runCatching {
            timers.scheduleWithFixedDelay({ logStats() }, 5, 5, TimeUnit.SECONDS)
        }.getOrNull()
        val reason = try {
            transport.open()
            Thread.sleep(300)
            // An empty 24-byte write wakes the head unit's ADB host up; it then sends CNXN.
            synchronized(writeLock) { transport.write(ByteArray(CarbitWire.ADB_HEADER_SIZE)) }
            logger.i(TAG, "Carbit: link open on ${transport.name}, waiting for CNXN")
            readLoop()
        } catch (_: InterruptedException) {
            "interrupted"
        } catch (err: Throwable) {
            err.message ?: err.javaClass.simpleName
        }
        stop(reason)
    }

    private fun readLoop(): String {
        val chunk = ByteArray(16384)
        var buffer = ByteArray(0)
        val packets = ArrayList<CarbitWire.AdbPacket>()
        while (running.get()) {
            val count = transport.read(chunk)
            if (count < 0) return "eof"
            if (count == 0) continue
            lastCarRxMs = System.currentTimeMillis()
            logger.recordSniff(SniffDirection.RX, transport.name, chunk, count)
            buffer += chunk.copyOf(count)
            packets.clear()
            buffer = CarbitWire.decodeAdb(buffer, packets)
            packets.forEach { handlePacket(it) }
        }
        return "stopped"
    }

    private fun handlePacket(p: CarbitWire.AdbPacket) {
        when (p.command) {
            CarbitWire.CNXN -> {
                // Saga Link's reply: when the car offers a real maxdata, answer "skip checksum"
                // (0x01000001) with that maxdata; otherwise plain v1 with 4096.
                val bigPackets = (p.arg0 == CarbitWire.ADB_VERSION || p.arg0 == CarbitWire.ADB_VERSION_SKIP_CHECKSUM) &&
                    p.arg1 != CarbitWire.ADB_DEFAULT_MAX_DATA
                val version = if (bigPackets) CarbitWire.ADB_VERSION_SKIP_CHECKSUM else CarbitWire.ADB_VERSION
                maxData = if (bigPackets) CarbitWire.negotiateMaxData(p.arg1) else CarbitWire.ADB_DEFAULT_MAX_DATA
                logger.i(
                    TAG,
                    "CNXN from head unit v=0x${p.arg0.toString(16)} maxdata=${p.arg1} '${ascii(p.payload)}' -> replying v=0x${version.toString(16)} maxdata=$maxData",
                )
                streams.values.toList().forEach { it.closedByRemote() }
                sendPacket(CarbitWire.CNXN, version, maxData, CarbitWire.DEVICE_BANNER)
            }
            CarbitWire.OPEN -> {
                val service = ascii(p.payload).trimEnd('\u0000')
                val kind = when (service) {
                    CarbitWire.SERVICE_MIRROR_DATA -> Kind.DATA
                    CarbitWire.SERVICE_MIRROR_CONTROL -> Kind.CONTROL
                    CarbitWire.SERVICE_PXC -> Kind.PXC
                    else -> null
                }
                if (kind == null) {
                    logger.i(TAG, "OPEN '$service' refused")
                    sendPacket(CarbitWire.CLSE, 0, p.arg0)
                    return
                }
                val stream = Stream(nextLocalId.getAndIncrement(), p.arg0, kind)
                streams[stream.localId] = stream
                logger.i(TAG, "OPEN '$service' remote=${p.arg0} -> local=${stream.localId}")
                sendPacket(CarbitWire.OKAY, stream.localId, p.arg0)
                onStreamOpen(stream)
            }
            CarbitWire.WRTE -> {
                val stream = streams[p.arg1]
                if (stream == null) {
                    sendPacket(CarbitWire.CLSE, 0, p.arg0)
                    return
                }
                sendPacket(CarbitWire.OKAY, stream.localId, stream.remoteId)
                runCatching { onStreamData(stream, p.payload) }
                    .onFailure { logger.w(TAG, "${stream.kind} handler failed: ${it.message}") }
            }
            CarbitWire.OKAY -> streams[p.arg1]?.onRemoteOkay()
            CarbitWire.CLSE -> streams[p.arg1]?.closedByRemote()
            else -> logger.d(TAG, "Unhandled ADB command 0x${p.command.toString(16)}")
        }
    }

    /**
     * Queues an ADB packet onto the dedicated single writer thread and writes the 24-byte header
     * and non-empty payload as TWO separate USB-AOA transfers (matching CarbitDriverOversea's
     * bulk reader, which reads the 24-byte header first and expects the payload in a second transfer).
     */
    private fun sendPacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)) {
        if (!running.get()) return
        val header = CarbitWire.encodeAdbHeader(command, arg0, arg1, payload)
        runCatching {
            writerExecutor.execute {
                if (!running.get()) return@execute
                try {
                    synchronized(writeLock) {
                        transport.write(header)
                        logger.recordSniff(SniffDirection.TX, transport.name, header)
                        if (payload.isNotEmpty()) {
                            transport.write(payload)
                            logger.recordSniff(SniffDirection.TX, transport.name, payload)
                        }
                    }
                } catch (err: Throwable) {
                    Thread { stop("write failed: ${err.message}") }.start()
                }
            }
        }
    }

    private enum class Kind { DATA, CONTROL, PXC }

    /** One ADB stream; ADB allows a single unacknowledged WRTE per stream, so writes are queued. */
    private inner class Stream(val localId: Int, val remoteId: Int, val kind: Kind) {
        private val queue = ArrayDeque<Pair<Long, ByteArray>>()
        private var canSend = true
        @Volatile var closed = false
        var rx = ByteArray(0)
        var pxcChannel: Int? = null

        fun write(data: ByteArray) {
            if (closed || data.isEmpty()) return
            synchronized(this) {
                val now = System.currentTimeMillis()
                var offset = 0
                while (offset < data.size) {
                    val end = minOf(offset + maxData, data.size)
                    queue.add(now to data.copyOfRange(offset, end))
                    offset = end
                }
            }
            pump()
        }

        fun backlogAgeMs(): Long = synchronized(this) {
            queue.peekFirst()?.let { System.currentTimeMillis() - it.first } ?: 0L
        }

        fun clearBacklog() = synchronized(this) { queue.clear() }

        fun onRemoteOkay() {
            synchronized(this) { canSend = true }
            pump()
        }

        private fun pump() = synchronized(this) {
            if (!canSend || closed) return@synchronized
            val next = queue.pollFirst() ?: return@synchronized
            canSend = false
            sendPacket(CarbitWire.WRTE, localId, remoteId, next.second)
        }

        fun closedByRemote() {
            if (closed) return
            closed = true
            streams.remove(localId)
            onStreamClosed(this)
        }
    }

    // ------------------------------------------------------------------ services

    private fun onStreamOpen(stream: Stream) {
        if (stream.kind != Kind.DATA) return
        synchronized(frameLock) {
            dataStream = stream
            codecConfigSent = false
            waitingForKeyFrame = true
            pendingRequests = 0
            pullQueue.clear()
        }
        logger.i(TAG, "MIRROR data stream open; requesting keyframe")
        listener.requestKeyFrame()
    }

    private fun onStreamClosed(stream: Stream) {
        when (stream.kind) {
            Kind.DATA -> synchronized(frameLock) {
                // The car drops its video stream and reopens it ~20 s later (picture freezes): log what it last saw.
                logger.w(
                    TAG,
                    "car closed video stream: pending=$pendingRequests waitingKey=$waitingForKeyFrame lastFrame=${lastFrameBytes}B " +
                        "${System.currentTimeMillis() - lastFrameAtMs}ms ago",
                )
                if (dataStream === stream) dataStream = null
            }
            Kind.PXC -> if (stream.pxcChannel == CarbitWire.PXC_P2C_CHANNEL) heartbeat?.cancel(false)
            Kind.CONTROL -> Unit
        }
    }

    private fun onStreamData(stream: Stream, data: ByteArray) {
        when (stream.kind) {
            Kind.CONTROL, Kind.DATA -> {
                val messages = ArrayList<Pair<Int, ByteArray>>()
                stream.rx = CarbitWire.decodeMirror(stream.rx + data, messages)
                messages.forEach { (type, body) ->
                    if (stream.kind == Kind.CONTROL) onControl(stream, type, body) else onDataRequest(stream, type)
                }
            }
            Kind.PXC -> {
                val messages = ArrayList<CarbitWire.PxcMessage>()
                val rest = CarbitWire.decodePxc(stream.rx + data, messages)
                if (rest == null) logger.w(TAG, "PXC bad header on stream ${stream.localId}; dropping buffered bytes")
                stream.rx = rest ?: ByteArray(0)
                messages.forEach { onPxc(stream, it) }
            }
        }
    }

    private fun onControl(stream: Stream, type: Int, body: ByteArray) {
        if (type != CarbitWire.REQ_SCREEN_EVENT && type != CarbitWire.REQ_HEARTBEAT) {
            logger.d(TAG, "MIRROR ctrl 0x${type.toString(16)} len=${body.size}")
        }
        when (type) {
            CarbitWire.REQ_CONFIG_CAPTURE -> {
                val cfg = CarbitWire.parseCaptureConfig(body)
                if (cfg == null) {
                    logger.w(TAG, "Malformed CONFIG_CAPTURE body (${body.size} bytes)")
                    stream.write(CarbitWire.mirrorMessage(CarbitWire.RLY_UNSUPPORTED))
                    return
                }
                logger.i(TAG, "CONFIG_CAPTURE $cfg")
                val changed = cfg != config
                config = cfg
                if (changed) {
                    synchronized(frameLock) {
                        codecConfig = null
                        codecConfigSent = false
                        pullQueue.clear()
                    }
                    listener.onCaptureConfig(cfg)
                }
                stream.write(CarbitWire.captureConfigReply(cfg))
            }
            CarbitWire.REQ_SCREEN_EVENT -> when (val event = CarbitWire.parseScreenEvent(body)) {
                is CarbitWire.ScreenEvent.Touch -> listener.onTouch(event.action, event.x, event.y)
                is CarbitWire.ScreenEvent.Key -> {
                    logger.i(TAG, "car key ${event.code}")
                    listener.onKey(event.code)
                }
                null -> Unit
            }
            CarbitWire.REQ_GET_VERSION -> stream.write(CarbitWire.versionReply())
            CarbitWire.REQ_HEARTBEAT -> stream.write(CarbitWire.mirrorMessage(CarbitWire.RLY_HEARTBEAT))
            CarbitWire.REQ_DATA_START -> {
                val ok = listener.onStartVideo()
                stream.write(CarbitWire.mirrorMessage(if (ok) CarbitWire.RLY_DATA_START else CarbitWire.RLY_INIT_FAILED))
            }
            else -> stream.write(CarbitWire.mirrorMessage(CarbitWire.RLY_UNSUPPORTED))
        }
    }

    private fun onDataRequest(stream: Stream, type: Int) {
        if (type != CarbitWire.REQ_DATA_NEXT) {
            stream.write(CarbitWire.mirrorMessage(CarbitWire.RLY_UNSUPPORTED))
            return
        }
        statRequests.incrementAndGet()
        synchronized(frameLock) {
            val frame = pullQueue.pollFirst()
            if (frame != null) {
                sendFrameLocked(stream, frame)
                return
            }
            pendingRequests++
            val sentBefore = framesSent
            // Encoder idle (static screen): answer with an empty frame so the car keeps asking.
            runCatching {
                timers.schedule({
                    synchronized(frameLock) {
                        if (framesSent == sentBefore && pendingRequests > 0 && dataStream === stream) {
                            pendingRequests--
                            statEmpty.incrementAndGet()
                            stream.write(CarbitWire.NO_FRAME)
                        }
                    }
                }, ENCODER_STALL_MS, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun sendFrameLocked(stream: Stream, frame: ByteArray) {
        val sps = codecConfig
        if (!codecConfigSent && sps != null) {
            stream.write(CarbitWire.videoFrame(sps) + CarbitWire.videoFrame(frame))
            codecConfigSent = true
        } else {
            stream.write(CarbitWire.videoFrame(frame))
        }
        framesSent++
        lastFrameBytes = frame.size
        lastFrameAtMs = System.currentTimeMillis()
        statSent.incrementAndGet()
        logger.recordCarTxFrame()
    }

    private fun logStats() {
        val req = statRequests.getAndSet(0)
        val sent = statSent.getAndSet(0)
        val empty = statEmpty.getAndSet(0)
        val enc = statEncoded.getAndSet(0)
        val backlog = dataStream?.backlogAgeMs() ?: -1
        val rxAge = if (lastCarRxMs == 0L) -1 else System.currentTimeMillis() - lastCarRxMs
        logger.i(
            TAG,
            "stats 5s: requests=$req sent=$sent empty=$empty encoded=$enc pending=$pendingRequests " +
                "queued=${pullQueue.size} backlogMs=$backlog lastCarRxMs=$rxAge",
        )
    }

    private fun onPxc(stream: Stream, msg: CarbitWire.PxcMessage) {
        if (stream.pxcChannel == null) {
            // The first message on a PXC stream names its channel; acknowledge it with cmd + 1.
            stream.pxcChannel = msg.command
            logger.i(TAG, "PXC channel open 0x${msg.command.toString(16)} on stream ${stream.localId}")
            stream.write(CarbitWire.pxcMessage(msg.command + 1, extra = msg.extra))
            if (msg.command == CarbitWire.PXC_P2C_CHANNEL) {
                heartbeat?.cancel(false)
                heartbeat = runCatching {
                    timers.scheduleWithFixedDelay(
                        { if (!stream.closed) stream.write(CarbitWire.pxcMessage(CarbitWire.PXC_HEARTBEAT)) },
                        0, 1, TimeUnit.SECONDS,
                    )
                }.getOrNull()
            }
            return
        }
        if (stream.pxcChannel == CarbitWire.PXC_P2C_CHANNEL) return // replies to our heartbeats

        when (msg.command) {
            CarbitWire.PXC_CLIENT_INFO -> {
                runCatching { listener.onClientInfo(JSONObject(String(msg.body, Charsets.UTF_8))) }
                stream.write(CarbitWire.pxcMessage(msg.command + 1, clientInfoReply()))
            }
            CarbitWire.PXC_QUERY_GPS ->
                stream.write(CarbitWire.pxcMessage(msg.command + 1, listener.gpsJson().toString().toByteArray()))
            CarbitWire.PXC_CHECK_NETWORK -> stream.write(
                CarbitWire.pxcMessage(
                    msg.command + 1,
                    JSONObject().put("status", if (listener.isOnline()) 1 else 0).toString().toByteArray(),
                ),
            )
            else -> {
                if (msg.command != CarbitWire.PXC_HEARTBEAT) logger.d(TAG, "PXC C2P 0x${msg.command.toString(16)} len=${msg.body.size}")
                if (CarbitWire.pxcNeedsReply(msg.command)) stream.write(CarbitWire.pxcMessage(msg.command + 1))
            }
        }
    }

    private fun clientInfoReply(): ByteArray = JSONObject()
        .put("pxcVersion", "1.0.2")
        .put("phoneUUID", "drivebridge-" + Build.MODEL.replace(' ', '_'))
        .put("phoneBrand", Build.BRAND)
        .put("phoneModel", Build.MODEL)
        .put("phoneOsVersion", Build.VERSION.SDK_INT.toString())
        .put("phoneOs", "android")
        .put("token", 0)
        .put("supportH264IFrame", true)
        .toString().toByteArray()

    private fun ascii(bytes: ByteArray) = String(bytes, Charsets.US_ASCII)

    private companion object {
        const val TAG = "CarbitLink"
        const val MAX_PULL_QUEUE = 2
        const val MAX_PUSH_LAG_MS = 150L
        const val ENCODER_STALL_MS = 200L
        const val LINK_THREAD_PRIORITY = -8 // THREAD_PRIORITY_URGENT_DISPLAY, same as Saga Link
    }
}
