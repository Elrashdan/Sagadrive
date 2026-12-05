package dev.drivebridge.app.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * One internet radio station. [url] may be empty for a curated preset: it is then resolved by
 * name through the free Radio Browser directory the first time it is played (stream URLs of
 * Egyptian stations change often, so looking them up is more reliable than hard-coding them).
 */
data class RadioStation(
    val id: String,
    val name: String,
    val url: String = "",
    val logoUrl: String = "",
    val country: String = "",
    val tags: String = "",
    val searchName: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("url", url); put("logo", logoUrl)
        put("country", country); put("tags", tags); put("search", searchName)
    }

    companion object {
        fun fromJson(o: JSONObject) = RadioStation(
            id = o.optString("id"), name = o.optString("name"), url = o.optString("url"),
            logoUrl = o.optString("logo"), country = o.optString("country"), tags = o.optString("tags"),
            searchName = o.optString("search"),
        )
    }
}

data class RadioState(
    val station: RadioStation? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val nowPlaying: String = "",
    val error: String? = null,
    val favorites: List<RadioStation> = emptyList(),
    /** True from the first play until the user closes radio: drives the capsule over Android Auto. */
    val sessionActive: Boolean = false,
)

/**
 * Built-in internet radio (Media3 ExoPlayer): MP3 / AAC / HLS streams with buffering and audio
 * focus. Lives in the app process, which the car-link foreground service keeps alive while the
 * phone is connected, so it keeps playing under Android Auto and with the phone screen off.
 */
object RadioEngine {
    private const val PREFS = "radio"
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(RadioState())
    val state: StateFlow<RadioState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var player: ExoPlayer? = null

    /** Curated Egyptian & Arabic stations, resolved by name through Radio Browser. */
    val presets: List<RadioStation> = listOf(
        RadioStation("p-nogoum", "نجوم إف إم", searchName = "Nogoum FM", country = "EG"),
        RadioStation("p-nile", "نايل إف إم", searchName = "Nile FM", country = "EG"),
        RadioStation("p-mega", "ميجا إف إم", searchName = "Mega FM", country = "EG"),
        // Fixed stream: a search by name returned other Quran stations instead of the Cairo broadcast.
        RadioStation("p-quran", "القرآن الكريم - القاهرة", url = "https://stream.radiojar.com/8s5u5tpdtwzuv", country = "EG"),
        RadioStation("p-masr", "راديو مصر", searchName = "Radio Masr", country = "EG"),
        RadioStation("p-mix", "ميكس إف إم", searchName = "Mix FM", country = ""),
        RadioStation("p-9090", "راديو 9090", searchName = "9090", country = "EG"),
        RadioStation("p-shaabi", "شعبي إف إم", searchName = "Shaabi FM", country = "EG"),
    )

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val favs = runCatching {
            val arr = JSONArray(p.getString("favorites", null) ?: return@runCatching null)
            (0 until arr.length()).map { RadioStation.fromJson(arr.getJSONObject(it)) }
        }.getOrNull() ?: presets.take(6)
        val last = p.getString("last", null)?.let { runCatching { RadioStation.fromJson(JSONObject(it)) }.getOrNull() }
        // A preset with a fixed stream replaces whatever an older version had resolved for it.
        fun current(s: RadioStation) = presets.firstOrNull { it.id == s.id && it.url.isNotBlank() } ?: s
        _state.value = _state.value.copy(favorites = favs.map(::current), station = last?.let(::current))
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val ctx = appContext ?: error("RadioEngine.init not called")
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Dashvia/${dev.drivebridge.app.BuildConfig.VERSION_NAME}")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        val exo = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying, error = if (isPlaying) null else _state.value.error)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.value = _state.value.copy(isBuffering = playbackState == Player.STATE_BUFFERING)
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val t = listOfNotNull(mediaMetadata.title, mediaMetadata.artist).joinToString(" · ")
                _state.value = _state.value.copy(nowPlaying = t)
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.value = _state.value.copy(isPlaying = false, isBuffering = false, error = error.errorCodeName)
            }
        })
        player = exo
        return exo
    }

    /** Plays [station], resolving a preset's stream by name first when needed. */
    fun play(station: RadioStation) {
        _state.value = _state.value.copy(station = station, sessionActive = true, error = null, isBuffering = true, nowPlaying = "")
        if (station.url.isNotBlank()) {
            main.post { startStream(station) }
            return
        }
        io.launch {
            val resolved = runCatching { search(station.searchName.ifBlank { station.name }, station.country, 1).firstOrNull() }.getOrNull()
            main.post {
                if (resolved == null) {
                    _state.value = _state.value.copy(isBuffering = false, error = "NOT_FOUND")
                } else {
                    val full = station.copy(url = resolved.url, logoUrl = resolved.logoUrl.ifBlank { station.logoUrl })
                    replaceFavorite(full)
                    _state.value = _state.value.copy(station = full)
                    startStream(full)
                }
            }
        }
    }

    private fun startStream(station: RadioStation) {
        val exo = ensurePlayer()
        exo.setMediaItem(MediaItem.Builder().setUri(station.url).setMediaId(station.id).build())
        exo.prepare()
        exo.play()
        saveLast(station)
    }

    fun togglePlay() = main.post {
        val exo = player
        val st = _state.value.station
        when {
            exo == null || exo.playbackState == Player.STATE_IDLE -> st?.let { play(it) } ?: play(_state.value.favorites.firstOrNull() ?: presets.first())
            exo.isPlaying -> exo.pause()
            else -> { exo.play(); _state.value = _state.value.copy(sessionActive = true) }
        }
    }

    fun pause() = main.post { player?.pause() }

    fun setVolume(v: Float) = main.post { player?.volume = v }

    fun next() = step(+1)
    fun previous() = step(-1)

    private fun step(dir: Int) {
        val list = _state.value.favorites.ifEmpty { presets }
        val idx = list.indexOfFirst { it.id == _state.value.station?.id }
        val nextIdx = if (idx < 0) 0 else (idx + dir + list.size) % list.size
        play(list[nextIdx])
    }

    /** Stops playback and hides the capsule. */
    fun close() = main.post {
        player?.stop()
        _state.value = _state.value.copy(isPlaying = false, isBuffering = false, sessionActive = false)
    }

    fun isFavorite(id: String) = _state.value.favorites.any { it.id == id }

    fun toggleFavorite(station: RadioStation) {
        val cur = _state.value.favorites
        val updated = if (cur.any { it.id == station.id }) cur.filterNot { it.id == station.id } else cur + station
        setFavorites(updated)
    }

    fun moveFavorite(from: Int, to: Int) {
        val list = _state.value.favorites.toMutableList()
        if (from !in list.indices || to !in list.indices) return
        list.add(to, list.removeAt(from))
        setFavorites(list)
    }

    private fun replaceFavorite(station: RadioStation) {
        val cur = _state.value.favorites
        if (cur.any { it.id == station.id }) setFavorites(cur.map { if (it.id == station.id) station else it })
    }

    fun setFavorites(list: List<RadioStation>) {
        _state.value = _state.value.copy(favorites = list)
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString("favorites", arr.toString())?.apply()
    }

    /** A custom stream URL typed by the user. */
    fun customStation(name: String, url: String) = RadioStation(
        id = "u-" + url.hashCode(), name = name.ifBlank { url.substringAfter("//").substringBefore('/') }, url = url.trim(),
    )

    private fun saveLast(station: RadioStation) {
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString("last", station.toJson().toString())?.apply()
    }

    // ------------------------------------------------------------------ Radio Browser directory

    private val mirrors = listOf("de1", "de2", "fi1", "nl1")

    /** Searches the free Radio Browser API (no key). Blocking: call off the main thread. */
    fun search(name: String, countryCode: String = "", limit: Int = 30): List<RadioStation> {
        val q = buildString {
            append("name=").append(URLEncoder.encode(name, "UTF-8"))
            if (countryCode.isNotBlank()) append("&countrycode=").append(countryCode)
            append("&hidebroken=true&order=clickcount&reverse=true&limit=").append(limit)
        }
        for (m in mirrors) {
            val arr = runCatching { get("https://$m.api.radio-browser.info/json/stations/search?$q") }.getOrNull() ?: continue
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val url = o.optString("url_resolved").ifBlank { o.optString("url") }
                if (url.isBlank()) null
                else RadioStation(
                    id = "rb-" + o.optString("stationuuid"),
                    name = o.optString("name").trim(),
                    url = url,
                    logoUrl = o.optString("favicon"),
                    country = o.optString("countrycode"),
                    tags = o.optString("tags"),
                )
            }
        }
        return emptyList()
    }

    /** Async search for UI callers; [onResult] runs on the main thread. */
    fun searchAsync(name: String, countryCode: String = "", onResult: (List<RadioStation>) -> Unit) {
        io.launch {
            val list = runCatching { search(name, countryCode) }.getOrDefault(emptyList())
            main.post { onResult(list) }
        }
    }

    private fun get(url: String): JSONArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 7_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "Dashvia/${dev.drivebridge.app.BuildConfig.VERSION_NAME}")
        }
        try {
            return JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
