package dev.drivebridge.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.drivebridge.app.R
import dev.drivebridge.app.aa.AaReconnectBus
import dev.drivebridge.app.aa.IdentityLoadResult
import dev.drivebridge.app.settings.AppLanguage
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.settings.AudioRoute
import dev.drivebridge.app.settings.CarOrientation
import dev.drivebridge.app.settings.CarProfile
import dev.drivebridge.app.settings.FillMode
import dev.drivebridge.app.settings.RailSide
import dev.drivebridge.app.settings.ResolutionPreset
import dev.drivebridge.app.settings.TlsRole
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.update.UpdateCheckResult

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
) {
    val isArabic = settings.language == AppLanguage.AR
    var profileName by remember { mutableStateOf("") }
    var hostInput by remember(settings.aaHost) { mutableStateOf(settings.aaHost) }
    var portInput by remember(settings.aaPort) { mutableStateOf(settings.aaPort.toString()) }
    var customW by remember(settings.customWidth) { mutableStateOf(settings.customWidth.toString()) }
    var customH by remember(settings.customHeight) { mutableStateOf(settings.customHeight.toString()) }
    var newQuickReply by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Language & Car Connection
        SettingsSectionCard(stringResource(R.string.settings_sec_connection)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.settings_language), fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.language == AppLanguage.AR,
                        onClick = { onUpdateSettings { it.copy(language = AppLanguage.AR) } },
                        label = { Text("العربية") },
                    )
                    FilterChip(
                        selected = settings.language == AppLanguage.EN,
                        onClick = { onUpdateSettings { it.copy(language = AppLanguage.EN) } },
                        label = { Text("English") },
                    )
                }
            }
            ToggleRow(
                label = if (isArabic) "إعادة الاتصال اللاسلكي تلقائياً" else "Auto-reconnect wireless car",
                checked = settings.autoReconnectWireless,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoReconnectWireless = v) } },
            )
        }

        // Infotainment, Notifications & Driving Safety
        SettingsSectionCard(stringResource(R.string.settings_sec_infotainment)) {
            // Speed units
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (isArabic) "وحدة السرعة" else "Speed Unit", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !settings.useMph,
                        onClick = { onUpdateSettings { it.copy(useMph = false) } },
                        label = { Text("km/h") },
                    )
                    FilterChip(
                        selected = settings.useMph,
                        onClick = { onUpdateSettings { it.copy(useMph = true) } },
                        label = { Text("mph") },
                    )
                }
            }

            // Notification listener status & quick open
            OutlinedButton(
                onClick = onOpenNotificationAccessSettings,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = if (notificationAccessGranted) {
                        if (isArabic) "صلاحية الإشعارات والميديا: مفعّلة ✓" else "Notification & Media Access: Enabled ✓"
                    } else {
                        stringResource(R.string.setup_notif_access_btn)
                    },
                )
            }

            ToggleRow(
                label = if (isArabic) "إخفاء رموز التحقق (OTP) والرسائل الحساسة أثناء القيادة" else "Hide sensitive / OTP alerts while driving",
                checked = settings.hideSensitiveOtpNotifications,
                onCheckedChange = { v -> onUpdateSettings { it.copy(hideSensitiveOtpNotifications = v) } },
            )

            // Per-app notification filter toggles
            Text(
                text = if (isArabic) "تطبيقات الإشعارات المسموح بعرضها على الشاشة" else "Allowed Car Notification Apps",
                style = MaterialTheme.typography.labelLarge,
            )
            val commApps = listOf(
                "com.whatsapp" to "WhatsApp",
                "org.telegram.messenger" to "Telegram",
                "com.google.android.apps.messaging" to "SMS",
                "com.facebook.orca" to "Messenger",
                "com.google.android.dialer" to if (isArabic) "الهاتف" else "Phone",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                commApps.take(3).forEach { (pkg, label) ->
                    val enabled = pkg in settings.allowedNotificationPackages
                    FilterChip(
                        selected = enabled,
                        onClick = {
                            onUpdateSettings { cur ->
                                val next = cur.allowedNotificationPackages.toMutableSet()
                                if (enabled) next.remove(pkg) else next.add(pkg)
                                cur.copy(allowedNotificationPackages = next)
                            }
                        },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                commApps.drop(3).forEach { (pkg, label) ->
                    val enabled = pkg in settings.allowedNotificationPackages
                    FilterChip(
                        selected = enabled,
                        onClick = {
                            onUpdateSettings { cur ->
                                val next = cur.allowedNotificationPackages.toMutableSet()
                                if (enabled) next.remove(pkg) else next.add(pkg)
                                cur.copy(allowedNotificationPackages = next)
                            }
                        },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }

            // Driving Safety Video Lock + Speed Threshold
            ToggleRow(
                label = if (isArabic) "سلامة القيادة: إيقاف تطبيقات الفيديو (YouTube) أثناء الحركة" else "Driving Safety: Pause/block video apps while moving",
                checked = settings.drivingSafetyVideoLock,
                onCheckedChange = { v -> onUpdateSettings { it.copy(drivingSafetyVideoLock = v) } },
            )
            if (settings.drivingSafetyVideoLock) {
                Text(
                    text = if (isArabic) "حد السرعة لقفل الفيديو: ${settings.drivingSafetySpeedKmh} كم/س"
                    else "Video Lock Speed Threshold: ${settings.drivingSafetySpeedKmh} km/h",
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 20, 30).forEach { kmh ->
                        FilterChip(
                            selected = settings.drivingSafetySpeedKmh == kmh,
                            onClick = { onUpdateSettings { it.copy(drivingSafetySpeedKmh = kmh) } },
                            label = { Text("$kmh km/h") },
                        )
                    }
                }
            }

            // Global On-Screen Pop-Up Keyboard (Arabic & English)
            Text(
                text = if (isArabic) "لوحة مفاتيح شاشة السيارة (عربي / إنجليزي)" else "Car Pop-Up Keyboard (Arabic / English)",
                style = MaterialTheme.typography.labelLarge,
            )
            ToggleRow(
                label = stringResource(R.string.settings_kb_arabic_digits),
                checked = settings.keyboardArabicIndicDigits,
                onCheckedChange = { v -> onUpdateSettings { it.copy(keyboardArabicIndicDigits = v) } },
            )
            ToggleRow(
                label = stringResource(R.string.settings_kb_safety_lock),
                checked = settings.keyboardDrivingSafetyLock,
                onCheckedChange = { v -> onUpdateSettings { it.copy(keyboardDrivingSafetyLock = v) } },
            )
            if (settings.keyboardDrivingSafetyLock) {
                Text(
                    text = if (isArabic) "حد سرعة قفل لوحة المفاتيح: ${settings.keyboardSafetySpeedKmh} كم/س"
                    else "Keyboard Safety Lock Speed: ${settings.keyboardSafetySpeedKmh} km/h",
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15).forEach { kmh ->
                        FilterChip(
                            selected = settings.keyboardSafetySpeedKmh == kmh,
                            onClick = { onUpdateSettings { it.copy(keyboardSafetySpeedKmh = kmh) } },
                            label = { Text("$kmh km/h") },
                        )
                    }
                }
                ToggleRow(
                    label = stringResource(R.string.settings_kb_passenger_override),
                    checked = settings.keyboardPassengerOverride,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(keyboardPassengerOverride = v) } },
                )
            }

            // Quick-Pin Car Apps
            Text(
                text = if (isArabic) "التطبيقات المثبّتة في درج السيارة" else "Pinned Car Launcher Apps",
                style = MaterialTheme.typography.labelLarge,
            )
            val pinCandidates = listOf(
                "com.spotify.music" to "Spotify",
                "com.google.android.youtube" to "YouTube",
                "com.google.android.apps.maps" to "Maps",
                "com.waze" to "Waze",
                "com.anghami" to "Anghami",
                "com.google.android.apps.youtube.music" to "YT Music",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pinCandidates.take(3).forEach { (pkg, label) ->
                    val pinned = pkg in settings.pinnedAppPackages
                    FilterChip(
                        selected = pinned,
                        onClick = {
                            onUpdateSettings { cur ->
                                val next = cur.pinnedAppPackages.toMutableList()
                                if (pinned) next.remove(pkg) else next.add(pkg)
                                cur.copy(pinnedAppPackages = next)
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pinCandidates.drop(3).forEach { (pkg, label) ->
                    val pinned = pkg in settings.pinnedAppPackages
                    FilterChip(
                        selected = pinned,
                        onClick = {
                            onUpdateSettings { cur ->
                                val next = cur.pinnedAppPackages.toMutableList()
                                if (pinned) next.remove(pkg) else next.add(pkg)
                                cur.copy(pinnedAppPackages = next)
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }

            // Custom Quick Replies
            Text(
                text = if (isArabic) "الردود السريعة على الرسائل" else "Customizable Quick Replies",
                style = MaterialTheme.typography.labelLarge,
            )
            val activeReplies = if (isArabic) settings.customQuickRepliesAr else settings.customQuickRepliesEn
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newQuickReply,
                    onValueChange = { newQuickReply = it },
                    label = { Text(if (isArabic) "إضافة رد سريع" else "Add Quick Reply") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    val trimmed = newQuickReply.trim()
                    if (trimmed.isNotEmpty()) {
                        onUpdateSettings { cur ->
                            if (isArabic) cur.copy(customQuickRepliesAr = (listOf(trimmed) + cur.customQuickRepliesAr).distinct().take(6))
                            else cur.copy(customQuickRepliesEn = (listOf(trimmed) + cur.customQuickRepliesEn).distinct().take(6))
                        }
                        newQuickReply = ""
                    }
                }) {
                    Text(if (isArabic) "إضافة" else "Add")
                }
            }
            activeReplies.forEach { reply ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(reply, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        onUpdateSettings { cur ->
                            if (isArabic) cur.copy(customQuickRepliesAr = cur.customQuickRepliesAr.filterNot { it == reply })
                            else cur.copy(customQuickRepliesEn = cur.customQuickRepliesEn.filterNot { it == reply })
                        }
                    }) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.AccentRed)
                    }
                }
            }
        }

        // Video & Display
        SettingsSectionCard(stringResource(R.string.settings_sec_video)) {
            Text(if (isArabic) "دقة الشاشة" else "Resolution", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResolutionPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = settings.resolutionPreset == preset,
                        onClick = {
                            onUpdateSettings { it.copy(resolutionPreset = preset) }
                            AaReconnectBus.requestReconnect("Resolution changed")
                        },
                        label = { Text(preset.label) },
                    )
                }
            }

            if (settings.resolutionPreset == ResolutionPreset.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customW,
                        onValueChange = { customW = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.label_width)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customH,
                        onValueChange = { customH = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.label_height)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        onUpdateSettings {
                            it.copy(
                                customWidth = customW.toIntOrNull()?.coerceIn(480, 1920) ?: it.customWidth,
                                customHeight = customH.toIntOrNull()?.coerceIn(320, 1080) ?: it.customHeight,
                            )
                        }
                        AaReconnectBus.requestReconnect("Custom resolution updated")
                    }) {
                        Text(if (isArabic) "تطبيق" else "Apply")
                    }
                }
            }

            Text(if (isArabic) "معدل الإطارات (FPS)" else "Frame Rate (FPS)", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60).forEach { fps ->
                    FilterChip(
                        selected = settings.fps == fps,
                        onClick = {
                            onUpdateSettings { it.copy(fps = fps) }
                            AaReconnectBus.requestReconnect("FPS changed")
                        },
                        label = { Text("${fps} fps") },
                    )
                }
            }

            ToggleRow(
                label = if (isArabic) {
                    "تطبيع كثافة شاشة 7 بوصة تلقائياً (${settings.effectiveDensityDpi()} DPI)"
                } else {
                    "Auto-normalize 7\" DPI (${settings.effectiveDensityDpi()} DPI)"
                },
                checked = settings.autoDpiNormalization,
                onCheckedChange = { v ->
                    onUpdateSettings { it.copy(autoDpiNormalization = v) }
                    AaReconnectBus.requestReconnect("Auto DPI changed")
                },
            )

            if (!settings.autoDpiNormalization) {
                Text(if (isArabic) "كثافة الشاشة اليدوية (DPI)" else "Manual Display Density (DPI)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(160, 200, 240).forEach { dpi ->
                        FilterChip(
                            selected = settings.densityDpi == dpi,
                            onClick = {
                                onUpdateSettings { it.copy(densityDpi = dpi) }
                                AaReconnectBus.requestReconnect("DPI changed")
                            },
                            label = { Text("$dpi") },
                        )
                    }
                }
            }

            Text(if (isArabic) "حجم واجهة السيارة (7 بوصة)" else "7-Inch UI Scale Multiplier", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.85f to "0.85x", 1.0f to "1.0x", 1.15f to "1.15x").forEach { (scale, label) ->
                    FilterChip(
                        selected = kotlin.math.abs(settings.uiScaleMultiplier - scale) < 0.02f,
                        onClick = { onUpdateSettings { it.copy(uiScaleMultiplier = scale) } },
                        label = { Text(label) },
                    )
                }
            }

            Text(if (isArabic) "موضع شريط التنقل الجانبي (68dp)" else "68dp Navigation Rail Side", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val railOptions = listOf(
                    RailSide.RIGHT to if (isArabic) "يمين" else "Right",
                    RailSide.LEFT to if (isArabic) "يسار" else "Left",
                    RailSide.AUTO_LANGUAGE to if (isArabic) "تلقائي" else "Auto",
                )
                railOptions.forEach { (side, label) ->
                    FilterChip(
                        selected = settings.railSide == side,
                        onClick = { onUpdateSettings { it.copy(railSide = side) } },
                        label = { Text(label) },
                    )
                }
            }

            Text(if (isArabic) "وضع الملء والقص" else "Fill / Crop Mode", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FillMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.fillMode == mode,
                        onClick = { onUpdateSettings { it.copy(fillMode = mode) } },
                        label = { Text(mode.name.replace('_', ' ')) },
                    )
                }
            }

            Text(if (isArabic) "اتجاه الشاشة" else "Car Orientation", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CarOrientation.entries.forEach { orient ->
                    FilterChip(
                        selected = settings.orientation == orient,
                        onClick = { onUpdateSettings { it.copy(orientation = orient) } },
                        label = { Text(orient.name.take(4)) },
                    )
                }
            }
        }

        // Audio
        SettingsSectionCard(stringResource(R.string.settings_sec_audio)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.audioRoute == AudioRoute.BLUETOOTH_OR_SPEAKER,
                    onClick = { onUpdateSettings { it.copy(audioRoute = AudioRoute.BLUETOOTH_OR_SPEAKER) } },
                    label = { Text(if (isArabic) "بلوتوث / سماعة" else "BT A2DP / Speaker") },
                )
                FilterChip(
                    selected = settings.audioRoute == AudioRoute.ALWAYS_SPEAKER,
                    onClick = { onUpdateSettings { it.copy(audioRoute = AudioRoute.ALWAYS_SPEAKER) } },
                    label = { Text(if (isArabic) "سماعة الهاتف دائماً" else "Always Phone Speaker") },
                )
            }
        }

        // Car Profiles
        SettingsSectionCard(stringResource(R.string.settings_sec_profiles)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text(if (isArabic) "اسم ملف السيارة" else "Profile Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    onSaveProfile(profileName.ifBlank { "Saga ${settings.effectiveWidth}x${settings.effectiveHeight}" })
                    profileName = ""
                }) {
                    Text(if (isArabic) "حفظ" else "Save")
                }
            }
            settings.carProfiles.forEach { profile ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile.name, fontWeight = FontWeight.Bold)
                        Text(
                            "${profile.width}x${profile.height} · ${profile.fps}fps · ${profile.densityDpi}dpi",
                            style = MaterialTheme.typography.bodySmall,
                            color = DriveBridgeColors.TextSecondary,
                        )
                    }
                    Row {
                        OutlinedButton(onClick = {
                            onApplyProfile(profile)
                            AaReconnectBus.requestReconnect("Car profile applied")
                        }) {
                            Text(if (isArabic) "تحميل" else "Load")
                        }
                        IconButton(onClick = { onDeleteProfile(profile.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.AccentRed)
                        }
                    }
                }
            }
        }

        // Updates
        SettingsSectionCard(stringResource(R.string.settings_sec_updates)) {
            ToggleRow(
                label = if (isArabic) "فحص التحديثات تلقائياً" else "Auto-check for updates",
                checked = settings.updateAutoCheck,
                onCheckedChange = { v -> onUpdateSettings { it.copy(updateAutoCheck = v) } },
            )
            OutlinedButton(
                onClick = onCheckUpdates,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isArabic) "فحص التحديثات الآن" else "Check for Updates Now")
            }
            when (updateResult) {
                is UpdateCheckResult.Success -> {
                    val info = updateResult.info
                    Text(
                        text = if (info.hasUpdate) {
                            if (isArabic) "تحديث جديد ${info.latestVersion}: ${info.notesAr}"
                            else "New update ${info.latestVersion}: ${info.notesEn}"
                        } else {
                            if (isArabic) "أنت على أحدث إصدار (${info.latestVersion})"
                            else "Up to date (${info.latestVersion})"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = DriveBridgeColors.AccentTeal,
                    )
                }
                is UpdateCheckResult.Error -> {
                    Text(
                        text = if (isArabic) updateResult.messageAr else updateResult.messageEn,
                        style = MaterialTheme.typography.bodySmall,
                        color = DriveBridgeColors.AccentAmber,
                    )
                }
                null -> Unit
            }
        }

        // Advanced
        SettingsSectionCard(stringResource(R.string.settings_sec_advanced)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = { Text(stringResource(R.string.label_aa_host)) },
                    singleLine = true,
                    modifier = Modifier.weight(2f),
                )
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.label_port)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = {
                    onUpdateSettings {
                        it.copy(
                            aaHost = hostInput.trim().ifEmpty { "127.0.0.1" },
                            aaPort = portInput.toIntOrNull()?.coerceIn(1, 65535) ?: 5277,
                        )
                    }
                    AaReconnectBus.requestReconnect("AA host/port updated")
                },
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isArabic) "حفظ Host/Port وإعادة الاتصال" else "Save Host/Port & Reconnect")
            }

            Text(stringResource(R.string.label_tls_role), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TlsRole.entries.forEach { role ->
                    FilterChip(
                        selected = settings.tlsRole == role,
                        onClick = {
                            onUpdateSettings { it.copy(tlsRole = role) }
                            AaReconnectBus.requestReconnect("TLS role changed")
                        },
                        label = { Text(role.name) },
                    )
                }
            }

            ToggleRow(
                label = if (isArabic) "مشاركة إحصائيات الاستخدام المجهولة" else "Opt-in anonymous diagnostics",
                checked = settings.analyticsOptIn,
                onCheckedChange = { v -> onUpdateSettings { it.copy(analyticsOptIn = v) } },
            )

            val certSummary = when (identityStatus) {
                is IdentityLoadResult.Ready -> "Certificate ready: ${identityStatus.subjectDn}"
                is IdentityLoadResult.Missing -> "Missing files in ${identityStatus.expectedDir}"
                is IdentityLoadResult.Invalid -> "Invalid key/cert: ${identityStatus.reason}"
            }
            Text(certSummary, style = MaterialTheme.typography.bodySmall, color = DriveBridgeColors.TextSecondary)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onOpenCarPreview, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_car_preview), maxLines = 1)
                }
                OutlinedButton(onClick = onOpenDevTools, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_dev_tools), maxLines = 1)
                }
            }
        }

        // Help & About shortcuts
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onOpenHelp, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.nav_help))
            }
            OutlinedButton(onClick = onOpenAbout, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.nav_about))
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = DriveBridgeColors.AccentTeal,
            )
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
