package dev.drivebridge.app.safety

import dev.drivebridge.app.nav.NavStep
import dev.drivebridge.app.nav.NavText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class VoicePackTest {
    private val pack = File("src/main/assets/voice/index.tsv").readLines().map { it.split('\t') }.associate { it[0] to it[1] }

    @Test fun longestPieceAtWordEdges() {
        val idx = mapOf("اخرج" to "a", "اخرج إلى اليمين" to "b", "بعد 200 متر" to "c")
        assertEquals(listOf("c", "b"), VoicePack.clips("بعد 200 متر، اخرج إلى اليمين", idx))
        assertNull(VoicePack.clips("اخرجوا", idx))
        assertNull("a street name is not recorded", VoicePack.clips("اخرج إلى شارع النيل", idx))
    }

    @Test fun piecesJoinWithAnEvenPause() {
        val out = VoicePack.join(listOf(shortArrayOf(1, 2), shortArrayOf(3)), rate = 100) // 6 lead, 13 gap
        assertEquals(6 + 2 + 13 + 1, out.size)
        assertEquals(listOf<Short>(1, 2), out.slice(6..7))
        assertEquals(3.toShort(), out.last())
    }

    @Test fun coderSilenceIsTrimmed() {
        assertEquals(listOf<Short>(500, 0, -300), VoicePack.quietEndsOff(shortArrayOf(0, 3, 500, 0, -300, 10, 0)).toList())
    }

    @Test fun speechEngineWavIsRead() {
        fun wav(channels: Int, rate: Int, samples: ShortArray): ByteArray {
            val b = java.nio.ByteBuffer.allocate(44 + samples.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(rate).putInt(rate * 2 * channels).putShort((2 * channels).toShort()).putShort(16)
            b.put("data".toByteArray()).putInt(samples.size * 2)
            samples.forEach { b.putShort(it) }
            return b.array()
        }
        assertEquals(listOf<Short>(100, -200, 300), VoicePack.wav(wav(1, 24000, shortArrayOf(100, -200, 300)))!!.first.toList())
        assertEquals(22050, VoicePack.wav(wav(1, 22050, shortArrayOf(1)))!!.second)
        assertEquals(listOf<Short>(150, -50), VoicePack.wav(wav(2, 16000, shortArrayOf(100, 200, 0, -100)))!!.first.toList())
        assertNull(VoicePack.wav("not a wav file at all".toByteArray()))
    }

    @Test fun everyFileExists() {
        pack.values.forEach { assert(File("src/main/assets/voice/$it").length() > 500) { it } }
    }

    @Test fun everyFixedArabicSentenceIsRecorded() {
        fun has(text: String) = assertNotNull(text, VoicePack.clips(text, pack))
        val turns = listOf("turn", "off ramp", "on ramp", "fork", "end of road", "new name")
        val mods = listOf("left", "right", "slight left", "slight right", "sharp left", "sharp right", "straight", "uturn")
        val steps = turns.flatMap { t -> mods.map { NavStep(t, it, "", "", 0, 0.0) } } +
            listOf("arrive", "roundabout", "exit roundabout", "merge").map { NavStep(it, "", "", "", 0, 0.0) } +
            (1..6).map { NavStep("roundabout", "", "", "", it, 0.0) }
        steps.forEach { has(NavText.instruction(it, true)) }
        (60..974 step 7).forEach { has(NavText.spokenDistance(it.toDouble(), true)) }
        (1000..3749 step 50).forEach { has(NavText.spokenDistance(it.toDouble(), true)) }
        (4..10).forEach { has(NavText.spokenDistance(it * 1000.0, true)) }
        RadarKind.entries.forEach { kind ->
            (20..140 step 10).forEach { lim ->
                has(radarAnnouncement(RadarAlert(RadarPoint("a", 30.0, 31.0, lim, false, kind), 300, lim), lim + 20, true))
            }
        }
    }
}
