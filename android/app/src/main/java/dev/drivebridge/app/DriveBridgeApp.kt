package dev.drivebridge.app

import android.app.Application
import dev.drivebridge.app.aa.AaIdentity
import dev.drivebridge.app.care.CarCareRepository
import dev.drivebridge.app.connection.ConnectionStateHolder
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.settings.SettingsRepository
import dev.drivebridge.app.update.UpdateChecker
import dev.drivebridge.app.wireless.WirelessCarManager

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

    override fun onCreate() {
        super.onCreate()
        logger = DiagnosticLogger(this)
        settingsRepository = SettingsRepository(this)
        carCareRepository = CarCareRepository(this)
        connectionState = ConnectionStateHolder()
        aaIdentity = AaIdentity(this, logger)
        wirelessManager = WirelessCarManager(this, connectionState, logger)
        updateChecker = UpdateChecker(logger)

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            logger.writeCrashMarker(thread.name, throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
        logger.i("App", "DriveBridge initialized (v${BuildConfig.VERSION_NAME})")
    }
}
