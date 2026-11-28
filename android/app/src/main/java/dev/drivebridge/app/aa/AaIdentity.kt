package dev.drivebridge.app.aa

import android.content.Context
import android.util.Base64
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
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
    ) : IdentityLoadResult()

    data class Invalid(
        val expectedDir: String,
        val reason: String,
    ) : IdentityLoadResult()
}

/**
 * Loads user-provided head-unit certificate and PKCS#8 private key strictly from
 * <externalFilesDir>/aa/headunit.crt and <externalFilesDir>/aa/headunit.key.
 * No third-party certificate or private key is ever bundled inside the APK.
 */
class AaIdentity(
    private val context: Context,
    private val logger: DiagnosticLogger,
) {
    val identityDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "aa").apply {
            if (!exists()) mkdirs()
        }

    val certFile: File get() = File(identityDir, "headunit.crt")
    val keyFile: File get() = File(identityDir, "headunit.key")

    fun load(): IdentityLoadResult {
        val dir = identityDir
        val missing = buildList {
            if (!certFile.exists()) add(certFile.name)
            if (!keyFile.exists()) add(keyFile.name)
        }
        if (missing.isNotEmpty()) {
            logger.w("AaIdentity", "Missing user-supplied AA identity files in ${dir.absolutePath}: $missing")
            return IdentityLoadResult.Missing(dir.absolutePath, missing)
        }

        return runCatching {
            val certs = loadCertificates(certFile.readText())
            if (certs.isEmpty()) {
                throw IllegalArgumentException("No X.509 certificate found in headunit.crt")
            }
            val privateKey = loadPkcs8PrivateKey(keyFile.readText())

            val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setKeyEntry("headunit", privateKey, CharArray(0), certs.toTypedArray())
            }

            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keyStore, CharArray(0))
            }

            // Local loopback AA connection uses peer certificate negotiated over AA framing.
            val peerTrustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }

            val sslContext = SSLContext.getInstance("TLSv1.2").apply {
                init(kmf.keyManagers, arrayOf<TrustManager>(peerTrustManager), SecureRandom())
            }

            val subject = certs.first().subjectX500Principal?.name ?: "headunit"
            logger.i("AaIdentity", "Loaded head-unit certificate from external storage: $subject")
            IdentityLoadResult.Ready(sslContext, subject, dir.absolutePath)
        }.getOrElse { err ->
            logger.e("AaIdentity", "Failed to parse headunit.crt / headunit.key", err)
            IdentityLoadResult.Invalid(dir.absolutePath, err.message ?: "Invalid PEM format")
        }
    }

    private fun loadCertificates(pemText: String): List<X509Certificate> {
        val cf = CertificateFactory.getInstance("X.509")
        val regex = Regex(
            "-----BEGIN CERTIFICATE-----([\\s\\S]*?)-----END CERTIFICATE-----",
            RegexOption.MULTILINE
        )
        val matches = regex.findAll(pemText).toList()
        if (matches.isEmpty()) {
            val cert = cf.generateCertificate(ByteArrayInputStream(pemText.toByteArray())) as X509Certificate
            return listOf(cert)
        }
        return matches.map { match ->
            val der = Base64.decode(match.groupValues[1].replace("\\s".toRegex(), ""), Base64.DEFAULT)
            cf.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        }
    }

    private fun loadPkcs8PrivateKey(pemText: String): PrivateKey {
        val cleaned = pemText
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s".toRegex(), "")
        val der = Base64.decode(cleaned, Base64.DEFAULT)
        val spec = PKCS8EncodedKeySpec(der)
        val algorithms = listOf("RSA", "EC")
        var lastError: Throwable? = null
        for (alg in algorithms) {
            try {
                return KeyFactory.getInstance(alg).generatePrivate(spec)
            } catch (err: Throwable) {
                lastError = err
            }
        }
        throw IllegalArgumentException(
            "Key must be an unencrypted PKCS#8 RSA or EC private key (${lastError?.message})"
        )
    }
}
