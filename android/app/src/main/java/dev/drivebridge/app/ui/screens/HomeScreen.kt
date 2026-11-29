package dev.drivebridge.app.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.drivebridge.app.R
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.ConnectionSnapshot
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.ui.theme.DriveBridgeColors

@Composable
fun HomeScreen(
    isArabic: Boolean,
    snapshot: ConnectionSnapshot,
    onConnectUsb: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenAndroidAuto: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenNearby: () -> Unit,
    onSwitchDisplayMode: (DisplayMode) -> Unit,
    onOpenDashboardPreview: () -> Unit,
    onOpenCarPreview: () -> Unit,
    onOpenDevTools: () -> Unit,
    onShareLogs: () -> Unit,
) {
    val ringColor = when (snapshot.phase) {
        ConnectionPhase.CONNECTED -> DriveBridgeColors.AccentTeal
        ConnectionPhase.CONNECTING,
        ConnectionPhase.SEARCHING,
        ConnectionPhase.FOUND_NEARBY -> DriveBridgeColors.AccentSky
        ConnectionPhase.NEEDS_TAP,
        ConnectionPhase.WIFI_OFF -> DriveBridgeColors.AccentAmber
        ConnectionPhase.FAILED,
        ConnectionPhase.NOT_FOUND -> DriveBridgeColors.AccentRed
        ConnectionPhase.IDLE -> DriveBridgeColors.BorderSubtle
    }

    val titleRes = when (snapshot.phase) {
        ConnectionPhase.IDLE -> R.string.phase_idle_title
        ConnectionPhase.SEARCHING -> R.string.phase_searching_title
        ConnectionPhase.FOUND_NEARBY -> R.string.phase_found_title
        ConnectionPhase.CONNECTING -> R.string.phase_connecting_title
        ConnectionPhase.NEEDS_TAP -> R.string.phase_needs_tap_title
        ConnectionPhase.CONNECTED -> R.string.phase_connected_title
        ConnectionPhase.FAILED -> R.string.phase_failed_title
        ConnectionPhase.NOT_FOUND -> R.string.phase_not_found_title
        ConnectionPhase.WIFI_OFF -> R.string.phase_wifi_off_title
    }

    val subRes = when (snapshot.phase) {
        ConnectionPhase.IDLE -> R.string.phase_idle_sub
        ConnectionPhase.SEARCHING -> R.string.phase_searching_sub
        ConnectionPhase.FOUND_NEARBY -> R.string.phase_found_sub
        ConnectionPhase.CONNECTING -> R.string.phase_connecting_sub
        ConnectionPhase.NEEDS_TAP -> R.string.phase_needs_tap_sub
        ConnectionPhase.CONNECTED -> R.string.phase_connected_sub
        ConnectionPhase.FAILED -> R.string.phase_failed_sub
        ConnectionPhase.NOT_FOUND -> R.string.phase_not_found_sub
        ConnectionPhase.WIFI_OFF -> R.string.phase_wifi_off_sub
    }

    val detail = if (isArabic) snapshot.detailAr else snapshot.detailEn
    val infinite = rememberInfiniteTransition(label = "ringPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse),
        label = "pulse",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Animated Status Ring
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(210.dp)
                .padding(8.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 14.dp.toPx()
                drawCircle(
                    color = ringColor.copy(alpha = 0.14f * pulse),
                    radius = size.minDimension * 0.49f,
                )
                drawCircle(
                    color = ringColor.copy(alpha = 0.30f),
                    radius = size.minDimension * 0.43f,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                drawCircle(
                    color = ringColor,
                    radius = size.minDimension * 0.37f,
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.DirectionsCar,
                    contentDescription = null,
                    tint = ringColor,
                    modifier = Modifier.size(44.dp),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = snapshot.phase.name.replace('_', ' '),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = ringColor,
                )
            }
        }

        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = DriveBridgeColors.TextPrimary,
            textAlign = TextAlign.Center,
        )

        Text(
            text = detail.ifBlank { stringResource(subRes) },
            style = MaterialTheme.typography.bodyMedium,
            color = DriveBridgeColors.TextSecondary,
            textAlign = TextAlign.Center,
        )

        // Phase-specific Primary Action Button
        when (snapshot.phase) {
            ConnectionPhase.CONNECTED, ConnectionPhase.CONNECTING -> {
                Button(
                    onClick = onDisconnect,
                    colors = ButtonDefaults.buttonColors(containerColor = DriveBridgeColors.AccentRed),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(stringResource(R.string.action_disconnect), fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
            ConnectionPhase.WIFI_OFF -> {
                Button(
                    onClick = onOpenWifiSettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.action_wifi_settings), fontWeight = FontWeight.Bold)
                }
            }
            ConnectionPhase.NEEDS_TAP -> {
                Button(
                    onClick = onOpenAndroidAuto,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(stringResource(R.string.action_open_aa), fontWeight = FontWeight.Bold)
                }
            }
            ConnectionPhase.FAILED, ConnectionPhase.NOT_FOUND -> {
                Button(
                    onClick = onConnectUsb,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(stringResource(R.string.action_try_again), fontWeight = FontWeight.Bold)
                }
            }
            else -> {
                Button(
                    onClick = onConnectUsb,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.Usb, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.action_connect_now), fontWeight = FontWeight.Bold)
                }
            }
        }

        // Switch Car Screen Output Mode: Android Auto vs Infotainment Dashboard vs Apps Host
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (isArabic) "وضع عرض شاشة السيارة" else "Car Screen Output Mode",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = DriveBridgeColors.TextPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val aaSelected = snapshot.displayMode == DisplayMode.ANDROID_AUTO
                    val dashSelected = snapshot.displayMode == DisplayMode.DASHBOARD
                    val appHostSelected = snapshot.displayMode == DisplayMode.APP_HOST
                    Button(
                        onClick = { onSwitchDisplayMode(DisplayMode.ANDROID_AUTO) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (aaSelected) DriveBridgeColors.AccentTeal else DriveBridgeColors.SurfaceElevated,
                            contentColor = if (aaSelected) Color(0xFF031917) else DriveBridgeColors.TextPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(stringResource(R.string.action_mode_aa), fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Button(
                        onClick = { onSwitchDisplayMode(DisplayMode.DASHBOARD) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (dashSelected) DriveBridgeColors.AccentTeal else DriveBridgeColors.SurfaceElevated,
                            contentColor = if (dashSelected) Color(0xFF031917) else DriveBridgeColors.TextPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(stringResource(R.string.action_mode_dashboard), fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Button(
                        onClick = { onSwitchDisplayMode(DisplayMode.APP_HOST) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (appHostSelected) DriveBridgeColors.AccentTeal else DriveBridgeColors.SurfaceElevated,
                            contentColor = if (appHostSelected) Color(0xFF031917) else DriveBridgeColors.TextPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(stringResource(R.string.action_mode_app_host), fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }

        // Cable Guide Card
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Usb, contentDescription = null, tint = DriveBridgeColors.AccentSky)
                    Text(
                        text = stringResource(R.string.cable_guide_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = DriveBridgeColors.TextPrimary,
                    )
                }
                Text(
                    text = stringResource(R.string.cable_guide_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = DriveBridgeColors.TextSecondary,
                )
            }
        }

        // Secondary Actions Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onOpenNearby,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.action_choose_car), maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenDashboardPreview,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.nav_dashboard), maxLines = 1)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TextButton(onClick = onOpenCarPreview) {
                Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text(stringResource(R.string.action_car_preview))
            }
            TextButton(onClick = onOpenDevTools) {
                Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text(stringResource(R.string.action_dev_tools))
            }
            TextButton(onClick = onShareLogs) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text(stringResource(R.string.action_send_logs))
            }
        }
    }
}
