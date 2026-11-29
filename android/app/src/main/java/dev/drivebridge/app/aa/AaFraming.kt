package dev.drivebridge.app.aa

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException

/**
 * Android Auto wire framing layer:
 * Header = [channelId: 1B] [flags: 1B] [payloadLen: 2B BE] (+ [totalLen: 4B BE] if first of multi-fragment)
 */
object AaFrameFlags {
    const val SPECIFIC: Int = 0x00
    const val FIRST: Int = 0x01
    const val LAST: Int = 0x02
    const val BULK: Int = FIRST or LAST
    /** Only used for CHANNEL_OPEN_REQUEST / CHANNEL_OPEN_RESPONSE on non-zero service channels (aasdk MessageType::CONTROL). */
    const val CONTROL: Int = 0x04
    const val ENCRYPTED: Int = 0x08
}

data class AaRawFrame(
    val channelId: Int,
    val flags: Int,
    val payload: ByteArray,
    val totalLength: Int? = null,
) {
    val isFirst: Boolean get() = (flags and AaFrameFlags.FIRST) != 0
    val isLast: Boolean get() = (flags and AaFrameFlags.LAST) != 0
    val isControl: Boolean get() = (flags and AaFrameFlags.CONTROL) != 0
    val isEncrypted: Boolean get() = (flags and AaFrameFlags.ENCRYPTED) != 0
}

data class AaMessage(
    val channelId: Int,
    val flags: Int,
    val messageType: Int,
    val body: ByteArray,
)

object AaFraming {
    private const val MAX_FRAGMENT_PAYLOAD = 16384

    @Throws(IOException::class)
    fun readFrame(input: DataInputStream): AaRawFrame {
        val channelId = input.readUnsignedByte()
        val flags = input.readUnsignedByte()
        val length = input.readUnsignedShort()
        val isFirstOnly = (flags and AaFrameFlags.FIRST) != 0 && (flags and AaFrameFlags.LAST) == 0
        val totalLen = if (isFirstOnly) input.readInt() else null
        if (length > 65535) {
            throw IOException("Invalid AA frame length: $length")
        }
        val payload = ByteArray(length)
        input.readFully(payload)
        return AaRawFrame(channelId, flags, payload, totalLen)
    }

    /**
     * Splits the PLAINTEXT payload into <=16 KB frames. When [encrypt] is given, each frame's
     * chunk is encrypted on its own (aasdk MessageOutStream::compoundFrame) and the
     * total length on the first frame is the plaintext size.
     */
    @Throws(IOException::class)
    fun writeMessage(
        output: DataOutputStream,
        channelId: Int,
        baseFlags: Int,
        payload: ByteArray,
        encrypt: ((ByteArray) -> ByteArray)? = null,
    ) {
        var offset = 0
        var isFirst = true
        synchronized(output) {
            do {
                val chunk = minOf(MAX_FRAGMENT_PAYLOAD, payload.size - offset)
                val isLast = offset + chunk >= payload.size
                var flags = baseFlags and (AaFrameFlags.FIRST or AaFrameFlags.LAST).inv()
                if (encrypt != null) flags = flags or AaFrameFlags.ENCRYPTED
                if (isFirst) flags = flags or AaFrameFlags.FIRST
                if (isLast) flags = flags or AaFrameFlags.LAST

                val plain = payload.copyOfRange(offset, offset + chunk)
                val data = encrypt?.invoke(plain) ?: plain

                output.writeByte(channelId and 0xFF)
                output.writeByte(flags and 0xFF)
                output.writeShort(data.size)
                if (isFirst && !isLast) {
                    output.writeInt(payload.size)
                }
                output.write(data)
                offset += chunk
                isFirst = false
            } while (offset < payload.size)
            output.flush()
        }
    }

    fun packTypedPayload(messageType: Int, body: ByteArray): ByteArray {
        val out = ByteArray(2 + body.size)
        out[0] = ((messageType ushr 8) and 0xFF).toByte()
        out[1] = (messageType and 0xFF).toByte()
        System.arraycopy(body, 0, out, 2, body.size)
        return out
    }

    fun unpackTypedPayload(channelId: Int, flags: Int, rawPayload: ByteArray): AaMessage {
        if (rawPayload.size < 2) {
            throw EOFException("AA payload too short (${rawPayload.size} bytes)")
        }
        val type = ((rawPayload[0].toInt() and 0xFF) shl 8) or (rawPayload[1].toInt() and 0xFF)
        val body = rawPayload.copyOfRange(2, rawPayload.size)
        return AaMessage(channelId, flags, type, body)
    }
}

class AaFragmentReassembler {
    private val pendingByChannel = mutableMapOf<Int, ByteArrayOutputStream>()

    @Throws(IOException::class)
    fun accept(frame: AaRawFrame, decryptedPayload: ByteArray): ByteArray? {
        if (frame.isFirst && frame.isLast) {
            pendingByChannel.remove(frame.channelId)
            return decryptedPayload
        }

        val buffer = if (frame.isFirst) {
            val declaredTotal = frame.totalLength
            if (declaredTotal != null && (declaredTotal < 0 || declaredTotal > MAX_REASSEMBLED_BYTES)) {
                pendingByChannel.remove(frame.channelId)
                throw IOException("AA frame totalLength out of bounds: $declaredTotal")
            }
            val initialCapacity = (declaredTotal ?: decryptedPayload.size)
                .coerceIn(0, INITIAL_BUFFER_CAP)
            ByteArrayOutputStream(initialCapacity).also {
                pendingByChannel[frame.channelId] = it
            }
        } else {
            pendingByChannel[frame.channelId] ?: return null
        }

        if (buffer.size() + decryptedPayload.size > MAX_REASSEMBLED_BYTES) {
            pendingByChannel.remove(frame.channelId)
            throw IOException("AA reassembled message exceeded limit ($MAX_REASSEMBLED_BYTES bytes)")
        }

        buffer.write(decryptedPayload)
        if (frame.isLast) {
            pendingByChannel.remove(frame.channelId)
            return buffer.toByteArray()
        }
        return null
    }

    fun clear() {
        pendingByChannel.clear()
    }

    companion object {
        const val MAX_REASSEMBLED_BYTES = 4 * 1024 * 1024
        private const val INITIAL_BUFFER_CAP = 256 * 1024
    }
}
