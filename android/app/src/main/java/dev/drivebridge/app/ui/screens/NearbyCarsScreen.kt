package dev.drivebridge.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import dev.drivebridge.app.connection.WirelessPhase
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.wireless.DiscoveredCar
import dev.drivebridge.app.wireless.RememberedCar

@Composable
fun NearbyCarsScreen(
    isArabic: Boolean,
    wirelessPhase: WirelessPhase,
    discovered: List<DiscoveredCar>,
    remembered: List<RememberedCar>,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onStartScan: () -> Unit,
    onConnectCar: (host: String, port: Int, name: String) -> Unit,
    onForgetCar: (String) -> Unit,
) {
    var manualHost by remember { mutableStateOf("192.168.43.1") }
    var manualPort by remember { mutableStateOf("5555") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.nearby_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = DriveBridgeColors.TextPrimary,
            )
            OutlinedButton(onClick = onStartScan, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (isArabic) "بحث" else "Scan")
            }
        }

        if (!hasPermission) {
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
                        text = stringResource(R.string.nearby_perm_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = DriveBridgeColors.TextSecondary,
                    )
                    Button(onClick = onRequestPermission, shape = RoundedCornerShape(12.dp)) {
                        Text(stringResource(R.string.setup_grant_btn))
                    }
                }
            }
        }

        if (wirelessPhase == WirelessPhase.SCANNING) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = DriveBridgeColors.AccentTeal,
                )
                Text(
                    text = stringResource(R.string.nearby_scanning),
                    style = MaterialTheme.typography.bodySmall,
                    color = DriveBridgeColors.AccentSky,
                )
            }
        }

        // Discovered nearby screens
        if (discovered.isNotEmpty()) {
            discovered.forEach { car ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Wifi, contentDescription = null, tint = DriveBridgeColors.AccentTeal)
                                Text(
                                    text = car.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (car.isRemembered) {
                                    Surface(
                                        color = DriveBridgeColors.AccentTeal.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.nearby_your_car),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DriveBridgeColors.AccentTeal,
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${car.host}:${car.port}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DriveBridgeColors.TextSecondary,
                            )
                        }
                        Button(
                            onClick = { onConnectCar(car.host, car.port, car.name) },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.action_connect_now))
                        }
                    }
                }
            }
        }

        // Remembered Cars
        Text(
            text = stringResource(R.string.nearby_remembered),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = DriveBridgeColors.TextPrimary,
        )

        if (remembered.isEmpty()) {
            Text(
                text = if (isArabic) "لا توجد سيارات محفوظة بعد." else "No remembered cars yet.",
                style = MaterialTheme.typography.bodySmall,
                color = DriveBridgeColors.TextSecondary,
            )
        } else {
            remembered.forEach { car ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = DriveBridgeColors.AccentSky)
                                Text(car.name, fontWeight = FontWeight.Bold)
                                Surface(
                                    color = DriveBridgeColors.AccentTeal.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.nearby_your_car),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DriveBridgeColors.AccentTeal,
                                    )
                                }
                            }
                            Text(
                                text = "${car.host}:${car.port}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DriveBridgeColors.TextSecondary,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { onConnectCar(car.host, car.port, car.name) },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(stringResource(R.string.action_connect_now))
                            }
                            IconButton(onClick = { onForgetCar(car.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = null, tint = DriveBridgeColors.AccentRed)
                            }
                        }
                    }
                }
            }
        }

        // Manual TCP Connect Card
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
                    text = stringResource(R.string.nearby_manual_connect),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualHost,
                        onValueChange = { manualHost = it },
                        label = { Text(stringResource(R.string.label_host)) },
                        singleLine = true,
                        modifier = Modifier.weight(2f),
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.label_port)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Button(
                    onClick = {
                        val port = manualPort.toIntOrNull() ?: 5555
                        if (manualHost.isNotBlank()) {
                            onConnectCar(manualHost.trim(), port, "TCP Car ($manualHost)")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.action_connect_now), fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}
