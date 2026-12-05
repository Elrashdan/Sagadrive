package dev.drivebridge.app.snap

import app.cash.paparazzi.Environment
import app.cash.paparazzi.detectEnvironment

/**
 * Paparazzi 1.3.5 has no renderer for Android 36 (compileSdk 36 since the Play target change): render with the
 * Android 35 platform instead. Only the screenshot tests use this; the app is still built against 36.
 */
fun snapEnvironment(): Environment = detectEnvironment().run {
    copy(compileSdkVersion = 35)
}
