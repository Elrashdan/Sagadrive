package dev.drivebridge.app.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/**
 * Shown BEFORE the phone's Accessibility settings open (Google Play's prominent-disclosure rule for
 * AccessibilityService). Says what calls/SpeakerPressService does, what it reads, that it is optional,
 * and that the app works without it. Nothing is opened unless the driver agrees.
 */
internal object AccessibilityDisclosure {
    fun title(ar: Boolean) = if (ar) "زر سبيكر المكالمة" else "Call speaker button"

    fun body(ar: Boolean) = if (ar) {
        "يستخدم Dashvia خدمة «إمكانية الوصول» لغرض واحد فقط: عندما تضغط زر السبيكر في بطاقة المكالمة على شاشة السيارة، " +
            "يضغط التطبيق نيابةً عنك زر «مكبر الصوت» في شاشة المكالمة على هاتفك، لأن أندرويد لا يسمح لتطبيق آخر بتغيير صوت المكالمة.\n\n" +
            "لا تعمل الخدمة إلا في تلك اللحظة: تقرأ أزرار شاشة المكالمة لتجد زر مكبر الصوت، وإذا كان الهاتف مقفلًا تفتح إشعار المكالمة " +
            "لتجد الزر ثم تغلقه. لا تقرأ رسائلك ولا ما تكتبه، ولا تحفظ شيئًا، ولا ترسل شيئًا خارج الهاتف.\n\n" +
            "الخدمة اختيارية ومتوقفة في البداية. بدونها يعمل التطبيق كاملًا، وزر السبيكر على شاشة السيارة وحده لا يغيّر صوت المكالمة.\n\n" +
            "في الصفحة التالية اختر «Dashvia: سبيكر المكالمة» وفعّلها. ويمكنك إيقافها في أي وقت من الصفحة نفسها."
    } else {
        "Dashvia uses the Accessibility service for one thing only: when you tap the speaker button on the call card on the car screen, " +
            "the app presses the Speaker button on your phone's call screen for you, because Android does not let another app change a call's sound.\n\n" +
            "It only acts at that moment: it reads the buttons of the call screen to find the Speaker button, and when the phone is locked it opens " +
            "the call notification to find the button, then closes it. It does not read your messages or what you type, saves nothing and sends nothing off the phone.\n\n" +
            "The service is optional and off at first. Without it the whole app works; only the car's speaker button does not change the call's sound.\n\n" +
            "On the next page choose “Dashvia: call speaker” and turn it on. You can turn it off any time on the same page."
    }

    fun openSettings(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
internal fun AccessibilityDisclosureDialog(ar: Boolean, onAgree: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF181B1F))) {
            GlassCard(padding = 18.dp) {
                Text(AccessibilityDisclosure.title(ar), color = Glass.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(AccessibilityDisclosure.body(ar), color = Glass.Text, fontSize = 14.sp, lineHeight = 21.sp)
                }
                Spacer(Modifier.height(14.dp))
                ButtonRow {
                    GhostButton(if (ar) "ليس الآن" else "Not now", Modifier.weight(1f), onDismiss)
                    GhostButton(if (ar) "موافق، افتح الإعدادات" else "Agree, open settings", Modifier.weight(1f), onAgree)
                }
            }
        }
    }
}
