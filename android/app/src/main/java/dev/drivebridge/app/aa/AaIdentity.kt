package dev.drivebridge.app.aa

import android.content.Context
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

sealed class IdentityLoadResult {
    data class Ready(
        val sslContext: SSLContext,
        val subjectDn: String,
        val directoryPath: String,
    ) : IdentityLoadResult()

    data class Missing(
        val expectedDir: String,
        val missingFiles: List<String>,
        val downloadError: String? = null,
    ) : IdentityLoadResult()

    data class Invalid(
        val expectedDir: String,
        val reason: String,
    ) : IdentityLoadResult()
}

/**
 * Head-unit identity, resolved in this order:
 * 1. <externalFilesDir>/aa/headunit.{crt,key} — user override.
 * 2. <filesDir>/aa/headunit.{crt,key} — cached from an earlier download.
 * 3. [ensureReady] downloads the public aasdk test identity once and caches it in (2).
 * No certificate or private key is bundled inside the APK.
 */
class AaIdentity(
    private val context: Context,
    private val logger: DiagnosticLogger,
) {
    /** User override folder (shown in Settings). */
    val identityDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "aa").apply {
            if (!exists()) mkdirs()
        }

    private val cacheDir: File
        get() = File(context.filesDir, "aa").apply { if (!exists()) mkdirs() }

    val certFile: File get() = File(activeDir(), CERT_NAME)
    val keyFile: File get() = File(activeDir(), KEY_NAME)

    private fun hasPair(dir: File) = File(dir, CERT_NAME).exists() && File(dir, KEY_NAME).exists()

    private fun activeDir(): File = if (hasPair(identityDir)) identityDir else cacheDir

    /** Local only (safe on the main thread). */
    fun load(): IdentityLoadResult {
        val dir = activeDir()
        if (!hasPair(dir)) {
            val missing = listOf(CERT_NAME, KEY_NAME).filterNot { File(dir, it).exists() }
            return IdentityLoadResult.Missing(identityDir.absolutePath, missing)
        }

        return runCatching {
            val certs = parseCertificates(File(dir, CERT_NAME).readText())
            val privateKey = parsePrivateKey(File(dir, KEY_NAME).readText())
            requireMatchingPair(certs.first(), privateKey)

            val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setKeyEntry("headunit", privateKey, CharArray(0), certs.toTypedArray())
            }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keyStore, CharArray(0))
            }
            // The phone does not authenticate itself to the head unit at the TLS layer.
            val peerTrustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLSv1.2").apply {
                init(kmf.keyManagers, arrayOf<TrustManager>(peerTrustManager), SecureRandom())
            }

            val subject = certs.first().subjectX500Principal?.name ?: "headunit"
            logger.i("AaIdentity", "Loaded head-unit certificate from ${dir.absolutePath}: $subject")
            logCertificateDetails(dir, certs)
            IdentityLoadResult.Ready(sslContext, subject, dir.absolutePath)
        }.getOrElse { err ->
            logger.e("AaIdentity", "Failed to parse headunit.crt / headunit.key", err)
            IdentityLoadResult.Invalid(dir.absolutePath, err.message ?: "Invalid PEM format")
        }
    }

    /** Like [load], but downloads and caches the identity on first run. Call from a coroutine. */
    suspend fun ensureReady(): IdentityLoadResult = withContext(Dispatchers.IO) {
        val current = load()
        if (current !is IdentityLoadResult.Missing) return@withContext current
        val error = runCatching { downloadToCache() }.exceptionOrNull()
        if (error != null) {
            logger.w("AaIdentity", "Identity download failed: ${error.message}")
            return@withContext current.copy(downloadError = error.message ?: error.javaClass.simpleName)
        }
        load()
    }

    private fun downloadToCache() {
        var lastError: Throwable? = null
        repeat(3) { attempt ->
            try {
                val crt = httpGet("$SOURCE_BASE/$CERT_NAME")
                val key = httpGet("$SOURCE_BASE/$KEY_NAME")
                // Validate before saving so a bad download never replaces anything.
                requireMatchingPair(parseCertificates(crt).first(), parsePrivateKey(key))
                writeAtomically(File(cacheDir, CERT_NAME), crt)
                writeAtomically(File(cacheDir, KEY_NAME), key)
                logger.i("AaIdentity", "Downloaded head-unit identity to ${cacheDir.absolutePath}")
                return
            } catch (err: Throwable) {
                lastError = err
                logger.w("AaIdentity", "Download attempt ${attempt + 1} failed: ${err.message}")
            }
        }
        throw lastError ?: IllegalStateException("download failed")
    }

    /** TEST (Developer tools): is Dashvia's own certificate in the override folder right now? */
    val ownCertificateActive: Boolean get() = File(identityDir, OWN_MARKER).exists() && hasPair(identityDir)

    /** TEST: put a fresh Dashvia certificate in the override folder; it is used from the next Android Auto start. */
    suspend fun useOwnCertificate() = withContext(Dispatchers.IO) {
        val pem = OwnCertificate.generate()
        requireMatchingPair(parseCertificates(pem.certificate).first(), parsePrivateKey(pem.privateKey))
        writeAtomically(File(identityDir, CERT_NAME), pem.certificate)
        writeAtomically(File(identityDir, KEY_NAME), pem.privateKey)
        File(identityDir, OWN_MARKER).writeText("made by Developer tools")
        logger.i("AaIdentity", "Own Dashvia certificate made: Android Auto uses it from its next start")
    }

    /** TEST: remove only the certificate Developer tools made (never a pair the user put there). */
    suspend fun useDownloadedCertificate() = withContext(Dispatchers.IO) {
        val marker = File(identityDir, OWN_MARKER)
        if (!marker.exists()) return@withContext
        File(identityDir, CERT_NAME).delete()
        File(identityDir, KEY_NAME).delete()
        marker.delete()
        logger.i("AaIdentity", "Own Dashvia certificate removed: back to the downloaded one")
    }

    /** Diagnostics: which certificate Android Auto will see, who signed it and until when it is valid. */
    private fun logCertificateDetails(dir: File, certs: List<X509Certificate>) {
        val cert = certs.first()
        val source = when {
            dir == identityDir && File(identityDir, OWN_MARKER).exists() -> "own Dashvia certificate (TEST from Developer tools)"
            dir == identityDir -> "override folder"
            else -> "downloaded aasdk certificate"
        }
        val selfSigned = cert.issuerX500Principal == cert.subjectX500Principal
        val sha256 = java.security.MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            .joinToString("") { "%02x".format(it) }
        logger.i(
            "AaIdentity",
            "Certificate check: source=$source; issuer=${cert.issuerX500Principal.name}; " +
                "selfSigned=$selfSigned; chain=${certs.size}; key=${cert.publicKey.algorithm}; sig=${cert.sigAlgName}; " +
                "validUntil=${cert.notAfter}; sha256=${sha256.take(16)}…",
        )
        val daysLeft = (cert.notAfter.time - System.currentTimeMillis()) / 86_400_000L
        when {
            System.currentTimeMillis() < cert.notBefore.time ->
                logger.w("AaIdentity", "Certificate not valid yet (from ${cert.notBefore}): check the phone's date and time")
            daysLeft < 0 -> logger.w("AaIdentity", "Certificate EXPIRED ${-daysLeft} days ago: Android Auto may refuse it")
            daysLeft < 90 -> logger.w("AaIdentity", "Certificate expires in $daysLeft days")
        }
        if (selfSigned) {
            logger.i(
                "AaIdentity",
                "Self-signed certificate: if the TLS handshake below fails, the phone checks who signed it " +
                    "(then go back to the downloaded certificate in Developer tools)",
            )
        }
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${conn.responseCode} for $url")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun writeAtomically(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw IllegalStateException("Cannot write ${target.name}")
        }
    }

    companion object {
        private const val CERT_NAME = "headunit.crt"
        private const val KEY_NAME = "headunit.key"
        private const val OWN_MARKER = "dashvia-own.txt"
        private const val SOURCE_BASE = "https://raw.githubusercontent.com/opencardev/aasdk/newdev/cert"

        fun parseCertificates(pemText: String): List<X509Certificate> {
            val cf = CertificateFactory.getInstance("X.509")
            val certs = PemKeys.pemBodies(pemText, "CERTIFICATE").map { der ->
                cf.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            }
            require(certs.isNotEmpty()) { "No X.509 certificate found in headunit.crt" }
            return certs
        }

        fun parsePrivateKey(pemText: String): PrivateKey {
            val spec = PKCS8EncodedKeySpec(PemKeys.privateKeyPkcs8Der(pemText))
            return runCatching { KeyFactory.getInstance("RSA").generatePrivate(spec) }
                .recoverCatching { KeyFactory.getInstance("EC").generatePrivate(spec) }
                .getOrElse { throw IllegalArgumentException("Unsupported private key: ${it.message}") }
        }

        fun requireMatchingPair(cert: X509Certificate, key: PrivateKey) {
            val pub = cert.publicKey as? RSAPublicKey ?: return
            val priv = key as? RSAPrivateKey ?: return
            require(pub.modulus == priv.modulus) { "headunit.key does not match headunit.crt" }
        }
    }
}

/** PEM helpers; pure JVM so they run in unit tests. */
object PemKeys {
    // AlgorithmIdentifier { rsaEncryption (1.2.840.113549.1.1.1), NULL }
    private val RSA_ALGORITHM_ID = byteArrayOf(
        0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(),
        0xf7.toByte(), 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00,
    )

    fun pemBodies(pem: String, label: String): List<ByteArray> =
        Regex("-----BEGIN $label-----([\\s\\S]*?)-----END $label-----").findAll(pem).map {
            Base64.getDecoder().decode(it.groupValues[1].replace(Regex("\\s"), ""))
        }.toList()

    /** Accepts PKCS#8 ("PRIVATE KEY") or PKCS#1 ("RSA PRIVATE KEY") and returns PKCS#8 DER. */
    fun privateKeyPkcs8Der(pem: String): ByteArray {
        pemBodies(pem, "PRIVATE KEY").firstOrNull()?.let { return it }
        pemBodies(pem, "RSA PRIVATE KEY").firstOrNull()?.let { return pkcs1ToPkcs8(it) }
        throw IllegalArgumentException("headunit.key must be an unencrypted PEM private key")
    }

    /** PrivateKeyInfo ::= SEQUENCE { INTEGER 0, AlgorithmIdentifier, OCTET STRING pkcs1 } */
    fun pkcs1ToPkcs8(pkcs1: ByteArray): ByteArray {
        val version = byteArrayOf(0x02, 0x01, 0x00)
        return derTlv(0x30, version + RSA_ALGORITHM_ID + derTlv(0x04, pkcs1))
    }

    private fun derTlv(tag: Int, value: ByteArray): ByteArray =
        byteArrayOf(tag.toByte()) + derLength(value.size) + value

    private fun derLength(len: Int): ByteArray = when {
        len < 0x80 -> byteArrayOf(len.toByte())
        len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
        len < 0x10000 -> byteArrayOf(0x82.toByte(), (len ushr 8).toByte(), len.toByte())
        else -> byteArrayOf(0x83.toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte())
    }
}
