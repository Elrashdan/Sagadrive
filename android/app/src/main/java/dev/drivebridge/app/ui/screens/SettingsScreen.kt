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
import dev.drivebridge.app.settings.ResolutionPreset
import dev.drivebridge.app.settings.TlsRole
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.update.UpdateCheckResult

@Composable
fun SettingsScreen(
    settings: AppSettings,
    identityStatus: IdentityLoadResult,
    updateResult: UpdateCheckResult?,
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

            Text(if (isArabic) "كثافة الشاشة (DPI)" else "Display Density (DPI)", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(120, 160, 210, 240).forEach { dpi ->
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
