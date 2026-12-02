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
    fun microphoneAnswerCarriesBothRequiredFields() {
        org.junit.Assert.assertArrayEquals(byteArrayOf(0x08, 0, 0x10, 1), AaProtobuf.buildMicResponse())
    }

    @Test
    fun microphoneSendsOnlyInsideThePhonesWindow() {
        val w = MicWindow().apply { reset(2) }
        val c = (1..8).map { byteArrayOf(it.toByte()) }
        assertTrue(w.offer(c[0]) === c[0] && w.offer(c[1]) === c[1])
        c.drop(2).forEach { assertEquals(null, w.offer(it)) } // window full: 4 wait, oldest 2 dropped
        assertEquals(listOf(5, 6), w.ack(2).map { it[0].toInt() })
        assertEquals(listOf(7), w.ack(1).map { it[0].toInt() })
    }

    @Test
    fun channelZeroVersionRequestUsesSpecificFlag0x03() {
        val out = ByteArrayOutputStream()
        val payload = AaFraming.packTypedPayload(AaMessageType.VERSION_REQUEST, AaProtobuf.buildVersionRequest(1, 6))
        AaFraming.writeMessage(DataOutputStream(out), AaChannels.CONTROL, AaFrameFlags.SPECIFIC, payload)

        val raw = out.toByteArray()
        assertEquals(0x00, raw[0].toInt() and 0xFF) // Channel 0
        assertEquals(0x03, raw[1].toInt() and 0xFF) // FIRST | LAST | SPECIFIC (NOT 0x07 CONTROL!)
        val frames = readAll(raw)
        assertEquals(1, frames.size)
        assertTrue(frames[0].isFirst && frames[0].isLast && !frames[0].isControl && !frames[0].isEncrypted)
    }

    @Test
    fun encryptedChannelZeroControlUses0x0BWhileNonZeroChannelOpenUses0x0F() {
        val outCh0 = ByteArrayOutputStream()
        AaFraming.writeMessage(DataOutputStream(outCh0), AaChannels.CONTROL, AaFrameFlags.SPECIFIC, byteArrayOf(0, 6)) { it }
        assertEquals(0x0B, outCh0.toByteArray()[1].toInt() and 0xFF) // FIRST | LAST | ENCRYPTED

        val outOpen = ByteArrayOutputStream()
        AaFraming.writeMessage(DataOutputStream(outOpen), AaChannels.VIDEO, AaFrameFlags.CONTROL, byteArrayOf(0, 8)) { it }
        assertEquals(0x0F, outOpen.toByteArray()[1].toInt() and 0xFF) // FIRST | LAST | CONTROL | ENCRYPTED
    }

    @Test(expected = java.io.IOException::class)
    fun reassemblerRejectsCorruptOversizedTotalLength() {
        val reassembler = AaFragmentReassembler()
        val corruptFirst = AaRawFrame(
            channelId = AaChannels.VIDEO,
            flags = AaFrameFlags.FIRST,
            payload = ByteArray(16),
            totalLength = 500_000_000,
        )
        reassembler.accept(corruptFirst, corruptFirst.payload)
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
