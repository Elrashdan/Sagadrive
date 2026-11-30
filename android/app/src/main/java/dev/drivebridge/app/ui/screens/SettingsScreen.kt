package dev.drivebridge.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Help
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.drivebridge.app.aa.IdentityLoadResult
import dev.drivebridge.app.settings.AppLanguage
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.settings.AudioRoute
import dev.drivebridge.app.settings.CarProfile
import dev.drivebridge.app.settings.FillMode
import dev.drivebridge.app.settings.ResolutionPreset
import dev.drivebridge.app.update.UpdateCheckResult

/**
 * App settings, trimmed to what a driver actually changes. Removed on purpose (defaults are right
 * for the Saga and they only caused trouble): custom width/height and DPI, orientation, car
 * profiles, the placeholder update feed, AA host/port/TLS role, analytics. Developer tools keep
 * the low-level switches for diagnosis.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    identityStatus: IdentityLoadResult,
    updateResult: UpdateCheckResult?,
    notificationAccessGranted: Boolean,
    onOpenNotificationAccessSettings: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onSaveProfile: (String) -> Unit,
    onApplyProfile: (CarProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenCarPreview: () -> Unit,
    onOpenDevTools: () -> Unit,
    onOpenCare: () -> Unit = {},
    onOpenNearby: () -> Unit = {},
    onShareLogs: () -> Unit = {},
) {
    val ar = settings.language == AppLanguage.AR
    fun t(a: String, e: String) = if (ar) a else e

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        ScreenHeader(t("الإعدادات", "Settings"))

        // ---- General
        SectionTitle(t("عام", "General"))
        GlassCard(padding = 12.dp) {
            Label(t("لغة التطبيق وشاشة العربية", "App and car-screen language"))
            Segmented(listOf("العربية", "English"), if (ar) 0 else 1) { i ->
                onUpdateSettings { it.copy(language = if (i == 0) AppLanguage.AR else AppLanguage.EN) }
            }
            Spacer(Modifier.height(14.dp))
            Label(t("وحدة السرعة", "Speed unit"))
            Segmented(listOf(t("كم/س", "km/h"), "mph"), if (settings.useMph) 1 else 0) { i ->
                onUpdateSettings { it.copy(useMph = i == 1) }
            }
        }

        // ---- Car screen
        SectionTitle(t("شاشة العربية", "Car screen"))
        GlassCard(padding = 12.dp) {
            val presets = listOf(ResolutionPreset.WVGA_800X480, ResolutionPreset.WSVGA_1024X600, ResolutionPreset.HD_1280X720)
            Label(t("جودة صورة أندرويد أوتو", "Android Auto picture quality"))
            Segmented(listOf("800×480", "1024×600", "1280×720").map { ltr(it) }, presets.indexOf(settings.resolutionPreset).coerceAtLeast(2)) { i ->
                onUpdateSettings { it.copy(resolutionPreset = presets[i]) }
            }
            Hint(t("الشاشة بتتظبط أوتوماتيك على مقاس عربيتك. 20661280×7202069 أوضح.", "The car screen size is detected automatically. 1280×720 is sharpest."))
            Spacer(Modifier.height(14.dp))
            val fills = listOf(FillMode.AUTO_CROP, FillMode.FIT, FillMode.FILL)
            Label(t("ملء الشاشة", "Fit to screen"))
            Segmented(listOf(t("تلقائي", "Auto"), t("كامل بدون قص", "Fit"), t("مط", "Stretch")), fills.indexOf(settings.fillMode).coerceAtLeast(0)) { i ->
                onUpdateSettings { it.copy(fillMode = fills[i]) }
            }
            Spacer(Modifier.height(14.dp))
            Label(t("سلاسة الحركة", "Smoothness"))
            Segmented(listOf(ltr("30 fps"), ltr("60 fps")), if (settings.fps >= 60) 1 else 0) { i ->
                onUpdateSettings { it.copy(fps = if (i == 1) 60 else 30) }
            }
        }

        // ---- Driving safety
        SectionTitle(t("أثناء القيادة", "While driving"))
        GlassCard(padding = 6.dp) {
            ToggleRow(t("وقف الفيديو وإنت ماشي", "Pause video while moving"), t("يوتيوب والفيديو يشتغلوا والعربية واقفة بس", "Video plays only while parked"),
                settings.drivingSafetyVideoLock) { v -> onUpdateSettings { it.copy(drivingSafetyVideoLock = v) } }
            if (settings.drivingSafetyVideoLock) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    val speeds = listOf(5, 10, 20)
                    Segmented(speeds.map { "> $it ${t("كم/س", "km/h")}" }, speeds.indexOf(settings.drivingSafetySpeedKmh).coerceAtLeast(1)) { i ->
                        onUpdateSettings { it.copy(drivingSafetySpeedKmh = speeds[i]) }
                    }
                }
            }
            ToggleRow(t("قفل الكيبورد وإنت ماشي", "Lock the keyboard while moving"), t("الردود السريعة والصوت بيفضلوا شغالين", "Quick replies and voice still work"),
                settings.keyboardDrivingSafetyLock) { v -> onUpdateSettings { it.copy(keyboardDrivingSafetyLock = v) } }
            ToggleRow(t("فيه راكب معايا", "A passenger is typing"), t("يفتح الكيبورد للراكب", "Unlocks the keyboard for a passenger"),
                settings.keyboardPassengerOverride) { v -> onUpdateSettings { it.copy(keyboardPassengerOverride = v) } }
        }

        // ---- Messages
        SectionTitle(t("الرسائل", "Messages"))
        GlassCard(padding = 6.dp) {
            NavRow(Icons.Rounded.Notifications, t("قراءة الإشعارات", "Notification access"),
                if (notificationAccessGranted) t("مفعّلة", "On") else t("مقفولة: دوس عشان تفعّلها", "Off: tap to turn on"),
                valueColor = if (notificationAccessGranted) Glass.Ok else Glass.Warn, onClick = onOpenNotificationAccessSettings)
            ToggleRow(t("إخفاء أكواد التحقق", "Hide verification codes"), t("ماتظهرش أكواد OTP على شاشة العربية", "Don't show OTP codes on the car screen"),
                settings.hideSensitiveOtpNotifications) { v -> onUpdateSettings { it.copy(hideSensitiveOtpNotifications = v) } }
            QuickReplies(ar, if (ar) settings.customQuickRepliesAr else settings.customQuickRepliesEn) { list ->
                onUpdateSettings { if (ar) it.copy(customQuickRepliesAr = list) else it.copy(customQuickRepliesEn = list) }
            }
        }

        // ---- Audio
        SectionTitle(t("الصوت", "Audio"))
        GlassCard(padding = 12.dp) {
            Label(t("الصوت يطلع من", "Play sound through"))
            Segmented(listOf(t("البلوتوث/السماعة", "Bluetooth / speaker"), t("سماعة الموبايل", "Phone speaker")),
                if (settings.audioRoute == AudioRoute.ALWAYS_SPEAKER) 1 else 0) { i ->
                onUpdateSettings { it.copy(audioRoute = if (i == 1) AudioRoute.ALWAYS_SPEAKER else AudioRoute.BLUETOOTH_OR_SPEAKER) }
            }
        }

        // ---- More
        SectionTitle(t("أكتر", "More"))
        GlassCard(padding = 6.dp) {
            NavRow(Icons.Rounded.Build, t("صيانة العربية", "Car care"), t("الزيت والبنزين والمصاريف", "Oil, fuel and expenses"), onClick = onOpenCare)
            NavRow(Icons.Rounded.Wifi, t("شاشة لاسلكية", "Wireless screen"), null, onClick = onOpenNearby)
            NavRow(Icons.Rounded.Tv, t("معاينة شاشة العربية", "Car screen preview"), null, onClick = onOpenCarPreview)
            NavRow(Icons.Rounded.Help, t("مساعدة", "Help"), null, onClick = onOpenHelp)
            NavRow(Icons.Rounded.BugReport, t("إرسال اللوج", "Send logs"), null, onClick = onShareLogs)
            NavRow(Icons.Rounded.Code, t("أدوات المطوّر", "Developer tools"), null, onClick = onOpenDevTools)
            NavRow(Icons.Rounded.Info, t("عن التطبيق", "About"), null, onClick = onOpenAbout)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = Glass.Text, fontSize = 15.sp, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Glass.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp))
}

@Composable
private fun NavRow(icon: ImageVector, title: String, value: String?, valueColor: Color = Glass.Muted, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onClick() }.padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Glass.CardHi), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Glass.Text, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Glass.Text, fontSize = 15.sp)
            if (value != null) Text(value, color = valueColor, fontSize = 12.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Glass.Muted)
    }
}

@Composable
private fun QuickReplies(ar: Boolean, replies: List<String>, onChange: (List<String>) -> Unit) {
    var draft by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(if (ar) "ردود سريعة" else "Quick replies", color = Glass.Text, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        replies.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r, color = Glass.Text, fontSize = 14.sp, modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Glass.Card).padding(horizontal = 12.dp, vertical = 9.dp))
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.Close, if (ar) "حذف" else "Delete", tint = Glass.Muted,
                    modifier = Modifier.size(34.dp).clip(CircleShape).clickable { onChange(replies - r) }.padding(7.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Glass.Card).border(1.dp, Glass.Rim, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (draft.isEmpty()) Text(if (ar) "اكتب رد جديد…" else "New reply…", color = Glass.Muted, fontSize = 14.sp)
                BasicTextField(draft, { draft = it }, singleLine = true, textStyle = TextStyle(color = Glass.Text, fontSize = 14.sp),
                    cursorBrush = SolidColor(Glass.Text), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.width(8.dp))
            GhostButton(if (ar) "إضافة" else "Add") {
                val v = draft.trim()
                if (v.isNotEmpty() && v !in replies) onChange(replies + v)
                draft = ""
            }
        }
    }
}

/** Keeps numbers like "1280×720" or "30 fps" in reading order inside Arabic text. */
private fun ltr(s: String) = "\u2066$s\u2069"
