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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.drivebridge.app.R
import dev.drivebridge.app.aa.IdentityLoadResult
import dev.drivebridge.app.ui.theme.DriveBridgeColors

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
) {
    var step by remember { mutableIntStateOf(1) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.setup_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = DriveBridgeColors.TextPrimary,
        )

        Text(
            text = stringResource(R.string.setup_step_progress, step),
            style = MaterialTheme.typography.labelLarge,
            color = DriveBridgeColors.AccentTeal,
        )

        LinearProgressIndicator(
            progress = { step / 3f },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            color = DriveBridgeColors.AccentTeal,
            trackColor = DriveBridgeColors.SurfaceElevated,
        )

        when (step) {
            1 -> {
                SetupCard(
                    title = stringResource(R.string.setup_step1_title),
                    description = stringResource(R.string.setup_step1_desc),
                    icon = Icons.Rounded.Security,
                ) {
                    PermissionBullet(stringResource(R.string.setup_perm_notifications))
                    PermissionBullet(stringResource(R.string.setup_perm_location))
                    PermissionBullet(stringResource(R.string.setup_perm_mic))
                    PermissionBullet(stringResource(R.string.setup_perm_nearby))
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = onRequestPermissions,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(stringResource(R.string.setup_grant_btn), fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (notificationAccessGranted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (notificationAccessGranted) DriveBridgeColors.AccentGreen else DriveBridgeColors.AccentAmber,
                        )
                        Text(
                            text = if (isArabic) {
                                if (notificationAccessGranted) "صلاحية قراءة الإشعارات والتحكم بالميديا مفعّلة"
                                else "مطلوبة لعرض إشعارات WhatsApp/Telegram والرد عليها والتحكم بـ Spotify وYouTube"
                            } else {
                                if (notificationAccessGranted) "Notification Access & Media Control enabled"
                                else "Required for WhatsApp/Telegram replies and live Spotify/YouTube media control"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = DriveBridgeColors.TextSecondary,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenNotificationAccessSettings,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(stringResource(R.string.setup_notif_access_btn), fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (overlayPermissionGranted || shizukuInstalled) Icons.Rounded.CheckCircle else Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = if (overlayPermissionGranted || shizukuInstalled) DriveBridgeColors.AccentGreen else DriveBridgeColors.AccentSky,
                        )
                        Text(
                            text = if (isArabic) {
                                val shizukuStatus = if (shizukuInstalled) "Shizuku مثبت" else "Shizuku غير مثبت"
                                "الشاشة المتعددة (اختياري): $shizukuStatus · لفتح التطبيقات الحقيقية على شاشة السيارة."
                            } else {
                                val shizukuStatus = if (shizukuInstalled) "Shizuku detected" else "Shizuku not installed"
                                "Multi-Display App Hosting (Optional): $shizukuStatus · enables third-party apps on car display."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = DriveBridgeColors.TextSecondary,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenOverlaySettings,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(stringResource(R.string.setup_overlay_access_btn))
                    }
                }
            }

            2 -> {
                SetupCard(
                    title = stringResource(R.string.setup_step2_title),
                    description = stringResource(R.string.setup_step2_desc),
                    icon = Icons.Rounded.Settings,
                ) {
                    Button(
                        onClick = onOpenAndroidAuto,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(stringResource(R.string.action_open_aa), fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    val certReady = identityStatus is IdentityLoadResult.Ready
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (certReady) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (certReady) DriveBridgeColors.AccentGreen else DriveBridgeColors.AccentAmber,
                        )
                        val certText = when (identityStatus) {
                            is IdentityLoadResult.Ready ->
                                stringResource(R.string.setup_cert_ready, identityStatus.subjectDn)
                            is IdentityLoadResult.Missing ->
                                stringResource(R.string.setup_cert_missing, identityStatus.expectedDir)
                            is IdentityLoadResult.Invalid ->
                                "${identityStatus.reason} (${identityStatus.expectedDir})"
                        }
                        Text(
                            text = certText,
                            style = MaterialTheme.typography.bodySmall,
                            color = DriveBridgeColors.TextSecondary,
                        )
                    }
                }
            }

            else -> {
                SetupCard(
                    title = stringResource(R.string.setup_step3_title),
                    description = stringResource(R.string.setup_step3_desc),
                    icon = Icons.Rounded.DirectionsCar,
                ) {
                    Text(
                        text = stringResource(R.string.cable_guide_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriveBridgeColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onScanWireless,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            if (isArabic) "البحث عن شاشة لاسلكية" else "Scan Wireless Car Screen",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f, fill = false))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (step > 1) {
                OutlinedButton(
                    onClick = { step -= 1 },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.setup_back))
                }
            }
            Button(
                onClick = {
                    if (step < 3) step += 1 else onFinishSetup()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    text = if (step < 3) {
                        stringResource(R.string.setup_next)
                    } else {
                        stringResource(R.string.setup_finish)
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun SetupCard(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, contentDescription = null, tint = DriveBridgeColors.AccentTeal)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = DriveBridgeColors.TextPrimary,
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = DriveBridgeColors.TextSecondary,
            )
            content()
        }
    }
}

@Composable
private fun PermissionBullet(text: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("•", color = DriveBridgeColors.AccentTeal, fontWeight = FontWeight.Bold)
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = DriveBridgeColors.TextPrimary,
        )
    }
}
