package dev.drivebridge.app.aa

import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.TlsRole
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult

/**
 * SSLEngine-based TLS tunnel operating inside Android Auto framed SSL_HANDSHAKE (0x0003)
 * and FLAG_ENCRYPTED packets. Supports trying client/server role with fallback.
 */
class AaTlsChannel(
    private val sslContext: SSLContext,
    private val logger: DiagnosticLogger,
) {
    private var engine: SSLEngine? = null
    private var activeClientMode: Boolean = true
    private var pendingCipher: ByteArray = ByteArray(0)

    fun beginHandshake(
        role: TlsRole,
        sendTlsRecord: (ByteArray) -> Unit,
        readTlsRecord: () -> ByteArray,
    ) {
        // Per opencardev/aasdk SSLWrapper.cpp (TLS_client_method + SSL_set_connect_state),
        // the head unit acts as TLS CLIENT presenting headunit.crt during mutual TLS.
        val order = when (role) {
            TlsRole.CLIENT -> listOf(true)
            TlsRole.SERVER -> listOf(false)
            TlsRole.AUTO -> listOf(true, false)
        }

        var lastError: Throwable? = null
        for (useClientMode in order) {
            var sentAnyBytes = false
            try {
                logger.i("AaTls", "Starting TLS handshake as ${if (useClientMode) "CLIENT" else "SERVER"}")
                performHandshake(
                    useClientMode = useClientMode,
                    sendTlsRecord = { bytes ->
                        sentAnyBytes = true
                        sendTlsRecord(bytes)
                    },
                    readTlsRecord = readTlsRecord,
                )
                activeClientMode = useClientMode
                logger.i("AaTls", "TLS handshake completed (${if (useClientMode) "CLIENT" else "SERVER"})")
                engine?.session?.let { logger.i("AaTls", "TLS session: ${it.protocol} ${it.cipherSuite}; phone certificate: ${runCatching { (it.peerCertificates.firstOrNull() as? java.security.cert.X509Certificate)?.subjectX500Principal?.name }.getOrNull() ?: "none"}") }
                return
            } catch (err: Throwable) {
                lastError = err
                logger.w("AaTls", "TLS handshake (${if (useClientMode) "CLIENT" else "SERVER"}) failed: ${err.message}")
                // The whole cause chain: a "bad_certificate" / "certificate_unknown" alert or a closed link right
                // after our certificate went out means the phone refused the head-unit certificate.
                logger.w("AaTls", "TLS failure detail: ${causeChain(err)}")
                close()
                // Cannot cleanly flip TLS role on the same TCP socket after bytes were already sent.
                if (sentAnyBytes) break
            }
        }
        throw IOException("AA TLS handshake failed: ${lastError?.message}", lastError)
    }

    private fun performHandshake(
        useClientMode: Boolean,
        sendTlsRecord: (ByteArray) -> Unit,
        readTlsRecord: () -> ByteArray,
    ) {
        val sslEngine = sslContext.createSSLEngine().apply {
            this.useClientMode = useClientMode
            // Pin TLSv1.2 so Android 15/16 Conscrypt does not offer TLSv1.3 to AA Head Unit Server.
            if (supportedProtocols.contains("TLSv1.2")) {
                enabledProtocols = arrayOf("TLSv1.2")
            }
            if (!useClientMode) {
                needClientAuth = false
                wantClientAuth = false
            }
            beginHandshake()
        }
        engine = sslEngine
        pendingCipher = ByteArray(0)

        val appBufSize = sslEngine.session.applicationBufferSize.coerceAtLeast(16384)
        val pktBufSize = sslEngine.session.packetBufferSize.coerceAtLeast(16384)
        val emptyApp = ByteBuffer.allocate(0)
        var peerNet = ByteBuffer.allocate(pktBufSize)
        peerNet.flip()
        var peerApp = ByteBuffer.allocate(appBufSize)
        var myNet = ByteBuffer.allocate(pktBufSize)

        var hsStatus = sslEngine.handshakeStatus
        var steps = 0
        while (hsStatus != SSLEngineResult.HandshakeStatus.FINISHED &&
            hsStatus != SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING
        ) {
            if (++steps > 64) {
                throw IOException("TLS handshake exceeded step limit")
            }
            when (hsStatus) {
                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    // Coalesce consecutive NEED_WRAP records into one SSL_HANDSHAKE frame (matching aasdk Cryptor).
                    val flight = ByteArrayOutputStream()
                    while (hsStatus == SSLEngineResult.HandshakeStatus.NEED_WRAP) {
                        myNet.clear()
                        val res = sslEngine.wrap(emptyApp, myNet)
                        hsStatus = res.handshakeStatus
                        when (res.status) {
                            SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                                myNet = ByteBuffer.allocate(
                                    sslEngine.session.packetBufferSize.coerceAtLeast(myNet.capacity() * 2),
                                )
                            }
                            SSLEngineResult.Status.CLOSED -> {
                                throw IOException("TLS engine closed while wrapping handshake")
                            }
                            else -> {
                                if (res.bytesProduced() > 0) {
                                    myNet.flip()
                                    val bytes = ByteArray(myNet.remaining())
                                    myNet.get(bytes)
                                    flight.write(bytes)
                                }
                                if (hsStatus == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                                    hsStatus = runDelegatedTasks(sslEngine)
                                }
                            }
                        }
                    }
                    val outBytes = flight.toByteArray()
                    if (outBytes.isNotEmpty()) {
                        sendTlsRecord(outBytes)
                    }
                }

                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    if (!peerNet.hasRemaining()) {
                        val incoming = readTlsRecord()
                        peerNet = ByteBuffer.wrap(incoming)
                    }
                    peerApp.clear()
                    val res = sslEngine.unwrap(peerNet, peerApp)
                    hsStatus = res.handshakeStatus
                    when (res.status) {
                        SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                            val more = readTlsRecord()
                            val rem = peerNet.remaining()
                            val combined = ByteArray(rem + more.size)
                            peerNet.get(combined, 0, rem)
                            System.arraycopy(more, 0, combined, rem, more.size)
                            peerNet = ByteBuffer.wrap(combined)
                        }
                        SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                            peerApp = ByteBuffer.allocate(
                                sslEngine.session.applicationBufferSize.coerceAtLeast(peerApp.capacity() * 2),
                            )
                        }
                        SSLEngineResult.Status.CLOSED -> throw IOException("TLS peer closed during handshake")
                        SSLEngineResult.Status.OK -> Unit
                    }
                }

                SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                    hsStatus = runDelegatedTasks(sslEngine)
                }

                else -> break
            }
        }
    }

    private fun causeChain(err: Throwable): String = generateSequence(err) { it.cause.takeIf { c -> c !== it } }
        .take(5)
        .joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" }

    private fun runDelegatedTasks(sslEngine: SSLEngine): SSLEngineResult.HandshakeStatus {
        var task = sslEngine.delegatedTask
        while (task != null) {
            task.run()
            task = sslEngine.delegatedTask
        }
        return sslEngine.handshakeStatus
    }

    @Synchronized
    fun encrypt(plain: ByteArray): ByteArray {
        val sslEngine = engine ?: return plain
        val src = ByteBuffer.wrap(plain)
        val outStream = ByteArrayOutputStream(plain.size + 256)
        var dst = ByteBuffer.allocate(sslEngine.session.packetBufferSize.coerceAtLeast(plain.size + 512))
        while (src.hasRemaining()) {
            dst.clear()
            val res = sslEngine.wrap(src, dst)
            when (res.status) {
                SSLEngineResult.Status.OK -> {
                    dst.flip()
                    val chunk = ByteArray(dst.remaining())
                    dst.get(chunk)
                    outStream.write(chunk)
                }
                SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                    dst = ByteBuffer.allocate(dst.capacity() * 2)
                }
                else -> throw IOException("TLS encrypt failed: ${res.status}")
            }
        }
        return outStream.toByteArray()
    }

    @Synchronized
    fun decrypt(cipher: ByteArray): ByteArray {
        val sslEngine = engine ?: return cipher
        val input = if (pendingCipher.isEmpty()) {
            cipher
        } else {
            ByteArray(pendingCipher.size + cipher.size).also {
                System.arraycopy(pendingCipher, 0, it, 0, pendingCipher.size)
                System.arraycopy(cipher, 0, it, pendingCipher.size, cipher.size)
            }
        }
        pendingCipher = ByteArray(0)

        val src = ByteBuffer.wrap(input)
        val outStream = ByteArrayOutputStream(input.size)
        var dst = ByteBuffer.allocate(sslEngine.session.applicationBufferSize.coerceAtLeast(input.size + 512))
        while (src.hasRemaining()) {
            dst.clear()
            val res = sslEngine.unwrap(src, dst)
            when (res.status) {
                SSLEngineResult.Status.OK -> {
                    dst.flip()
                    val chunk = ByteArray(dst.remaining())
                    dst.get(chunk)
                    outStream.write(chunk)
                    if (res.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                        runDelegatedTasks(sslEngine)
                    }
                }
                SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                    dst = ByteBuffer.allocate(dst.capacity() * 2)
                }
                SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                    val rem = src.remaining()
                    if (rem > 0) {
                        pendingCipher = ByteArray(rem).also { src.get(it) }
                    }
                    break
                }
                SSLEngineResult.Status.CLOSED -> throw IOException("TLS closed by peer")
            }
        }
        return outStream.toByteArray()
    }

    @Synchronized
    fun close() {
        val sslEngine = engine
        engine = null
        pendingCipher = ByteArray(0)
        if (sslEngine != null) {
            runCatching { sslEngine.session?.invalidate() }
            runCatching { sslEngine.closeOutbound() }
            runCatching { sslEngine.closeInbound() }
        }
    }
}
