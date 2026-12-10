package dev.drivebridge.app.aa

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.util.Base64

/**
 * TEST: a head-unit identity of Dashvia's own (self-signed RSA 2048 + X.509 v3, CN=Dashvia), made on the phone.
 * Question it answers: does the phone's Android Auto "head unit server" (developer mode) accept any certificate?
 * If yes, the aasdk / JVC Kenwood identity is no longer needed. Pure JVM (hand-written DER), so it runs in unit tests.
 */
object OwnCertificate {
    const val NAME = "Dashvia"

    class Pem(val certificate: String, val privateKey: String)

    fun generate(random: SecureRandom = SecureRandom()): Pem {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, random) }.generateKeyPair()
        val name = seq(
            set(seq(OID_COMMON_NAME, utf8(NAME))),
            set(seq(OID_ORGANIZATION, utf8(NAME))),
        )
        val serial = BigInteger(1, ByteArray(16).also(random::nextBytes)).setBit(126) // positive, 16 bytes
        val tbs = seq(
            tlv(0xA0, int(BigInteger.valueOf(2))), // v3
            int(serial),
            SHA256_WITH_RSA,
            name,
            seq(utcTime("250101000000Z"), utcTime("491231235959Z")),
            name,
            keys.public.encoded, // SubjectPublicKeyInfo, already DER
        )
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(tbs)
            sign()
        }
        val cert = seq(tbs, SHA256_WITH_RSA, tlv(0x03, byteArrayOf(0) + signature))
        return Pem(pem("CERTIFICATE", cert), pem("PRIVATE KEY", keys.private.encoded))
    }

    // --- DER ---
    private val SHA256_WITH_RSA = seq(
        byteArrayOf(0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B),
        byteArrayOf(0x05, 0x00),
    )
    private val OID_COMMON_NAME = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03)
    private val OID_ORGANIZATION = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x0A)

    private fun tlv(tag: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val n = body.size
        when {
            n < 0x80 -> out.write(n)
            n < 0x100 -> { out.write(0x81); out.write(n) }
            n < 0x10000 -> { out.write(0x82); out.write(n shr 8); out.write(n and 0xFF) }
            else -> { out.write(0x83); out.write(n shr 16); out.write((n shr 8) and 0xFF); out.write(n and 0xFF) }
        }
        out.write(body)
        return out.toByteArray()
    }

    private fun seq(vararg parts: ByteArray) = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun set(vararg parts: ByteArray) = tlv(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun int(v: BigInteger) = tlv(0x02, v.toByteArray())
    private fun utf8(s: String) = tlv(0x0C, s.toByteArray(Charsets.UTF_8))
    private fun utcTime(s: String) = tlv(0x17, s.toByteArray(Charsets.US_ASCII))

    private fun pem(label: String, der: ByteArray): String =
        "-----BEGIN $label-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) +
            "\n-----END $label-----\n"
}
