package dev.drivebridge.app.dashboard

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A place the driver saved besides Home and Work (owner 2026-12-10). */
data class FavoritePlace(val name: String, val lat: Double, val lng: Double, val note: String = "")

/**
 * The driver's own places: set on the phone (name search, a Google Maps link, where I am, or a file exported from
 * Google), shown in the car under the map search bar and found first when their name is searched or said.
 * Kept on the phone only (SharedPreferences), never sent anywhere.
 */
object FavoritePlaces {
    private const val NAME = "favorite_places"
    private const val KEY = "list"
    const val MAX = 200
    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow<List<FavoritePlace>>(emptyList())
    val state: StateFlow<List<FavoritePlace>> = _state.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        prefs = p
        _state.value = decode(p.getString(KEY, null))
    }

    val current: List<FavoritePlace> get() = _state.value

    /** Adds [places] (a place already saved within ~30 m under the same name is kept once). Returns how many were new. */
    fun add(places: List<FavoritePlace>): Int {
        val list = current.toMutableList()
        var added = 0
        for (p in places) {
            if (list.any { same(it, p) }) continue
            list += p
            added++
        }
        save(list.takeLast(MAX))
        return added
    }

    fun remove(place: FavoritePlace) = save(current.filterNot { it == place })

    private fun same(a: FavoritePlace, b: FavoritePlace) =
        a.name.equals(b.name, ignoreCase = true) && kotlin.math.abs(a.lat - b.lat) < 0.0003 && kotlin.math.abs(a.lng - b.lng) < 0.0003

    private fun save(list: List<FavoritePlace>) {
        _state.value = list
        prefs?.edit()?.putString(KEY, encode(list))?.apply()
    }

    internal fun encode(list: List<FavoritePlace>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("name", it.name).put("lat", it.lat).put("lng", it.lng).put("note", it.note)) }
    }.toString()

    internal fun decode(text: String?): List<FavoritePlace> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            FavoritePlace(o.optString("name"), o.optDouble("lat"), o.optDouble("lng"), o.optString("note")).takeIf { !it.lat.isNaN() && !it.lng.isNaN() }
        }
    }.getOrDefault(emptyList())

    /** Saved places whose name holds [query] (Arabic letter forms and case ignored), best match first. */
    fun matching(query: String): List<FavoritePlace> {
        val q = fold(query)
        if (q.length < 2) return emptyList()
        return current.filter { fold(it.name).contains(q) }.sortedBy { if (fold(it.name) == q) 0 else 1 }
    }

    /** Same word whatever way it was spelt: أ/إ/آ → ا, ة → ه, ى → ي, no tashkeel, lower case. */
    internal fun fold(s: String): String = s.lowercase()
        .replace(Regex("[ً-ْـ]"), "")
        .map { when (it) { 'أ', 'إ', 'آ' -> 'ا'; 'ة' -> 'ه'; 'ى' -> 'ي'; else -> it } }
        .joinToString("").trim()

    /**
     * One entry read from a Google export, before any coordinates are looked up: [lat]/[lng] null when the file only
     * has the place's name and link (Google's saved-list CSV), so the name or link must be searched.
     */
    data class Imported(val name: String, val lat: Double?, val lng: Double?, val link: String = "", val note: String = "")

    /**
     * Reads Google Takeout's "Saved Places.json" (GeoJSON, coordinates included) or a saved list's CSV
     * (Title, Note, URL, ...: usually no coordinates). Anything else gives an empty list.
     */
    fun parseExport(text: String): List<Imported> {
        val t = text.trimStart('﻿', ' ', '\n', '\r', '\t')
        if (t.startsWith("{")) return parseGeoJson(t)
        return parseCsv(t)
    }

    private fun parseGeoJson(text: String): List<Imported> = runCatching {
        val features = JSONObject(text).optJSONArray("features") ?: return emptyList()
        (0 until features.length()).mapNotNull { i ->
            val f = features.optJSONObject(i) ?: return@mapNotNull null
            val props = f.optJSONObject("properties") ?: JSONObject()
            val loc = props.optJSONObject("location")
            val link = props.optString("google_maps_url").ifBlank { props.optString("Google Maps URL") }
            val name = (loc?.optString("name")).orEmpty().ifBlank { props.optString("Title") }.ifBlank { loc?.optString("address").orEmpty() }
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates")
            var lat = coords?.optDouble(1)?.takeUnless { it.isNaN() }
            var lng = coords?.optDouble(0)?.takeUnless { it.isNaN() }
            // Google writes [0, 0] for places it saved by link only; the link may still carry them.
            if (lat == null || lng == null || (lat == 0.0 && lng == 0.0)) {
                val c = dev.drivebridge.app.nav.Places.coordinates(java.net.URLDecoder.decode(link, "UTF-8"))
                lat = c?.first; lng = c?.second
            }
            if (name.isBlank() && lat == null) null
            else Imported(name.ifBlank { "%.5f, %.5f".format(java.util.Locale.US, lat, lng) }, lat, lng, link, loc?.optString("address").orEmpty())
        }
    }.getOrDefault(emptyList())

    private fun parseCsv(text: String): List<Imported> {
        val rows = csvRows(text)
        if (rows.size < 2) return emptyList()
        val head = rows[0].map { it.trim().lowercase() }
        val ti = head.indexOfFirst { it == "title" || it == "name" || it == "العنوان" || it == "الاسم" }
        val ui = head.indexOfFirst { it == "url" || it == "link" || it == "الرابط" }
        val ni = head.indexOfFirst { it == "note" || it == "ملاحظة" }
        if (ti < 0 && ui < 0) return emptyList()
        return rows.drop(1).mapNotNull { r ->
            val name = r.getOrNull(ti).orEmpty().trim()
            val link = r.getOrNull(ui).orEmpty().trim()
            if (name.isBlank() && link.isBlank()) return@mapNotNull null
            val c = dev.drivebridge.app.nav.Places.coordinates(runCatching { java.net.URLDecoder.decode(link, "UTF-8") }.getOrDefault(link))
            Imported(name.ifBlank { link }, c?.first, c?.second, link, r.getOrNull(ni).orEmpty().trim())
        }
    }

    /** Plain CSV: commas, quotes with "" inside, line breaks inside quotes. */
    internal fun csvRows(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row += cell.toString(); cell.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row += cell.toString(); cell.clear()
                    if (row.any { it.isNotBlank() }) rows += row
                    row = ArrayList()
                }
                else -> cell.append(c)
            }
            i++
        }
        row += cell.toString()
        if (row.any { it.isNotBlank() }) rows += row
        return rows
    }
}
