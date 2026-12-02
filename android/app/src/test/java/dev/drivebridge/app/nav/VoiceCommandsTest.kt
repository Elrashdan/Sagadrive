package dev.drivebridge.app.nav

import dev.drivebridge.app.video.PoiKind
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandsTest {
    private val stations = listOf("القرآن الكريم - القاهرة", "نجوم إف إم", "Nile FM")
    private fun said(expected: VoiceCommand, vararg texts: String) = texts.forEach { assertEquals(it, expected, VoiceCommands.parse(it, stations)) }

    @Test fun commands() {
        said(VoiceCommand.Saved(true), "البيت", "خذني إلى المنزل", "روح البيت", "Take me home")
        said(VoiceCommand.Saved(false), "الشغل", "اذهب إلى العمل", "go to work")
        said(VoiceCommand.Nearest(PoiKind.FUEL), "أقرب محطة وقود", "بنزينة", "محطة بنزين", "nearest gas station")
        said(VoiceCommand.Nearest(PoiKind.CAFE), "أقرب كافيه", "أقرب مقهى")
        said(VoiceCommand.Nearest(PoiKind.SERVICE), "أقرب مركز صيانة")
        said(VoiceCommand.Radio(0), "شغل القرآن الكريم", "إذاعة القرآن الكريم")
        said(VoiceCommand.Radio(1), "شغّل نجوم إف إم", "راديو نجوم")
        said(VoiceCommand.Radio(2), "play nile fm")
        said(VoiceCommand.Radio(null), "شغل الراديو", "راديو")
        said(VoiceCommand.Call("أحمد محمود"), "اتصل بأحمد محمود", "اتصل بـ أحمد محمود", "كلم أحمد محمود")
        said(VoiceCommand.RadarHere, "سجل رادار", "رادار هنا", "camera here")
        said(VoiceCommand.StopRoute, "أوقف الملاحة", "إلغاء الرحلة", "stop navigation")
        said(VoiceCommand.AndroidAuto, "افتح أندرويد أوتو")
    }

    @Test fun everythingElseIsAPlace() {
        said(VoiceCommand.Search("مدينة نصر"), "خدني إلى مدينة نصر", "مدينة نصر")
        said(VoiceCommand.Search("كافيه ريش"), "كافيه ريش")
        said(VoiceCommand.Search("شارع البيت الأبيض"), "شارع البيت الأبيض")
        said(VoiceCommand.Search("Nile FM tower"), "Nile FM tower")
        said(VoiceCommand.Search("اتصل"), "اتصل")
        said(VoiceCommand.Search("؟"), "؟")
    }
}
