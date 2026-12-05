package dev.drivebridge.app.link

import app.cash.paparazzi.Paparazzi
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.FillMode
import dev.drivebridge.app.video.CarScreenGeometry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Drives the real [CarbitLink] against a simulated Proton Saga head unit (Carbit protocol over a
 * fake USB transport): handshake, mirror streams, capture config, video pull with ADB flow
 * control, touches, PXC heartbeat, garbage bytes and cable unplug.
 */
class CarbitLinkLoopbackTest {
    @get:Rule
    val paparazzi = Paparazzi(environment = dev.drivebridge.app.snap.snapEnvironment()) // only for an Android Context (DiagnosticLogger needs one)

    /** USB transport whose "car side" is driven by the test. */
    private class FakeUsb : CarTransport {
        val toPhone = LinkedBlockingQueue<ByteArray>()
        val fromPhone = LinkedBlockingQueue<ByteArray>()
        @Volatile var closed = false
        override val name = "fake-usb"
        override val isAlive get() = !closed
        override fun open() = Unit
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            while (!closed) {
                val chunk = toPhone.poll(50, TimeUnit.MILLISECONDS) ?: continue
                if (chunk.isEmpty()) return -1 // unplugged
                System.arraycopy(chunk, 0, buffer, offset, chunk.size)
                return chunk.size
            }
            return -1
        }
        override fun write(data: ByteArray, offset: Int, length: Int) {
            if (closed) throw java.io.IOException("closed")
            fromPhone.put(data.copyOfRange(offset, offset + length))
        }
        override fun close() { closed = true }
    }

    /** Reassembles the phone's header + payload transfers into ADB packets. */
    private class CarSide(val usb: FakeUsb) {
        private var buf = ByteArray(0)
        private val pending = ArrayDeque<CarbitWire.AdbPacket>()

        fun send(cmd: Int, a0: Int, a1: Int, payload: ByteArray = ByteArray(0)) = usb.toPhone.put(CarbitWire.encodeAdb(cmd, a0, a1, payload))

        fun next(timeoutMs: Long = 3_000): CarbitWire.AdbPacket {
            val end = System.currentTimeMillis() + timeoutMs
            while (pending.isEmpty()) {
                val left = end - System.currentTimeMillis()
                check(left > 0) { "phone sent nothing in ${timeoutMs}ms" }
                val chunk = usb.fromPhone.poll(left, TimeUnit.MILLISECONDS) ?: continue
                buf += chunk
                val out = ArrayList<CarbitWire.AdbPacket>()
                buf = CarbitWire.decodeAdb(buf, out)
                pending.addAll(out)
            }
            return pending.removeFirst()
        }

        /** Next packet of [cmd], skipping others (e.g. PXC heartbeats arriving in between). */
        fun expect(cmd: Int, timeoutMs: Long = 3_000, accept: (CarbitWire.AdbPacket) -> Boolean = { true }): CarbitWire.AdbPacket {
            val end = System.currentTimeMillis() + timeoutMs
            while (true) {
                val p = next((end - System.currentTimeMillis()).coerceAtLeast(1))
                if (p.command == cmd && accept(p)) return p
            }
        }

        fun nothingFor(ms: Long, cmd: Int, localId: Int): Boolean {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                val p = runCatching { next((end - System.currentTimeMillis()).coerceAtLeast(1)) }.getOrNull() ?: return true
                if (p.command == cmd && p.arg0 == localId) return false
            }
            return true
        }
    }

    private class Recorder : CarbitLink.Listener {
        val configs = CopyOnWriteArrayList<CarbitWire.CaptureConfig>()
        val touches = CopyOnWriteArrayList<Triple<Int, Int, Int>>()
        val keyFrameRequests = java.util.concurrent.atomic.AtomicInteger()
        val closed = CountDownLatch(1)
        val closeCount = java.util.concurrent.atomic.AtomicInteger()
        override fun onCaptureConfig(config: CarbitWire.CaptureConfig) { configs += config }
        override fun onStartVideo() = true
        override fun onTouch(action: Int, x: Int, y: Int) { touches += Triple(action, x, y) }
        override fun onKey(code: Int) = Unit
        override fun onClientInfo(info: JSONObject) = Unit
        override fun requestKeyFrame() { keyFrameRequests.incrementAndGet() }
        override fun gpsJson() = JSONObject().put("lat", 30.0).put("lng", 31.0)
        override fun isOnline() = true
        override fun onClosed(reason: String) { closeCount.incrementAndGet(); closed.countDown() }
    }

    private fun captureConfigBody(w: Int = 1024, h: Int = 600) = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(w.toShort()).putShort(h.toShort()).putInt(0).putInt(0).putInt(0).putShort(0).putShort(0).putInt(4_000_000)
        .put(0).put(0).put(1).put(0).put(0).put(1).array()

    private fun touch(kind: Int, x: Int, y: Int) = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(kind.toShort()).putShort(x.toShort()).putShort(y.toShort()).putShort(0).putShort(0).array()

    @Test
    fun fullSessionLikeAProtonSaga() {
        val usb = FakeUsb()
        val car = CarSide(usb)
        val rec = Recorder()
        val link = CarbitLink(usb, DiagnosticLogger(paparazzi.context), rec)
        link.start()

        // Wake-up write, then the car's CNXN (Saga: v=0x01000000, maxdata=16384)
        assertEquals(CarbitWire.ADB_HEADER_SIZE, usb.fromPhone.poll(3, TimeUnit.SECONDS)!!.size)
        car.send(CarbitWire.CNXN, CarbitWire.ADB_VERSION, 16384, "host::\u0000".toByteArray())
        val cnxn = car.expect(CarbitWire.CNXN)
        assertEquals(CarbitWire.ADB_VERSION_SKIP_CHECKSUM, cnxn.arg0)
        assertEquals(16384, cnxn.arg1)

        // Car opens control, data and PXC streams
        car.send(CarbitWire.OPEN, 11, 0, "tcp:10921\u0000".toByteArray())
        val ctrl = car.expect(CarbitWire.OKAY) { it.arg1 == 11 }.arg0
        car.send(CarbitWire.OPEN, 12, 0, "tcp:10920\u0000".toByteArray())
        val data = car.expect(CarbitWire.OKAY) { it.arg1 == 12 }.arg0
        car.send(CarbitWire.OPEN, 13, 0, "tcp:10922\u0000".toByteArray())
        val pxc = car.expect(CarbitWire.OKAY) { it.arg1 == 13 }.arg0
        assertTrue(rec.keyFrameRequests.get() >= 1) // data stream open → ask the encoder for a keyframe

        // Unknown service is refused, not fatal
        car.send(CarbitWire.OPEN, 14, 0, "tcp:9999\u0000".toByteArray())
        car.expect(CarbitWire.CLSE) { it.arg1 == 14 }

        // CONFIG_CAPTURE → listener gets 1024x592 (16-aligned), car gets the reply on the control stream
        car.send(CarbitWire.WRTE, 11, ctrl, CarbitWire.mirrorMessage(CarbitWire.REQ_CONFIG_CAPTURE, captureConfigBody()))
        car.expect(CarbitWire.OKAY) { it.arg0 == ctrl }
        val reply = car.expect(CarbitWire.WRTE) { it.arg0 == ctrl }
        val replyMsgs = ArrayList<Pair<Int, ByteArray>>()
        CarbitWire.decodeMirror(reply.payload, replyMsgs)
        assertEquals(CarbitWire.RLY_CONFIG_CAPTURE, replyMsgs.single().first)
        assertEquals(1024 to 592, rec.configs.single().encodeWidth to rec.configs.single().encodeHeight)
        car.send(CarbitWire.OKAY, 11, ctrl)

        // DATA_START → RLY_DATA_START
        car.send(CarbitWire.WRTE, 11, ctrl, CarbitWire.mirrorMessage(CarbitWire.REQ_DATA_START))
        val start = car.expect(CarbitWire.WRTE) { it.arg0 == ctrl }
        val startMsgs = ArrayList<Pair<Int, ByteArray>>()
        CarbitWire.decodeMirror(start.payload, startMsgs)
        assertEquals(CarbitWire.RLY_DATA_START, startMsgs.single().first)
        car.send(CarbitWire.OKAY, 11, ctrl)

        // Video pull: SPS/PPS + keyframe answer the car's first REQ_DATA_NEXT
        val sps = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2)
        val idr = ByteArray(40_000) { (it % 251).toByte() } // larger than maxdata → must be split
        link.submitFrame(sps, isConfig = true, isKeyFrame = false)
        link.submitFrame(idr, isConfig = false, isKeyFrame = true)
        car.send(CarbitWire.WRTE, 12, data, CarbitWire.mirrorMessage(CarbitWire.REQ_DATA_NEXT))
        car.expect(CarbitWire.OKAY) { it.arg0 == data }
        var received = ByteArray(0)
        val expected = CarbitWire.videoFrame(sps) + CarbitWire.videoFrame(idr)
        while (received.size < expected.size) {
            val w = car.expect(CarbitWire.WRTE) { it.arg0 == data }
            assertTrue("chunk within maxdata", w.payload.size <= 16384)
            received += w.payload
            // ADB flow control: no second WRTE on this stream until the car OKAYs the first.
            if (received.size < expected.size) {
                assertTrue("phone must wait for OKAY", car.nothingFor(150, CarbitWire.WRTE, data))
                car.send(CarbitWire.OKAY, 12, data)
            }
        }
        car.send(CarbitWire.OKAY, 12, data)
        assertTrue("frame bytes intact", received.contentEquals(expected))

        // Static screen: no frame ready → empty frame so the car keeps pulling
        car.send(CarbitWire.WRTE, 12, data, CarbitWire.mirrorMessage(CarbitWire.REQ_DATA_NEXT))
        val empty = car.expect(CarbitWire.WRTE, 2_000) { it.arg0 == data }
        assertTrue(empty.payload.contentEquals(CarbitWire.NO_FRAME))
        car.send(CarbitWire.OKAY, 12, data)

        // Touch down / move / up reach the listener in car pixels
        listOf(2 to (100 to 200), 3 to (110 to 205), 1 to (110 to 205)).forEach { (k, p) ->
            car.send(CarbitWire.WRTE, 11, ctrl, CarbitWire.mirrorMessage(CarbitWire.REQ_SCREEN_EVENT, touch(k, p.first, p.second)))
        }
        val deadline = System.currentTimeMillis() + 2_000
        while (rec.touches.size < 3 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(listOf(Triple(0, 100, 200), Triple(2, 110, 205), Triple(1, 110, 205)), rec.touches.toList())

        // PXC phone→car channel: acknowledged, then heartbeats every second
        car.send(CarbitWire.WRTE, 13, pxc, CarbitWire.pxcMessage(CarbitWire.PXC_P2C_CHANNEL))
        val ack = car.expect(CarbitWire.WRTE) { it.arg0 == pxc }
        val ackMsgs = ArrayList<CarbitWire.PxcMessage>()
        CarbitWire.decodePxc(ack.payload, ackMsgs)
        assertEquals(CarbitWire.PXC_P2C_CHANNEL + 1, ackMsgs.single().command)
        car.send(CarbitWire.OKAY, 13, pxc)
        val hb = car.expect(CarbitWire.WRTE, 2_500) { it.arg0 == pxc }
        val hbMsgs = ArrayList<CarbitWire.PxcMessage>()
        CarbitWire.decodePxc(hb.payload, hbMsgs)
        assertEquals(CarbitWire.PXC_HEARTBEAT, hbMsgs.single().command)
        car.send(CarbitWire.OKAY, 13, pxc)

        // Line noise between packets does not drop the link
        usb.toPhone.put(byteArrayOf(9, 9, 9, 9, 9))
        car.send(CarbitWire.WRTE, 11, ctrl, CarbitWire.mirrorMessage(CarbitWire.REQ_HEARTBEAT))
        car.expect(CarbitWire.WRTE) { it.arg0 == ctrl }
        car.send(CarbitWire.OKAY, 11, ctrl)

        // Cable pulled → link closes exactly once
        usb.toPhone.put(ByteArray(0))
        assertTrue("link closed", rec.closed.await(3, TimeUnit.SECONDS))
        Thread.sleep(200)
        assertEquals(1, rec.closeCount.get())
        assertTrue(usb.closed)
    }

    @Test
    fun touchMappingStaysInsideAndroidAutoVideo() {
        // Saga screen 1024x600; Android Auto video 1280x720 / 800x480 in every fill mode.
        for (mode in FillMode.values()) for ((vw, vh) in listOf(1280 to 720, 800 to 480)) {
            for ((x, y) in listOf(0 to 0, 1023 to 599, 512 to 300, 1023 to 0, 0 to 599)) {
                val p = CarScreenGeometry.displayToVideo(x, y, 1024, 600, vw, vh, mode)
                assertTrue("$mode $vw x $vh ($x,$y) -> $p", p.x in 0..vw && p.y in 0..vh)
            }
        }
        // The "back to dashboard" button is on screen and does not cover the screen centre.
        val b = CarScreenGeometry.switchButton(1024, 600)
        assertTrue(b.right <= 1024 && b.bottom <= 600 && !b.contains(512, 300))
    }
}
