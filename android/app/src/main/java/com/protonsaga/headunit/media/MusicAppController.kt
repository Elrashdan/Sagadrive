package com.protonsaga.headunit.media

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.view.KeyEvent

enum class MusicAppProvider(val packageName: String, val webFallbackUrl: String, val displayName: String) {
    SPOTIFY(
        packageName = "com.spotify.music",
        webFallbackUrl = "https://open.spotify.com",
        displayName = "Spotify"
    ),
    YOUTUBE_MUSIC(
        packageName = "com.google.android.apps.youtube.music",
        webFallbackUrl = "https://music.youtube.com",
        displayName = "YouTube Music"
    )
}

/**
 * Automotive media controller for Spotify, YouTube Music, and Bluetooth A2DP playback.
 * Launches installed music apps directly or falls back to their web players in WebView/browser,
 * and dispatches standard Android media key events via AudioManager.
 */
class MusicAppController(private val context: Context) {
    private val audioManager: AudioManager
        get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun isInstalled(provider: MusicAppProvider): Boolean {
        return context.packageManager.getLaunchIntentForPackage(provider.packageName) != null
    }

    fun launchMusicApp(provider: MusicAppProvider): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(provider.packageName)
        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true
        } else {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(provider.webFallbackUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
            false
        }
    }

    fun playPause() = dispatchKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    fun nextTrack() = dispatchKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    fun previousTrack() = dispatchKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    fun adjustVolume(raise: Boolean) {
        val direction = if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
    }

    private fun dispatchKey(keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }
}
