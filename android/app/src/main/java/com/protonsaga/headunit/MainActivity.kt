package com.protonsaga.headunit

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.protonsaga.headunit.obd.Obd2MockService
import com.protonsaga.headunit.obd.Obd2Telemetry

private val OledDarkColorScheme = darkColorScheme(
    background = Color(0xFF0B0F17),
    surface = Color(0xFF151B26),
    primary = Color(0xFF06B6D4),
    secondary = Color(0xFF38BDF8),
    error = Color(0xFFEF4444),
    onBackground = Color(0xFFF8FAFC),
    onSurface = Color(0xFFF8FAFC)
)

private val DaylightColorScheme = lightColorScheme(
    background = Color(0xFFEEF2F6),
    surface = Color(0xFFFFFFFF),
    primary = Color(0xFF0284C7),
    secondary = Color(0xFF0EA5E9),
    error = Color(0xFFDC2626),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A)
)

class MainActivity : ComponentActivity() {
    private val mockService = Obd2MockService()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Lock strictly to horizontal landscape & keep screen awake
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveMode()
        handleCarUsbConnectionIntent(intent)

        // Start OBD2 Mock Service by default so gauges work immediately in emulator
        mockService.startSimulation()

        setContent {
            var isArabic by remember { mutableStateOf(true) }
            var isDarkMode by remember { mutableStateOf(true) }
            val telemetry by mockService.telemetry.collectAsState()
            val demoMode by mockService.demoEnabled.collectAsState()

            val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

            // Automatic RTL/LTR mirroring across all Material 3 Navigation, Rows, and Grids
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                MaterialTheme(
                    colorScheme = if (isDarkMode) OledDarkColorScheme else DaylightColorScheme
                ) {
                    ProtonSagaHeadUnitRoot(
                        isArabic = isArabic,
                        isDarkMode = isDarkMode,
                        telemetry = telemetry,
                        demoMode = demoMode,
                        onToggleLanguage = { isArabic = !isArabic },
                        onToggleTheme = { isDarkMode = !isDarkMode },
                        onToggleDemoMode = { enabled -> mockService.setDemoMode(enabled) },
                        onLaunchAndroidAuto = { launchFullAndroidAuto(this) },
                        onMediaKey = { keyCode -> dispatchMediaKey(this, keyCode) }
                    )
                }
            }
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCarUsbConnectionIntent(intent)
    }

    /**
     * Triggered when the user selects Proton Saga 2025 Cockpit instead of CarbitLink EasyConnection
     * from Android's USB Accessory chooser upon plugging the phone into the car head unit.
     */
    private fun handleCarUsbConnectionIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
            val accessory: UsbAccessory? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY)
            }
            if (accessory != null) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                enableImmersiveMode()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Re-lock fullscreen landscape when CarbitLink / EasyConnection floating ball closes
        if (hasFocus) {
            enableImmersiveMode()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mockService.release()
    }
}

/**
 * Smart Android Auto launcher checking Head Unit Reloaded first, then official Android Auto.
 */
fun launchFullAndroidAuto(context: Context): Boolean {
    val priorityPackages = listOf(
        "gb.xxy.hr",
        "gb.xxy.trial",
        "com.google.android.projection.gearhead"
    )
    val pm = context.packageManager
    for (pkg in priorityPackages) {
        val intent = pm.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return true
        }
    }
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    return false
}

/**
 * CarbitLink / EasyConnection launcher & bridge for Proton Saga 2025 factory 7-inch head units.
 * Supports USB and Wi-Fi mirroring while keeping MainActivity alive via resizeableActivity + configChanges.
 */
fun launchCarbitLinkEasyConnection(context: Context): Boolean {
    val carbitPackages = listOf(
        "net.easyconn",
        "com.carbitlink.easyconnection",
        "net.easyconn.carman.neutral.pad",
        "com.carbit.carlink"
    )
    val pm = context.packageManager
    for (pkg in carbitPackages) {
        val intent = pm.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
            return true
        }
    }
    return false
}

fun dispatchMediaKey(context: Context, keyCode: Int) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
}

@Composable
fun ProtonSagaHeadUnitRoot(
    isArabic: Boolean,
    isDarkMode: Boolean,
    telemetry: Obd2Telemetry,
    demoMode: Boolean,
    onToggleLanguage: () -> Unit,
    onToggleTheme: () -> Unit,
    onToggleDemoMode: (Boolean) -> Unit,
    onLaunchAndroidAuto: () -> Unit,
    onMediaKey: (Int) -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = if (isArabic) {
        listOf("غرفة القيادة", "يوتيوب", "المتصفح", "التطبيقات", "الإعدادات")
    } else {
        listOf("Cockpit", "YouTube", "Browser", "Apps", "Settings")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Navigation Bar: uses Arrangement.Start and Arrangement.End for automatic RTL mirroring
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                tabs.forEachIndexed { index, label ->
                    Surface(
                        onClick = { selectedTab = index },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selectedTab == index) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        modifier = Modifier
                            .height(56.dp)
                            .padding(end = 8.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 18.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selectedTab == index) Color.Black else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onToggleTheme,
                    modifier = Modifier.height(56.dp)
                ) {
                    Text(if (isDarkMode) (if (isArabic) "ليلي" else "Night") else (if (isArabic) "نهاري" else "Day"))
                }
            }
        }

        // Main Content Area (3-panel Cockpit or RTL-mirrored Grids/Settings)
        when (selectedTab) {
            0 -> CockpitThreePanelLayout(
                isArabic = isArabic,
                telemetry = telemetry,
                onMediaKey = onMediaKey,
                modifier = Modifier.weight(1f)
            )
            3 -> AppsRtlGrid(
                isArabic = isArabic,
                modifier = Modifier.weight(1f)
            )
            4 -> SettingsRtlScreen(
                isArabic = isArabic,
                demoMode = demoMode,
                onToggleLanguage = onToggleLanguage,
                onToggleDemoMode = onToggleDemoMode,
                modifier = Modifier.weight(1f)
            )
            else -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(tabs[selectedTab], fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Bottom Action Dock: Arrangement.Start + Arrangement.End mirrors automatically in RTL
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onLaunchAndroidAuto,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Text(
                    text = if (isArabic) "الانتقال إلى Android Auto الكامل" else "Switch to Full Android Auto",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Button(
                onClick = { selectedTab = 3 },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .width(160.dp)
                    .fillMaxHeight()
            ) {
                Text(
                    text = if (isArabic) "المكالمات" else "Phone",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun CockpitThreePanelLayout(
    isArabic: Boolean,
    telemetry: Obd2Telemetry,
    onMediaKey: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    // Row automatically mirrors panel order when LocalLayoutDirection is LayoutDirection.Rtl
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Start Panel (34%): Leaflet Map WebView container
        Card(
            modifier = Modifier
                .weight(0.34f)
                .fillMaxHeight(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = if (isArabic) "الخريطة والملاحة المباشرة" else "Live Map & Navigation",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {},
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                    ) {
                        Text(if (isArabic) "خرائط جوجل" else "Google Maps")
                    }
                    Button(
                        onClick = {},
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                    ) {
                        Text(if (isArabic) "المنزل / العمل" else "Home / Work")
                    }
                }
            }
        }

        // Center Panel (33%): Proton Saga 2025 + Speed Limit + OBD2 Metrics
        Card(
            modifier = Modifier
                .weight(0.33f)
                .fillMaxHeight(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${telemetry.simulatedSpeedLimitKmh} km/h",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = "Proton Saga 2025",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${telemetry.coolantTempC}°C", fontWeight = FontWeight.Bold)
                    Text("${telemetry.batteryVoltage}V", fontWeight = FontWeight.Bold)
                    Text(if (telemetry.isDemoMode) "DEMO" else "OBD2", fontWeight = FontWeight.Bold)
                }
            }
        }

        // End Panel (33%): Sport Speedometer, RPM & Media
        Card(
            modifier = Modifier
                .weight(0.33f)
                .fillMaxHeight(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${telemetry.speedKmh}",
                    fontSize = 56.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${telemetry.rpm} RPM",
                    fontSize = 18.sp,
                    color = if (telemetry.rpm > 5500) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Button(onClick = { onMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }, modifier = Modifier.height(56.dp)) { Text("Prev") }
                    Button(onClick = { onMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }, modifier = Modifier.height(56.dp)) { Text("Play") }
                    Button(onClick = { onMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }, modifier = Modifier.height(56.dp)) { Text("Next") }
                }
            }
        }
    }
}

@Composable
fun AppsRtlGrid(isArabic: Boolean, modifier: Modifier = Modifier) {
    val apps = if (isArabic) {
        listOf("خرائط جوجل", "يوتيوب", "سبوتيفاي", "واتساب", "المكالمات", "فحص OBD2", "الراديو", "Android Auto")
    } else {
        listOf("Google Maps", "YouTube", "Spotify", "WhatsApp", "Phone", "OBD2 Scanner", "FM Radio", "Android Auto")
    }
    // LazyVerticalGrid automatically mirrors start-to-end flow under LocalLayoutDirection.Rtl
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(apps) { appName ->
            Card(
                modifier = Modifier.height(84.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(text = appName, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable
fun SettingsRtlScreen(
    isArabic: Boolean,
    demoMode: Boolean,
    onToggleLanguage: () -> Unit,
    onToggleDemoMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isArabic) "وضع المحاكاة (OBD2 Mock Service)" else "Demo Mode (OBD2 Mock Service)",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Switch(checked = demoMode, onCheckedChange = onToggleDemoMode)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isArabic) "تبديل اللغة (عربي RTL / English LTR)" else "Switch Language (Arabic RTL / English LTR)",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Button(onClick = onToggleLanguage, modifier = Modifier.height(56.dp)) {
                Text(if (isArabic) "English" else "العربية")
            }
        }
    }
}
