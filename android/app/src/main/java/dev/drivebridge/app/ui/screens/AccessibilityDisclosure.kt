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
 * AccessibilityService). Says what calls/CallPressService does, what it reads, that it is optional,
 * and that the app works without it. Nothing is opened unless the driver agrees.
 */
internal object AccessibilityDisclosure {
    fun title(ar: Boolean) = if (ar) "أزرار المكالمة (إمكانية الوصول)" else "Call buttons (Accessibility)"

    fun body(ar: Boolean) = if (ar) {
        "يستخدم Dashvia خدمة «إمكانية الوصول» لغرضين فقط أثناء المكالمة، لأن أندرويد لا يسمح لتطبيق آخر بالتحكم في مكالمة الشريحة:\n" +
            "• عندما تضغط زر السبيكر في بطاقة المكالمة على شاشة السيارة، يضغط التطبيق زر «مكبر الصوت» في شاشة المكالمة على هاتفك.\n" +
            "• عندما تضغط رقمًا في لوحة الأرقام على شاشة السيارة (مثل «اضغط 1»)، يفتح لوحة المفاتيح في شاشة المكالمة ويضغط الرقم نفسه.\n\n" +
            "لا تعمل الخدمة إلا عند ضغطك هذه الأزرار: تقرأ أزرار شاشة المكالمة لتجد الزر المطلوب، وإذا كان الهاتف مقفلًا تفتح إشعار المكالمة " +
            "لتجد زر مكبر الصوت ثم تغلقه. لا تقرأ رسائلك ولا ما تكتبه، ولا تحفظ شيئًا، ولا ترسل شيئًا خارج الهاتف.\n\n" +
            "تنبيه: بعض تطبيقات البنوك والمحافظ (مثل InstaPay) ترفض العمل ما دامت أي خدمة «إمكانية وصول» مفعّلة. أوقف هذا المفتاح قبل فتحها.\n\n" +
            "الخدمة اختيارية ومتوقفة في البداية، والتطبيق يعمل كاملًا بدونها. في الصفحة التالية اختر «Dashvia: أزرار المكالمة» وفعّلها. " +
            "ويمكنك إيقافها في أي وقت من هذا المفتاح."
    } else {
        "Dashvia uses the Accessibility service for two things only, during a call, because Android does not let another app control a SIM call:\n" +
            "• When you tap the speaker button on the call card on the car screen, the app presses the Speaker button on your phone's call screen.\n" +
            "• When you tap a digit on the car screen's keypad (\u201cpress 1\u201d), it opens the call screen's keypad and presses the same digit.\n\n" +
            "It only acts when you tap those buttons: it reads the buttons of the call screen to find the one needed, and when the phone is locked it opens " +
            "the call notification to find Speaker, then closes it. It does not read your messages or what you type, saves nothing and sends nothing off the phone.\n\n" +
            "Note: some banking and wallet apps (such as InstaPay) refuse to run while any Accessibility service is on. Turn this switch off before opening them.\n\n" +
            "The service is optional and off at first; the whole app works without it. On the next page choose \u201cDashvia: call buttons\u201d and turn it on. " +
            "You can turn it off any time with this switch."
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
