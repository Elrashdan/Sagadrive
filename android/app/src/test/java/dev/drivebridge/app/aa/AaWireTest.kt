package dev.drivebridge.app.aa

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

class AaWireTest {

    private fun readAll(bytes: ByteArray): List<AaRawFrame> {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val frames = mutableListOf<AaRawFrame>()
        while (input.available() > 0) frames += AaFraming.readFrame(input)
        return frames
    }

    @Test
    fun largePlaintextIsSplitIntoThreeFramesWithPlaintextTotal() {
        val plain = ByteArray(40_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        AaFraming.writeMessage(DataOutputStream(out), 3, 0, plain)

        val frames = readAll(out.toByteArray())
        assertEquals(listOf(16384, 16384, 7232), frames.map { it.payload.size })
        assertEquals(40_000, frames[0].totalLength)
        assertTrue(frames[0].isFirst && !frames[0].isLast)
        assertTrue(!frames[1].isFirst && !frames[1].isLast)
        assertTrue(frames[2].isLast)

        val reassembler = AaFragmentReassembler()
        val results = frames.map { reassembler.accept(it, it.payload) }
        assertNull(results[0])
        assertArrayEquals(plain, results[2])
    }

    @Test
    fun encryptRunsPerFrameAndTotalStaysPlaintextSize() {
        val plain = ByteArray(20_000) { 7 }
        val out = ByteArrayOutputStream()
        // Fake cipher that adds 29 bytes of overhead per record, like TLS.
        AaFraming.writeMessage(DataOutputStream(out), 0, AaFrameFlags.CONTROL, plain) { it + ByteArray(29) }

        val frames = readAll(out.toByteArray())
        assertEquals(listOf(16384 + 29, 3616 + 29), frames.map { it.payload.size })
        assertEquals(20_000, frames[0].totalLength)
        assertTrue(frames.all { it.isEncrypted && it.isControl })
    }

    @Test
    fun smallMessageIsSingleBulkFrame() {
        val out = ByteArrayOutputStream()
        AaFraming.writeMessage(DataOutputStream(out), 0, AaFrameFlags.CONTROL, byteArrayOf(0, 4, 8, 0))
        val frames = readAll(out.toByteArray())
        assertEquals(1, frames.size)
        assertTrue(frames[0].isFirst && frames[0].isLast && !frames[0].isEncrypted)
    }

    @Test
    fun pkcs1KeyIsWrappedIntoLoadablePkcs8() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val jdkPkcs8 = keyPair.private.encoded
        // For a 2048-bit key the JDK's PKCS#8 has a 26-byte prefix before the PKCS#1 body:
        // SEQ hdr(4) + version(3) + algId(15) + OCTET STRING hdr(4).
        val pkcs1 = jdkPkcs8.copyOfRange(26, jdkPkcs8.size)

        assertArrayEquals(jdkPkcs8, PemKeys.pkcs1ToPkcs8(pkcs1))

        val pem = "-----BEGIN RSA PRIVATE KEY-----\n" +
            Base64.getMimeEncoder().encodeToString(pkcs1) +
            "\n-----END RSA PRIVATE KEY-----\n"
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(PemKeys.privateKeyPkcs8Der(pem)))
        assertEquals(keyPair.private, key)
    }
}
