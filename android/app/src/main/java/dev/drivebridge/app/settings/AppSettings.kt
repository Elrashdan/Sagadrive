package dev.drivebridge.app.settings

// DataStore Preferences settings & saved car profiles.

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "drivebridge_settings"
)

enum class AppLanguage {
    AR,
    EN,
}

enum class ResolutionPreset(val width: Int, val height: Int, val defaultDpi: Int, val label: String) {
    WVGA_800X480(800, 480, 160, "800×480"),
    WSVGA_1024X600(1024, 600, 200, "1024×600"),
    HD_1280X720(1280, 720, 240, "1280×720"),
    CUSTOM(1024, 600, 200, "Custom"),
}

enum class RailSide {
    RIGHT,
    LEFT,
    AUTO_LANGUAGE,
}

enum class FillMode {
    FIT,
    FILL,
    AUTO_CROP,
}

enum class AudioRoute {
    BLUETOOTH_OR_SPEAKER,
    ALWAYS_SPEAKER,
}

enum class TlsRole {
    AUTO,
    CLIENT,
    SERVER,
}

enum class CarOrientation {
    LANDSCAPE,
    PORTRAIT,
    REVERSE_LANDSCAPE,
}

data class CarProfile(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val densityDpi: Int,
    val fps: Int,
    val fillMode: FillMode,
    val orientation: CarOrientation,
    val audioRoute: AudioRoute,
)

object InfotainmentDefaults {
    val DEFAULT_NOTIFICATION_PACKAGES: Set<String> = linkedSetOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.facebook.orca",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.server.telecom",
    )

    val DEFAULT_PINNED_APPS: List<String> = listOf(
        "com.spotify.music",
        "com.google.android.youtube",
        "com.google.android.apps.maps",
        "com.waze",
        "com.google.android.apps.youtube.music",
        "com.anghami",
        "com.whatsapp",
    )

    val DEFAULT_QUICK_REPLIES_AR: List<String> = listOf(
        "أقود السيارة الآن، سأتصل بك عند الوصول",
        "أنا في الطريق الآن",
        "حسنًا، سأرد عليك بعد قليل",
        "اقتربت من الوصول",
    )

    /** Colloquial defaults saved by versions before 1.7. */
    val OLD_QUICK_REPLIES_AR: Map<String, String> = listOf(
        "أنا سايق، هكلمك لما أوصل",
        "في الطريق دلوقتي",
        "تمام، شوية وأرد عليك",
        "وصلت تقريباً",
    ).zip(DEFAULT_QUICK_REPLIES_AR).toMap()

    val DEFAULT_QUICK_REPLIES_EN: List<String> = listOf(
        "Driving now, will call back",
        "On my way",
        "Got it, reply soon",
        "Almost there",
    )
}

data class AppSettings(
    val setupCompleted: Boolean = false,
    val language: AppLanguage = AppLanguage.AR,
    val resolutionPreset: ResolutionPreset = ResolutionPreset.HD_1280X720,
    val customWidth: Int = 1024,
    val customHeight: Int = 600,
    val densityDpi: Int = 160,
    val autoDpiNormalization: Boolean = true,
    val uiScaleMultiplier: Float = 1.0f,
    val railSide: RailSide = RailSide.LEFT, // CarPlay-style bar on the driver side (left-hand drive)
    val fps: Int = 30,
    val orientation: CarOrientation = CarOrientation.LANDSCAPE,
    val fillMode: FillMode = FillMode.FILL,
    val audioRoute: AudioRoute = AudioRoute.BLUETOOTH_OR_SPEAKER,
    val aaHost: String = "127.0.0.1",
    val aaPort: Int = 5277,
    val tlsRole: TlsRole = TlsRole.AUTO,
    val wirelessCarHost: String = "",
    val wirelessCarPort: Int = 5555,
    val wirelessCarName: String = "",
    val autoReconnectWireless: Boolean = true,
    val analyticsOptIn: Boolean = false,
    val updateAutoCheck: Boolean = true,
    val updateFeedUrl: String = "https://raw.githubusercontent.com/example/drivebridge-updates/main/latest.json",
    val carProfiles: List<CarProfile> = emptyList(),
    // Live Infotainment, Radio & Driving Safety settings
    val useMph: Boolean = false,
    val hideSensitiveOtpNotifications: Boolean = true,
    val allowedNotificationPackages: Set<String> = InfotainmentDefaults.DEFAULT_NOTIFICATION_PACKAGES,
    val pinnedAppPackages: List<String> = InfotainmentDefaults.DEFAULT_PINNED_APPS,
    val drivingSafetyVideoLock: Boolean = true,
    val drivingSafetySpeedKmh: Int = 10,
    val customQuickRepliesAr: List<String> = InfotainmentDefaults.DEFAULT_QUICK_REPLIES_AR,
    val customQuickRepliesEn: List<String> = InfotainmentDefaults.DEFAULT_QUICK_REPLIES_EN,
    val cachedWeatherJson: String = "",
    val favoriteRadioStationsJson: String = "",
    val lastRadioStationId: String = "",
    // Global Pop-Up Dashboard Keyboard settings
    val keyboardArabicIndicDigits: Boolean = false,
    val keyboardDrivingSafetyLock: Boolean = true,
    val keyboardSafetySpeedKmh: Int = 5,
    val keyboardPassengerOverride: Boolean = false,
) {
    val effectiveWidth: Int
        get() = when (resolutionPreset) {
            ResolutionPreset.WVGA_800X480 -> 800
            ResolutionPreset.WSVGA_1024X600 -> 1024
            ResolutionPreset.HD_1280X720 -> 1280
            ResolutionPreset.CUSTOM -> customWidth.coerceIn(480, 1920)
        }

    val effectiveHeight: Int
        get() = when (resolutionPreset) {
            ResolutionPreset.WVGA_800X480 -> 480
            ResolutionPreset.WSVGA_1024X600 -> 600
            ResolutionPreset.HD_1280X720 -> 720
            ResolutionPreset.CUSTOM -> customHeight.coerceIn(320, 1080)
        }

    fun effectiveDensityDpi(targetWidth: Int = effectiveWidth, targetHeight: Int = effectiveHeight): Int {
        return if (autoDpiNormalization) {
            dev.drivebridge.app.video.CarScreenGeometry.recommendedDensityDpi(targetWidth, targetHeight)
        } else {
            densityDpi.coerceIn(120, 320)
        }
    }

    fun isRailOnRight(): Boolean = when (railSide) {
        RailSide.RIGHT -> true
        RailSide.LEFT -> false
        RailSide.AUTO_LANGUAGE -> language == AppLanguage.AR
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
        val LANGUAGE = stringPreferencesKey("language")
        val RESOLUTION_PRESET = stringPreferencesKey("resolution_preset")
        val CUSTOM_WIDTH = intPreferencesKey("custom_width")
        val CUSTOM_HEIGHT = intPreferencesKey("custom_height")
        val DENSITY_DPI = intPreferencesKey("density_dpi")
        val AUTO_DPI_NORMALIZATION = booleanPreferencesKey("auto_dpi_normalization")
        val UI_SCALE_MULTIPLIER = stringPreferencesKey("ui_scale_multiplier")
        val RAIL_SIDE = stringPreferencesKey("rail_side")
        // v2: 60 fps overloaded the phone and "crop" cut Android Auto's edges; older saved values are not reused.
        val FPS = intPreferencesKey("fps_v2")
        val ORIENTATION = stringPreferencesKey("orientation")
        val FILL_MODE = stringPreferencesKey("fill_mode_v2")
        val AUDIO_ROUTE = stringPreferencesKey("audio_route")
        val AA_HOST = stringPreferencesKey("aa_host")
        val AA_PORT = intPreferencesKey("aa_port")
        val TLS_ROLE = stringPreferencesKey("tls_role")
        val WIRELESS_HOST = stringPreferencesKey("wireless_host")
        val WIRELESS_PORT = intPreferencesKey("wireless_port")
        val WIRELESS_NAME = stringPreferencesKey("wireless_name")
        val AUTO_RECONNECT_WIRELESS = booleanPreferencesKey("auto_reconnect_wireless")
        val ANALYTICS_OPT_IN = booleanPreferencesKey("analytics_opt_in")
        val UPDATE_AUTO_CHECK = booleanPreferencesKey("update_auto_check")
        val UPDATE_FEED_URL = stringPreferencesKey("update_feed_url")
        val CAR_PROFILES_JSON = stringPreferencesKey("car_profiles_json")
        val USE_MPH = booleanPreferencesKey("use_mph")
        val HIDE_SENSITIVE_OTP = booleanPreferencesKey("hide_sensitive_otp")
        val ALLOWED_NOTIF_PACKAGES_JSON = stringPreferencesKey("allowed_notif_packages_json")
        val PINNED_APPS_JSON = stringPreferencesKey("pinned_apps_json")
        val DRIVING_SAFETY_VIDEO_LOCK = booleanPreferencesKey("driving_safety_video_lock")
        val DRIVING_SAFETY_SPEED_KMH = intPreferencesKey("driving_safety_speed_kmh")
        val QUICK_REPLIES_AR_JSON = stringPreferencesKey("quick_replies_ar_json")
        val QUICK_REPLIES_EN_JSON = stringPreferencesKey("quick_replies_en_json")
        val CACHED_WEATHER_JSON = stringPreferencesKey("cached_weather_json")
        val FAVORITE_RADIO_JSON = stringPreferencesKey("favorite_radio_json")
        val LAST_RADIO_STATION_ID = stringPreferencesKey("last_radio_station_id")
        val KEYBOARD_ARABIC_INDIC_DIGITS = booleanPreferencesKey("keyboard_arabic_indic_digits")
        val KEYBOARD_DRIVING_SAFETY_LOCK = booleanPreferencesKey("keyboard_driving_safety_lock")
        val KEYBOARD_SAFETY_SPEED_KMH = intPreferencesKey("keyboard_safety_speed_kmh")
        val KEYBOARD_PASSENGER_OVERRIDE = booleanPreferencesKey("keyboard_passenger_override")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            setupCompleted = prefs[Keys.SETUP_COMPLETED] ?: false,
            language = enumOrDefault(prefs[Keys.LANGUAGE], AppLanguage.AR),
            resolutionPreset = enumOrDefault(prefs[Keys.RESOLUTION_PRESET], ResolutionPreset.HD_1280X720),
            customWidth = prefs[Keys.CUSTOM_WIDTH] ?: 1024,
            customHeight = prefs[Keys.CUSTOM_HEIGHT] ?: 600,
            densityDpi = prefs[Keys.DENSITY_DPI] ?: 160,
            autoDpiNormalization = prefs[Keys.AUTO_DPI_NORMALIZATION] ?: true,
            uiScaleMultiplier = prefs[Keys.UI_SCALE_MULTIPLIER]?.toFloatOrNull()?.coerceIn(0.85f, 1.15f) ?: 1.0f,
            railSide = enumOrDefault(prefs[Keys.RAIL_SIDE], RailSide.LEFT),
            fps = prefs[Keys.FPS] ?: 30,
            orientation = enumOrDefault(prefs[Keys.ORIENTATION], CarOrientation.LANDSCAPE),
            fillMode = enumOrDefault(prefs[Keys.FILL_MODE], FillMode.FILL),
            audioRoute = enumOrDefault(prefs[Keys.AUDIO_ROUTE], AudioRoute.BLUETOOTH_OR_SPEAKER),
            aaHost = prefs[Keys.AA_HOST] ?: "127.0.0.1",
            aaPort = prefs[Keys.AA_PORT] ?: 5277,
            tlsRole = enumOrDefault(prefs[Keys.TLS_ROLE], TlsRole.AUTO),
            wirelessCarHost = prefs[Keys.WIRELESS_HOST] ?: "",
            wirelessCarPort = prefs[Keys.WIRELESS_PORT] ?: 5555,
            wirelessCarName = prefs[Keys.WIRELESS_NAME] ?: "",
            autoReconnectWireless = prefs[Keys.AUTO_RECONNECT_WIRELESS] ?: true,
            analyticsOptIn = prefs[Keys.ANALYTICS_OPT_IN] ?: false,
            updateAutoCheck = prefs[Keys.UPDATE_AUTO_CHECK] ?: true,
            updateFeedUrl = prefs[Keys.UPDATE_FEED_URL]
                ?: "https://raw.githubusercontent.com/example/drivebridge-updates/main/latest.json",
            carProfiles = parseProfiles(prefs[Keys.CAR_PROFILES_JSON]),
            useMph = prefs[Keys.USE_MPH] ?: false,
            hideSensitiveOtpNotifications = prefs[Keys.HIDE_SENSITIVE_OTP] ?: true,
            allowedNotificationPackages = parseStringList(
                prefs[Keys.ALLOWED_NOTIF_PACKAGES_JSON],
                InfotainmentDefaults.DEFAULT_NOTIFICATION_PACKAGES.toList(),
            ).toSet(),
            pinnedAppPackages = parseStringList(
                prefs[Keys.PINNED_APPS_JSON],
                InfotainmentDefaults.DEFAULT_PINNED_APPS,
            ),
            drivingSafetyVideoLock = prefs[Keys.DRIVING_SAFETY_VIDEO_LOCK] ?: true,
            drivingSafetySpeedKmh = (prefs[Keys.DRIVING_SAFETY_SPEED_KMH] ?: 10).coerceIn(5, 60),
            customQuickRepliesAr = parseStringList(
                prefs[Keys.QUICK_REPLIES_AR_JSON],
                InfotainmentDefaults.DEFAULT_QUICK_REPLIES_AR,
            ).map { InfotainmentDefaults.OLD_QUICK_REPLIES_AR[it] ?: it },
            customQuickRepliesEn = parseStringList(
                prefs[Keys.QUICK_REPLIES_EN_JSON],
                InfotainmentDefaults.DEFAULT_QUICK_REPLIES_EN,
            ),
            cachedWeatherJson = prefs[Keys.CACHED_WEATHER_JSON] ?: "",
            favoriteRadioStationsJson = prefs[Keys.FAVORITE_RADIO_JSON] ?: "",
            lastRadioStationId = prefs[Keys.LAST_RADIO_STATION_ID] ?: "",
            keyboardArabicIndicDigits = prefs[Keys.KEYBOARD_ARABIC_INDIC_DIGITS] ?: false,
            keyboardDrivingSafetyLock = prefs[Keys.KEYBOARD_DRIVING_SAFETY_LOCK] ?: true,
            keyboardSafetySpeedKmh = (prefs[Keys.KEYBOARD_SAFETY_SPEED_KMH] ?: 5).coerceIn(5, 30),
            keyboardPassengerOverride = prefs[Keys.KEYBOARD_PASSENGER_OVERRIDE] ?: false,
        )
    }

    suspend fun currentSettings(): AppSettings = settingsFlow.first()

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(currentSettings())
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SETUP_COMPLETED] = updated.setupCompleted
            prefs[Keys.LANGUAGE] = updated.language.name
            prefs[Keys.RESOLUTION_PRESET] = updated.resolutionPreset.name
            prefs[Keys.CUSTOM_WIDTH] = updated.customWidth
            prefs[Keys.CUSTOM_HEIGHT] = updated.customHeight
            prefs[Keys.DENSITY_DPI] = updated.densityDpi
            prefs[Keys.AUTO_DPI_NORMALIZATION] = updated.autoDpiNormalization
            prefs[Keys.UI_SCALE_MULTIPLIER] = updated.uiScaleMultiplier.toString()
            prefs[Keys.RAIL_SIDE] = updated.railSide.name
            prefs[Keys.FPS] = updated.fps
            prefs[Keys.ORIENTATION] = updated.orientation.name
            prefs[Keys.FILL_MODE] = updated.fillMode.name
            prefs[Keys.AUDIO_ROUTE] = updated.audioRoute.name
            prefs[Keys.AA_HOST] = updated.aaHost
            prefs[Keys.AA_PORT] = updated.aaPort
            prefs[Keys.TLS_ROLE] = updated.tlsRole.name
            prefs[Keys.WIRELESS_HOST] = updated.wirelessCarHost
            prefs[Keys.WIRELESS_PORT] = updated.wirelessCarPort
            prefs[Keys.WIRELESS_NAME] = updated.wirelessCarName
            prefs[Keys.AUTO_RECONNECT_WIRELESS] = updated.autoReconnectWireless
            prefs[Keys.ANALYTICS_OPT_IN] = updated.analyticsOptIn
            prefs[Keys.UPDATE_AUTO_CHECK] = updated.updateAutoCheck
            prefs[Keys.UPDATE_FEED_URL] = updated.updateFeedUrl
            prefs[Keys.CAR_PROFILES_JSON] = serializeProfiles(updated.carProfiles)
            prefs[Keys.USE_MPH] = updated.useMph
            prefs[Keys.HIDE_SENSITIVE_OTP] = updated.hideSensitiveOtpNotifications
            prefs[Keys.ALLOWED_NOTIF_PACKAGES_JSON] = serializeStringList(updated.allowedNotificationPackages.toList())
            prefs[Keys.PINNED_APPS_JSON] = serializeStringList(updated.pinnedAppPackages)
            prefs[Keys.DRIVING_SAFETY_VIDEO_LOCK] = updated.drivingSafetyVideoLock
            prefs[Keys.DRIVING_SAFETY_SPEED_KMH] = updated.drivingSafetySpeedKmh.coerceIn(5, 60)
            prefs[Keys.QUICK_REPLIES_AR_JSON] = serializeStringList(updated.customQuickRepliesAr)
            prefs[Keys.QUICK_REPLIES_EN_JSON] = serializeStringList(updated.customQuickRepliesEn)
            prefs[Keys.CACHED_WEATHER_JSON] = updated.cachedWeatherJson
            prefs[Keys.FAVORITE_RADIO_JSON] = updated.favoriteRadioStationsJson
            prefs[Keys.LAST_RADIO_STATION_ID] = updated.lastRadioStationId
            prefs[Keys.KEYBOARD_ARABIC_INDIC_DIGITS] = updated.keyboardArabicIndicDigits
            prefs[Keys.KEYBOARD_DRIVING_SAFETY_LOCK] = updated.keyboardDrivingSafetyLock
            prefs[Keys.KEYBOARD_SAFETY_SPEED_KMH] = updated.keyboardSafetySpeedKmh.coerceIn(5, 30)
            prefs[Keys.KEYBOARD_PASSENGER_OVERRIDE] = updated.keyboardPassengerOverride
        }
    }

    suspend fun saveCachedWeatherJson(json: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.CACHED_WEATHER_JSON] = json
        }
    }

    suspend fun saveFavoriteRadioStationsJson(json: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.FAVORITE_RADIO_JSON] = json
        }
    }

    suspend fun saveLastRadioStationId(stationId: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_RADIO_STATION_ID] = stationId
        }
    }

    suspend fun saveCurrentAsProfile(name: String) {
        updateSettings { cur ->
            val profile = CarProfile(
                id = "profile-${System.currentTimeMillis()}",
                name = name.trim().ifEmpty { "Car ${cur.carProfiles.size + 1}" },
                width = cur.effectiveWidth,
                height = cur.effectiveHeight,
                densityDpi = cur.densityDpi,
                fps = cur.fps,
                fillMode = cur.fillMode,
                orientation = cur.orientation,
                audioRoute = cur.audioRoute,
            )
            cur.copy(carProfiles = (listOf(profile) + cur.carProfiles).take(12))
        }
    }

    suspend fun applyProfile(profile: CarProfile) {
        updateSettings { cur ->
            val preset = when {
                profile.width == 800 && profile.height == 480 -> ResolutionPreset.WVGA_800X480
                profile.width == 1024 && profile.height == 600 -> ResolutionPreset.WSVGA_1024X600
                profile.width == 1280 && profile.height == 720 -> ResolutionPreset.HD_1280X720
                else -> ResolutionPreset.CUSTOM
            }
            cur.copy(
                resolutionPreset = preset,
                customWidth = profile.width,
                customHeight = profile.height,
                densityDpi = profile.densityDpi,
                fps = profile.fps,
                fillMode = profile.fillMode,
                orientation = profile.orientation,
                audioRoute = profile.audioRoute,
            )
        }
    }

    suspend fun deleteProfile(profileId: String) {
        updateSettings { cur ->
            cur.copy(carProfiles = cur.carProfiles.filterNot { it.id == profileId })
        }
    }

    private fun parseStringList(json: String?, fallback: List<String>): List<String> {
        if (json == null) return fallback
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        }.getOrDefault(fallback)
    }

    private fun serializeStringList(items: List<String>): String {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    private fun parseProfiles(json: String?): List<CarProfile> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        CarProfile(
                            id = obj.optString("id", "p-$i"),
                            name = obj.optString("name", "Car"),
                            width = obj.optInt("width", 800),
                            height = obj.optInt("height", 480),
                            densityDpi = obj.optInt("densityDpi", 160),
                            fps = obj.optInt("fps", 30),
                            fillMode = enumOrDefault(obj.optString("fillMode"), FillMode.AUTO_CROP),
                            orientation = enumOrDefault(obj.optString("orientation"), CarOrientation.LANDSCAPE),
                            audioRoute = enumOrDefault(obj.optString("audioRoute"), AudioRoute.BLUETOOTH_OR_SPEAKER),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeProfiles(profiles: List<CarProfile>): String {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("width", p.width)
                    put("height", p.height)
                    put("densityDpi", p.densityDpi)
                    put("fps", p.fps)
                    put("fillMode", p.fillMode.name)
                    put("orientation", p.orientation.name)
                    put("audioRoute", p.audioRoute.name)
                }
            )
        }
        return arr.toString()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }
}
