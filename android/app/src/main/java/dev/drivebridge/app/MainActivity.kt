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
import androidx.compose.ui.unit.dp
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
import androidx.lifecycle.lifecycleScope

enum class Screen {
    SETUP,
    HOME,
    NEARBY,
    CARE,
    SETTINGS,
    HELP,
    ABOUT,
    DASHBOARD,
    DASHBOARD_TAB,
}

class MainActivity : ComponentActivity() {

    private lateinit var app: DriveBridgeApp

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        app.logger.i("Permissions", "Runtime permissions result: $results")
        app.telemetryRepository.refreshLocationPermissionAndStartIfNeeded()
        // Denied for good ("Don't ask again"): Android answers at once without a dialog, and only the
        // app's settings page can fix it. Once per run, so the guided setup cannot loop into settings.
        val located = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { androidx.core.content.ContextCompat.checkSelfPermission(this, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (!located && System.currentTimeMillis() - permissionAskedAt < 400L && !sentToLocationSettings) {
            sentToLocationSettings = true
            lifecycleScope.launch {
                val ar = app.settingsRepository.currentSettings().language == AppLanguage.AR
                android.widget.Toast.makeText(this@MainActivity, if (ar) "فعّل إذن الموقع للتطبيق من الإعدادات" else "Turn on Location for this app in Settings", android.widget.Toast.LENGTH_LONG).show()
                runCatching {
                    startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
                }
            }
        }
    }
    private var permissionAskedAt = 0L
    private var sentToLocationSettings = false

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
        if (savedInstanceState == null) {
            handleIncomingUsbIntent(intent)
            if (intent?.getBooleanExtra(EXTRA_ASK_PERMISSIONS, false) == true) requestAllNeededPermissions()
        }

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
        // Once the window is really visible: from then on Android lets the car service use the microphone.
        window.decorView.postDelayed({
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) UsbLinkForegroundService.onAppVisible(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setShowWhenLocked(false)
        }, 1_500L)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingUsbIntent(intent)
        if (intent.getBooleanExtra(EXTRA_ASK_PERMISSIONS, false)) requestAllNeededPermissions()
    }

    companion object {
        /** Sent from the car's phone screen: show the permission dialogs. */
        const val EXTRA_ASK_PERMISSIONS = "ask_permissions"
    }

    private fun handleIncomingUsbIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return
        // Plugged in with the phone locked: shown for a moment, else the car gets no microphone.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setShowWhenLocked(true)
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
        val missing = (dev.drivebridge.app.ui.screens.SetupChecks.runtimePermissions() + dev.drivebridge.app.ui.screens.SetupChecks.phonePermissions).filter {
            androidx.core.content.ContextCompat.checkSelfPermission(this, it) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionAskedAt = System.currentTimeMillis()
            permissionLauncher.launch(missing.toTypedArray())
        }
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

    // The saved value, not the default that shows until it is read: that reopened the setup on every start.
    LaunchedEffect(Unit) {
        if (!initializedRoute) {
            if (!app.settingsRepository.currentSettings().setupCompleted) currentScreen = Screen.SETUP
            initializedRoute = true
        }
    }

    val isArabic = settings.language == AppLanguage.AR
    val layoutDir = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    // Back from a secondary screen returns Home instead of closing the app.
    // Back: secondary screens return to the tab they were opened from; other tabs return to Home.
    BackHandler(enabled = currentScreen != Screen.HOME && currentScreen != Screen.SETUP) {
        currentScreen = when (currentScreen) {
            Screen.CARE, Screen.HELP, Screen.ABOUT -> Screen.SETTINGS
            else -> Screen.HOME
        }
    }

    // stringResource() must follow the in-app language, not the phone's system language.
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val localizedConfig = remember(isArabic, baseConfig) {
        Configuration(baseConfig).apply { setLocale(Locale(if (isArabic) "ar" else "en")) }
    }
    val localizedContext = remember(localizedConfig) { baseContext.createConfigurationContext(localizedConfig) }
    // The localized context is not the activity, so pickers (folder picker) would find no owner: pass the activity's on.
    val resultOwner = androidx.activity.compose.LocalActivityResultRegistryOwner.current

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDir,
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfig,
        *listOfNotNull(resultOwner?.let { androidx.activity.compose.LocalActivityResultRegistryOwner provides it }).toTypedArray(),
    ) {
        val tab = when (currentScreen) {
            Screen.HOME -> dev.drivebridge.app.ui.screens.PhoneTab.HOME
            Screen.DASHBOARD_TAB -> dev.drivebridge.app.ui.screens.PhoneTab.DASHBOARD
            Screen.SETTINGS -> dev.drivebridge.app.ui.screens.PhoneTab.SETTINGS
            else -> null
        }
        // Secondary screens get a slim back header instead of a top app bar.
        val secondaryTitle: String? = when (currentScreen) {
            Screen.NEARBY -> stringResource(R.string.nearby_title)
            Screen.CARE -> stringResource(R.string.care_title)
            Screen.HELP -> stringResource(R.string.help_title)
            Screen.ABOUT -> stringResource(R.string.about_title)
            Screen.DASHBOARD -> if (isArabic) "معاينة لوحة القيادة" else "Dashboard preview"
            else -> null
        }

        Scaffold(
            containerColor = DriveBridgeColors.BgCanvas,
            bottomBar = {
                if (tab != null) {
                    dev.drivebridge.app.ui.screens.PhoneTabBar(isArabic, tab) { t ->
                        currentScreen = when (t) {
                            dev.drivebridge.app.ui.screens.PhoneTab.HOME -> Screen.HOME
                            dev.drivebridge.app.ui.screens.PhoneTab.DASHBOARD -> Screen.DASHBOARD_TAB
                            dev.drivebridge.app.ui.screens.PhoneTab.SETTINGS -> Screen.SETTINGS
                        }
                    }
                }
            },
        ) { innerPadding ->
            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (secondaryTitle != null) {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        dev.drivebridge.app.ui.screens.ScreenHeader(secondaryTitle) {
                            currentScreen = when (currentScreen) {
                                Screen.CARE, Screen.HELP, Screen.ABOUT -> Screen.SETTINGS
                                else -> Screen.HOME
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxSize()) {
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

                    Screen.DASHBOARD_TAB -> dev.drivebridge.app.ui.screens.DashboardTabScreen(
                        isArabic = isArabic,
                        onPickWallpaperFromGallery = onPickWallpaperFromGallery,
                        onUsePhoneWallpaper = onUsePhoneWallpaper,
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
                        onOpenCare = { currentScreen = Screen.CARE },
                        onOpenNearby = { currentScreen = Screen.NEARBY },
                        onShareLogs = onShareLogs,
                        onAllowCalls = onRequestPermissions,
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
}
