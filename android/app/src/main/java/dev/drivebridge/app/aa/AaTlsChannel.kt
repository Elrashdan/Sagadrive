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

    fun beginHandshake(
        role: TlsRole,
        sendTlsRecord: (ByteArray) -> Unit,
        readTlsRecord: () -> ByteArray,
    ) {
        val order = when (role) {
            TlsRole.CLIENT -> listOf(true)
            TlsRole.SERVER -> listOf(false)
            TlsRole.AUTO -> listOf(true, false)
        }

        var lastError: Throwable? = null
        for (useClientMode in order) {
            try {
                logger.i("AaTls", "Starting TLS handshake as ${if (useClientMode) "CLIENT" else "SERVER"}")
                performHandshake(useClientMode, sendTlsRecord, readTlsRecord)
                activeClientMode = useClientMode
                logger.i("AaTls", "TLS handshake completed (${if (useClientMode) "CLIENT" else "SERVER"})")
                return
            } catch (err: Throwable) {
                lastError = err
                logger.w("AaTls", "TLS handshake (${if (useClientMode) "CLIENT" else "SERVER"}) failed: ${err.message}")
                close()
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
            if (!useClientMode) {
                needClientAuth = false
                wantClientAuth = false
            }
            beginHandshake()
        }
        engine = sslEngine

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
                    myNet.clear()
                    val res = sslEngine.wrap(emptyApp, myNet)
                    hsStatus = res.handshakeStatus
                    if (res.status == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                        myNet = ByteBuffer.allocate(sslEngine.session.packetBufferSize.coerceAtLeast(myNet.capacity() * 2))
                    } else if (res.bytesProduced() > 0) {
                        myNet.flip()
                        val bytes = ByteArray(myNet.remaining())
                        myNet.get(bytes)
                        sendTlsRecord(bytes)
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
                            val combined = ByteArray(peerNet.remaining() + more.size)
                            val rem = peerNet.remaining()
                            peerNet.get(combined, 0, rem)
                            System.arraycopy(more, 0, combined, rem, more.size)
                            peerNet = ByteBuffer.wrap(combined)
                        }
                        SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                            peerApp = ByteBuffer.allocate(sslEngine.session.applicationBufferSize.coerceAtLeast(peerApp.capacity() * 2))
                        }
                        SSLEngineResult.Status.CLOSED -> throw IOException("TLS peer closed during handshake")
                        SSLEngineResult.Status.OK -> Unit
                    }
                }

                SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                    var task = sslEngine.delegatedTask
                    while (task != null) {
                        task.run()
                        task = sslEngine.delegatedTask
                    }
                    hsStatus = sslEngine.handshakeStatus
                }

                else -> break
            }
        }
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
        val src = ByteBuffer.wrap(cipher)
        val outStream = ByteArrayOutputStream(cipher.size)
        var dst = ByteBuffer.allocate(sslEngine.session.applicationBufferSize.coerceAtLeast(cipher.size + 512))
        while (src.hasRemaining()) {
            dst.clear()
            val res = sslEngine.unwrap(src, dst)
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
                SSLEngineResult.Status.BUFFER_UNDERFLOW -> break
                SSLEngineResult.Status.CLOSED -> throw IOException("TLS closed by peer")
            }
        }
        return outStream.toByteArray()
    }

    fun close() {
        runCatching { engine?.closeOutbound() }
        engine = null
    }
}
