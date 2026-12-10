package dev.drivebridge.app.aa

/** H.264 Annex-B helpers for Android Auto's video stream. */
object H264Nal {
    const val IDR = 5

    /** NAL unit types in an Annex-B buffer (start codes 00 00 01 or 00 00 00 01). */
    fun types(data: ByteArray): List<Int> {
        val out = mutableListOf<Int>()
        var i = 0
        while (i + 3 < data.size) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) {
                out += data[i + 3].toInt() and 0x1F
                i += 4
            } else {
                i++
            }
        }
        return out
    }

    /** True if the buffer holds a whole new picture (IDR) the decoder can start from. */
    fun hasIdr(data: ByteArray): Boolean = IDR in types(data)
}

/**
 * Decides which Android Auto frames reach the decoder after one was lost.
 *
 * A lost frame breaks every frame that refers to it: fed on, they smear the picture grey. So after a
 * loss nothing is fed until a keyframe (IDR) arrives — the last good picture stays on the screen —
 * and a keyframe is asked for (at most every [requestEveryMs]). If none comes in [giveUpMs], frames
 * are fed again (a damaged picture beats a frozen one).
 */
class KeyframeGate(
    private val requestEveryMs: Long = 1_000,
    private val giveUpMs: Long = 3_500,
) {
    /** Time the wait began, or -1 when the stream is healthy. */
    var waitingSince = -1L
        private set
    private var lastRequestMs = -100_000L

    val waiting: Boolean get() = waitingSince >= 0

    /** A frame was lost (or the decoder is fresh). Returns true if a keyframe should be asked for now. */
    fun onLost(nowMs: Long, alreadyRequested: Boolean = false): Boolean {
        if (waitingSince < 0) waitingSince = nowMs
        if (alreadyRequested) { lastRequestMs = nowMs; return false }
        return maybeRequest(nowMs)
    }

    private fun maybeRequest(nowMs: Long): Boolean {
        if (nowMs - lastRequestMs < requestEveryMs) return false
        lastRequestMs = nowMs
        return true
    }

    sealed interface Decision {
        /** Feed the frame. [repairedAfterMs] is set when this frame ends a wait. */
        data class Feed(val repairedAfterMs: Long? = null, val gaveUp: Boolean = false) : Decision
        /** Skip it; [requestKeyframe] says whether to ask the phone again now. */
        data class Hold(val requestKeyframe: Boolean) : Decision
    }

    fun onFrame(isIdr: Boolean, nowMs: Long): Decision {
        if (waitingSince < 0) return Decision.Feed()
        val waited = nowMs - waitingSince
        if (isIdr) { waitingSince = -1; return Decision.Feed(repairedAfterMs = waited) }
        if (waited >= giveUpMs) { waitingSince = -1; return Decision.Feed(repairedAfterMs = waited, gaveUp = true) }
        return Decision.Hold(maybeRequest(nowMs))
    }

    fun reset() { waitingSince = -1 }
}

/** Counts for the 5 s `AaVideo` log line. Not thread-safe on its own: callers hold the decoder lock or use the atomic. */
class VideoStats {
    var received = 0
    var fed = 0
    var busyDrops = 0
    var tooBigDrops = 0
    var held = 0
    var keyframeAsks = 0
    var maxWaitMs = 0L
    val decoded = java.util.concurrent.atomic.AtomicInteger()

    /** The decoder is the bottleneck when more than 1 in 10 frames found no free input slot. */
    val decoderBehind: Boolean get() = received >= 10 && busyDrops * 10 > received

    fun line(windowSec: Int): String =
        "AaVideo ${windowSec}s: in=$received fed=$fed decoded=${decoded.get()} lost(busy)=$busyDrops lost(too big)=$tooBigDrops " +
            "held=$held keyframe asks=$keyframeAsks longest wait=${maxWaitMs} ms"

    fun clear() {
        received = 0; fed = 0; busyDrops = 0; tooBigDrops = 0; held = 0; keyframeAsks = 0; maxWaitMs = 0
        decoded.set(0)
    }
}

/** Sound that never reached the speaker: bytes a full AudioTrack refused, and its underruns. */
class AudioLoss(private val bytesPerMs: Int) {
    var droppedBytes = 0L
        private set
    private var underrunsSeen = 0
    var newUnderruns = 0
        private set

    fun onWrite(asked: Int, written: Int) {
        if (written in 0 until asked) droppedBytes += (asked - written)
    }

    fun onUnderrunCount(total: Int) {
        if (total > underrunsSeen) newUnderruns += total - underrunsSeen
        underrunsSeen = total
    }

    val droppedMs: Long get() = if (bytesPerMs <= 0) 0 else droppedBytes / bytesPerMs
    val hasNews: Boolean get() = droppedBytes > 0 || newUnderruns > 0

    fun clear() { droppedBytes = 0; newUnderruns = 0 }

    companion object {
        /** 16-bit PCM: 2 bytes per sample per channel. */
        fun bytesPerMs(sampleRate: Int, channels: Int) = sampleRate * channels * 2 / 1000
    }
}
