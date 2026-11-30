plugins {
    id("com.android.application") version "8.7.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    // Screenshot tests of the car dashboard (1024x592) and phone screens, no device needed.
    id("app.cash.paparazzi") version "1.3.5" apply false
}
