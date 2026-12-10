package dev.drivebridge.app.link

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.ParcelFileDescriptor
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Transport-agnostic byte stream connecting the phone to the car head unit.
 */
interface CarTransport {
    val name: String
    val isAlive: Boolean

    @Throws(IOException::class)
    fun open()

    @Throws(IOException::class)
    fun read(buffer: ByteArray, offset: Int = 0, length: Int = buffer.size): Int

    @Throws(IOException::class)
    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size)

    fun close()
}

/**
 * Android Open Accessory (AOA) USB transport via UsbManager.openAccessory().
 * Keeps logical state alive for up to 30 seconds after accidental cable detach.
 */
class UsbAccessoryTransport(
    private val context: Context,
    initialAccessory: UsbAccessory,
    private val logger: DiagnosticLogger,
) : CarTransport {

    // Replaced on every open(): after the car re-enumerates USB the old UsbAccessory object is stale
    // and has no permission, which caused the endless "permission not granted yet" reconnect loop.
    @Volatile
    private var accessory: UsbAccessory = initialAccessory

    override val name: String = "USB-AOA(${accessory.model ?: "Car"})"

    private var pfd: ParcelFileDescriptor? = null
    private var input: FileInputStream? = null
    private var output: FileOutputStream? = null

    @Volatile
    private var detachedAtMs: Long? = null

    @Volatile
    private var opened: Boolean = false

    override val isAlive: Boolean
        get() {
            if (!opened) return false
            val detachedAt = detachedAtMs ?: return true
            return (System.currentTimeMillis() - detachedAt) < DETACH_GRACE_MS
        }

    fun markDetached() {
        if (detachedAtMs == null) {
            detachedAtMs = System.currentTimeMillis()
            logger.w("UsbAccessoryTransport", "USB accessory detached; keeping session alive for 30s grace period")
        }
    }

    override fun open() {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        accessory = usbManager.accessoryList?.firstOrNull()
            ?: throw IOException("No USB accessory attached yet (waiting for the car to re-enumerate)")
        if (!usbManager.hasPermission(accessory)) {
            throw IOException("USB accessory permission not granted yet")
        }
        val descriptor = usbManager.openAccessory(accessory)
            ?: throw IOException("UsbManager.openAccessory returned null")
        pfd = descriptor
        input = FileInputStream(descriptor.fileDescriptor)
        output = FileOutputStream(descriptor.fileDescriptor)
        detachedAtMs = null
        opened = true
        logger.i("UsbAccessoryTransport", "Opened USB accessory: ${accessory.manufacturer} / ${accessory.model}")
        logger.i(
            "UsbAccessoryTransport",
            "Accessory details: version=${accessory.version} description=${accessory.description} uri=${accessory.uri} " +
                "serialId=${runCatching { accessory.serial }.getOrNull()?.let { s -> java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(4).joinToString("") { b -> "%02x".format(b) } } ?: "none"}",
        )
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val stream = input ?: throw IOException("USB input stream closed")
        return stream.read(buffer, offset, length)
    }

    override fun write(data: ByteArray, offset: Int, length: Int) {
        val stream = output ?: throw IOException("USB output stream closed")
        synchronized(stream) {
            stream.write(data, offset, length)
            stream.flush()
        }
    }

    override fun close() {
        opened = false
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { pfd?.close() }
        input = null
        output = null
        pfd = null
        logger.i("UsbAccessoryTransport", "Closed USB accessory transport")
    }

    companion object {
        const val DETACH_GRACE_MS = 30_000L
    }
}

/**
 * TCP Socket transport for wireless car head units or local ADB-forwarded debugging.
 */
class SocketTransport(
    private val host: String,
    private val port: Int,
    private val logger: DiagnosticLogger,
) : CarTransport {

    override val name: String = "TCP($host:$port)"

    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override val isAlive: Boolean
        get() = socket?.let { it.isConnected && !it.isClosed } == true

    override fun open() {
        val s = Socket()
        s.tcpNoDelay = true
        s.keepAlive = true
        s.soTimeout = 10_000
        s.connect(InetSocketAddress(host, port), 5_000)
        socket = s
        input = s.getInputStream()
        output = s.getOutputStream()
        logger.i("SocketTransport", "Connected to car screen socket $host:$port")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val stream = input ?: throw IOException("Socket not open")
        return stream.read(buffer, offset, length)
    }

    override fun write(data: ByteArray, offset: Int, length: Int) {
        val stream = output ?: throw IOException("Socket not open")
        synchronized(stream) {
            stream.write(data, offset, length)
            stream.flush()
        }
    }

    override fun close() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
        logger.i("SocketTransport", "Closed socket transport $host:$port")
    }
}

/**
 * Pluggable ADB-style USB bulk-transfer transport interface for head units exposing a USB host
 * bulk IN/OUT interface rather than AOA accessory mode.
 */
class AdbStyleTransport(
    private val context: Context,
    private val device: UsbDevice,
    private val logger: DiagnosticLogger,
) : CarTransport {

    override val name: String = "USB-ADB(${device.deviceName})"

    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var inEndpoint: UsbEndpoint? = null
    private var outEndpoint: UsbEndpoint? = null

    override val isAlive: Boolean
        get() = connection != null && inEndpoint != null && outEndpoint != null

    override fun open() {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        if (!usbManager.hasPermission(device)) {
            throw IOException("USB host permission missing for ${device.deviceName}")
        }
        var foundIface: UsbInterface? = null
        var foundIn: UsbEndpoint? = null
        var foundOut: UsbEndpoint? = null

        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            var epIn: UsbEndpoint? = null
            var epOut: UsbEndpoint? = null
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep
                    if (ep.direction == UsbConstants.USB_DIR_OUT) epOut = ep
                }
            }
            if (epIn != null && epOut != null) {
                foundIface = iface
                foundIn = epIn
                foundOut = epOut
                break
            }
        }

        val iface = foundIface ?: throw IOException("No bulk IN/OUT USB interface found")
        val conn = usbManager.openDevice(device) ?: throw IOException("openDevice returned null")
        if (!conn.claimInterface(iface, true)) {
            conn.close()
            throw IOException("Failed to claim USB bulk interface")
        }
        connection = conn
        usbInterface = iface
        inEndpoint = foundIn
        outEndpoint = foundOut
        logger.i("AdbStyleTransport", "Claimed USB bulk interface on ${device.deviceName}")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val conn = connection ?: throw IOException("USB bulk closed")
        val ep = inEndpoint ?: throw IOException("No IN endpoint")
        val temp = if (offset == 0 && length == buffer.size) buffer else ByteArray(length)
        val n = conn.bulkTransfer(ep, temp, length, 2_000)
        if (n < 0) return 0
        if (temp !== buffer) {
            System.arraycopy(temp, 0, buffer, offset, n)
        }
        return n
    }

    override fun write(data: ByteArray, offset: Int, length: Int) {
        val conn = connection ?: throw IOException("USB bulk closed")
        val ep = outEndpoint ?: throw IOException("No OUT endpoint")
        val slice = if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)
        val written = conn.bulkTransfer(ep, slice, slice.size, 2_000)
        if (written < 0) {
            throw IOException("USB bulk write failed ($written)")
        }
    }

    override fun close() {
        val conn = connection
        val iface = usbInterface
        connection = null
        usbInterface = null
        inEndpoint = null
        outEndpoint = null
        if (conn != null) {
            if (iface != null) runCatching { conn.releaseInterface(iface) }
            runCatching { conn.close() }
        }
    }
}

/**
 * Receives USB_ACCESSORY_DETACHED and permission callback broadcasts.
 */
class UsbAccessoryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val accessory: UsbAccessory? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY)
        }

        val serviceIntent = Intent(context, dev.drivebridge.app.service.UsbLinkForegroundService::class.java).apply {
            this.action = when (action) {
                UsbManager.ACTION_USB_ACCESSORY_DETACHED -> ACTION_INTERNAL_DETACHED
                ACTION_USB_PERMISSION -> ACTION_INTERNAL_PERMISSION_RESULT
                else -> action
            }
            putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
            putExtra(
                UsbManager.EXTRA_PERMISSION_GRANTED,
                intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false),
            )
        }
        runCatching { context.startService(serviceIntent) }
    }

    companion object {
        const val ACTION_USB_PERMISSION = "dev.drivebridge.app.USB_PERMISSION"
        const val ACTION_INTERNAL_DETACHED = "dev.drivebridge.app.INTERNAL_USB_DETACHED"
        const val ACTION_INTERNAL_PERMISSION_RESULT = "dev.drivebridge.app.INTERNAL_USB_PERM_RESULT"
    }
}
