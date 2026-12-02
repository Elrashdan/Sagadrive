package dev.drivebridge.app.safety

import android.media.AudioAttributes
import dev.drivebridge.app.radio.RadioEngine

/**
 * Halves the app's own radio and Android Auto music while a sentence is spoken. No audio focus on purpose:
 * asking for it made other apps pause (Android pauses speech such as Quran instead of lowering it).
 */
object AlertDucking {
    const val VOLUME = 0.5f

    // MEDIA, the radio's path, which reaches the car: Android Auto takes NAVIGATION_GUIDANCE for itself
    // (field 2026-12-01: alerts silent, or the music stopped for them).
    val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    @Volatile var active = false
        private set

    fun set(on: Boolean) {
        if (on == active) return
        active = on
        RadioEngine.setVolume(if (on) VOLUME else 1f)
    }
}
