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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.drivebridge.app.aa.IdentityLoadResult
import dev.drivebridge.app.dashboard.indexOr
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
    onAllowCalls: () -> Unit = {},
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
            Label(t("لغة التطبيق وشاشة السيارة", "App and car-screen language"))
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
        SectionTitle(t("شاشة السيارة", "Car screen"))
        GlassCard(padding = 12.dp) {
            val presets = listOf(ResolutionPreset.WVGA_800X480, ResolutionPreset.WSVGA_1024X600, ResolutionPreset.HD_1280X720)
            Label(t("جودة صورة أندرويد أوتو", "Android Auto picture quality"))
            Segmented(listOf("800×480", "1024×600", "1280×720").map { ltr(it) }, presets.indexOr(settings.resolutionPreset, 2)) { i ->
                onUpdateSettings { it.copy(resolutionPreset = presets[i]) }
            }
            Hint(t("تُضبط الشاشة تلقائيًا على مقاس سيارتك. الدقة \u20661280×720\u2069 أوضح.", "The car screen size is detected automatically. 1280×720 is sharpest."))
            Spacer(Modifier.height(14.dp))
            val fills = listOf(FillMode.FILL, FillMode.FIT, FillMode.AUTO_CROP)
            Label(t("ملء الشاشة", "Fit to screen"))
            Segmented(listOf(t("ملء كامل", "Fill"), t("احتواء", "Fit"), t("قص الحواف", "Crop")), fills.indexOr(settings.fillMode, 0)) { i ->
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
            ToggleRow(t("إيقاف الفيديو أثناء الحركة", "Pause video while moving"), t("يعمل يوتيوب والفيديو عند توقف السيارة فقط", "Video plays only while parked"),
                settings.drivingSafetyVideoLock) { v -> onUpdateSettings { it.copy(drivingSafetyVideoLock = v) } }
            if (settings.drivingSafetyVideoLock) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    val speeds = listOf(5, 10, 20)
                    Segmented(speeds.map { "> $it ${t("كم/س", "km/h")}" }, speeds.indexOr(settings.drivingSafetySpeedKmh, 1)) { i ->
                        onUpdateSettings { it.copy(drivingSafetySpeedKmh = speeds[i]) }
                    }
                }
            }
            ToggleRow(t("قفل لوحة المفاتيح أثناء الحركة", "Lock the keyboard while moving"), t("تبقى الردود السريعة والإملاء الصوتي متاحة", "Quick replies and voice still work"),
                settings.keyboardDrivingSafetyLock) { v -> onUpdateSettings { it.copy(keyboardDrivingSafetyLock = v) } }
            ToggleRow(t("يوجد راكب معي", "A passenger is typing"), t("يتيح لوحة المفاتيح للراكب", "Unlocks the keyboard for a passenger"),
                settings.keyboardPassengerOverride) { v -> onUpdateSettings { it.copy(keyboardPassengerOverride = v) } }
        }

        // ---- Messages
        SectionTitle(t("الرسائل", "Messages"))
        GlassCard(padding = 6.dp) {
            NavRow(Icons.Rounded.Notifications, t("قراءة الإشعارات", "Notification access"),
                if (notificationAccessGranted) t("مفعّلة", "On") else t("متوقفة: اضغط للتفعيل", "Off: tap to turn on"),
                valueColor = if (notificationAccessGranted) Glass.Ok else Glass.Warn, onClick = onOpenNotificationAccessSettings)
            // WhatsApp voice notes play in the car: the driver points the phone's own folder picker at them once (no storage permission).
            val vctx = androidx.compose.ui.platform.LocalContext.current
            var voiceFolder by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(dev.drivebridge.app.notifications.VoiceNotes.folder(vctx)) }
            // Snapshot tests have no activity to open the picker from: no row there.
            if (androidx.activity.compose.LocalActivityResultRegistryOwner.current != null) {
            val pickVoice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null) { dev.drivebridge.app.notifications.VoiceNotes.remember(vctx, uri); voiceFolder = dev.drivebridge.app.notifications.VoiceNotes.folder(vctx) }
            }
            NavRow(Icons.Rounded.Notifications, t("رسائل واتساب الصوتية", "WhatsApp voice messages"),
                if (voiceFolder != null) t("تُشغَّل في السيارة: اضغط للإيقاف", "Played in the car: tap to stop")
                else t("اضغط واختر مجلد «WhatsApp Voice Notes» ثم «استخدام هذا المجلد»", "Tap, pick «WhatsApp Voice Notes», then «Use this folder»"),
                valueColor = if (voiceFolder != null) Glass.Ok else Glass.Muted) {
                if (voiceFolder != null) { dev.drivebridge.app.notifications.VoiceNotes.forget(vctx); voiceFolder = null }
                else runCatching { pickVoice.launch(dev.drivebridge.app.notifications.VoiceNotes.START) }
            }
            }
            ToggleRow(t("إخفاء رموز التحقق", "Hide verification codes"), t("عدم إظهار رموز التحقق على شاشة السيارة", "Don't show OTP codes on the car screen"),
                settings.hideSensitiveOtpNotifications) { v -> onUpdateSettings { it.copy(hideSensitiveOtpNotifications = v) } }
            QuickReplies(ar, if (ar) settings.customQuickRepliesAr else settings.customQuickRepliesEn) { list ->
                onUpdateSettings { if (ar) it.copy(customQuickRepliesAr = list) else it.copy(customQuickRepliesEn = list) }
            }
        }

        // ---- Audio
        SectionTitle(t("الصوت", "Audio"))
        GlassCard(padding = 12.dp) {
            Label(t("مخرج الصوت", "Play sound through"))
            Segmented(listOf(t("البلوتوث / السماعة", "Bluetooth / speaker"), t("سماعة الهاتف", "Phone speaker")),
                if (settings.audioRoute == AudioRoute.ALWAYS_SPEAKER) 1 else 0) { i ->
                onUpdateSettings { it.copy(audioRoute = if (i == 1) AudioRoute.ALWAYS_SPEAKER else AudioRoute.BLUETOOTH_OR_SPEAKER) }
            }
            // Reading messages aloud: which of the phone's speech engines (the recorded voice still says nav and cameras).
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val dash by dev.drivebridge.app.dashboard.DashboardPrefs.state.collectAsState()
            val engines = androidx.compose.runtime.remember {
                ctx.packageManager.queryIntentServices(android.content.Intent(android.speech.tts.TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
                    .also { all -> (ctx.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Voice", "engine services: " + all.joinToString { s -> "${s.serviceInfo.name} exported=${s.serviceInfo.exported} needs=${s.serviceInfo.permission}" }) }
                    // An engine that only its maker's apps may open cannot be chosen (Android would quietly use Google instead).
                    .filter { s -> s.serviceInfo.exported && s.serviceInfo.permission.let { p -> p == null || ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED } }
                    .map { val pkg = it.serviceInfo.packageName
                        pkg to if (pkg == "com.google.android.tts") "Google" else it.loadLabel(ctx.packageManager).toString() } // real names: Samsung may have two (Bixby)
                    .distinctBy { it.first }
                    .also { list -> (ctx.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Voice", "engines: " + list.joinToString { "${it.first}=${it.second}" }) }
            }
            // A choice saved before 1.21.7 may be an engine the app cannot open: back to the default.
            androidx.compose.runtime.LaunchedEffect(engines) {
                if (dash.ttsEngine.isNotBlank() && engines.none { it.first == dash.ttsEngine }) dev.drivebridge.app.dashboard.DashboardPrefs.update { it.copy(ttsEngine = "") }
            }
            if (engines.size > 1) {
                Spacer(Modifier.height(14.dp))
                Label(t("محرك قراءة الرسائل", "Voice for reading messages"))
                // One row per engine (real names can be long; the package tells two Samsung ones apart).
                val chosen = dash.ttsEngine.ifBlank { "com.google.android.tts" }
                engines.forEach { (pkg, name) ->
                    ToggleRow(name, pkg, pkg == chosen) { on -> if (on) dev.drivebridge.app.dashboard.DashboardPrefs.update { it.copy(ttsEngine = pkg) } }
                }
            }
            Spacer(Modifier.height(6.dp))
            ButtonRow {
                GhostButton(t("تجربة القراءة", "Try the voice"), Modifier.weight(1f)) {
                    dev.drivebridge.app.safety.RoadSafetyEngine.readAloud(t("تسلم ايدك يا حبيبي، أنا في الطريق وجاي على طول", "Thanks a lot, I'm on my way"), ar)
                    // Say which engine and voice really read it, and when the chosen engine has no Arabic voice on this phone.
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        val by = dev.drivebridge.app.safety.RoadSafetyEngine.spokenBy
                        val parts = by.split(" / ")
                        val name = engines.firstOrNull { it.first == parts.getOrNull(0) }?.second ?: parts.getOrNull(0).orEmpty()
                        val msg = when {
                            by.isBlank() -> t("لم يبدأ محرك القراءة بعد، جرّب مرة أخرى", "The speech engine has not started yet, try again")
                            parts.getOrNull(0) != dash.ttsEngine.ifBlank { "com.google.android.tts" } ->
                                t("لم يقبل الهاتف تشغيل المحرك المختار، فقرأ $name بدلًا منه", "The phone did not start the chosen engine, $name read instead")
                            "no " in by -> t("محرك $name ليس فيه صوت عربي على هذا الهاتف: نزّله من «أصوات المحرك»", "$name has no voice for this language on this phone: download it from Engine voices")
                            else -> t("قرأ: $name، الصوت ${parts.getOrNull(1).orEmpty()}", "Read by $name, voice ${parts.getOrNull(1).orEmpty()}")
                        }
                        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
                    }, 2_500L)
                }
                GhostButton(t("أصوات المحرك", "Engine voices"), Modifier.weight(1f)) {
                    runCatching { ctx.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }

        // ---- Calls
        SectionTitle(t("المكالمات", "Calls"))
        GlassCard(padding = 12.dp) {
            Hint(CallsGuide.text(ar))
            Spacer(Modifier.height(10.dp))
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val dash by dev.drivebridge.app.dashboard.DashboardPrefs.state.collectAsState()
            ToggleRow(
                t("مايك الهاتف في المكالمات (تجريبي)", "Phone microphone in calls (test)"),
                t("الصوت من سماعات السيارة، وصوتك من مايك الهاتف. يحتاج Shizuku، و«المكالمات» مفعّلة في بلوتوث السيارة.",
                    "Sound from the car's speakers, your voice from the phone's microphone. Needs Shizuku and Calls on in the car's Bluetooth."),
                dash.phoneMicForCalls,
            ) { v ->
                dev.drivebridge.app.calls.PhoneMic.apply(ctx, v, ar) { shown, raw ->
                    (ctx.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("PhoneMic", "${if (v) "on" else "off"}: $raw")
                    if (!v || dev.drivebridge.app.calls.PhoneMic.worked(raw)) dev.drivebridge.app.dashboard.DashboardPrefs.update { it.copy(phoneMicForCalls = v) }
                    android.widget.Toast.makeText(ctx, shown, android.widget.Toast.LENGTH_LONG).show()
                }
            }
            ToggleRow(
                t("صوت المكالمة من التطبيق (تجربة)", "Call sound through the app (test)"),
                t("اقفل «المكالمات» في بلوتوث السيارة. المكالمة تبقى على الهاتف، والتطبيق يُسمعك المتصل من سماعات السيارة، وصوتك من مايك الهاتف. يحتاج Shizuku.",
                    "Turn Calls off in the car's Bluetooth. The call stays on the phone; the app plays the caller in the car, your voice goes through the phone's mic. Needs Shizuku."),
                dash.callViaApp,
            ) { v ->
                dev.drivebridge.app.dashboard.DashboardPrefs.update { it.copy(callViaApp = v) }
                if (v && !runCatching { rikka.shizuku.Shizuku.pingBinder() }.getOrDefault(false))
                    android.widget.Toast.makeText(ctx, t("Shizuku غير مشغّل: افتحه واضغط تشغيل قبل المكالمة", "Shizuku is not running: start it before the call"), android.widget.Toast.LENGTH_LONG).show()
            }
            // Owner 2026-12-10: optional, off by default. Play rule: say what the Accessibility service does before sending
            // the driver to turn it on. Off = the service turns itself off (no trip to Settings).
            val pressOn by dev.drivebridge.app.calls.CallPressService.enabled.collectAsState()
            var disclose by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            ToggleRow(
                AccessibilityDisclosure.title(ar),
                t("سبيكر الهاتف ولوحة الأرقام من شاشة السيارة أثناء المكالمة. بعض تطبيقات البنوك (InstaPay) لا تعمل وهو مفعّل.",
                    "Phone speaker and keypad from the car screen during a call. Some banking apps (InstaPay) do not run while it is on."),
                pressOn,
            ) { v -> if (v) disclose = true else dev.drivebridge.app.calls.CallPressService.turnOff() }
            if (disclose) AccessibilityDisclosureDialog(ar, onAgree = { disclose = false; AccessibilityDisclosure.openSettings(ctx) }, onDismiss = { disclose = false })
            Spacer(Modifier.height(6.dp))
            ButtonRow {
                GhostButton(t("السماح بالمكالمات", "Allow calls"), Modifier.weight(1f)) { onAllowCalls() }
                GhostButton(t("إعدادات البلوتوث", "Bluetooth settings"), Modifier.weight(1f)) { CallsGuide.openBluetooth(ctx) }
            }
        }

        // ---- More
        SectionTitle(t("المزيد", "More"))
        GlassCard(padding = 6.dp) {
            NavRow(Icons.Rounded.Build, t("صيانة السيارة", "Car care"), t("الزيت والوقود والمصروفات", "Oil, fuel and expenses"), onClick = onOpenCare)
            NavRow(Icons.Rounded.Wifi, t("شاشة لاسلكية", "Wireless screen"), null, onClick = onOpenNearby)
            NavRow(Icons.Rounded.Tv, t("معاينة شاشة السيارة", "Car screen preview"), null, onClick = onOpenCarPreview)
            NavRow(Icons.Rounded.Help, t("مساعدة", "Help"), null, onClick = onOpenHelp)
            NavRow(Icons.Rounded.BugReport, t("إرسال السجلات", "Send logs"), null, onClick = onShareLogs)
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
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { onClick() }.padding(horizontal = 12.dp, vertical = 12.dp),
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
                Icon(Icons.Rounded.Close, if (ar) "حذف: $r" else "Delete: $r", tint = Glass.Muted,
                    modifier = Modifier.size(48.dp).clip(CircleShape).clickable { onChange(replies - r) }.padding(14.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(Glass.Card).border(1.dp, Glass.Rim, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text(if (ar) "اكتب ردًا جديدًا…" else "New reply…", color = Glass.Muted, fontSize = 14.sp)
                BasicTextField(draft, { draft = it }, singleLine = true, textStyle = TextStyle(color = Glass.Text, fontSize = 14.sp),
                    cursorBrush = SolidColor(Glass.Text), modifier = Modifier.fillMaxWidth().semantics { contentDescription = if (ar) "رد جديد" else "New reply" })
            }
            Spacer(Modifier.width(8.dp))
            GhostButton(if (ar) "إضافة" else "Add", Modifier.widthIn(min = 72.dp)) {
                val v = draft.trim()
                if (v.isNotEmpty() && v !in replies) onChange(replies + v)
                draft = ""
            }
        }
    }
}

/** Keeps numbers like "1280×720" or "30 fps" in reading order inside Arabic text. */
private fun ltr(s: String) = "\u2066$s\u2069"
