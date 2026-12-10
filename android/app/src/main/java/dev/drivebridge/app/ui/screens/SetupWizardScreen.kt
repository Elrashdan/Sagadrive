package dev.drivebridge.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.drivebridge.app.aa.AndroidAutoLauncher
import dev.drivebridge.app.aa.IdentityLoadResult
import dev.drivebridge.app.notifications.NotificationBridge
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.BindException
import java.net.InetAddress
import java.net.ServerSocket

/** Live checks the wizard uses; everything is re-read whenever the user comes back to the app. */
object SetupChecks {
    fun runtimePermissions(): List<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
    }

    /** For the phone screen on the dashboard; the rest of the app works without them. */
    val phonePermissions = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS)

    fun permissionsGranted(context: Context): Boolean = runtimePermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * True when Android Auto's "head unit server" is listening on 127.0.0.1:5277. Checked by trying
     * to BIND the port (busy = server running), exactly like Saga Link. Never connect to it just to
     * check: a probe connection can leave the phone's head-unit server stuck.
     */
    suspend fun headUnitServerRunning(port: Int = 5277): Boolean = withContext(Dispatchers.IO) {
        try {
            ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).close()
            false
        } catch (_: BindException) {
            true
        } catch (_: Throwable) {
            false
        }
    }
}

/** How to keep the dashboard on screen during a call; shown in the wizard and in Settings. */
object CallsGuide {
    fun text(arabic: Boolean): String = if (arabic) {
        "حتى لا تفتح شاشة السيارة صفحة المكالمات الخاصة بها: افتح إعدادات البلوتوث في الهاتف، ثم إعدادات شاشة السيارة، " +
            "وأوقف «المكالمات» واترك «الصوت» مفعّلًا. بعدها تظهر المكالمة على لوحة القيادة مع زرَّي الرد والرفض.\n" +
            "عند إيقاف المكالمات يخرج صوت المكالمة من الهاتف (سماعته أو مكبر الصوت)، لأن أندرويد لا يسمح لأي تطبيق بنقل صوت المكالمة إلى سماعات السيارة عبر قناة الموسيقى."
    } else {
        "To stop the car screen from opening its own call page: in the phone's Bluetooth settings open the car, turn off Calls and leave Audio on. " +
            "Calls then appear on the dashboard with Answer and Decline.\n" +
            "With Calls off, the voice comes from the phone (earpiece or speaker): Android does not let any app send a call's voice to the car's music channel."
    }

    fun openBluetooth(context: android.content.Context) {
        runCatching {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private enum class AutoStep { PERMISSIONS, NOTIFICATIONS, ANDROID_AUTO, DONE }

@Composable
fun SetupWizardScreen(
    isArabic: Boolean,
    identityStatus: IdentityLoadResult,
    notificationAccessGranted: Boolean,
    overlayPermissionGranted: Boolean,
    shizukuInstalled: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAndroidAuto: () -> Unit,
    onScanWireless: () -> Unit,
    onFinishSetup: () -> Unit,
    ensureIdentity: suspend () -> IdentityLoadResult = { identityStatus },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun t(ar: String, en: String) = if (isArabic) ar else en

    // Live status, refreshed on every resume (coming back from a system settings screen).
    var refreshTick by remember { mutableIntStateOf(0) }
    var permsOk by remember { mutableStateOf(SetupChecks.permissionsGranted(context)) }
    var notifOk by remember { mutableStateOf(notificationAccessGranted) }
    var aaInstalled by remember { mutableStateOf(AndroidAutoLauncher.isInstalled(context)) }
    var aaServerOk by remember { mutableStateOf(false) }
    var identity by remember { mutableStateOf(identityStatus) }
    var identityBusy by remember { mutableStateOf(false) }
    var autoRunning by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    fun refresh() {
        permsOk = SetupChecks.permissionsGranted(context)
        notifOk = NotificationBridge.isNotificationAccessEnabled(context)
        aaInstalled = AndroidAutoLauncher.isInstalled(context)
        refreshTick++
    }

    fun nextMissing(): AutoStep = when {
        !permsOk -> AutoStep.PERMISSIONS
        !notifOk -> AutoStep.NOTIFICATIONS
        !aaServerOk -> AutoStep.ANDROID_AUTO
        else -> AutoStep.DONE
    }

    // Guided mode: open the next system screen that still needs the user's tap, one after another.
    fun runNextAutoStep() {
        when (nextMissing()) {
            AutoStep.PERMISSIONS -> onRequestPermissions()
            AutoStep.NOTIFICATIONS -> onOpenNotificationAccessSettings()
            AutoStep.ANDROID_AUTO -> onOpenAndroidAuto()
            AutoStep.DONE -> autoRunning = false
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refresh()
        if (autoRunning) {
            scope.launch {
                delay(700)
                aaServerOk = SetupChecks.headUnitServerRunning()
                runNextAutoStep()
            }
        }
    }

    // First open: ask for the normal permissions right away, and fetch the AA certificate silently.
    LaunchedEffect(Unit) {
        if (!permsOk) onRequestPermissions()
        if (identity !is IdentityLoadResult.Ready) {
            identityBusy = true
            identity = runCatching { ensureIdentity() }.getOrDefault(identity)
            identityBusy = false
        }
    }

    // Poll the Android Auto head-unit server while this screen is visible.
    LaunchedEffect(refreshTick) {
        while (true) {
            aaServerOk = SetupChecks.headUnitServerRunning()
            permsOk = SetupChecks.permissionsGranted(context)
            delay(3_000)
        }
    }

    val requiredDone = permsOk && aaServerOk
    val doneCount = listOf(permsOk, notifOk, aaServerOk, identity is IdentityLoadResult.Ready).count { it }

    // Everything needed is ready: leave the wizard on its own.
    LaunchedEffect(requiredDone, notifOk) {
        if (requiredDone && notifOk && !finished) {
            autoRunning = false
            delay(1_500)
            finished = true
            onFinishSetup()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = t("إعداد التطبيق بضغطة واحدة", "One-tap setup"),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = DriveBridgeColors.TextPrimary,
        )
        Text(
            text = t(
                "اضغط الزر وسينقلك التطبيق بين الخطوات. ما عليك سوى الموافقة على الشاشات التي تظهر.",
                "Tap the button and the app walks you through each step. You only approve the screens that appear.",
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = DriveBridgeColors.TextSecondary,
        )
        LinearProgressIndicator(
            progress = { doneCount / 4f },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = DriveBridgeColors.AccentTeal,
            trackColor = DriveBridgeColors.SurfaceElevated,
        )

        if (requiredDone && notifOk) {
            Banner(t("كل شيء جاهز ✓ — وصّل الكابل بالسيارة", "All set ✓ — plug the cable into the car"), DriveBridgeColors.AccentGreen)
        } else {
            Button(
                onClick = {
                    autoRunning = true
                    scope.launch {
                        aaServerOk = SetupChecks.headUnitServerRunning()
                        runNextAutoStep()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(
                    if (autoRunning) t("متابعة الإعداد التلقائي", "Continue automatic setup")
                    else t("بدء الإعداد التلقائي", "Start automatic setup"),
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        CheckRow(
            done = permsOk,
            title = t("الصلاحيات", "Permissions"),
            hint = t("الموقع، الميكروفون، جهات الاتصال والمكالمات، الإشعارات والأجهزة القريبة", "Location, microphone, contacts and calls, notifications, nearby devices"),
            actionLabel = t("سماح", "Allow"),
            onAction = onRequestPermissions,
        )

        CheckRow(
            done = notifOk,
            title = t("قراءة الإشعارات", "Notification access"),
            hint = t(
                "لعرض رسائل واتساب والتحكم في سبوتيفاي ويوتيوب. فعّل Dashvia من القائمة.",
                "Shows WhatsApp messages and controls Spotify/YouTube. Turn on Dashvia in the list.",
            ),
            actionLabel = t("فتح", "Open"),
            onAction = onOpenNotificationAccessSettings,
        )

        CheckRow(
            done = aaServerOk,
            title = t("أندرويد أوتو", "Android Auto"),
            hint = when {
                !aaInstalled -> t("أندرويد أوتو غير مثبّت. سنفتح صفحته لتثبيته.", "Android Auto is not installed. We'll open its page so you can install it.")
                aaServerOk -> t("خادم الشاشة يعمل", "Head unit server is running")
                else -> t(
                    "في إعدادات أندرويد أوتو: اضغط \"الإصدار\" 10 مرات ← القائمة ⋮ في الأعلى ← \"Start head unit server\". يكتشف التطبيق تشغيله تلقائيًا.",
                    "In Android Auto settings: tap \"Version\" 10 times → top ⋮ menu → \"Start head unit server\". The app detects it automatically.",
                )
            },
            actionLabel = t("فتح أندرويد أوتو", "Open Android Auto"),
            onAction = onOpenAndroidAuto,
        )

        val certReady = identity is IdentityLoadResult.Ready
        CheckRow(
            done = certReady,
            busy = identityBusy,
            title = t("شهادة الاتصال", "Connection certificate"),
            hint = if (certReady) t("جاهزة — تُحمَّل تلقائيًا", "Ready — downloaded automatically")
            else t("تحتاج إلى الإنترنت مرة واحدة فقط. ستُعاد المحاولة تلقائيًا.", "Needs internet once. We retry automatically."),
            actionLabel = t("إعادة المحاولة", "Retry"),
            onAction = {
                scope.launch {
                    identityBusy = true
                    identity = runCatching { ensureIdentity() }.getOrDefault(identity)
                    identityBusy = false
                }
            },
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    t("التوصيل بالسيارة", "Connecting to the car"),
                    fontWeight = FontWeight.Bold,
                    color = DriveBridgeColors.TextPrimary,
                )
                Text(
                    t(
                        "وصّل كابل بيانات (وليس كابل شحن فقط) بشاشة السيارة. عندما يسألك الهاتف عن التطبيق، اختر Dashvia واضغط \"دائمًا\". والباقي تلقائي.",
                        "Plug a data cable (not charge-only) into the car screen. When the phone asks which app to open, pick Dashvia and tap \"Always\". The rest is automatic.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = DriveBridgeColors.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onScanWireless) { Text(t("شاشة لاسلكية؟", "Wireless screen?")) }
                    if (!overlayPermissionGranted && !shizukuInstalled) {
                        TextButton(onClick = onOpenOverlaySettings) { Text(t("اختياري: فتح التطبيقات على الشاشة", "Optional: apps on car screen")) }
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t("المكالمات على شاشة السيارة", "Calls on the car screen"), fontWeight = FontWeight.Bold, color = DriveBridgeColors.TextPrimary)
                Text(CallsGuide.text(isArabic), style = MaterialTheme.typography.bodySmall, color = DriveBridgeColors.TextSecondary)
                TextButton(onClick = { CallsGuide.openBluetooth(context) }) { Text(t("إعدادات البلوتوث", "Bluetooth settings")) }
            }
        }

        Spacer(Modifier.height(4.dp))
        OutlinedButton(
            onClick = { finished = true; onFinishSetup() },
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(
                if (requiredDone) t("الدخول إلى التطبيق", "Go to the app") else t("تخطٍّ والمتابعة لاحقًا", "Skip for now"),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun Banner(text: String, color: Color) {
    Card(
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.18f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, modifier = Modifier.padding(16.dp), fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun CheckRow(
    done: Boolean,
    title: String,
    hint: String,
    actionLabel: String,
    onAction: () -> Unit,
    busy: Boolean = false,
) {
    // With a large phone font a button beside the text leaves it one word per line: it goes under it.
    val below = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
    val button: @Composable (Modifier) -> Unit = { m ->
        Button(
            onClick = onAction,
            modifier = m,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(),
        ) { Text(actionLabel, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                busy -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                done -> Icon(Icons.Rounded.CheckCircle, "✓", tint = DriveBridgeColors.AccentGreen)
                else -> Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = DriveBridgeColors.AccentAmber)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontWeight = FontWeight.Bold, color = DriveBridgeColors.TextPrimary)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = DriveBridgeColors.TextSecondary)
            }
            if (!done && !busy && !below) button(Modifier.width(128.dp).heightIn(min = 48.dp))
        }
        if (!done && !busy && below) button(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp))
    }
}
