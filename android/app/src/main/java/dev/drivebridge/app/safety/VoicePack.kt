package dev.drivebridge.app.safety

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Recorded Arabic phrases (assets/voice, one ElevenLabs voice in Modern Standard Arabic with full tashkeel,
 * made with tools/voicepack): the phone's TTS sounded robotic to the owner. A sentence is played from clips only
 * when every piece of it is recorded; anything else (street names, messages) stays with TTS.
 */
internal object VoicePack {
    @Volatile private var index: Map<String, String>? = null
    private var keys: List<String> = emptyList()
    private var track: AudioTrack? = null
    private var turns = 0
    private val decoded = java.util.concurrent.ConcurrentHashMap<String, ShortArray>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun load(ctx: Context): Map<String, String> = index ?: runCatching {
        ctx.assets.open("voice/index.tsv").bufferedReader().readLines()
            .mapNotNull { line -> line.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
    }.getOrDefault(emptyMap()).also { index = it }

    /** The clip files that say [text] in order, or null when a piece of it is not recorded. */
    fun clips(text: String, index: Map<String, String>): List<String>? {
        if (keys.size != index.size) keys = index.keys.sortedByDescending { it.length }
        fun gap(c: Char) = c == ' ' || c == '،' || c == ','
        val out = ArrayList<String>()
        var i = 0
        while (true) {
            while (i < text.length && gap(text[i])) i++
            if (i >= text.length) return out.ifEmpty { null }
            // longest piece first: "اخرج إلى اليمين" before "اخرج"; it must end at a word edge
            val k = keys.firstOrNull { text.startsWith(it, i) && (i + it.length == text.length || gap(text[i + it.length])) } ?: return null
            out += index.getValue(k)
            i += k.length
        }
    }

    /**
     * Says [files] as one sound: the pieces joined with the same short pause, in one AudioTrack (one MediaPlayer per
     * piece left half-second gaps, owner recording 2026-12-02). Decoded off the main thread, kept after the first time.
     * [done] on the main thread when it ends, not after [stop]; [failed] instead when the clips cannot be played.
     */
    fun play(ctx: Context, files: List<String>, done: () -> Unit, failed: () -> Unit) {
        stop()
        val turn = ++turns
        Thread {
            val pcm = runCatching { join(files.map { f -> decoded.getOrPut(f) { quietEndsOff(decode(ctx, f)) } }) }.getOrNull()
            main.post { if (turn == turns) start(pcm, RATE, done, failed) }
        }.start()
    }

    /** Mono 16-bit [pcm] at [rate] (the speech engine's own sentences, synthesized to a file): same player, same route. */
    fun playPcm(pcm: ShortArray, rate: Int, done: () -> Unit, failed: () -> Unit) {
        stop()
        start(pcm, rate, done, failed)
    }

    private fun start(pcm: ShortArray?, rate: Int, done: () -> Unit, failed: () -> Unit) {
        if (pcm == null || pcm.isEmpty()) return failed()
        // Linked to the car: into the one steady car player (a player per sentence made Android Auto drop Spotify).
        CarAudioKeepAlive.play(pcm, rate)?.let { h ->
            mixed = h
            main.postDelayed({ if (mixed === h) { stop(); done() } }, pcm.size * 1000L / rate + 150L)
            return
        }
        val t = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AlertDucking.attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build().apply { write(pcm, 0, pcm.size); AlertDucking.pin(this); play() }
        }.getOrNull() ?: return failed()
        track = t
        main.postDelayed({ if (track === t) { stop(); done() } }, pcm.size * 1000L / rate + 150L)
    }

    /** A WAV file's 16-bit samples (stereo mixed down) and rate, or null when it is not 16-bit PCM. */
    internal fun wav(b: ByteArray): Pair<ShortArray, Int>? {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (b.size < 12 || String(b, 0, 4) != "RIFF" || String(b, 8, 4) != "WAVE") return null
        var at = 12
        var rate = 0; var channels = 0; var bits = 0
        while (at + 8 <= b.size) {
            val id = String(b, at, 4); val size = bb.getInt(at + 4); val body = at + 8
            if (id == "fmt ") { if (bb.getShort(body).toInt() != 1) return null; channels = bb.getShort(body + 2).toInt(); rate = bb.getInt(body + 4); bits = bb.getShort(body + 14).toInt() }
            if (id == "data") {
                if (bits != 16 || channels !in 1..2 || rate <= 0) return null
                val n = (minOf(size.toLong() and 0xFFFFFFFFL, (b.size - body).toLong()).toInt()) / 2 / channels
                return ShortArray(n) { i -> (0 until channels).sumOf { c -> bb.getShort(body + (i * channels + c) * 2).toInt() }.div(channels).toShort() } to rate
            }
            at = body + size + (size and 1)
        }
        return null
    }

    private var mixed: Any? = null

    fun stop() {
        CarAudioKeepAlive.cancel(mixed)
        mixed = null
        turns++
        main.removeCallbacksAndMessages(null)
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
    }

    /** A clip's 16-bit mono samples (tools/voicepack writes 24 kHz mono mp3). */
    private fun decode(ctx: Context, file: String): ShortArray = decode { ex -> ctx.assets.openFd("voice/$file").use { ex.setDataSource(it) } }.first

    /** Any sound file (a WhatsApp voice note is opus at 48 kHz) as 16-bit mono samples and their rate. Off the main thread. */
    fun decode(ctx: Context, uri: android.net.Uri): Pair<ShortArray, Int> = decode { ex -> ex.setDataSource(ctx, uri, null) }

    private fun decode(open: (MediaExtractor) -> Unit): Pair<ShortArray, Int> {
        val ex = MediaExtractor()
        var rate = RATE
        var channels = 1
        val bytes = java.io.ByteArrayOutputStream()
        var codec: MediaCodec? = null
        try {
            open(ex)
            val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(fmt, null, null, 0)
            c.start()
            val info = MediaCodec.BufferInfo()
            var fed = false
            while (true) {
                if (!fed) c.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                    val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                    if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) c.outputFormat.let { f -> rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                if (o >= 0) {
                    val chunk = ByteArray(info.size)
                    c.getOutputBuffer(o)!!.apply { position(info.offset) }.get(chunk)
                    bytes.write(chunk)
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec?.let { runCatching { it.stop() }; it.release() }
            ex.release()
        }
        val b = bytes.toByteArray()
        val all = ShortArray(b.size / 2).also { ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
        if (channels <= 1) return all to rate
        return ShortArray(all.size / channels) { i -> ((0 until channels).sumOf { all[i * channels + it].toInt() } / channels).toShort() } to rate
    }

    /** The mp3 coder's own silence off both ends, so the pause between pieces stays the even one [join] puts in. */
    internal fun quietEndsOff(s: ShortArray, floor: Int = 40): ShortArray {
        val first = s.indexOfFirst { abs(it.toInt()) > floor }
        if (first < 0) return s
        return s.copyOfRange(first, s.indexOfLast { abs(it.toInt()) > floor } + 1)
    }

    /** A little silence first (some cars cut the start of a sound), then the pieces with an even pause between them. */
    internal fun join(pieces: List<ShortArray>, rate: Int = RATE): ShortArray {
        val gap = rate * 130 / 1000
        val out = ShortArray(rate * 60 / 1000 + pieces.sumOf { it.size } + gap * (pieces.size - 1).coerceAtLeast(0))
        var at = rate * 60 / 1000
        pieces.forEachIndexed { i, p ->
            if (i > 0) at += gap
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }

    private const val RATE = 24_000
}
