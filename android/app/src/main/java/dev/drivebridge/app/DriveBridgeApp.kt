package dev.drivebridge.app

import android.app.Application
import dev.drivebridge.app.aa.AaIdentity
import dev.drivebridge.app.apps.InstalledAppsRepository
import dev.drivebridge.app.care.CarCareRepository
import dev.drivebridge.app.connection.ConnectionStateHolder
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.settings.SettingsRepository
import dev.drivebridge.app.telemetry.PhoneTelemetryRepository
import dev.drivebridge.app.update.UpdateChecker
import dev.drivebridge.app.wireless.WirelessCarManager
import kotlinx.coroutines.launch

class DriveBridgeApp : Application() {
    lateinit var logger: DiagnosticLogger
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var carCareRepository: CarCareRepository
        private set
    lateinit var connectionState: ConnectionStateHolder
        private set
    lateinit var aaIdentity: AaIdentity
        private set
    lateinit var wirelessManager: WirelessCarManager
        private set
    lateinit var updateChecker: UpdateChecker
        private set
    lateinit var telemetryRepository: PhoneTelemetryRepository
        private set
    lateinit var mediaController: MediaSessionController
        private set
    lateinit var installedAppsRepository: InstalledAppsRepository
        private set

    @Volatile var arabicUi: Boolean = true
        private set

    override fun onCreate() {
        super.onCreate()
        logger = DiagnosticLogger(this)
        settingsRepository = SettingsRepository(this)
        carCareRepository = CarCareRepository(this)
        connectionState = ConnectionStateHolder()
        aaIdentity = AaIdentity(this, logger)
        wirelessManager = WirelessCarManager(this, connectionState, logger)
        updateChecker = UpdateChecker(logger)
        telemetryRepository = PhoneTelemetryRepository(this, settingsRepository, logger)
        mediaController = MediaSessionController(this, logger)
        installedAppsRepository = InstalledAppsRepository(this, logger)

        // Dashboard look, internet radio and road-safety (speed limit + cameras) are app-wide:
        // the car dashboard, the Android Auto overlay and the phone screens all share them.
        dev.drivebridge.app.dashboard.DashboardPrefs.init(this)
        dev.drivebridge.app.dashboard.FavoritePlaces.init(this)
        dev.drivebridge.app.safety.AlertDucking.init(this)
        dev.drivebridge.app.calls.PhoneMic.keep(this, { dev.drivebridge.app.dashboard.DashboardPrefs.current.phoneMicForCalls }) { logger.i("PhoneMic", it) }
        dev.drivebridge.app.radio.RadioEngine.init(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default).launch {
            settingsRepository.settingsFlow.collect { arabicUi = it.language == dev.drivebridge.app.settings.AppLanguage.AR }
        }
        dev.drivebridge.app.safety.RoadSafetyEngine.start(this, { telemetryRepository.state.value }, { arabicUi })
        dev.drivebridge.app.nav.Navigator.start({ telemetryRepository.state.value }, { arabicUi }) { logger.i("Nav", it) }

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            logger.writeCrashMarker(thread.name, throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
        logger.i("App", "DriveBridge initialized (v${BuildConfig.VERSION_NAME})")
    }
}
