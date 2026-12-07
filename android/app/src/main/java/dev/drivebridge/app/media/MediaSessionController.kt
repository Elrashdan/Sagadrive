package dev.drivebridge.app.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.notifications.DriveNotificationListenerService
import dev.drivebridge.app.notifications.NotificationBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class QueueEntry(val id: Long, val title: String, val subtitle: String)

data class ActiveMediaSessionSummary(
    val packageName: String,
    val appName: String,
    val isPlaying: Boolean,
)

/**
 * Live state mirrored directly from real Android [MediaController] sessions (Spotify, YouTube,
 * YouTube Music, Anghami, Podcast apps, etc.). Zero simulated or mocked tracks.
 */
data class MediaPlaybackState(
    val hasActiveSession: Boolean = false,
    val needsNotificationAccess: Boolean = false,
    val packageName: String = "",
    val appName: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArt: Bitmap? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val positionUpdateElapsedMs: Long = 0L,
    val activeIndex: Int = 0,
    val sessions: List<ActiveMediaSessionSummary> = emptyList(),
    val lastSafetyPausedApp: String? = null,
    val queue: List<QueueEntry> = emptyList(),
    val activeQueueId: Long = -1L,
    /** What played last, kept between drives; shown when nothing is running. */
    val lastPackage: String = "",
    val lastApp: String = "",
    val lastTitle: String = "",
    val lastArtist: String = "",
) {
    /** Computes smooth real-time playback progress without polling the MediaController every frame. */
    fun estimatedPositionMs(): Long {
        if (durationMs <= 0L) return positionMs.coerceAtLeast(0L)
        if (!isPlaying || positionUpdateElapsedMs <= 0L) return positionMs.coerceIn(0L, durationMs)
        val delta = ((SystemClock.elapsedRealtime() - positionUpdateElapsedMs) * playbackSpeed).toLong()
        return (positionMs + delta).coerceIn(0L, durationMs)
    }
}

/**
 * Controls real running media apps on the phone via [MediaSessionManager.getActiveSessions].
 */
class MediaSessionController(
    private val context: Context,
    private val logger: DiagnosticLogger,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listenerComponent = ComponentName(appContext, DriveNotificationListenerService::class.java)

    val library by lazy { MediaLibrary(appContext) }
    private val memory = appContext.getSharedPreferences("last_media", Context.MODE_PRIVATE)
    private var remembered = ""
    private val _state = MutableStateFlow(withLast(MediaPlaybackState()))
    val state: StateFlow<MediaPlaybackState> = _state.asStateFlow()

    private val lock = Any()
    private var started = false
    private var controllers: List<MediaController> = emptyList()
    private var selectedIndex: Int = 0
    private val registeredCallbacks = HashMap<MediaController, MediaController.Callback>()

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        bindControllers(list.orEmpty())
    }

    fun start() {
        val shouldStart = synchronized(lock) {
            if (started) return@synchronized false
            started = true
            true
        }
        if (!shouldStart) {
            refreshSessions()
            return
        }
        registerManagerListener()
        refreshSessions()
        runCatching { (appContext.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).registerAudioDeviceCallback(carBluetooth, mainHandler) }
    }

    /**
     * Owner 2026-12-07: music stopped at every dip of the car's power (key to accessory, indicator, reverse) and
     * needed pause/play. The car's Bluetooth drops for a few seconds (log 08:38:33–08:38:44) and the music app pauses
     * itself when its speaker goes. When the same car comes back within two minutes, the music is started again.
     */
    private var resumeDevice = ""
    private var resumeUntil = 0L
    private val carBluetooth = object : android.media.AudioDeviceCallback() {
        private fun car(d: android.media.AudioDeviceInfo) = d.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) {
            val gone = removed.firstOrNull(::car) ?: return
            if (!_state.value.isPlaying) return
            resumeDevice = gone.productName?.toString().orEmpty()
            resumeUntil = System.currentTimeMillis() + 120_000L
            logger.i("MediaSession", "car Bluetooth '$resumeDevice' gone while music played: will play again when it is back")
        }

        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) {
            val back = added.firstOrNull(::car) ?: return
            if (System.currentTimeMillis() > resumeUntil || back.productName?.toString().orEmpty() != resumeDevice) return
            resumeUntil = 0L
            // Give the phone a moment to move the sound over, then press play if the app paused itself.
            mainHandler.postDelayed({
                refreshSessions()
                if (_state.value.isPlaying) return@postDelayed
                val c = activeController() ?: return@postDelayed
                runCatching { c.transportControls.play() }
                logger.i("MediaSession", "car Bluetooth back: music started again (${c.packageName})")
            }, 1_500L)
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!started) return
            started = false
        }
        val msm = appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsChangedListener) }
        runCatching { (appContext.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).unregisterAudioDeviceCallback(carBluetooth) }
        clearControllerCallbacks()
    }

    fun refreshSessions() {
        if (!NotificationBridge.isNotificationAccessEnabled(appContext)) {
            clearControllerCallbacks()
            _state.value = withLast(MediaPlaybackState(needsNotificationAccess = true))
            return
        }

        val msm = appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        runCatching {
            if (started) {
                runCatching {
                    msm.removeOnActiveSessionsChangedListener(sessionsChangedListener)
                    msm.addOnActiveSessionsChangedListener(sessionsChangedListener, listenerComponent, mainHandler)
                }
            }
            val active = msm.getActiveSessions(listenerComponent)
            bindControllers(active)
        }.onFailure { err ->
            logger.w("MediaSession", "Unable to read active media sessions: ${err.message}")
            _state.update {
                it.copy(
                    hasActiveSession = false,
                    needsNotificationAccess = !NotificationBridge.isNotificationAccessEnabled(appContext),
                )
            }
        }
    }

    private fun registerManagerListener() {
        if (!NotificationBridge.isNotificationAccessEnabled(appContext)) return
        val msm = appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        runCatching {
            msm.addOnActiveSessionsChangedListener(sessionsChangedListener, listenerComponent, mainHandler)
        }.onFailure { err ->
            logger.w("MediaSession", "ActiveSessions listener failed: ${err.message}")
        }
    }

    private fun bindControllers(newList: List<MediaController>) {
        clearControllerCallbacks()
        synchronized(lock) {
            controllers = newList
            if (controllers.isEmpty()) {
                selectedIndex = 0
            } else {
                // Prefer the currently playing session if the previous index is out of range.
                val playingIdx = controllers.indexOfFirst { isControllerPlaying(it) }
                if (selectedIndex >= controllers.size || (playingIdx >= 0 && !isControllerPlaying(controllers[selectedIndex]))) {
                    selectedIndex = if (playingIdx >= 0) playingIdx else 0
                }
            }

            controllers.forEach { controller ->
                val cb = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        // The app that starts playing takes the player (owner 2026-12-03: it stayed on Spotify while
                        // another app played; the choice was only made when the list of apps changed).
                        if (state?.state == PlaybackState.STATE_PLAYING) synchronized(lock) {
                            val i = controllers.indexOf(controller)
                            if (i >= 0 && i != selectedIndex) { selectedIndex = i; logger.i("MediaSession", "player follows ${controller.packageName}") }
                        }
                        publishSelectedState()
                    }
                    override fun onMetadataChanged(metadata: MediaMetadata?) = publishSelectedState()
                    override fun onQueueChanged(queue: MutableList<android.media.session.MediaSession.QueueItem>?) = publishSelectedState()
                    override fun onSessionDestroyed() = refreshSessions()
                }
                registeredCallbacks[controller] = cb
                runCatching { controller.registerCallback(cb, mainHandler) }
            }
        }
        publishSelectedState()
    }

    private fun clearControllerCallbacks() {
        synchronized(lock) {
            registeredCallbacks.forEach { (controller, cb) ->
                runCatching { controller.unregisterCallback(cb) }
            }
            registeredCallbacks.clear()
            controllers = emptyList()
        }
    }

    private fun publishSelectedState() {
        val snapshot = synchronized(lock) {
            val list = controllers
            if (list.isEmpty()) {
                MediaPlaybackState(
                    hasActiveSession = false,
                    needsNotificationAccess = !NotificationBridge.isNotificationAccessEnabled(appContext),
                )
            } else {
                val idx = selectedIndex.coerceIn(0, list.lastIndex)
                val active = list[idx]
                val meta = active.metadata
                val pb = active.playbackState
                val pkg = active.packageName.orEmpty()
                val title = meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                    ?: ""
                val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                    ?: ""
                val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
                val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
                val position = pb?.position?.coerceAtLeast(0L) ?: 0L
                val speed = pb?.playbackSpeed?.takeIf { it > 0f } ?: 1f
                val playing = isControllerPlaying(active)

                val summaries = list.map { ctrl ->
                    ActiveMediaSessionSummary(
                        packageName = ctrl.packageName.orEmpty(),
                        appName = resolveAppLabel(ctrl.packageName.orEmpty()),
                        isPlaying = isControllerPlaying(ctrl),
                    )
                }

                MediaPlaybackState(
                    hasActiveSession = true,
                    needsNotificationAccess = false,
                    packageName = pkg,
                    appName = resolveAppLabel(pkg),
                    title = title,
                    artist = artist,
                    album = album,
                    albumArt = art,
                    isPlaying = playing,
                    positionMs = position,
                    durationMs = duration,
                    playbackSpeed = speed,
                    positionUpdateElapsedMs = pb?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime(),
                    activeIndex = idx,
                    sessions = summaries,
                    lastSafetyPausedApp = _state.value.lastSafetyPausedApp,
                    queue = runCatching { active.queue }.getOrNull().orEmpty().mapNotNull { q ->
                        q.description.title?.toString()?.let { QueueEntry(q.queueId, it, q.description.subtitle?.toString().orEmpty()) }
                    },
                    activeQueueId = pb?.activeQueueItemId ?: -1L,
                )
            }
        }
        if (snapshot.isPlaying) remember(snapshot)
        _state.value = withLast(snapshot)
    }

    private fun remember(s: MediaPlaybackState) {
        val key = s.packageName + s.title + s.artist
        if (s.title.isBlank() || key == remembered) return
        remembered = key
        memory.edit().putString("pkg", s.packageName).putString("title", s.title).putString("artist", s.artist).apply()
    }

    private fun withLast(s: MediaPlaybackState): MediaPlaybackState {
        val pkg = memory.getString("pkg", null).orEmpty()
        return s.copy(
            lastPackage = pkg, lastApp = appLabel(pkg),
            lastTitle = memory.getString("title", null).orEmpty(), lastArtist = memory.getString("artist", null).orEmpty(),
        )
    }

    fun appLabel(pkg: String): String = resolveAppLabel(pkg)

    fun pause() {
        activeController()?.let { c -> runCatching { c.transportControls.pause() } }
    }

    /** Plays what is loaded, or wakes the app that played last. [open] shows that app when it cannot be woken. */
    fun play(open: (String) -> Unit) {
        val running = activeController()
        if (running != null) {
            runCatching { running.transportControls.play() }
            return
        }
        val pkg = _state.value.lastPackage
        if (pkg.isBlank()) return
        library.connect(pkg) { c ->
            if (c != null) c.transportControls.play() else mediaKeyPlay()
            mainHandler.postDelayed({
                refreshSessions()
                if (!_state.value.isPlaying) open(pkg)
            }, 4_000L)
        }
    }

    /** Android itself remembers which app played last and hands it the key. */
    private fun mediaKeyPlay() {
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP).forEach {
            runCatching { audio.dispatchMediaKeyEvent(android.view.KeyEvent(it, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)) }
        }
    }

    fun skipTo(queueId: Long) {
        activeController()?.let { c -> runCatching { c.transportControls.skipToQueueItem(queueId) } }
    }

    fun playFrom(pkg: String, mediaId: String) = library.connect(pkg) { c -> runCatching { c?.transportControls?.playFromMediaId(mediaId, null) } }

    fun next() {
        val ctrl = activeController() ?: return
        runCatching { ctrl.transportControls.skipToNext() }
    }

    fun previous() {
        val ctrl = activeController() ?: return
        runCatching { ctrl.transportControls.skipToPrevious() }
    }

    fun seekTo(positionMs: Long) {
        val ctrl = activeController() ?: return
        runCatching { ctrl.transportControls.seekTo(positionMs.coerceAtLeast(0L)) }
    }

    fun switchToNextSession() {
        synchronized(lock) {
            if (controllers.size <= 1) return
            selectedIndex = (selectedIndex + 1) % controllers.size
        }
        publishSelectedState()
    }

    fun switchSession(index: Int) {
        synchronized(lock) {
            if (index !in controllers.indices) return
            selectedIndex = index
        }
        publishSelectedState()
    }

    /**
     * Enforces driving safety: when enabled and real GPS speed >= threshold, automatically pauses
     * active video apps (e.g., YouTube, Netflix) while leaving music/audio apps untouched.
     */
    fun enforceDrivingSafetyVideoPause(
        speedKmh: Int,
        lockEnabled: Boolean,
        thresholdKmh: Int,
    ): String? {
        if (!lockEnabled || speedKmh < thresholdKmh) {
            if (_state.value.lastSafetyPausedApp != null) {
                _state.update { it.copy(lastSafetyPausedApp = null) }
            }
            return null
        }

        var pausedAppLabel: String? = null
        synchronized(lock) {
            controllers.forEach { ctrl ->
                val pkg = ctrl.packageName.orEmpty()
                if (isVideoPackage(pkg) && isControllerPlaying(ctrl)) {
                    runCatching { ctrl.transportControls.pause() }
                    pausedAppLabel = resolveAppLabel(pkg)
                }
            }
        }
        if (pausedAppLabel != null) {
            _state.update { it.copy(lastSafetyPausedApp = pausedAppLabel) }
            logger.i("DrivingSafety", "Paused video playback ($pausedAppLabel) at $speedKmh km/h")
        }
        return pausedAppLabel
    }

    private fun activeController(): MediaController? = synchronized(lock) {
        if (controllers.isEmpty()) null else controllers[selectedIndex.coerceIn(0, controllers.lastIndex)]
    }

    private fun isControllerPlaying(controller: MediaController): Boolean {
        val st = controller.playbackState?.state ?: return false
        return st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
    }

    private fun resolveAppLabel(pkg: String): String {
        if (pkg.isBlank()) return ""
        return runCatching {
            val info = appContext.packageManager.getApplicationInfo(pkg, 0)
            appContext.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))
    }

    companion object {
        val VIDEO_APP_PACKAGES: Set<String> = setOf(
            "com.google.android.youtube",
            "com.netflix.mediaclient",
            "com.amazon.avod.thirdpartyclient",
            "com.disney.disneyplus",
            "org.videolan.vlc",
            "com.mxtech.videoplayer.ad",
            "com.mxtech.videoplayer.pro",
            "tv.twitch.android.app",
            "com.zhiliaoapp.musically",
            "net.mbc.shahid",
            "com.watchit.android",
        )

        fun isVideoPackage(packageName: String): Boolean = packageName in VIDEO_APP_PACKAGES
    }
}
