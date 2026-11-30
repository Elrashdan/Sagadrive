package dev.drivebridge.app.aa

import android.content.Context
import android.view.Surface
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.ConnectionStateHolder
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Broadcast bus that restarts the active Android Auto session whenever video/audio/TLS
 * settings change at runtime.
 */
object AaReconnectBus {
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun requestReconnect(reason: String) {
        _events.tryEmit(reason)
    }
}

class AndroidAutoServer(
    private val context: Context,
    private val identity: AaIdentity,
    private val connectionState: ConnectionStateHolder,
    private val logger: DiagnosticLogger,
) {
    private val videoDecoder = AaVideoDecoder(logger)
    private val audioPlayer = AaAudioPlayer(context, logger)
    private val micCapture = AaMicCapture(logger)
    private val reassembler = AaFragmentReassembler()
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "aa-writer").apply { isDaemon = true } }
    private val audioSessionIds = ConcurrentHashMap<Int, Int>()
    private val sessionLock = Any()
    private val sessionGeneration = AtomicLong(0L)

    private var sessionJob: Job? = null
    private var watchdogJob: Job? = null
    private var reconnectBusJob: Job? = null

    @Volatile
    private var activeSocket: Socket? = null
    @Volatile
    private var activeOutput: DataOutputStream? = null
    @Volatile
    private var activeTls: AaTlsChannel? = null
    @Volatile
    private var activeSurface: Surface? = null
    @Volatile
    private var lastVideoFrameMs: Long = 0L
    @Volatile
    private var lastRxMs: Long = 0L
    @Volatile
    private var lastKeepAlivePingMs: Long = 0L
    @Volatile
    private var videoSessionId: Int = 0
    @Volatile
    private var sessionConnected: Boolean = false

    @Volatile
    private var lastCodecConfig: ByteArray? = null
    @Volatile
    private var videoProjected: Boolean = true
    @Volatile
    private var videoFrameCount: Long = 0L
    @Volatile
    private var serverScope: CoroutineScope? = null

    /** true once the phone asked for service discovery (session live), false when it ends. */
    @Volatile
    var onSessionLiveChanged: ((Boolean) -> Unit)? = null
    private var resumeCheckJob: Job? = null

    fun attachVideoSurface(surface: Surface?, width: Int, height: Int) {
        activeSurface = surface
        if (surface != null) {
            videoDecoder.start(surface, width, height)
            // A fresh decoder needs SPS/PPS; the phone only sends them at stream start.
            lastCodecConfig?.let { videoDecoder.decodeFrame(it, System.nanoTime() / 1000L, isCodecConfig = true) }
        } else {
            videoDecoder.stop()
        }
    }

    /**
     * Dashboard shown → tell the phone the head unit took the screen (VIDEO_FOCUS_NATIVE) so it
     * pauses video. Back to Android Auto → VIDEO_FOCUS_PROJECTED so it resumes with a fresh keyframe.
     */
    fun setVideoProjected(projected: Boolean) {
        videoProjected = projected
        lastVideoFrameMs = System.currentTimeMillis()
        resumeCheckJob?.cancel()
        if (!sessionConnected) return
        sendVideoFocus(projected)
        if (!projected) return
        // Fallback if the phone does not resume video: ask again, then rebuild the session.
        val framesBefore = videoFrameCount
        resumeCheckJob = serverScope?.launch(Dispatchers.IO) {
            delay(4_000L)
            if (!videoProjected || videoFrameCount != framesBefore) return@launch
            logger.w("AndroidAutoServer", "No video 4s after returning to Android Auto — re-sending video focus")
            sendVideoFocus(true)
            delay(6_000L)
            if (!videoProjected || videoFrameCount != framesBefore) return@launch
            // Do not tear the session down here (that wedges the phone); just ask once more.
            logger.w("AndroidAutoServer", "Still no video after returning to Android Auto — asking again")
            sendVideoFocus(true)
        }
    }

    private fun sendVideoFocus(projected: Boolean) = sendEncrypted(
        AaChannels.VIDEO,
        false,
        AaMessageType.VIDEO_FOCUS_INDICATION,
        AaProtobuf.buildVideoFocusIndication(focusMode = if (projected) 1 else 2, unrequested = true),
    )

    fun start(
        scope: CoroutineScope,
        settingsProvider: suspend () -> AppSettings,
        locationProvider: () -> Pair<Double?, Double?> = { null to null },
    ) {
        stop()
        serverScope = scope
        reconnectBusJob = scope.launch(Dispatchers.IO) {
            AaReconnectBus.events.collect { reason ->
                logger.i("AndroidAutoServer", "Reconnect requested: $reason")
                closeCurrentTransport()
            }
        }

        sessionJob = scope.launch(Dispatchers.IO) {
            val reconnectDeadlineMs = 120_000L
            var linkLostSinceMs: Long? = null
            var attempt = 0

            while (isActive) {
                val settings = settingsProvider()
                audioPlayer.setAudioRoute(settings.audioRoute)

                connectionState.update {
                    it.copy(
                        phase = ConnectionPhase.CONNECTING,
                        detailAr = "جارٍ تجهيز هوية Android Auto…",
                        detailEn = "Preparing Android Auto identity…",
                    )
                }
                val idResult = identity.ensureReady()
                if (idResult !is IdentityLoadResult.Ready) {
                    val msgEn = when (idResult) {
                        is IdentityLoadResult.Missing -> if (idResult.downloadError != null)
                            "Connect to the internet once to finish setup (${idResult.downloadError})"
                        else
                            "Missing ${idResult.missingFiles.joinToString()} in ${idResult.expectedDir}"
                        is IdentityLoadResult.Invalid ->
                            "Invalid certificate/key: ${idResult.reason}"
                        else -> "Identity not ready"
                    }
                    val msgAr = when (idResult) {
                        is IdentityLoadResult.Missing -> if (idResult.downloadError != null)
                            "اتصل بالإنترنت مرة واحدة لإكمال الإعداد"
                        else
                            "ملفات الشهادة غير موجودة (${idResult.missingFiles.joinToString()}) داخل ${idResult.expectedDir}"
                        is IdentityLoadResult.Invalid ->
                            "شهادة أو مفتاح غير صالح: ${idResult.reason}"
                        else -> "الشهادة غير جاهزة"
                    }
                    connectionState.setPhase(
                        phase = ConnectionPhase.FAILED,
                        detailAr = msgAr,
                        detailEn = msgEn,
                        errorAr = msgAr,
                        errorEn = msgEn,
                    )
                    delay(4_000L)
                    continue
                }

                try {
                    attempt += 1
                    connectionState.update {
                        it.copy(
                            phase = ConnectionPhase.CONNECTING,
                            reconnectAttempt = attempt,
                            detailAr = "محاولة الاتصال بخادم Android Auto (${settings.aaHost}:${settings.aaPort})",
                            detailEn = "Connecting to Android Auto server (${settings.aaHost}:${settings.aaPort})",
                        )
                    }

                    runSingleSession(
                        scope = scope,
                        settings = settings,
                        idResult = idResult,
                        locationProvider = locationProvider,
                    )
                    linkLostSinceMs = null
                    attempt = 0
                    delay(RETRY_DELAY_MS) // session ended cleanly: short pause, then reconnect
                } catch (err: Throwable) {
                    resetSessionState(drainWriter = true)
                    if (!isActive) break

                    val now = System.currentTimeMillis()
                    if (linkLostSinceMs == null) {
                        linkLostSinceMs = now
                    }
                    val elapsedLost = now - linkLostSinceMs
                    val isRefused = err.message?.contains("ECONNREFUSED", ignoreCase = true) == true

                    logger.w("AndroidAutoServer", "Session ended (${err.javaClass.simpleName}): ${err.message}")

                    if (isRefused) {
                        connectionState.setPhase(
                            phase = ConnectionPhase.NEEDS_TAP,
                            detailAr = "افتح Android Auto واضغط Start head unit server ثم عد هنا.",
                            detailEn = "Open Android Auto and tap Start head unit server, then return here.",
                        )
                    } else {
                        connectionState.setPhase(
                            phase = ConnectionPhase.CONNECTING,
                            detailAr = "انقطع الاتصال — إعادة المحاولة التلقائية (${elapsedLost / 1000}ث / 120ث)",
                            detailEn = "Link lost — auto-reconnecting (${elapsedLost / 1000}s / 120s)",
                        )
                    }

                    if (attempt >= MAX_CONNECT_ATTEMPTS && !isRefused) {
                        // Like Saga Link: stop hammering the phone; the next car connection restarts this.
                        logger.w("AndroidAutoServer", "Android Auto did not answer after $attempt attempts — pausing")
                        connectionState.setPhase(
                            phase = ConnectionPhase.NEEDS_TAP,
                            detailAr = "Android Auto مش بيرد. افتح Android Auto ← القائمة ⋮ ← Stop ثم Start head unit server.",
                            detailEn = "Android Auto is not answering. Open Android Auto → ⋮ menu → Stop, then Start head unit server.",
                        )
                        break
                    }
                    if (elapsedLost >= reconnectDeadlineMs) {
                        connectionState.setPhase(
                            phase = ConnectionPhase.FAILED,
                            detailAr = "انتهت مهلة إعادة الاتصال (120 ثانية). تأكد من تشغيل Head Unit Server.",
                            detailEn = "Auto-reconnect timed out after 120s. Verify Head Unit Server is running.",
                            errorAr = err.message,
                            errorEn = err.message,
                        )
                        break
                    }
                    delay(RETRY_DELAY_MS)
                }
            }
        }
    }

    private fun runSingleSession(
        scope: CoroutineScope,
        settings: AppSettings,
        idResult: IdentityLoadResult.Ready,
        locationProvider: () -> Pair<Double?, Double?>,
    ) {
        // Guarantee any previous socket, TLS engine, and queued writer work are completely reset first.
        resetSessionState(drainWriter = true)
        val generation = sessionGeneration.incrementAndGet()

        val socket = Socket().apply {
            tcpNoDelay = true
            keepAlive = true
            // No SO_LINGER(0): an abortive RST close left the phone's head-unit server stuck on a dead
            // session, so every later connect ended in "Read timed out". Close normally (FIN) instead.
            runCatching { receiveBufferSize = 256 * 1024 }
            runCatching { sendBufferSize = 128 * 1024 }
            soTimeout = HANDSHAKE_READ_TIMEOUT_MS
        }

        try {
            socket.connect(InetSocketAddress(settings.aaHost, settings.aaPort), CONNECT_TIMEOUT_MS)
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())
            synchronized(sessionLock) {
                if (sessionGeneration.get() != generation) {
                    runCatching { socket.close() }
                    return
                }
                activeSocket = socket
                activeOutput = output
                reassembler.clear()
                audioSessionIds.clear()
                lastCodecConfig = null
                videoSessionId = 0
                videoFrameCount = 0L
            }

            connectionState.update { it.copy(aaServerReachable = true) }
            logger.i("AndroidAutoServer", "TCP connected to ${settings.aaHost}:${settings.aaPort} (keepAlive=true)")

            // 1. Version probe — aasdk ControlServiceChannel::sendVersionRequest uses MessageType::SPECIFIC (0x00), flags = 0x03
            val verPayload = AaFraming.packTypedPayload(
                AaMessageType.VERSION_REQUEST,
                AaProtobuf.buildVersionRequest(1, 6),
            )
            AaFraming.writeMessage(output, AaChannels.CONTROL, AaFrameFlags.SPECIFIC, verPayload)

            val verFrame = AaFraming.readFrame(input)
            val verMsg = AaFraming.unpackTypedPayload(verFrame.channelId, verFrame.flags, verFrame.payload)
            if (verMsg.messageType != AaMessageType.VERSION_RESPONSE) {
                throw IOException("Expected VERSION_RESPONSE, got 0x${verMsg.messageType.toString(16)}")
            }
            val (maj, min, status) = AaProtobuf.parseVersionResponse(verMsg.body)
            logger.i("AndroidAutoServer", "AA Version negotiated: $maj.$min (status=$status)")
            connectionState.update {
                it.copy(
                    detailAr = "تم الاتفاق على إصدار Android Auto ($maj.$min) — جارٍ تأمين TLS…",
                    detailEn = "AA version $maj.$min negotiated — establishing TLS…",
                )
            }

            // 2. TLS Handshake — fresh AaTlsChannel per session; aasdk ControlServiceChannel::sendHandshake uses MessageType::SPECIFIC (0x00)
            val tls = AaTlsChannel(idResult.sslContext, logger)
            synchronized(sessionLock) {
                activeTls = tls
            }
            tls.beginHandshake(
                role = settings.tlsRole,
                sendTlsRecord = { record ->
                    val packed = AaFraming.packTypedPayload(AaMessageType.SSL_HANDSHAKE, record)
                    AaFraming.writeMessage(output, AaChannels.CONTROL, AaFrameFlags.SPECIFIC, packed)
                },
                readTlsRecord = {
                    val f = AaFraming.readFrame(input)
                    val msg = AaFraming.unpackTypedPayload(f.channelId, f.flags, f.payload)
                    if (msg.messageType != AaMessageType.SSL_HANDSHAKE) {
                        throw IOException("Unexpected msg 0x${msg.messageType.toString(16)} during TLS")
                    }
                    msg.body
                },
            )

            // 3. Auth Complete — sent PLAIN with MessageType::SPECIFIC (aasdk ControlServiceChannel::sendAuthComplete); everything after is encrypted
            AaFraming.writeMessage(
                output,
                AaChannels.CONTROL,
                AaFrameFlags.SPECIFIC,
                AaFraming.packTypedPayload(AaMessageType.AUTH_COMPLETE, AaProtobuf.buildAuthComplete(0)),
            )

            // Switch to polling read timeout so idle periods (e.g., Dashboard mode with video paused)
            // trigger active keep-alive checks instead of tearing down a healthy TCP connection.
            socket.soTimeout = ACTIVE_READ_POLL_MS
            val now = System.currentTimeMillis()
            lastRxMs = now
            lastVideoFrameMs = now
            lastKeepAlivePingMs = now
            sessionConnected = true

            activeSurface?.let { surf ->
                videoDecoder.start(surf, settings.effectiveWidth, settings.effectiveHeight)
            }

            // Watchdog: bounce session if Android Auto stops sending video while projected.
            watchdogJob?.cancel()
            watchdogJob = scope.launch(Dispatchers.IO) {
                while (isActive && sessionConnected && sessionGeneration.get() == generation) {
                    delay(5_000L)
                    val idleVideoMs = System.currentTimeMillis() - lastVideoFrameMs
                    if (videoProjected && idleVideoMs > VIDEO_WATCHDOG_TIMEOUT_MS) {
                        logger.w("AndroidAutoServer", "Watchdog: no video frame for ${idleVideoMs}ms — reconnecting")
                        closeCurrentTransport()
                        break
                    }
                }
            }

            // 4. Main receive loop with graceful SocketTimeoutException keep-alive probing
            while (sessionConnected && !socket.isClosed && sessionGeneration.get() == generation) {
                val rawFrame = try {
                    AaFraming.readFrame(input)
                } catch (timeout: SocketTimeoutException) {
                    if (!sessionConnected || socket.isClosed || sessionGeneration.get() != generation) {
                        break
                    }
                    val currentMs = System.currentTimeMillis()
                    val idleRxMs = currentMs - lastRxMs
                    if (idleRxMs >= HARD_IDLE_TIMEOUT_MS) {
                        throw SocketTimeoutException("No AA frames received for ${idleRxMs}ms")
                    }
                    if (idleRxMs >= KEEPALIVE_PING_INTERVAL_MS &&
                        (currentMs - lastKeepAlivePingMs) >= KEEPALIVE_PING_INTERVAL_MS
                    ) {
                        lastKeepAlivePingMs = currentMs
                        logger.d("AndroidAutoServer", "Idle ${idleRxMs}ms — sending keep-alive PING_REQUEST")
                        sendEncrypted(
                            AaChannels.CONTROL,
                            false,
                            AaMessageType.PING_REQUEST,
                            AaProtobuf.buildPingRequest(currentMs),
                        )
                    }
                    continue
                }

                lastRxMs = System.currentTimeMillis()
                val plainChunk = if (rawFrame.isEncrypted) tls.decrypt(rawFrame.payload) else rawFrame.payload
                val fullPayload = reassembler.accept(rawFrame, plainChunk) ?: continue
                val msg = AaFraming.unpackTypedPayload(rawFrame.channelId, rawFrame.flags, fullPayload)
                handleIncomingMessage(scope, msg, settings, locationProvider)
            }
        } finally {
            runCatching { socket.close() }
            resetSessionState(expectedGeneration = generation, drainWriter = true)
        }
    }

    private fun handleIncomingMessage(
        scope: CoroutineScope,
        msg: AaMessage,
        settings: AppSettings,
        locationProvider: () -> Pair<Double?, Double?>,
    ) {
        when (msg.channelId) {
            AaChannels.CONTROL -> handleControlMessage(msg, settings)
            AaChannels.VIDEO -> handleVideoMessage(msg)
            AaChannels.MEDIA_AUDIO,
            AaChannels.GUIDANCE_AUDIO,
            AaChannels.SYSTEM_AUDIO -> handleAudioMessage(msg)
            AaChannels.MICROPHONE -> handleMicrophoneMessage(scope, msg)
            AaChannels.INPUT -> handleInputMessage(msg)
            AaChannels.SENSOR -> handleSensorMessage(msg, locationProvider)
        }
    }

    private fun handleControlMessage(msg: AaMessage, settings: AppSettings) {
        // Every Channel-0 message in aasdk ControlServiceChannel uses MessageType::SPECIFIC (isControl = false).
        when (msg.messageType) {
            AaMessageType.SERVICE_DISCOVERY_REQUEST -> {
                logger.i("AndroidAutoServer", "Responding to ServiceDiscoveryRequest")
                sendEncrypted(
                    AaChannels.CONTROL,
                    false,
                    AaMessageType.SERVICE_DISCOVERY_RESPONSE,
                    AaServiceDiscovery.buildResponse(settings),
                )
                connectionState.setPhase(
                    phase = ConnectionPhase.CONNECTED,
                    detailAr = "تم الربط مع Android Auto بنجاح",
                    detailEn = "Android Auto session active",
                )
                runCatching { onSessionLiveChanged?.invoke(true) }
            }
            AaMessageType.PING_REQUEST -> {
                val ts = AaProtobuf.parsePingTimestamp(msg.body)
                sendEncrypted(
                    AaChannels.CONTROL,
                    false,
                    AaMessageType.PING_RESPONSE,
                    AaProtobuf.buildPingResponse(ts),
                )
            }
            AaMessageType.AUDIO_FOCUS_REQUEST -> {
                sendEncrypted(
                    AaChannels.CONTROL,
                    false,
                    AaMessageType.AUDIO_FOCUS_NOTIFICATION,
                    AaProtobuf.buildAudioFocusNotification(1, false),
                )
            }
            AaMessageType.NAV_FOCUS_REQUEST -> {
                sendEncrypted(
                    AaChannels.CONTROL,
                    false,
                    AaMessageType.NAV_FOCUS_NOTIFICATION,
                    AaProtobuf.buildNavFocusNotification(2),
                )
            }
            AaMessageType.SHUTDOWN_REQUEST -> {
                logger.i("AndroidAutoServer", "Received ShutdownRequest from phone")
                sendEncrypted(
                    AaChannels.CONTROL,
                    false,
                    AaMessageType.SHUTDOWN_RESPONSE,
                    AaProtobuf.buildShutdownResponse(),
                )
                writer.execute { closeCurrentTransport() } // after the response is written
            }
        }
    }

    private fun handleVideoMessage(msg: AaMessage) {
        when (msg.messageType) {
            AaMessageType.CHANNEL_OPEN_REQUEST -> {
                sendEncrypted(
                    AaChannels.VIDEO,
                    true,
                    AaMessageType.CHANNEL_OPEN_RESPONSE,
                    AaProtobuf.buildChannelOpenResponse(0),
                )
            }
            AaMessageType.MEDIA_SETUP_REQUEST -> {
                sendEncrypted(
                    AaChannels.VIDEO,
                    false,
                    AaMessageType.MEDIA_SETUP_RESPONSE,
                    AaProtobuf.buildMediaSetupResponse(status = 2, maxUnacked = 1, configIndex = 0),
                )
                sendEncrypted(
                    AaChannels.VIDEO,
                    false,
                    AaMessageType.VIDEO_FOCUS_INDICATION,
                    AaProtobuf.buildVideoFocusIndication(focusMode = if (videoProjected) 1 else 2, unrequested = false),
                )
            }
            AaMessageType.VIDEO_FOCUS_REQUEST -> {
                sendEncrypted(
                    AaChannels.VIDEO,
                    false,
                    AaMessageType.VIDEO_FOCUS_INDICATION,
                    AaProtobuf.buildVideoFocusIndication(focusMode = if (videoProjected) 1 else 2, unrequested = false),
                )
            }
            AaMessageType.MEDIA_START_INDICATION -> {
                videoSessionId = AaProtobuf.parseMediaStartSessionId(msg.body)
                lastVideoFrameMs = System.currentTimeMillis()
                logger.i("AndroidAutoServer", "Video stream started (session=$videoSessionId)")
            }
            AaMessageType.MEDIA_DATA_WITH_TIMESTAMP -> {
                if (msg.body.size > 8) {
                    val ts = readBigEndianLong(msg.body, 0)
                    val h264 = msg.body.copyOfRange(8, msg.body.size)
                    lastVideoFrameMs = System.currentTimeMillis(); videoFrameCount++
                    videoDecoder.decodeFrame(h264, ts)
                    sendEncrypted(
                        AaChannels.VIDEO,
                        false,
                        AaMessageType.MEDIA_ACK,
                        AaProtobuf.buildMediaAck(videoSessionId, 1),
                    )
                }
            }
            AaMessageType.MEDIA_DATA -> {
                // 0x0001 = MEDIA_MESSAGE_CODEC_CONFIG (SPS/PPS), not a picture
                lastVideoFrameMs = System.currentTimeMillis()
                lastCodecConfig = msg.body
                videoDecoder.decodeFrame(msg.body, System.nanoTime() / 1000L, isCodecConfig = true)
                sendEncrypted(
                    AaChannels.VIDEO,
                    false,
                    AaMessageType.MEDIA_ACK,
                    AaProtobuf.buildMediaAck(videoSessionId, 1),
                )
            }
        }
    }

    private fun handleAudioMessage(msg: AaMessage) {
        when (msg.messageType) {
            AaMessageType.CHANNEL_OPEN_REQUEST -> {
                sendEncrypted(
                    msg.channelId,
                    true,
                    AaMessageType.CHANNEL_OPEN_RESPONSE,
                    AaProtobuf.buildChannelOpenResponse(0),
                )
            }
            AaMessageType.MEDIA_SETUP_REQUEST -> {
                sendEncrypted(
                    msg.channelId,
                    false,
                    AaMessageType.MEDIA_SETUP_RESPONSE,
                    AaProtobuf.buildMediaSetupResponse(status = 2, maxUnacked = 2, configIndex = 0),
                )
            }
            AaMessageType.MEDIA_START_INDICATION -> {
                audioSessionIds[msg.channelId] = AaProtobuf.parseMediaStartSessionId(msg.body)
            }
            AaMessageType.MEDIA_DATA_WITH_TIMESTAMP -> {
                if (msg.body.size > 8) {
                    audioPlayer.writePcm(msg.channelId, msg.body.copyOfRange(8, msg.body.size))
                }
                ackAudio(msg.channelId)
            }
            AaMessageType.MEDIA_DATA -> {
                audioPlayer.writePcm(msg.channelId, msg.body)
                ackAudio(msg.channelId)
            }
        }
    }

    // Without an ACK per packet the phone stops sending audio after max_unacked packets.
    private fun ackAudio(channelId: Int) {
        sendEncrypted(
            channelId,
            false,
            AaMessageType.MEDIA_ACK,
            AaProtobuf.buildMediaAck(audioSessionIds[channelId] ?: 0, 1),
        )
    }

    private fun handleMicrophoneMessage(scope: CoroutineScope, msg: AaMessage) {
        when (msg.messageType) {
            AaMessageType.CHANNEL_OPEN_REQUEST -> {
                sendEncrypted(
                    AaChannels.MICROPHONE,
                    true,
                    AaMessageType.CHANNEL_OPEN_RESPONSE,
                    AaProtobuf.buildChannelOpenResponse(0),
                )
            }
            AaMessageType.MEDIA_MIC_REQUEST -> {
                val fields = ProtobufReader(msg.body).readAllFields()
                val openMic = fields.firstOrNull { it.fieldNumber == 1 }?.varint == 1L
                sendEncrypted(
                    AaChannels.MICROPHONE,
                    false,
                    AaMessageType.MEDIA_MIC_RESPONSE,
                    AaProtobuf.buildChannelOpenResponse(0),
                )
                if (openMic) {
                    micCapture.start(scope) { pcm ->
                        // aasdk sendMediaSourceWithTimestampIndication: MEDIA_MESSAGE_DATA + 8-byte timestamp (µs)
                        val tsUs = System.nanoTime() / 1000L
                        val body = ByteArray(8 + pcm.size)
                        for (i in 0 until 8) body[i] = (tsUs ushr (56 - 8 * i)).toByte()
                        System.arraycopy(pcm, 0, body, 8, pcm.size)
                        sendEncrypted(AaChannels.MICROPHONE, false, AaMessageType.MEDIA_DATA_WITH_TIMESTAMP, body)
                    }
                } else {
                    micCapture.stop()
                }
            }
        }
    }

    private fun handleInputMessage(msg: AaMessage) {
        when (msg.messageType) {
            AaMessageType.CHANNEL_OPEN_REQUEST -> {
                sendEncrypted(
                    AaChannels.INPUT,
                    true,
                    AaMessageType.CHANNEL_OPEN_RESPONSE,
                    AaProtobuf.buildChannelOpenResponse(0),
                )
            }
            AaMessageType.INPUT_BINDING_REQUEST -> {
                sendEncrypted(
                    AaChannels.INPUT,
                    false,
                    AaMessageType.INPUT_BINDING_RESPONSE,
                    AaProtobuf.buildInputBindingResponse(0),
                )
            }
        }
    }

    private fun handleSensorMessage(
        msg: AaMessage,
        locationProvider: () -> Pair<Double?, Double?>,
    ) {
        when (msg.messageType) {
            AaMessageType.CHANNEL_OPEN_REQUEST -> {
                sendEncrypted(
                    AaChannels.SENSOR,
                    true,
                    AaMessageType.CHANNEL_OPEN_RESPONSE,
                    AaProtobuf.buildChannelOpenResponse(0),
                )
            }
            AaMessageType.SENSOR_START_REQUEST -> {
                sendEncrypted(
                    AaChannels.SENSOR,
                    false,
                    AaMessageType.SENSOR_START_RESPONSE,
                    AaProtobuf.buildSensorStartResponse(0),
                )
                val (lat, lng) = locationProvider()
                val isNight = NightModeCalculator.isNightNow(lat, lng)
                sendEncrypted(
                    AaChannels.SENSOR,
                    false,
                    AaMessageType.SENSOR_EVENT_INDICATION,
                    AaProtobuf.buildNightModeSensorEvent(isNight),
                )
                sendEncrypted(
                    AaChannels.SENSOR,
                    false,
                    AaMessageType.SENSOR_EVENT_INDICATION,
                    AaProtobuf.buildDrivingStatusSensorEvent(0),
                )
            }
        }
    }

    fun sendTouch(x: Int, y: Int, action: Int) {
        if (!sessionConnected) return
        val body = AaProtobuf.buildTouchEventIndication(x, y, action)
        sendEncrypted(AaChannels.INPUT, false, AaMessageType.INPUT_EVENT_INDICATION, body)
    }

    fun sendNightMode(isNight: Boolean) {
        if (!sessionConnected) return
        sendEncrypted(
            AaChannels.SENSOR,
            false,
            AaMessageType.SENSOR_EVENT_INDICATION,
            AaProtobuf.buildNightModeSensorEvent(isNight),
        )
    }

    /**
     * Queues the message on one writer thread so TLS encrypt + socket write always happen in
     * the same order (out-of-order records break the session) and never on the main thread.
     */
    private fun sendEncrypted(
        channelId: Int,
        isControl: Boolean,
        messageType: Int,
        body: ByteArray,
    ) {
        val gen: Long
        val output: DataOutputStream
        val tls: AaTlsChannel
        synchronized(sessionLock) {
            gen = sessionGeneration.get()
            output = activeOutput ?: return
            tls = activeTls ?: return
        }
        val packed = AaFraming.packTypedPayload(messageType, body)
        val flags = if (isControl) AaFrameFlags.CONTROL else AaFrameFlags.SPECIFIC
        writer.execute {
            if (sessionGeneration.get() != gen || activeOutput !== output || activeTls !== tls) {
                return@execute
            }
            runCatching {
                AaFraming.writeMessage(output, channelId, flags, packed, tls::encrypt)
            }.onFailure { err ->
                logger.w("AndroidAutoServer", "Send encrypted failed ch=$channelId: ${err.message} — closing session to reconnect")
                closeCurrentTransport()
            }
        }
    }

    private fun closeCurrentTransport() {
        resetSessionState(drainWriter = false)
    }

    /**
     * Deterministically tears down the active socket, invalidates/closes the TLS engine, clears
     * frame/audio session state, and optionally drains any in-flight aa-writer task before a new
     * session starts so stale TLS state can never leak across reconnects.
     */
    private fun resetSessionState(
        expectedGeneration: Long? = null,
        drainWriter: Boolean = false,
    ) {
        val tlsToClose: AaTlsChannel?
        val socketToClose: Socket?
        var wasLive = false
        var liveOutput: DataOutputStream? = null
        synchronized(sessionLock) {
            if (expectedGeneration != null && sessionGeneration.get() != expectedGeneration) {
                tlsToClose = null
                socketToClose = null
            } else {
                wasLive = sessionConnected
                liveOutput = activeOutput
                sessionGeneration.incrementAndGet()
                sessionConnected = false
                watchdogJob?.cancel()
                watchdogJob = null
                resumeCheckJob?.cancel()
                resumeCheckJob = null
                tlsToClose = activeTls
                activeTls = null
                socketToClose = activeSocket
                activeSocket = null
                activeOutput = null
                reassembler.clear()
                audioSessionIds.clear()
                lastCodecConfig = null
                videoSessionId = 0
                videoFrameCount = 0L
            }
        }

        if (socketToClose != null || tlsToClose != null) {
            micCapture.stop()
        }

        // Say goodbye before closing a live session (what Saga Link does). Without this the phone's
        // head-unit server keeps the dead session and refuses every new connection.
        val out = liveOutput
        if (wasLive && out != null && tlsToClose != null && Thread.currentThread().name != "aa-writer") {
            runCatching {
                val packed = AaFraming.packTypedPayload(AaMessageType.SHUTDOWN_REQUEST, AaProtobuf.buildShutdownRequest())
                writer.submit {
                    AaFraming.writeMessage(out, AaChannels.CONTROL, AaFrameFlags.SPECIFIC, packed, tlsToClose::encrypt)
                }.get(500, TimeUnit.MILLISECONDS)
                Thread.sleep(250)
                logger.i("AndroidAutoServer", "Sent ShutdownRequest before closing the session")
            }.onFailure { logger.w("AndroidAutoServer", "ShutdownRequest not sent: ${it.message}") }
        }
        if (wasLive) runCatching { onSessionLiveChanged?.invoke(false) }

        // Close socket first to unblock any pending readFrame() or write() immediately.
        if (socketToClose != null) {
            runCatching { socketToClose.shutdownInput() }
            runCatching { socketToClose.shutdownOutput() }
            runCatching { socketToClose.close() }
        }

        // Wait for any in-flight writer lambda (which now sees the bumped generation) to exit
        // before returning to the reconnect loop, unless we are on the writer thread itself.
        if (drainWriter && Thread.currentThread().name != "aa-writer") {
            val barrier = CountDownLatch(1)
            runCatching {
                writer.execute { barrier.countDown() }
                barrier.await(WRITER_DRAIN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }
        }

        tlsToClose?.close()
    }

    fun stop() {
        reconnectBusJob?.cancel()
        reconnectBusJob = null
        sessionJob?.cancel()
        sessionJob = null
        resetSessionState(drainWriter = true)
        videoDecoder.stop()
        audioPlayer.stopAll()
        connectionState.update { it.copy(aaServerReachable = false) }
    }

    private fun readBigEndianLong(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 8) {
            value = (value shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        return value
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 4_000
        // Same as Saga Link: give the phone 15 s to answer, try 8 times, never abort a live session early.
        const val HANDSHAKE_READ_TIMEOUT_MS = 15_000
        const val ACTIVE_READ_POLL_MS = 5_000
        const val KEEPALIVE_PING_INTERVAL_MS = 10_000L
        const val HARD_IDLE_TIMEOUT_MS = 60_000L
        const val VIDEO_WATCHDOG_TIMEOUT_MS = 90_000L
        const val WRITER_DRAIN_TIMEOUT_MS = 1_000L
        const val MAX_CONNECT_ATTEMPTS = 8
        const val RETRY_DELAY_MS = 2_000L
    }
}
