package dev.drivebridge.app

import android.Manifest
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.activity.compose.BackHandler
import android.content.res.Configuration
import java.util.Locale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import dev.drivebridge.app.service.UsbLinkForegroundService
import dev.drivebridge.app.settings.AppLanguage
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.ui.screens.AboutScreen
import dev.drivebridge.app.ui.screens.CarCareScreen
import dev.drivebridge.app.ui.screens.DashboardScreen
import dev.drivebridge.app.ui.screens.HelpScreen
import dev.drivebridge.app.ui.screens.HomeScreen
import dev.drivebridge.app.ui.screens.NearbyCarsScreen
import dev.drivebridge.app.ui.screens.SettingsScreen
import dev.drivebridge.app.ui.screens.SetupWizardScreen
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.ui.theme.DriveBridgeTheme
import dev.drivebridge.app.update.UpdateCheckResult
import kotlinx.coroutines.launch

enum class Screen {
    SETUP,
    HOME,
    NEARBY,
    CARE,
    SETTINGS,
    HELP,
    ABOUT,
    DASHBOARD,
}

class MainActivity : ComponentActivity() {

    private lateinit var app: DriveBridgeApp

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        app.logger.i("Permissions", "Runtime permissions result: $results")
        app.telemetryRepository.refreshLocationPermissionAndStartIfNeeded()
    }

    /** Photo picker (no storage permission needed) → becomes the car dashboard wallpaper. */
    private val wallpaperPicker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val ok = runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                dev.drivebridge.app.video.DashboardWallpaper.customFile(this).outputStream().use { input.copyTo(it) }
            } != null
        }.getOrDefault(false)
        if (ok) {
            dev.drivebridge.app.video.DashboardWallpaper.setChoice(this, "builtin-reset")
            dev.drivebridge.app.video.DashboardWallpaper.setChoice(this, dev.drivebridge.app.video.DashboardWallpaper.CUSTOM)
        }
        android.widget.Toast.makeText(
            this,
            if (ok) "✓" else "Couldn't use that photo",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }

    private fun pickWallpaperFromGallery() {
        wallpaperPicker.launch(
            androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    /** Copies the phone's wallpaper when Android allows it; newer Android versions block this for apps. */
    private fun usePhoneWallpaper() {
        val bmp = runCatching {
            val d = android.app.WallpaperManager.getInstance(this).drawable ?: return@runCatching null
            val w = d.intrinsicWidth.coerceAtLeast(1)
            val h = d.intrinsicHeight.coerceAtLeast(1)
            android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                val c = android.graphics.Canvas(b)
                d.setBounds(0, 0, w, h)
                d.draw(c)
            }
        }.getOrNull()
        if (bmp == null) {
            android.widget.Toast.makeText(
                this,
                "Android blocks reading the wallpaper here — pick it from the gallery instead",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            pickWallpaperFromGallery()
            return
        }
        runCatching {
            dev.drivebridge.app.video.DashboardWallpaper.customFile(this).outputStream().use {
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
            }
            dev.drivebridge.app.video.DashboardWallpaper.setChoice(this, "builtin-reset")
            dev.drivebridge.app.video.DashboardWallpaper.setChoice(this, dev.drivebridge.app.video.DashboardWallpaper.CUSTOM)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as DriveBridgeApp

        // On a recreate (rotation, theme, language) the old attach intent is redelivered; don't restart the car link.
        if (savedInstanceState == null) handleIncomingUsbIntent(intent)

        setContent {
            DriveBridgeTheme {
                DriveBridgeRoot(
                    app = app,
                    onRequestPermissions = { requestAllNeededPermissions() },
                    onOpenNotificationAccessSettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    },
                    onOpenOverlaySettings = {
                        runCatching {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName"),
                                )
                            )
                        }
                    },
                    onOpenAndroidAuto = { openAndroidAutoSettings() },
                    onOpenWifiSettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                    },
                    onDialPhone = { number ->
                        runCatching {
                            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
                        }
                    },
                    onOpenCarPreview = {
                        startActivity(Intent(this, CarPreviewActivity::class.java))
                    },
                    onOpenDevTools = {
                        startActivity(Intent(this, DeveloperToolsActivity::class.java))
                    },
                    onShareLogs = { app.logger.shareLogs(this) },
                    onPickWallpaperFromGallery = { pickWallpaperFromGallery() },
                    onUsePhoneWallpaper = { usePhoneWallpaper() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.mediaController.refreshSessions()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingUsbIntent(intent)
    }

    private fun handleIncomingUsbIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return
        val accessory: UsbAccessory? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY)
        }
        app.logger.i("MainActivity", "Launched by USB_ACCESSORY_ATTACHED (${accessory?.model})")
        UsbLinkForegroundService.startUsb(this, accessory)
    }

    private fun requestAllNeededPermissions() {
        val missing = dev.drivebridge.app.ui.screens.SetupChecks.runtimePermissions().filter {
            androidx.core.content.ContextCompat.checkSelfPermission(this, it) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }

    /** Opens the Android Auto app (its settings); the Play Store only if AA is not installed. */
    private fun openAndroidAutoSettings() {
        if (!dev.drivebridge.app.aa.AndroidAutoLauncher.open(this)) {
            android.widget.Toast.makeText(this, "Android Auto", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriveBridgeRoot(
    app: DriveBridgeApp,
    onRequestPermissions: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAndroidAuto: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onDialPhone: (String) -> Unit,
    onOpenCarPreview: () -> Unit,
    onOpenDevTools: () -> Unit,
    onShareLogs: () -> Unit,
    onPickWallpaperFromGallery: () -> Unit = {},
    onUsePhoneWallpaper: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val settings by app.settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
    val connSnapshot by app.connectionState.snapshot.collectAsState()
    val carCareState by app.carCareRepository.stateFlow.collectAsState(initial = dev.drivebridge.app.care.CarCareState())
    val liveCarState by app.carCareRepository.liveCarState.collectAsState()
    val discoveredCars by app.wirelessManager.discoveredCars.collectAsState()
    val rememberedCars by app.wirelessManager.rememberedCarsFlow.collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(Screen.HOME) }
    var initializedRoute by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    val identityStatus = remember(currentScreen) { app.aaIdentity.load() }
    val notificationAccessGranted = remember(currentScreen) {
        dev.drivebridge.app.notifications.NotificationBridge.isNotificationAccessEnabled(app)
    }
    val multiDisplayCap = remember(currentScreen) {
        app.installedAppsRepository.checkMultiDisplayCapability(null, false)
    }

    LaunchedEffect(settings.setupCompleted) {
        if (!initializedRoute) {
            currentScreen = if (settings.setupCompleted) Screen.HOME else Screen.SETUP
            initializedRoute = true
        }
    }

    val isArabic = settings.language == AppLanguage.AR
    val layoutDir = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    // Back from a secondary screen returns Home instead of closing the app.
    BackHandler(enabled = currentScreen != Screen.HOME && currentScreen != Screen.SETUP) {
        currentScreen = Screen.HOME
    }

    // stringResource() must follow the in-app language, not the phone's system language.
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val localizedConfig = remember(isArabic, baseConfig) {
        Configuration(baseConfig).apply { setLocale(Locale(if (isArabic) "ar" else "en")) }
    }
    val localizedContext = remember(localizedConfig) { baseContext.createConfigurationContext(localizedConfig) }

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDir,
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfig,
    ) {
        val showBottomNav = currentScreen in setOf(Screen.HOME, Screen.NEARBY, Screen.CARE, Screen.SETTINGS)

        Scaffold(
            containerColor = DriveBridgeColors.BgCanvas,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (currentScreen) {
                                Screen.SETUP -> stringResource(R.string.setup_title)
                                Screen.HOME -> stringResource(R.string.app_name)
                                Screen.NEARBY -> stringResource(R.string.nearby_title)
                                Screen.CARE -> stringResource(R.string.care_title)
                                Screen.SETTINGS -> stringResource(R.string.settings_title)
                                Screen.HELP -> stringResource(R.string.help_title)
                                Screen.ABOUT -> stringResource(R.string.about_title)
                                Screen.DASHBOARD -> stringResource(R.string.nav_dashboard)
                            },
                            fontWeight = FontWeight.ExtraBold,
                        )
                    },
                    navigationIcon = {
                        if (!showBottomNav && currentScreen != Screen.SETUP) {
                            IconButton(onClick = { currentScreen = Screen.HOME }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DriveBridgeColors.SurfaceCard,
                        titleContentColor = DriveBridgeColors.TextPrimary,
                    ),
                )
            },
            bottomBar = {
                if (showBottomNav) {
                    NavigationBar(containerColor = DriveBridgeColors.SurfaceCard) {
                        NavigationBarItem(
                            selected = currentScreen == Screen.HOME,
                            onClick = { currentScreen = Screen.HOME },
                            icon = { Icon(Icons.Rounded.DirectionsCar, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_home)) },
                        )
                        NavigationBarItem(
                            selected = currentScreen == Screen.NEARBY,
                            onClick = { currentScreen = Screen.NEARBY },
                            icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_nearby)) },
                        )
                        NavigationBarItem(
                            selected = currentScreen == Screen.CARE,
                            onClick = { currentScreen = Screen.CARE },
                            icon = { Icon(Icons.Rounded.Build, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_care)) },
                        )
                        NavigationBarItem(
                            selected = currentScreen == Screen.SETTINGS,
                            onClick = { currentScreen = Screen.SETTINGS },
                            icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_settings)) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (currentScreen) {
                    Screen.SETUP -> SetupWizardScreen(
                        isArabic = isArabic,
                        identityStatus = identityStatus,
                        notificationAccessGranted = notificationAccessGranted,
                        overlayPermissionGranted = multiDisplayCap.overlayPermissionGranted,
                        shizukuInstalled = multiDisplayCap.shizukuInstalled,
                        onRequestPermissions = onRequestPermissions,
                        onOpenNotificationAccessSettings = onOpenNotificationAccessSettings,
                        onOpenOverlaySettings = onOpenOverlaySettings,
                        onOpenAndroidAuto = onOpenAndroidAuto,
                        onScanWireless = {
                            app.wirelessManager.startDiscovery(rememberedCars.map { it.id }.toSet())
                            currentScreen = Screen.NEARBY
                        },
                        onFinishSetup = {
                            scope.launch {
                                app.settingsRepository.updateSettings { it.copy(setupCompleted = true) }
                            }
                            currentScreen = Screen.HOME
                        },
                        ensureIdentity = { app.aaIdentity.ensureReady() },
                    )

                    Screen.HOME -> HomeScreen(
                        isArabic = isArabic,
                        snapshot = connSnapshot,
                        onConnectUsb = { UsbLinkForegroundService.startUsb(app) },
                        onDisconnect = { UsbLinkForegroundService.stop(app) },
                        onOpenAndroidAuto = onOpenAndroidAuto,
                        onOpenWifiSettings = onOpenWifiSettings,
                        onOpenNearby = { currentScreen = Screen.NEARBY },
                        onSwitchDisplayMode = { mode ->
                            app.connectionState.setDisplayMode(mode)
                            UsbLinkForegroundService.switchDisplayMode(app, mode)
                        },
                        onOpenDashboardPreview = { currentScreen = Screen.DASHBOARD },
                        onOpenCarPreview = onOpenCarPreview,
                        onOpenDevTools = onOpenDevTools,
                        onShareLogs = onShareLogs,
                        onPickWallpaperFromGallery = onPickWallpaperFromGallery,
                        onUsePhoneWallpaper = onUsePhoneWallpaper,
                        onToggleLanguage = {
                            scope.launch {
                                app.settingsRepository.updateSettings {
                                    it.copy(language = if (it.language == AppLanguage.AR) AppLanguage.EN else AppLanguage.AR)
                                }
                            }
                        },
                    )

                    Screen.NEARBY -> NearbyCarsScreen(
                        isArabic = isArabic,
                        wirelessPhase = connSnapshot.wirelessPhase,
                        discovered = discoveredCars,
                        remembered = rememberedCars,
                        hasPermission = app.wirelessManager.hasNearbyPermission(),
                        onRequestPermission = onRequestPermissions,
                        onStartScan = {
                            app.wirelessManager.startDiscovery(rememberedCars.map { it.id }.toSet())
                        },
                        onConnectCar = { host, port, name ->
                            UsbLinkForegroundService.startWireless(app, host, port, name)
                            currentScreen = Screen.HOME
                        },
                        onForgetCar = { id ->
                            scope.launch { app.wirelessManager.forgetCar(id) }
                        },
                    )

                    Screen.CARE -> CarCareScreen(
                        isArabic = isArabic,
                        state = carCareState,
                        liveCarState = liveCarState,
                        onUpdateProfile = { p -> scope.launch { app.carCareRepository.updateProfile(p) } },
                        onAddMaintenance = { m -> scope.launch { app.carCareRepository.addMaintenance(m) } },
                        onDeleteMaintenance = { id -> scope.launch { app.carCareRepository.deleteMaintenance(id) } },
                        onAddFuel = { f -> scope.launch { app.carCareRepository.addFuel(f) } },
                        onDeleteFuel = { id -> scope.launch { app.carCareRepository.deleteFuel(id) } },
                        onAddExpense = { e -> scope.launch { app.carCareRepository.addExpense(e) } },
                        onDeleteExpense = { id -> scope.launch { app.carCareRepository.deleteExpense(id) } },
                        onUpsertWorkshop = { w -> scope.launch { app.carCareRepository.upsertWorkshop(w) } },
                        onDeleteWorkshop = { id -> scope.launch { app.carCareRepository.deleteWorkshop(id) } },
                        onAddSos = { c -> scope.launch { app.carCareRepository.addEmergencyContact(c) } },
                        onDeleteSos = { id -> scope.launch { app.carCareRepository.deleteEmergencyContact(id) } },
                        onDialPhone = onDialPhone,
                    )

                    Screen.SETTINGS -> SettingsScreen(
                        settings = settings,
                        identityStatus = identityStatus,
                        updateResult = updateResult,
                        notificationAccessGranted = notificationAccessGranted,
                        onOpenNotificationAccessSettings = onOpenNotificationAccessSettings,
                        onUpdateSettings = { transform ->
                            scope.launch { app.settingsRepository.updateSettings(transform) }
                        },
                        onSaveProfile = { name ->
                            scope.launch { app.settingsRepository.saveCurrentAsProfile(name) }
                        },
                        onApplyProfile = { profile ->
                            scope.launch { app.settingsRepository.applyProfile(profile) }
                        },
                        onDeleteProfile = { id ->
                            scope.launch { app.settingsRepository.deleteProfile(id) }
                        },
                        onCheckUpdates = {
                            scope.launch {
                                updateResult = app.updateChecker.checkForUpdates(settings.updateFeedUrl)
                            }
                        },
                        onOpenHelp = { currentScreen = Screen.HELP },
                        onOpenAbout = { currentScreen = Screen.ABOUT },
                        onOpenCarPreview = onOpenCarPreview,
                        onOpenDevTools = onOpenDevTools,
                    )

                    Screen.HELP -> HelpScreen(
                        onRunSetupAgain = { currentScreen = Screen.SETUP },
                        onShareLogs = onShareLogs,
                    )

                    Screen.ABOUT -> AboutScreen(
                        identityPath = app.aaIdentity.identityDir.absolutePath,
                        onOpenDevTools = onOpenDevTools,
                    )

                    Screen.DASHBOARD -> DashboardScreen(
                        app = app,
                        settings = settings,
                        liveCarState = liveCarState,
                        onSwitchDisplayMode = { mode ->
                            app.connectionState.setDisplayMode(mode)
                            UsbLinkForegroundService.switchDisplayMode(app, mode)
                            if (mode == dev.drivebridge.app.connection.DisplayMode.ANDROID_AUTO) {
                                currentScreen = Screen.HOME
                            }
                        },
                    )
                }
            }
        }
    }
}
