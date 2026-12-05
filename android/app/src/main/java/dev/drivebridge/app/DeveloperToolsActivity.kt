package dev.drivebridge.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.drivebridge.app.diagnostics.SniffDirection
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.ui.theme.DriveBridgeTheme

/**
 * Developer Tools Activity:
 * - Live FPS & throughput performance counters
 * - Protocol Sniffer hex dump (TX/RX car transport frames) for vendor protocol capture
 * - DiagnosticLogger event viewer + Crash Marker + FileProvider log sharing
 */
class DeveloperToolsActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as DriveBridgeApp

        setContent {
            DriveBridgeTheme {
                val logs by app.logger.logs.collectAsState()
                val packets by app.logger.sniffedPackets.collectAsState()
                val snifferEnabled by app.logger.snifferEnabled.collectAsState()
                val perf by app.logger.perf.collectAsState()
                var modeTab by remember { mutableIntStateOf(0) } // 0 = Sniffer, 1 = Event Log
                var ownCert by remember { mutableStateOf(app.aaIdentity.ownCertificateActive) }
                var certBusy by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()

                Scaffold(
                    containerColor = DriveBridgeColors.BgCanvas,
                    topBar = {
                        TopAppBar(
                            title = { Text("Developer Tools & Sniffer", fontWeight = FontWeight.Bold) },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = DriveBridgeColors.SurfaceCard,
                                titleContentColor = DriveBridgeColors.TextPrimary,
                            ),
                            actions = {
                                OutlinedButton(
                                    onClick = { app.logger.shareLogs(this@DeveloperToolsActivity) },
                                    modifier = Modifier.padding(end = 8.dp),
                                ) {
                                    Text("Share Logs")
                                }
                            },
                        )
                    },
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Performance Stats Card
                        Card(
                            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "AA Decode: ${perf.aaDecodeFps} fps · Car Encode: ${perf.carEncodeFps} fps · TX: ${perf.txKbps} kbps",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = DriveBridgeColors.AccentTeal,
                                )
                                Text(
                                    text = "TX Frames: ${perf.txFrames} · RX Packets: ${perf.rxPackets}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = DriveBridgeColors.TextSecondary,
                                )
                            }
                        }

                        // TEST: Dashvia's own Android Auto certificate instead of the downloaded aasdk one
                        Card(
                            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    if (ownCert) "شهادة Dashvia الخاصة: مفعّلة (تجربة)" else "شهادة Android Auto: المحمّلة (aasdk)",
                                    fontWeight = FontWeight.Bold,
                                    color = DriveBridgeColors.TextPrimary,
                                )
                                Text(
                                    "تجربة: هل يقبل Android Auto شهادة خاصة بالتطبيق؟ بعد التبديل افصل كابل السيارة ثم أعد توصيله، " +
                                        "ثم أرسل السجل. إذا لم يعمل Android Auto فارجع إلى الشهادة المحمّلة.",
                                    fontSize = 12.sp,
                                    color = DriveBridgeColors.TextSecondary,
                                )
                                OutlinedButton(
                                    enabled = !certBusy,
                                    onClick = {
                                        certBusy = true
                                        scope.launch {
                                            runCatching {
                                                if (ownCert) app.aaIdentity.useDownloadedCertificate() else app.aaIdentity.useOwnCertificate()
                                            }.onFailure { app.logger.e("AaIdentity", "Own certificate switch failed", it) }
                                            ownCert = app.aaIdentity.ownCertificateActive
                                            certBusy = false
                                        }
                                    },
                                ) {
                                    Text(if (ownCert) "ارجع للشهادة المحمّلة" else "جرّب شهادة Dashvia الخاصة")
                                }
                            }
                        }

                        // Last Crash Marker Banner
                        perf.lastCrashSummary?.let { crash ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.AccentRed.copy(alpha = 0.16f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Previous Crash Marker Detected", fontWeight = FontWeight.Bold, color = DriveBridgeColors.AccentRed)
                                    Text(crash.take(240), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                    OutlinedButton(onClick = { app.logger.clearCrashMarker() }) {
                                        Text("Dismiss Marker")
                                    }
                                }
                            }
                        }

                        // Sniffer / Log Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = modeTab == 0,
                                    onClick = { modeTab = 0 },
                                    label = { Text("Sniffer (${packets.size})") },
                                )
                                FilterChip(
                                    selected = modeTab == 1,
                                    onClick = { modeTab = 1 },
                                    label = { Text("Logs (${logs.size})") },
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Sniff", fontSize = 12.sp)
                                Switch(
                                    checked = snifferEnabled,
                                    onCheckedChange = { app.logger.setSnifferEnabled(it) },
                                )
                            }
                        }

                        if (modeTab == 0) {
                            Button(
                                onClick = { app.logger.clearSniffer() },
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Clear Captured Hex")
                            }
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(packets.reversed(), key = { it.id }) { pkt ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(
                                                text = "${pkt.direction} · ${pkt.transport} · ${pkt.length} B",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (pkt.direction == SniffDirection.TX) {
                                                    DriveBridgeColors.AccentSky
                                                } else {
                                                    DriveBridgeColors.AccentTeal
                                                },
                                            )
                                            Text(
                                                text = pkt.hexPreview,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = DriveBridgeColors.TextPrimary,
                                            )
                                            Text(
                                                text = pkt.asciiPreview,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = DriveBridgeColors.TextSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(logs.reversed()) { entry ->
                                    Text(
                                        text = entry.formatLine(),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = DriveBridgeColors.TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
