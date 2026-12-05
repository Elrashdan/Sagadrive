package dev.drivebridge.app.diagnostics

// Ring-buffer logger, Protocol Sniffer, FPS counter, crash marker, and FileProvider sharer.

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Date
import java.util.Locale

enum class LogLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR,
}

data class LogEntry(
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
) {
    fun formatLine(): String = "${CLOCK.format(java.time.Instant.ofEpochMilli(timestampMs))} [${level.name.first()}/$tag] $message"

    private companion object {
        val CLOCK: java.time.format.DateTimeFormatter =
            java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US).withZone(java.time.ZoneId.systemDefault())
    }
}

enum class SniffDirection {
    TX,
    RX,
}

data class SniffedPacket(
    val id: Long,
    val timestampMs: Long,
    val direction: SniffDirection,
    val transport: String,
    val length: Int,
    val hexPreview: String,
    val asciiPreview: String,
)

data class PerfSnapshot(
    val aaDecodeFps: Int = 0,
    val carEncodeFps: Int = 0,
    val txKbps: Int = 0,
    val rxPackets: Long = 0,
    val txFrames: Long = 0,
    val lastCrashSummary: String? = null,
)

class FpsCounter {
    private val timestamps = mutableListOf<Long>()

    @Synchronized
    fun onFrame(): Int {
        val now = System.currentTimeMillis()
        timestamps.add(now)
        val cutoff = now - 1000L
        while (timestamps.isNotEmpty() && timestamps[0] < cutoff) {
            timestamps.removeAt(0)
        }
        return timestamps.size
    }

    @Synchronized
    fun currentFps(): Int {
        val cutoff = System.currentTimeMillis() - 1000L
        while (timestamps.isNotEmpty() && timestamps[0] < cutoff) {
            timestamps.removeAt(0)
        }
        return timestamps.size
    }
}

class DiagnosticLogger(private val context: Context) {
    private val lock = Any()
    private val ringBuffer = mutableListOf<LogEntry>()
    private val sniffBuffer = mutableListOf<SniffedPacket>()
    private var nextSniffId = 1L
    private var bytesSentWindow = 0L
    private var bytesWindowStart = System.currentTimeMillis()
    private val rxPackets = java.util.concurrent.atomic.AtomicLong()
    private val txFrames = java.util.concurrent.atomic.AtomicLong()

    val decodeFpsCounter = FpsCounter()
    val encodeFpsCounter = FpsCounter()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _sniffedPackets = MutableStateFlow<List<SniffedPacket>>(emptyList())
    val sniffedPackets: StateFlow<List<SniffedPacket>> = _sniffedPackets.asStateFlow()

    private val _snifferEnabled = MutableStateFlow(false) // per-packet hex on the link thread: Developer Tools turns it on
    val snifferEnabled: StateFlow<Boolean> = _snifferEnabled.asStateFlow()

    private val _perf = MutableStateFlow(PerfSnapshot())
    val perf: StateFlow<PerfSnapshot> = _perf.asStateFlow()

    private val logsDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "logs").apply { mkdirs() }

    private val logFile: File
        get() = File(logsDir, "drivebridge.log")

    private val crashMarkerFile: File
        get() = File(logsDir, "last_crash.txt")

    init {
        val previousCrash = readCrashMarker()
        if (previousCrash != null) {
            _perf.value = _perf.value.copy(lastCrashSummary = previousCrash)
        }
    }

    fun d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)
    fun i(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun w(tag: String, message: String) = log(LogLevel.WARN, tag, message)
    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val suffix = throwable?.let { " | ${it.javaClass.simpleName}: ${it.message}" } ?: ""
        log(LogLevel.ERROR, tag, "$message$suffix")
    }

    private fun log(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, tag, message)
        when (level) {
            LogLevel.DEBUG -> Log.d("DB/$tag", message)
            LogLevel.INFO -> Log.i("DB/$tag", message)
            LogLevel.WARN -> Log.w("DB/$tag", message)
            LogLevel.ERROR -> Log.e("DB/$tag", message)
        }
        synchronized(lock) {
            ringBuffer.add(entry)
            while (ringBuffer.size > 500) {
                ringBuffer.removeAt(0)
            }
            _logs.value = ringBuffer.toList()
            appendToFileLocked(entry.formatLine())
        }
    }

    fun setSnifferEnabled(enabled: Boolean) {
        _snifferEnabled.value = enabled
        i("Sniffer", if (enabled) "Protocol sniffer enabled" else "Protocol sniffer paused")
    }

    fun clearSniffer() {
        synchronized(lock) {
            sniffBuffer.clear()
            _sniffedPackets.value = emptyList()
        }
    }

    fun recordSniff(direction: SniffDirection, transport: String, data: ByteArray, length: Int = data.size) {
        val actualLen = length.coerceIn(0, data.size)
        if (direction == SniffDirection.TX) {
            recordTxBytes(actualLen)
        } else {
            rxPackets.incrementAndGet()
        }

        if (!_snifferEnabled.value || actualLen == 0) return

        val previewLen = actualLen.coerceAtMost(48)
        val hex = StringBuilder(previewLen * 3)
        val ascii = StringBuilder(previewLen)
        for (i in 0 until previewLen) {
            val b = data[i].toInt() and 0xFF
            hex.append(String.format(Locale.US, "%02X ", b))
            ascii.append(if (b in 32..126) b.toChar() else '.')
        }
        if (actualLen > previewLen) {
            hex.append("…")
        }

        val packet = SniffedPacket(
            id = nextSniffId++,
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            transport = transport,
            length = actualLen,
            hexPreview = hex.toString().trimEnd(),
            asciiPreview = ascii.toString(),
        )
        synchronized(lock) {
            sniffBuffer.add(packet)
            while (sniffBuffer.size > 200) {
                sniffBuffer.removeAt(0)
            }
            _sniffedPackets.value = sniffBuffer.toList()
        }
    }

    fun recordDecodedVideoFrame() {
        decodeFpsCounter.onFrame()
    }

    fun recordEncodedCarFrame() {
        encodeFpsCounter.onFrame()
    }

    fun recordCarTxFrame() {
        txFrames.incrementAndGet()
    }

    private fun recordTxBytes(byteCount: Int) {
        val now = System.currentTimeMillis()
        bytesSentWindow += byteCount
        val elapsed = now - bytesWindowStart
        if (elapsed >= 1000L) {
            val kbps = ((bytesSentWindow * 8L) / elapsed).toInt()
            bytesSentWindow = 0L
            bytesWindowStart = now
            _perf.value = _perf.value.copy(
                txKbps = kbps,
                aaDecodeFps = decodeFpsCounter.currentFps(),
                carEncodeFps = encodeFpsCounter.currentFps(),
                rxPackets = rxPackets.get(),
                txFrames = txFrames.get(),
            )
        }
    }

    fun writeCrashMarker(threadName: String, throwable: Throwable) {
        runCatching {
            val text = buildString {
                appendLine("DriveBridge Crash Marker")
                appendLine("Time: ${Date()}")
                appendLine("Thread: $threadName")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
                appendLine("Error: ${throwable.javaClass.name}: ${throwable.message}")
                appendLine(Log.getStackTraceString(throwable))
            }
            crashMarkerFile.writeText(text)
        }
    }

    fun readCrashMarker(): String? = runCatching {
        if (crashMarkerFile.exists()) crashMarkerFile.readText().take(8_000) else null
    }.getOrNull()

    fun clearCrashMarker() {
        runCatching { crashMarkerFile.delete() }
        _perf.value = _perf.value.copy(lastCrashSummary = null)
    }

    fun exportDiagnosticBundleFile(): File {
        val exportFile = File(logsDir, "drivebridge-diagnostic-${System.currentTimeMillis()}.txt")
        val content = buildString {
            appendLine("=== DriveBridge Diagnostics ===")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Perf: decodeFPS=${_perf.value.aaDecodeFps}, encodeFPS=${_perf.value.carEncodeFps}, txKbps=${_perf.value.txKbps}, txFrames=${_perf.value.txFrames}, rxPackets=${_perf.value.rxPackets}")
            readCrashMarker()?.let {
                appendLine()
                appendLine("=== Last Crash Marker ===")
                appendLine(it)
            }
            appendLine()
            appendLine("=== Recent Protocol Sniffer Packets ===")
            synchronized(lock) {
                sniffBuffer.takeLast(80).forEach { pkt ->
                    appendLine("[${pkt.direction}/${pkt.transport}] len=${pkt.length} hex=${pkt.hexPreview} | ${pkt.asciiPreview}")
                }
                appendLine()
                appendLine("=== Event Log ===")
                ringBuffer.forEach { appendLine(it.formatLine()) }
            }
        }
        exportFile.writeText(content)
        return exportFile
    }

    fun shareLogs(activityContext: Context) {
        runCatching {
            val bundle = exportDiagnosticBundleFile()
            val uri = FileProvider.getUriForFile(
                activityContext,
                "${activityContext.packageName}.fileprovider",
                bundle,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "DriveBridge Diagnostic Logs")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activityContext.startActivity(Intent.createChooser(intent, "Share DriveBridge Logs"))
        }.onFailure { err ->
            e("Diagnostics", "Failed to share diagnostic logs", err)
        }
    }

    private fun appendToFileLocked(line: String) {
        runCatching {
            if (logFile.exists() && logFile.length() > 512_000L) {
                val backup = File(logsDir, "drivebridge.prev.log")
                backup.delete()
                logFile.renameTo(backup)
            }
            logFile.appendText("$line\n")
        }
    }
}
