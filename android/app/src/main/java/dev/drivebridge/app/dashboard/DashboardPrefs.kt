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
 * - Type (car, sp): 11 caption · 13 label · 15 body · 17 title · 22 headline · 44 speed numerals.
 * - Radii: 24 cards · 18 inner tiles · pills fully rounded. Spacing on a 4/8 grid.
 */
object Tokens {
    const val TEXT = "#F5F7FA"
    const val TEXT_2 = "#9BA3AF"
    const val TEXT_3 = "#6B7280"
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
    CRIMSON("#E11D48", "أحمر بروتون", "Proton Crimson"),
    EMERALD("#10B981", "زمردي", "Emerald"),
    AMBER("#F59E0B", "كهرماني", "Amber");

    val color: Int get() = Color.parseColor(hex)
}

enum class DockSide { AUTO, LEFT, RIGHT }

data class DashPrefs(
    val glassOpacity: Float = 0.45f,
    val accent: AccentPreset = AccentPreset.CYAN,
    val dockSide: DockSide = DockSide.AUTO,
    val textScale: Float = 1.0f,
    val youtubeUnlock: Boolean = false,
    val radarEnabled: Boolean = true,
    val radarLeadMeters: Int = 500,
    val radarVoice: Boolean = true,
    val radarChime: Boolean = true,
    val overspeedChime: Boolean = true,
    val fallbackLimitKmh: Int = 80,
    val homeLat: Double? = null,
    val homeLng: Double? = null,
    val workLat: Double? = null,
    val workLng: Double? = null,
    val mediaSourceRadio: Boolean = false,
    val capsuleX: Float = 0.5f,
    val capsuleY: Float = 0.0f,
    /** In-memory only: bumped after a car-side language change so the car screen rebuilds. */
    val uiRevision: Int = 0,
) {
    /** Glass tint alpha 0..255 from the translucency slider (more opacity = darker, more legible). */
    val glassTintAlpha: Int get() = (60 + glassOpacity.coerceIn(0f, 1f) * 170).toInt().coerceIn(40, 235)
}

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
            putInt("radar_lead", n.radarLeadMeters)
            putBoolean("radar_voice", n.radarVoice)
            putBoolean("radar_chime", n.radarChime)
            putBoolean("overspeed_chime", n.overspeedChime)
            putInt("fallback_limit", n.fallbackLimitKmh)
            putCoord("home_lat", n.homeLat); putCoord("home_lng", n.homeLng)
            putCoord("work_lat", n.workLat); putCoord("work_lng", n.workLng)
            putBoolean("media_radio", n.mediaSourceRadio)
            putFloat("capsule_x", n.capsuleX)
            putFloat("capsule_y", n.capsuleY)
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
        textScale = p.getFloat("text_scale", 1f).coerceIn(0.9f, 1.2f),
        youtubeUnlock = p.getBoolean("yt_unlock", false),
        radarEnabled = p.getBoolean("radar", true),
        radarLeadMeters = p.getInt("radar_lead", 500),
        radarVoice = p.getBoolean("radar_voice", true),
        radarChime = p.getBoolean("radar_chime", true),
        overspeedChime = p.getBoolean("overspeed_chime", true),
        fallbackLimitKmh = p.getInt("fallback_limit", 80).coerceIn(30, 140),
        homeLat = p.getString("home_lat", null)?.toDoubleOrNull(),
        homeLng = p.getString("home_lng", null)?.toDoubleOrNull(),
        workLat = p.getString("work_lat", null)?.toDoubleOrNull(),
        workLng = p.getString("work_lng", null)?.toDoubleOrNull(),
        mediaSourceRadio = p.getBoolean("media_radio", false),
        capsuleX = p.getFloat("capsule_x", 0.5f).coerceIn(0f, 1f),
        capsuleY = p.getFloat("capsule_y", 0f).coerceIn(0f, 1f),
    )
}
