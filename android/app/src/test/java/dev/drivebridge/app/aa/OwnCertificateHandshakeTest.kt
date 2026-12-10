package dev.drivebridge.app.aa

import app.cash.paparazzi.Paparazzi
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.TlsRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * SIMULATION of the phone side of the Android Auto TLS handshake with Dashvia's own certificate.
 * Our real [AaTlsChannel] (TLS client, like the car) talks to a local TLS server that plays the phone and
 * demands a client certificate, as Android Auto does. Two phones are simulated:
 * 1. one that accepts any head-unit certificate -> must connect;
 * 2. one that only accepts head units signed by its own root (like a phone that checks the signer) -> must refuse.
 * What the real phone does is NOT known here; only the car test answers that. This shows that our side works
 * with the own certificate, and what the log looks like in each case.
 */
class OwnCertificateHandshakeTest {
    @get:Rule
    val paparazzi = Paparazzi(environment = dev.drivebridge.app.snap.snapEnvironment()) // only for an Android Context

    private fun keyStoreOf(pem: OwnCertificate.Pem): KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null, null)
        val certs = AaIdentity.parseCertificates(pem.certificate)
        setKeyEntry("k", AaIdentity.parsePrivateKey(pem.privateKey), CharArray(0), certs.toTypedArray())
    }

    /** The car side, built like [AaIdentity.load] builds it. */
    private fun headUnitContext(pem: OwnCertificate.Pem): SSLContext {
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStoreOf(pem), CharArray(0)) }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLSv1.2").apply { init(kmf.keyManagers, arrayOf<TrustManager>(trustAll), null) }
    }

    private class PhoneResult(val handshakeError: Throwable?, val clientCertSubject: String?, val received: String?)

    /** Runs the simulated phone and our AaTlsChannel against each other; returns what the phone saw. */
    private fun connect(phoneTrust: TrustManager, logs: MutableList<String>): Pair<PhoneResult, Throwable?> {
        val phoneIdentity = OwnCertificate.generate()
        val phoneKmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStoreOf(phoneIdentity), CharArray(0)) }
        val phoneCtx = SSLContext.getInstance("TLSv1.2").apply { init(phoneKmf.keyManagers, arrayOf(phoneTrust), null) }
        val server = phoneCtx.serverSocketFactory.createServerSocket(0, 1, InetAddress.getLoopbackAddress()) as SSLServerSocket
        server.needClientAuth = true // Android Auto asks the head unit for its certificate
        server.enabledProtocols = arrayOf("TLSv1.2")
        val pool = Executors.newSingleThreadExecutor()
        val phone = pool.submit<PhoneResult> {
            (server.accept() as SSLSocket).use { s ->
                try {
                    s.startHandshake()
                    val subject = (s.session.peerCertificates.first() as X509Certificate).subjectX500Principal.name
                    val buf = ByteArray(64)
                    val n = s.inputStream.read(buf)
                    PhoneResult(null, subject, String(buf, 0, n))
                } catch (e: IOException) {
                    PhoneResult(e, null, null)
                }
            }
        }

        val logger = DiagnosticLogger(paparazzi.context)
        val carError = runCatching {
            java.net.Socket(InetAddress.getLoopbackAddress(), server.localPort).use { sock ->
                sock.soTimeout = 5_000
                val tls = AaTlsChannel(headUnitContext(OwnCertificate.generate()), logger)
                tls.beginHandshake(
                    role = TlsRole.CLIENT,
                    sendTlsRecord = { sock.getOutputStream().write(it); sock.getOutputStream().flush() },
                    readTlsRecord = {
                        val buf = ByteArray(32 * 1024)
                        val n = sock.getInputStream().read(buf)
                        if (n < 0) throw IOException("phone closed the connection")
                        buf.copyOf(n)
                    },
                )
                sock.getOutputStream().write(tls.encrypt("hello from Dashvia".toByteArray()))
                sock.getOutputStream().flush()
                Thread.sleep(200)
            }
        }.exceptionOrNull()
        val result = phone.get(10, TimeUnit.SECONDS)
        pool.shutdownNow()
        server.close()
        logs += logger.logs.value.map { it.formatLine() }
        return result to carError
    }

    @Test
    fun phoneThatAcceptsAnyCertificate_connectsWithDashviaCertificate() {
        val logs = mutableListOf<String>()
        val acceptAny = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val (phone, carError) = connect(acceptAny, logs)
        println("--- simulated phone that accepts any head-unit certificate ---")
        logs.forEach(::println)
        assertEquals(null, carError)
        assertEquals(null, phone.handshakeError)
        assertEquals("O=Dashvia,CN=Dashvia", phone.clientCertSubject)
        assertEquals("hello from Dashvia", phone.received)
        assertTrue(logs.any { "TLS handshake completed (CLIENT)" in it })
        assertTrue(logs.any { "TLS session: TLSv1.2" in it })
    }

    @Test
    fun phoneThatChecksTheSigner_refusesDashviaCertificate() {
        val logs = mutableListOf<String>()
        // The phone trusts only its maker's root (simulated with another certificate): Dashvia's is not signed by it.
        val makerRoot = AaIdentity.parseCertificates(OwnCertificate.generate().certificate).first()
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null); setCertificateEntry("root", makerRoot) })
        }.trustManagers.first()
        val (phone, carError) = connect(trust, logs)
        println("--- simulated phone that only accepts head units signed by its maker ---")
        logs.forEach(::println)
        println("phone side: ${phone.handshakeError}")
        if (carError == null) fail("the car side should see the refusal")
        assertTrue(phone.handshakeError != null)
        assertTrue(generateSequence(phone.handshakeError) { it.cause }.any { it is CertificateException || "certificat" in (it.message ?: "").lowercase() })
        assertTrue(logs.any { "TLS failure detail:" in it })
    }
}
