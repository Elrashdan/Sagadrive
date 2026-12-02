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

    @Test fun everyFileExists() {
        pack.values.forEach { assert(File("src/main/assets/voice/$it").length() > 1000) { it } }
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
