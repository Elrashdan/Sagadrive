package dev.drivebridge.app.safety

import android.content.Context
import android.media.MediaPlayer

/**
 * Recorded Arabic phrases (assets/voice, one ElevenLabs voice in Modern Standard Arabic with full tashkeel,
 * made with tools/voicepack): the phone's TTS sounded robotic to the owner. A sentence is played from clips only
 * when every piece of it is recorded; anything else (street names, messages) stays with TTS.
 */
internal object VoicePack {
    @Volatile private var index: Map<String, String>? = null
    private var keys: List<String> = emptyList()
    private var player: MediaPlayer? = null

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

    /** Plays [files] one after another on the main thread; [done] when the last ends or one fails, not after [stop]. */
    fun play(ctx: Context, files: List<String>, done: () -> Unit) {
        stop()
        fun next(i: Int) {
            if (i == files.size) { player = null; done(); return }
            val mp = MediaPlayer()
            player = mp
            runCatching {
                ctx.assets.openFd("voice/${files[i]}").use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                mp.setAudioAttributes(AlertDucking.attributes)
                mp.setOnCompletionListener { it.release(); if (player === it) next(i + 1) }
                mp.prepare()
                mp.start()
            }.onFailure { mp.release(); if (player === mp) { player = null; done() } }
        }
        next(0)
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }
}
