package dev.drivebridge.app.dashboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Design tokens shared by the car dashboard (Views, 1024x592) and the phone companion (Compose).
 *
 * One dark "automotive glass" world on both surfaces:
 * - Surfaces: wallpaper → frosted glass (tint alpha = [DashPrefs.glassOpacity]) → content.
 * - Accent: one user-chosen preset; semantic colours (danger / warn / ok) never change with it,
 *   so an over-speed or radar warning never looks like a normal accent.
 * - Type (car, sp, Readex Pro via CarType): 14 smallest · 16 label · 18 body · 20 title · 22+ headline. Nothing the driver reads is under 14.
 * - Radii: 24 cards · 18 inner tiles · pills fully rounded. Spacing on a 4/8 grid.
 */
object Tokens {
    const val TEXT = "#F5F7FA"
    const val TEXT_2 = "#B9C0CC"
    const val TEXT_3 = "#8A93A1"
    const val DANGER = "#FF453A"
    const val WARN = "#FF9F0A"
    const val OK = "#30D158"
    const val KEY_DECK = "#141619"
    const val KEY = "#22252A"
    const val KEY_FN = "#2E3238"
    const val KEY_TEXT = "#F3F4F6"
}

enum class AccentPreset(val hex: String, val labelAr: String, val labelEn: String) {
    CYAN("#22D3EE", "سماوي كهربائي", "Electric Cyan"),
    CRIMSON("#E11D48", "أحمر قرمزي", "Crimson"),
    EMERALD("#10B981", "زمردي", "Emerald"),
    AMBER("#F59E0B", "كهرماني", "Amber");

    val color: Int get() = Color.parseColor(hex)
}

enum class DockSide { AUTO, LEFT, RIGHT }

/** Radio dot over Android Auto: top edge, just left of the dashboard button. */
private const val CAPSULE_X = 0.91f

data class DashPrefs(
    val glassOpacity: Float = 0.45f,
    val accent: AccentPreset = AccentPreset.CYAN,
    val dockSide: DockSide = DockSide.AUTO,
    val textScale: Float = 1.0f,
    val youtubeUnlock: Boolean = false,
    val radarEnabled: Boolean = true,
    val radarVoice: Boolean = true,
    val radarChime: Boolean = true,
    /** Calls: sound in the car, the driver heard through the phone's microphone (Shizuku, calls/PhoneMic). */
    val phoneMicForCalls: Boolean = false,
    /** Test: calls stay on the phone (car calls off); the app plays the caller's voice in the car (Shizuku). */
    val callViaApp: Boolean = false,
    /** Speech engine package for reading aloud ("" = Google's when installed). Owner 2026-12-02: Google read «تسلم ايدك» as «ايدي». */
    val ttsEngine: String = "",
    val overspeedChime: Boolean = true,
    /** The soft bell with messages, cameras and over-speed. */
    val alertBell: Boolean = true,
    val clock24h: Boolean = false,
    /** Darker dashboard after sunset. */
    val nightDim: Boolean = true,
    /** Android Auto's density on its 1280x720 picture: higher = bigger buttons and text. */
    val aaDpi: Int = 240,
    /** Android Auto at 800x480 instead of 1280x720: less work for the phone, a softer picture. Off by default (owner). */
    val aaLight: Boolean = false,
    /**
     * Beta (owner 2026-12-07): Android Auto drawn narrower with our own strip on its right (speed, camera, music,
     * radio), so nothing of ours is drawn over Android Auto. Off by default until tried in the car.
     */
    val aaSideStrip: Boolean = false,
    /** Home screen style: 0 = the current one, 1 = Nayl (big map, a bar along the bottom). Beta. */
    val dashStyle: Int = 0,
    val homeLat: Double? = null,
    val homeLng: Double? = null,
    val homeName: String = "",
    val workLat: Double? = null,
    val workLng: Double? = null,
    val workName: String = "",
    val mediaSourceRadio: Boolean = false,
    /** Road congestion on the map; needs the owner's own free TomTom key. */
    val traffic: Boolean = true,
    val trafficKey: String = "",
    val capsuleX: Float = CAPSULE_X,
    val capsuleY: Float = 0.0f,
    /** In-memory only: bumped after a car-side language change so the car screen rebuilds. */
    val uiRevision: Int = 0,
) {
    /** Glass tint alpha 0..255 from the translucency slider (more opacity = darker, more legible). */
    val glassTintAlpha: Int get() = (60 + glassOpacity.coerceIn(0f, 1f) * 170).toInt().coerceIn(40, 235)
}

fun DashPrefs.withPlace(home: Boolean, lat: Double?, lng: Double?, name: String) =
    if (home) copy(homeLat = lat, homeLng = lng, homeName = name) else copy(workLat = lat, workLng = lng, workName = name)

/** Where [value] is in the list; [default] only when it is not there (coerceAtLeast(1) hid the first choice). */
internal fun <T> List<T>.indexOr(value: T, default: Int): Int = indexOf(value).let { if (it < 0) default else it }

/** Dashboard look & driving-aid preferences, editable from the car Settings and from the phone. */
object DashboardPrefs {
    private const val NAME = "dashboard_prefs"
    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(DashPrefs())
    val state: StateFlow<DashPrefs> = _state.asStateFlow()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ -> _state.value = read(p).copy(uiRevision = _state.value.uiRevision) }

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        prefs = p
        _state.value = read(p)
        p.registerOnSharedPreferenceChangeListener(listener)
    }

    val current: DashPrefs get() = _state.value

    val clockPattern: String get() = if (current.clock24h) "HH:mm" else "h:mm"

    fun update(transform: (DashPrefs) -> DashPrefs) {
        val p = prefs ?: return
        val n = transform(current)
        p.edit().apply {
            putFloat("glass", n.glassOpacity)
            putString("accent", n.accent.name)
            putString("dock", n.dockSide.name)
            putFloat("text_scale", n.textScale)
            putBoolean("yt_unlock", n.youtubeUnlock)
            putBoolean("radar", n.radarEnabled)
            putBoolean("radar_voice", n.radarVoice)
            putBoolean("radar_chime", n.radarChime)
            putBoolean("phone_mic_calls", n.phoneMicForCalls)
            putBoolean("call_via_app", n.callViaApp)
            putString("tts_engine", n.ttsEngine)
            putBoolean("overspeed_chime", n.overspeedChime)
            putBoolean("alert_bell", n.alertBell)
            putBoolean("clock_24h", n.clock24h)
            putBoolean("night_dim", n.nightDim)
            putInt("aa_dpi", n.aaDpi)
            putBoolean("aa_light", n.aaLight)
            putBoolean("aa_side_strip", n.aaSideStrip)
            putInt("dash_style", n.dashStyle)
            putString("home_name", n.homeName); putString("work_name", n.workName)
            putCoord("home_lat", n.homeLat); putCoord("home_lng", n.homeLng)
            putCoord("work_lat", n.workLat); putCoord("work_lng", n.workLng)
            putBoolean("media_radio", n.mediaSourceRadio)
            putBoolean("traffic", n.traffic)
            putString("traffic_key", n.trafficKey)
            putFloat("radio_dot_x", n.capsuleX)
            putFloat("radio_dot_y", n.capsuleY)
        }.apply()
        _state.value = n
    }

    /** Asks the car dashboard to rebuild (e.g. after the interface language changed). */
    fun bumpRevision() {
        _state.value = _state.value.copy(uiRevision = _state.value.uiRevision + 1)
    }

    private fun SharedPreferences.Editor.putCoord(key: String, v: Double?) {
        if (v == null) remove(key) else putString(key, v.toString())
    }

    private fun read(p: SharedPreferences): DashPrefs = DashPrefs(
        glassOpacity = p.getFloat("glass", 0.45f).coerceIn(0f, 1f),
        accent = runCatching { AccentPreset.valueOf(p.getString("accent", null) ?: "") }.getOrDefault(AccentPreset.CYAN),
        dockSide = runCatching { DockSide.valueOf(p.getString("dock", null) ?: "") }.getOrDefault(DockSide.AUTO),
        textScale = p.getFloat("text_scale", 1f).coerceIn(0.9f, 1.25f),
        youtubeUnlock = p.getBoolean("yt_unlock", false),
        radarEnabled = p.getBoolean("radar", true),
        radarVoice = p.getBoolean("radar_voice", true),
        radarChime = p.getBoolean("radar_chime", true),
        phoneMicForCalls = p.getBoolean("phone_mic_calls", false),
        callViaApp = p.getBoolean("call_via_app", false),
        ttsEngine = p.getString("tts_engine", "").orEmpty(),
        overspeedChime = p.getBoolean("overspeed_chime", true),
        alertBell = p.getBoolean("alert_bell", true),
        clock24h = p.getBoolean("clock_24h", false),
        nightDim = p.getBoolean("night_dim", true),
        aaDpi = p.getInt("aa_dpi", 240).coerceIn(160, 320),
        aaLight = p.getBoolean("aa_light", false),
        aaSideStrip = p.getBoolean("aa_side_strip", false),
        dashStyle = p.getInt("dash_style", 0).coerceIn(0, 1),
        homeLat = p.getString("home_lat", null)?.toDoubleOrNull(),
        homeLng = p.getString("home_lng", null)?.toDoubleOrNull(),
        homeName = p.getString("home_name", null).orEmpty(),
        workName = p.getString("work_name", null).orEmpty(),
        workLat = p.getString("work_lat", null)?.toDoubleOrNull(),
        workLng = p.getString("work_lng", null)?.toDoubleOrNull(),
        mediaSourceRadio = p.getBoolean("media_radio", false),
        traffic = p.getBoolean("traffic", true),
        trafficKey = p.getString("traffic_key", null).orEmpty(),
        capsuleX = p.getFloat("radio_dot_x", CAPSULE_X).coerceIn(0f, 1f),
        capsuleY = p.getFloat("radio_dot_y", 0f).coerceIn(0f, 1f),
    )
}

/** The name of home style 1, in one place for every screen (owner 2026-12-08: «نايل (Nayl)»). */
object HomeStyleName {
    const val AR = "نايل"
    const val EN = "Nayl"
}
