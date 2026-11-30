package dev.drivebridge.app.link

import dev.drivebridge.app.settings.FillMode
import dev.drivebridge.app.video.CarScreenGeometry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CarbitWireTest {

    @Test
    fun adbRoundTripSkipsGarbageAndKeepsTail() {
        val pkt = CarbitWire.encodeAdb(CarbitWire.OPEN, 7, 0, "tcp:10921\u0000".toByteArray())
        val stream = byteArrayOf(1, 2, 3) + pkt + pkt.copyOf(10)
        val out = ArrayList<CarbitWire.AdbPacket>()
        val rest = CarbitWire.decodeAdb(stream, out)
        assertEquals(1, out.size)
        assertEquals(CarbitWire.OPEN, out[0].command)
        assertEquals(7, out[0].arg0)
        assertEquals("tcp:10921", String(out[0].payload).trimEnd('\u0000'))
        assertEquals(10, rest.size)
    }

    @Test
    fun mirrorMessagesAndCaptureConfig() {
        val body = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(1024).putShort(600).putInt(0).putInt(0).putInt(0).putShort(0).putShort(0).putInt(4_000_000)
            .put(0).put(0).put(1).put(0).put(0).put(1).array()
        val out = ArrayList<Pair<Int, ByteArray>>()
        CarbitWire.decodeMirror(CarbitWire.mirrorMessage(CarbitWire.REQ_CONFIG_CAPTURE, body), out)
        assertEquals(CarbitWire.REQ_CONFIG_CAPTURE, out.single().first)
        val cfg = CarbitWire.parseCaptureConfig(out.single().second)!!
        assertEquals(1024, cfg.encodeWidth)
        assertEquals(592, cfg.encodeHeight) // aligned down to 16
        assertTrue(cfg.pullMode)
        assertEquals(1, cfg.wantEncoder)
        assertEquals(4_000_000, cfg.bitRate)
        assertEquals(1, cfg.supportExtendProtocol)
        assertEquals(8 + 9, CarbitWire.captureConfigReply(cfg).size)
        assertNull(CarbitWire.parseCaptureConfig(ByteArray(12)))
    }

    @Test
    fun cnxnNegotiationAndTwoTransferHeaderMatchProtonSaga() {
        // Proton Saga CarbitDriverOversea sends v=0x01000000, maxdata=16384.
        assertEquals(CarbitWire.ADB_VERSION, CarbitWire.negotiateAdbVersion(CarbitWire.ADB_VERSION))
        assertEquals(CarbitWire.ADB_VERSION_SKIP_CHECKSUM, CarbitWire.negotiateAdbVersion(CarbitWire.ADB_VERSION_SKIP_CHECKSUM))
        assertEquals(16384, CarbitWire.negotiateMaxData(16384))
        assertEquals('d'.code.toByte(), CarbitWire.DEVICE_BANNER.last())

        val header = CarbitWire.encodeAdbHeader(CarbitWire.CNXN, CarbitWire.ADB_VERSION, 16384, CarbitWire.DEVICE_BANNER)
        assertEquals(CarbitWire.ADB_HEADER_SIZE, header.size)
        assertArrayEquals(
            header + CarbitWire.DEVICE_BANNER,
            CarbitWire.encodeAdb(CarbitWire.CNXN, CarbitWire.ADB_VERSION, 16384, CarbitWire.DEVICE_BANNER),
        )
    }

    @Test
    fun decodeAdbSkipsCorruptHugeLengthHeader() {
        val corrupt = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(CarbitWire.WRTE).putInt(1).putInt(2).putInt(999_999_999)
            .putInt(0).putInt(CarbitWire.WRTE.inv()).array()
        val valid = CarbitWire.encodeAdb(CarbitWire.OKAY, 1, 2)
        val out = ArrayList<CarbitWire.AdbPacket>()
        val rest = CarbitWire.decodeAdb(corrupt + valid, out)
        assertEquals(1, out.size)
        assertEquals(CarbitWire.OKAY, out[0].command)
        assertEquals(0, rest.size)
    }

    @Test
    fun screenEventsMapToTouchCodes() {
        fun ev(kind: Int, key: Int = 0) = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(kind.toShort()).putShort(10).putShort(20).putShort(0).putShort(key.toShort()).array()
        assertEquals(CarbitWire.ScreenEvent.Touch(0, 10, 20), CarbitWire.parseScreenEvent(ev(2)))
        assertEquals(CarbitWire.ScreenEvent.Touch(1, 10, 20), CarbitWire.parseScreenEvent(ev(1)))
        assertEquals(CarbitWire.ScreenEvent.Touch(2, 10, 20), CarbitWire.parseScreenEvent(ev(3)))
        assertEquals(CarbitWire.ScreenEvent.Key(1044), CarbitWire.parseScreenEvent(ev(4, 1044)))
    }

    @Test
    fun pxcRoundTripAndCorruption() {
        val msg = CarbitWire.pxcMessage(CarbitWire.PXC_CLIENT_INFO, "{}".toByteArray(), extra = 5)
        val out = ArrayList<CarbitWire.PxcMessage>()
        val rest = CarbitWire.decodePxc(msg, out)
        assertEquals(0, rest!!.size)
        assertEquals(5, out.single().extra)
        assertArrayEquals("{}".toByteArray(), out.single().body)
        msg[8] = (msg[8] + 1).toByte()
        assertNull(CarbitWire.decodePxc(msg, ArrayList()))
    }

    @Test
    fun geometryButtonAndFillModes() {
        val b = CarScreenGeometry.switchButton(800, 480)
        assertTrue(b.contains(b.left, b.top) && b.right <= 800 && b.top > 0)
        assertEquals(CarScreenGeometry.Box(0, 0, 1024, 600), CarScreenGeometry.videoBox(1024, 600, 800, 480, FillMode.FILL))
        val fit = CarScreenGeometry.videoBox(1000, 480, 800, 480, FillMode.FIT)
        assertEquals(CarScreenGeometry.Box(100, 0, 900, 480), fit)
        assertEquals(CarScreenGeometry.Point(0, 0), CarScreenGeometry.displayToVideo(100, 0, 1000, 480, 800, 480, FillMode.FIT))
        val crop = CarScreenGeometry.videoBox(800, 600, 800, 480, FillMode.AUTO_CROP)
        assertTrue(crop.width >= 800 && crop.height == 600)
    }
}
