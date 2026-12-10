package dev.drivebridge.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import dev.drivebridge.app.dashboard.indexOr
import dev.drivebridge.app.dashboard.withPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.drivebridge.app.DriveBridgeApp
import dev.drivebridge.app.connection.ConnectionSnapshot
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.dashboard.AccentPreset
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.diagnostics.PerfSnapshot
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.radio.RadioStation
import dev.drivebridge.app.safety.RoadSafetyEngine
import dev.drivebridge.app.video.DashboardWallpaper

/**
 * Phone companion, same "dark automotive glass" language as the car dashboard: translucent cards
 * with a hairline rim over a deep background, one accent shared with the car (DashboardPrefs).
 */
internal object Glass {
    val Card = Color.White.copy(alpha = 0.06f)
    val CardHi = Color.White.copy(alpha = 0.10f)
    val Rim = Color.White.copy(alpha = 0.10f)
    val Text = Color(0xFFF5F7FA)
    val Muted = Color(0xFF9BA3AF)
    val Ok = Color(0xFF30D158)
    val Warn = Color(0xFFFF9F0A)
    val Danger = Color(0xFFFF453A)
}

@Composable
internal fun accentColor(): Color = Color(DashboardPrefs.state.collectAsState().value.accent.color)

@Composable
fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.04f))))
            .border(1.dp, Glass.Rim, RoundedCornerShape(22.dp))
            .padding(padding),
        content = content,
    )
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, color = Glass.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 8.dp))
}

// ------------------------------------------------------------------ connection hero

@Composable
fun ConnectionHeroCard(isArabic: Boolean, snapshot: ConnectionSnapshot) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val app = LocalContext.current.applicationContext as? DriveBridgeApp
    val perf = app?.logger?.perf?.collectAsState()?.value ?: PerfSnapshot()
    val linked = snapshot.carScreenLinked
    val aa = snapshot.aaServerReachable || snapshot.displayMode == DisplayMode.ANDROID_AUTO && linked
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(snapshot.connectedCarName.ifBlank { t("سيارتك", "Your car") }, color = Glass.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(t("شاشة \u2066${snapshot.carWidth}×${snapshot.carHeight}\u2069", "Screen ${snapshot.carWidth}×${snapshot.carHeight}"), color = Glass.Muted, fontSize = 13.sp)
            }
            // FPS / bitrate pill: numbers are always LTR.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    "${perf.carEncodeFps} fps · ${perf.txKbps} kbps",
                    color = Glass.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Glass.CardHi).padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        StatusLine(t("شاشة السيارة · USB", "Car screen · USB"), if (linked) t("متصلة", "Linked") else t("غير متصلة", "Not linked"), linked)
        Spacer(Modifier.height(8.dp))
        StatusLine("Android Auto", if (aa) t("يعمل", "Running") else t("في الانتظار", "Waiting"), aa)
    }
}

@Composable
private fun StatusLine(label: String, value: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (ok) Glass.Ok else Glass.Warn))
        Spacer(Modifier.width(10.dp))
        Text(label, color = Glass.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, color = if (ok) Glass.Ok else Glass.Warn, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

// ------------------------------------------------------------------ everything the phone manages

@Composable
fun CompanionSections(
    isArabic: Boolean,
    onPickWallpaperFromGallery: () -> Unit,
    onUsePhoneWallpaper: () -> Unit,
    startSection: Int = 0,
) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    var section by rememberSaveable { mutableStateOf(startSection) }
    Spacer(Modifier.height(8.dp))
    Segmented(listOf(t("الأماكن", "Places"), t("المظهر", "Look"), t("الصوت", "Sound"), t("الأمان", "Safety")), section) { section = it }
    when (section) {
        0 -> PlacesSection(isArabic)
        1 -> LookSection(isArabic, onPickWallpaperFromGallery, onUsePhoneWallpaper)
        2 -> SoundSection(isArabic)
        else -> SafetySection(isArabic)
    }
}

@Composable
private fun PlacesSection(isArabic: Boolean) {
    SectionTitle(if (isArabic) "الأماكن المحفوظة" else "Saved places")
    PlacesCard(isArabic)
    SectionTitle(if (isArabic) "أماكن مميزة" else "Favourite places")
    FavoritesCard(isArabic)
    SectionTitle(if (isArabic) "حالة المرور" else "Traffic")
    TrafficCard(isArabic)
}

@Composable
private fun LookSection(isArabic: Boolean, onPickWallpaperFromGallery: () -> Unit, onUsePhoneWallpaper: () -> Unit) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val prefs by DashboardPrefs.state.collectAsState()
    SectionTitle(t("الخلفية والمظهر", "Wallpaper & theme"))
    ThemeCard(isArabic, onPickWallpaperFromGallery, onUsePhoneWallpaper)
    Spacer(Modifier.height(12.dp))
    GlassCard(padding = 6.dp) {
        ToggleRow(t("وضع الليل التلقائي", "Automatic night mode"), t("تعتيم لوحة القيادة من الغروب إلى الشروق", "Dims the dashboard from sunset to sunrise"), prefs.nightDim) { v ->
            DashboardPrefs.update { it.copy(nightDim = v) }
        }
        ToggleRow(t("نظام 24 ساعة", "24-hour clock"), t("عند إيقافه تظهر الساعة بنظام 12 ساعة", "Off shows a 12-hour clock"), prefs.clock24h) { v ->
            DashboardPrefs.update { it.copy(clock24h = v) }
        }
    }

}

@Composable
private fun SoundSection(isArabic: Boolean) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val prefs by DashboardPrefs.state.collectAsState()
    SectionTitle(t("راديو الإنترنت", "Internet radio"))
    RadioManagerCard(isArabic)
    SectionTitle(t("الفيديو", "Video"))
    GlassCard(padding = 6.dp) {
        ToggleRow(
            t("تشغيل يوتيوب أثناء القيادة", "Bypass YouTube playback & driving lock"),
            t("يشغّل يوتيوب والفيديو أثناء الحركة وفي الخلفية. للراكب أو للاستماع فقط.", "Plays YouTube while moving and in the background. For passengers or listening only."),
            prefs.youtubeUnlock,
        ) { v -> DashboardPrefs.update { it.copy(youtubeUnlock = v) } }
    }
}

@Composable
private fun SafetySection(isArabic: Boolean) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val prefs by DashboardPrefs.state.collectAsState()
    SectionTitle(t("الرادار والسرعة", "Speed cameras & limits"))
    GlassCard(padding = 6.dp) {
        ToggleRow(t("التنبيه إلى الرادارات أمامك", "Alert for cameras ahead"), t("بيانات OpenStreetMap المجانية، وقد تنقص بعض الرادارات", "Free OpenStreetMap data; some cameras may be missing"), prefs.radarEnabled) { v ->
            DashboardPrefs.update { it.copy(radarEnabled = v) }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(t("مسافة التنبيه", "Warning distance"), color = Glass.Text, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text(t("المسافة تتبع سرعتك: 6 أمتار لكل كم/س (من 300 إلى 1200 م)، تنبيه واحد لكل كاميرا", "The distance follows your speed: 6 m per km/h (300 to 1,200 m), one warning per camera"), color = Glass.Muted, fontSize = 13.sp)
        }
        ToggleRow(t("تحذير منطوق", "Spoken warning"), null, prefs.radarVoice) { v -> DashboardPrefs.update { it.copy(radarVoice = v) } }
        ToggleRow(t("نغمة الاقتراب", "Approach beeps"), t("نغمة خفيفة قرب الرادار فقط، تعلو كلما اقتربت", "Soft beeps near the camera only, louder as you get closer"), prefs.radarChime) { v -> DashboardPrefs.update { it.copy(radarChime = v) } }
        ToggleRow(t("أصوات التنبيه", "Alert sounds"), t("صوت مختلف لكل تنبيه: جرس للرسائل، صفارة خفيفة للرادار، نغمتان لتجاوز السرعة", "A different sound for each: a bell for messages, a soft siren for cameras, two beeps for over the limit"), prefs.alertBell) { v ->
            DashboardPrefs.update { it.copy(alertBell = v) }
            dev.drivebridge.app.safety.AlertBell.ring()
        }
        ToggleRow(t("نغمة عند تجاوز السرعة", "Chime over the limit"), null, prefs.overspeedChime) { v -> DashboardPrefs.update { it.copy(overspeedChime = v) } }
        ButtonRow(Modifier.padding(12.dp)) {
            GhostButton(t("تصفير الرحلة", "Reset trip"), Modifier.weight(1f)) { RoadSafetyEngine.resetTrip() }
            GhostButton(t("رادار هنا", "Camera here"), Modifier.weight(1f)) { RoadSafetyEngine.markRadarHere() }
        }
    }

}

@Composable
internal fun DashboardPreviewCard(isArabic: Boolean, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val prefs by DashboardPrefs.state.collectAsState()
    var version by remember { mutableStateOf(0) }
    val wall = remember(version, prefs) { runCatching { DashboardWallpaper.load(ctx, 512, 296) }.getOrNull() }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1024f / 592f)
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, Glass.Rim, RoundedCornerShape(22.dp))
            .clickable { version++; onOpen() },
    ) {
        if (wall != null) Image(wall.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        // Glass silhouette of the car layout: dock · map · widgets (driver side on the left)
        val tint = Color(0xFF101218).copy(alpha = prefs.glassTintAlpha / 255f)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.width(30.dp).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(tint).border(1.dp, Glass.Rim, RoundedCornerShape(10.dp)))
                Box(Modifier.weight(1.55f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(tint).border(1.dp, Glass.Rim, RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(tint).border(1.dp, Glass.Rim, RoundedCornerShape(12.dp)))
                    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(tint).border(1.dp, Glass.Rim, RoundedCornerShape(12.dp)))
                }
            }
        }
        Text(
            if (isArabic) "افتح المعاينة" else "Open preview",
            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun ThemeCard(isArabic: Boolean, onGallery: () -> Unit, onPhone: () -> Unit) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val ctx = LocalContext.current
    val prefs by DashboardPrefs.state.collectAsState()
    var choice by remember { mutableStateOf(DashboardWallpaper.choice(ctx)) }
    val accent = accentColor()
    GlassCard {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DashboardWallpaper.builtIns.forEach { b ->
                val bmp = remember(b.id) { DashboardWallpaper.generate(b.id, 160, 92).asImageBitmap() }
                val on = b.id == choice
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(92.dp).selectable(on, role = Role.RadioButton) {
                    DashboardWallpaper.setChoice(ctx, b.id); choice = b.id
                }) {
                    Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(12.dp))
                        .border(if (on) 2.dp else 1.dp, if (on) accent else Glass.Rim, RoundedCornerShape(12.dp)))
                    Text(if (isArabic) b.nameAr else b.nameEn, color = if (on) Glass.Text else Glass.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        ButtonRow {
            GhostButton(t("صورة من المعرض", "From gallery"), Modifier.weight(1f)) { onGallery() }
            GhostButton(t("خلفية الهاتف", "Phone wallpaper"), Modifier.weight(1f)) { onPhone() }
        }
        Spacer(Modifier.height(16.dp))
        Text(t("لون التمييز", "Accent colour"), color = Glass.Text, fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AccentPreset.values().forEach { a ->
                val on = a == prefs.accent
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).selectable(on, role = Role.RadioButton) { DashboardPrefs.update { it.copy(accent = a) } }) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color(a.color)).border(if (on) 3.dp else 0.dp, Color.White, CircleShape))
                    Text(if (isArabic) a.labelAr else a.labelEn, color = if (on) Glass.Text else Glass.Muted, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("كثافة الزجاج", "Glass density"), color = Glass.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text("${(prefs.glassOpacity * 100).toInt()}%", color = Glass.Muted, fontSize = 13.sp)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Slider(
                value = prefs.glassOpacity,
                onValueChange = { v -> DashboardPrefs.update { it.copy(glassOpacity = v) } },
                modifier = Modifier.semantics { contentDescription = t("كثافة الزجاج", "Glass density") },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = accent, inactiveTrackColor = Glass.CardHi),
            )
        }
    }
}

/** Home and Work: one tap on them in the dashboard starts navigation. */
@Composable
internal fun PlacesCard(isArabic: Boolean, startOpen: Boolean? = null) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val prefs by DashboardPrefs.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var editing by remember { mutableStateOf(startOpen) } // true = Home, false = Work, null = closed
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<dev.drivebridge.app.video.Poi>>(emptyList()) }
    var note by remember { mutableStateOf("") }

    fun open(home: Boolean?) {
        editing = home
        query = ""
        hits = emptyList()
        note = ""
    }
    fun save(home: Boolean, lat: Double, lng: Double, name: String) {
        DashboardPrefs.update { it.withPlace(home, lat, lng, name) }
        open(null)
    }
    fun search() {
        val text = query.trim()
        if (text.isEmpty()) return
        note = t("جارٍ البحث…", "Searching…")
        hits = emptyList()
        scope.launch {
            val here = (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.telemetryRepository?.state?.value
            val found = withContext(Dispatchers.IO) { runCatching { dev.drivebridge.app.nav.Places.find(text, here?.latitude ?: 30.05, here?.longitude ?: 31.24) } } // Cairo first
            hits = found.getOrDefault(emptyList())
            note = when {
                found.isFailure -> t("تعذر البحث، تحقق من الإنترنت", "Search failed, check the internet")
                hits.isEmpty() -> t("لم يُعثر على المكان. الصق رابطًا من خرائط جوجل", "Not found. Paste a Google Maps link")
                else -> t("اختر المكان الصحيح", "Pick the right place")
            }
        }
    }
    @android.annotation.SuppressLint("MissingPermission")
    fun useHere(home: Boolean) {
        note = t("جارٍ تحديد موقعك…", "Finding you…")
        runCatching {
            com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(context)
                .getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { l -> if (l == null) note = t("تعذر تحديد الموقع، جرّب في مكان مفتوح", "No location, try in the open") else save(home, l.latitude, l.longitude, "") }
                .addOnFailureListener { note = t("تعذر تحديد الموقع", "No location") }
        }.onFailure { note = t("تعذر تحديد الموقع", "No location") }
    }

    GlassCard(padding = 6.dp) {
        listOf(true, false).forEach { home ->
            val set = if (home) prefs.homeLat != null else prefs.workLat != null
            val name = if (home) prefs.homeName else prefs.workName
            Row(
                Modifier.fillMaxWidth().clickable { open(if (editing == home) null else home) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(androidx.compose.ui.res.painterResource(if (home) dev.drivebridge.app.R.drawable.ic_pd_home else dev.drivebridge.app.R.drawable.ic_pd_work), null, tint = Glass.Text, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (home) t("المنزل", "Home") else t("العمل", "Work"), color = Glass.Text, fontSize = 15.sp)
                    Text(if (!set) t("غير محدد، المس لتحديده", "Not set, tap to set it") else name.ifBlank { t("تم حفظ الموقع", "Location saved") }, color = Glass.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(if (set) t("تغيير", "Change") else t("تحديد", "Set"), color = Glass.Text, fontSize = 14.sp)
            }
            if (editing == home) Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SearchField(query, t("اسم المكان أو رابط خرائط جوجل", "Place name or Google Maps link"), { query = it }) { search() }
                Spacer(Modifier.height(8.dp))
                ButtonRow {
                    GhostButton(t("بحث", "Search"), Modifier.weight(1f)) { search() }
                    GhostButton(t("موقعي الحالي", "Where I am"), Modifier.weight(1f)) { useHere(home) }
                    if (set) GhostButton(t("حذف", "Remove"), Modifier.weight(1f)) { DashboardPrefs.update { it.withPlace(home, null, null, "") }; open(null) }
                }
                if (note.isNotBlank()) Text(note, color = Glass.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                hits.forEach { p ->
                    Column(Modifier.fillMaxWidth().clickable { save(home, p.lat, p.lng, listOf(p.name, p.area).filter { it.isNotBlank() }.joinToString("، ")) }.padding(vertical = 10.dp)) {
                        Text(p.name, color = Glass.Text, fontSize = 15.sp)
                        if (p.area.isNotBlank()) Text(p.area, color = Glass.Muted, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/**
 * Places besides Home and Work (owner 2026-12-10): added by name, a Google Maps link, coordinates or where I am, or
 * imported from a file Google exports (Takeout: "Saved Places.json", or a saved list's .csv). In the car they show
 * under the map search bar and are found first by name or by voice.
 */
@Composable
internal fun FavoritesCard(isArabic: Boolean) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val favs by dev.drivebridge.app.dashboard.FavoritePlaces.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<dev.drivebridge.app.video.Poi>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    var showAll by remember { mutableStateOf(false) }

    fun here() = (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.telemetryRepository?.state?.value
    fun save(lat: Double, lng: Double, found: String) {
        val name = label.trim().ifBlank { found }.ifBlank { "%.5f, %.5f".format(java.util.Locale.US, lat, lng) }
        dev.drivebridge.app.dashboard.FavoritePlaces.add(listOf(dev.drivebridge.app.dashboard.FavoritePlace(name, lat, lng)))
        adding = false; query = ""; label = ""; hits = emptyList(); note = t("حُفظ «$name»", "Saved \"$name\"")
    }
    fun search() {
        val text = query.trim()
        if (text.isEmpty()) return
        note = t("جارٍ البحث…", "Searching…")
        hits = emptyList()
        scope.launch {
            val h = here()
            val found = withContext(Dispatchers.IO) { runCatching { dev.drivebridge.app.nav.Places.find(text, h?.latitude ?: 30.05, h?.longitude ?: 31.24) } }
            hits = found.getOrDefault(emptyList())
            note = when {
                found.isFailure -> t("تعذر البحث، تحقق من الإنترنت", "Search failed, check the internet")
                hits.isEmpty() -> t("لم يُعثر على المكان. الصق رابطًا من خرائط جوجل", "Not found. Paste a Google Maps link")
                else -> t("اختر المكان الصحيح", "Pick the right place")
            }
        }
    }
    @android.annotation.SuppressLint("MissingPermission")
    fun useHere() {
        note = t("جارٍ تحديد موقعك…", "Finding you…")
        runCatching {
            com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(context)
                .getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { l -> if (l == null) note = t("تعذر تحديد الموقع، جرّب في مكان مفتوح", "No location, try in the open") else save(l.latitude, l.longitude, "") }
                .addOnFailureListener { note = t("تعذر تحديد الموقع", "No location") }
        }.onFailure { note = t("تعذر تحديد الموقع", "No location") }
    }
    fun importFile(uri: android.net.Uri) {
        note = t("جارٍ قراءة الملف…", "Reading the file…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                    val items = dev.drivebridge.app.dashboard.FavoritePlaces.parseExport(text)
                    val h = here()
                    var missing = 0
                    // Google's list files often name the place without saying where: look the name (or link) up.
                    val places = items.take(dev.drivebridge.app.dashboard.FavoritePlaces.MAX).mapNotNull { i ->
                        if (i.lat != null && i.lng != null) return@mapNotNull dev.drivebridge.app.dashboard.FavoritePlace(i.name, i.lat, i.lng, i.note)
                        val hit = runCatching { dev.drivebridge.app.nav.Places.find(i.link.ifBlank { i.name }, h?.latitude ?: 30.05, h?.longitude ?: 31.24).firstOrNull() }.getOrNull()
                            ?: runCatching { dev.drivebridge.app.nav.Places.find(i.name, h?.latitude ?: 30.05, h?.longitude ?: 31.24).firstOrNull() }.getOrNull()
                        if (hit == null) { missing++; null } else dev.drivebridge.app.dashboard.FavoritePlace(i.name, hit.lat, hit.lng, i.note)
                    }
                    Triple(items.size, dev.drivebridge.app.dashboard.FavoritePlaces.add(places), missing)
                }
            }
            note = result.fold({ (read, added, missing) ->
                when {
                    read == 0 -> t("لم أجد أماكن في هذا الملف. اختر «Saved Places.json» أو ملف قائمة ‎.csv‎ من Google Takeout", "No places in this file. Pick «Saved Places.json» or a list's .csv from Google Takeout")
                    else -> t("أُضيف $added مكانًا من $read", "Added $added of $read places") +
                        (if (missing > 0) t("، وتعذر تحديد موقع $missing", ", $missing could not be located") else "")
                }
            }, { t("تعذرت قراءة الملف", "Could not read the file") })
        }
    }

    GlassCard(padding = 6.dp) {
        if (favs.isEmpty() && !adding) Text(
            t("لا توجد أماكن بعد. أضف مكانًا، أو استورد أماكنك المحفوظة من جوجل.", "No places yet. Add one, or import your saved places from Google."),
            color = Glass.Muted, fontSize = 13.sp, modifier = Modifier.padding(12.dp),
        )
        (if (showAll) favs else favs.take(8)).forEach { f ->
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(androidx.compose.ui.res.painterResource(dev.drivebridge.app.R.drawable.ic_pd_star_filled), null, tint = Glass.Text, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(f.name, color = Glass.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (f.note.isNotBlank()) Text(f.note, color = Glass.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(48.dp).clip(CircleShape).clickable { dev.drivebridge.app.dashboard.FavoritePlaces.remove(f) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, t("حذف ${f.name}", "Remove ${f.name}"), tint = Glass.Muted)
                }
            }
        }
        if (favs.size > 8) GhostButton(if (showAll) t("عرض أقل", "Show fewer") else t("عرض الكل (${favs.size})", "Show all (${favs.size})"), Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { showAll = !showAll }
        Column(Modifier.padding(12.dp)) {
            if (adding) {
                SearchField(label, t("الاسم الذي يظهر (اختياري)", "Name to show (optional)"), { label = it }) {}
                Spacer(Modifier.height(8.dp))
                SearchField(query, t("اسم المكان أو رابط خرائط جوجل", "Place name or Google Maps link"), { query = it }) { search() }
                Spacer(Modifier.height(8.dp))
                ButtonRow {
                    GhostButton(t("بحث", "Search"), Modifier.weight(1f)) { search() }
                    GhostButton(t("موقعي الحالي", "Where I am"), Modifier.weight(1f)) { useHere() }
                    GhostButton(t("إلغاء", "Cancel"), Modifier.weight(1f)) { adding = false; hits = emptyList(); note = "" }
                }
                hits.forEach { p ->
                    Column(Modifier.fillMaxWidth().clickable { save(p.lat, p.lng, listOf(p.name, p.area).filter { it.isNotBlank() }.joinToString("، ")) }.padding(vertical = 10.dp)) {
                        Text(p.name, color = Glass.Text, fontSize = 15.sp)
                        if (p.area.isNotBlank()) Text(p.area, color = Glass.Muted, fontSize = 13.sp)
                    }
                }
            } else {
                // Snapshot tests have no activity to open the file picker from.
                val canPick = androidx.activity.compose.LocalActivityResultRegistryOwner.current != null
                ButtonRow {
                    GhostButton(t("إضافة مكان", "Add a place"), Modifier.weight(1f)) { adding = true; note = "" }
                    if (canPick) {
                        val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importFile(uri) }
                        GhostButton(t("استيراد من جوجل", "Import from Google"), Modifier.weight(1f)) {
                            runCatching { pick.launch(arrayOf("application/json", "application/geo+json", "text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream")) }
                        }
                    }
                }
                if (canPick) Text(
                    t("من takeout.google.com اختر «Maps (your places)» أو «Saved»، نزّل الملف وفك ضغطه، ثم اختر «Saved Places.json» أو ملف القائمة ‎.csv‎.",
                        "On takeout.google.com pick «Maps (your places)» or «Saved», download and unzip, then pick «Saved Places.json» or a list's .csv."),
                    color = Glass.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                )
                if (canPick) GhostButton(t("افتح Google Takeout", "Open Google Takeout"), Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://takeout.google.com/"))) }
                }
            }
            if (note.isNotBlank()) Text(note, color = Glass.Text, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun TrafficCard(isArabic: Boolean) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val prefs by DashboardPrefs.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var key by remember { mutableStateOf(prefs.trafficKey) }
    var note by remember { mutableStateOf("") }
    GlassCard(padding = 6.dp) {
        ToggleRow(t("حالة المرور على الخريطة", "Traffic on the map"), t("أخضر: سالك، برتقالي: بطيء، أحمر: مزدحم", "Green: clear, orange: slow, red: jammed"), prefs.traffic) { v ->
            DashboardPrefs.update { it.copy(traffic = v) }
        }
        Column(Modifier.padding(12.dp)) {
            SearchField(key, t("مفتاح TomTom المجاني", "Free TomTom key"), { key = it.filter(Char::isLetterOrDigit); note = "" }, ltr = true) {}
            Spacer(Modifier.height(8.dp))
            ButtonRow {
                GhostButton(t("احصل على مفتاح", "Get a key"), Modifier.weight(1f)) {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://developer.tomtom.com/"))) }
                }
                GhostButton(t("حفظ وتجربة", "Save and test"), Modifier.weight(1f)) {
                    DashboardPrefs.update { it.copy(trafficKey = key) }
                    if (key.isBlank()) {
                        note = t("حُذف المفتاح", "Key removed")
                    } else {
                        note = t("جارٍ التجربة…", "Testing…")
                        scope.launch {
                            val code = withContext(Dispatchers.IO) { dev.drivebridge.app.nav.Traffic.check(key) }
                            note = when (code) {
                                200 -> t("المفتاح يعمل", "The key works")
                                0 -> t("لا يوجد اتصال بالإنترنت", "No internet connection")
                                401, 403 -> t("المفتاح غير صحيح", "The key was refused")
                                429 -> t("انتهى الحد المجاني حاليًا", "The free quota is used up for now")
                                else -> t("تعذرت التجربة (رمز $code)", "Test failed ($code)")
                            }
                        }
                    }
                }
            }
            if (note.isNotBlank()) Text(note, color = Glass.Text, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun RadioManagerCard(isArabic: Boolean) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val radio by RadioEngine.state.collectAsState()
    val accent = accentColor()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<RadioStation>?>(null) }
    var customUrl by remember { mutableStateOf("") }

    GlassCard {
        // Now playing
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Glass.CardHi), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Radio, null, tint = accent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(radio.station?.name ?: t("لا توجد محطة تعمل", "Nothing playing"), color = Glass.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(radio.nowPlaying.ifBlank { if (radio.isBuffering) t("جارٍ التحميل…", "Buffering…") else t("يعمل على السيارة والهاتف", "Plays in the car and on the phone") },
                    color = Glass.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(48.dp).clip(CircleShape).background(accent).clickable { RadioEngine.togglePlay() }, contentAlignment = Alignment.Center) {
                Icon(if (radio.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (radio.isPlaying) t("إيقاف مؤقت", "Pause") else t("تشغيل", "Play"), tint = Color(0xFF0B0C0E))
            }
        }
        Spacer(Modifier.height(14.dp))
        // Search Radio Browser
        SearchField(query, t("ابحث عن محطة…", "Search stations…"), { query = it }) {
            if (query.isNotBlank()) RadioEngine.searchAsync(query) { results = it }
        }
        val list = results ?: radio.favorites
        Text(if (results != null) t("نتائج البحث", "Results") else t("المفضلة (تظهر في السيارة)", "Favourites (shown in the car)"),
            color = Glass.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        if (list.isEmpty()) Text(t("لا توجد محطات", "No stations"), color = Glass.Muted, fontSize = 13.sp)
        list.take(12).forEachIndexed { i, s ->
            val fav = radio.favorites.any { it.id == s.id }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { RadioEngine.play(s) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, color = if (s.id == radio.station?.id) accent else Glass.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (results == null && i > 0) Icon(Icons.Rounded.ArrowUpward, t("${s.name}: إلى أعلى", "Move ${s.name} up"), tint = Glass.Muted,
                    modifier = Modifier.size(48.dp).clip(CircleShape).clickable { RadioEngine.moveFavorite(i, i - 1) }.padding(13.dp))
                Icon(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, t("${s.name}: مفضلة", "${s.name}: favourite"), tint = if (fav) accent else Glass.Muted,
                    modifier = Modifier.size(48.dp).clip(CircleShape).toggleable(fav, role = Role.Checkbox) { RadioEngine.toggleFavorite(s) }.padding(13.dp))
            }
        }
        if (results != null) GhostButton(t("العودة إلى المفضلة", "Back to favourites"), Modifier.fillMaxWidth().padding(top = 6.dp).height(54.dp)) { results = null; query = "" }
        Spacer(Modifier.height(12.dp))
        // Custom stream URL (always LTR)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            SearchField(customUrl, t("رابط بث (https://…mp3 / m3u8)", "Stream URL (https://…mp3 / m3u8)"), { customUrl = it }, ltr = true) {
                if (customUrl.startsWith("http")) {
                    val st = RadioEngine.customStation("", customUrl)
                    RadioEngine.toggleFavorite(st)
                    RadioEngine.play(st)
                    customUrl = ""
                }
            }
        }
    }
}

// ------------------------------------------------------------------ small controls

@Composable
internal fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val accent = accentColor()
    // One control for the screen reader: the row with its title, switched on or off.
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Glass.Text, fontSize = 15.sp)
            if (subtitle != null) Text(subtitle, color = Glass.Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked, null, colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Color.White, uncheckedTrackColor = Glass.CardHi, uncheckedThumbColor = Color(0xFFC4CBD6), uncheckedBorderColor = Color(0xFF8A93A0)))
    }
}

@Composable
internal fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val accent = accentColor()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Glass.Card).padding(3.dp).height(IntrinsicSize.Min)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (on) accent else Color.Transparent)
                .selectable(on, role = Role.RadioButton) { onSelect(i) }.padding(horizontal = 4.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(o, color = if (on) Color(0xFF0B0C0E) else Glass.Text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
    }
}

/** Buttons side by side: always one height, also when only one label needs a second line. */
@Composable
internal fun ButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun GhostButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Glass.CardHi).border(1.dp, Glass.Rim, RoundedCornerShape(24.dp))
            .clickable(role = Role.Button) { onClick() }.padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Glass.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp, textAlign = TextAlign.Center) }
}

@Composable
private fun SearchField(value: String, hint: String, onChange: (String) -> Unit, ltr: Boolean = false, onGo: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Glass.Card).border(1.dp, Glass.Rim, RoundedCornerShape(50)).heightIn(min = 48.dp).padding(start = 14.dp, end = if (value.isEmpty()) 14.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = Glass.Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = Glass.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics { })
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = TextStyle(color = Glass.Text, fontSize = 14.sp, textDirection = if (ltr) TextDirection.Ltr else TextDirection.Content),
                cursorBrush = SolidColor(Glass.Text),
                keyboardOptions = KeyboardOptions(keyboardType = if (ltr) KeyboardType.Uri else KeyboardType.Text, imeAction = if (ltr) ImeAction.Go else ImeAction.Search),
                keyboardActions = KeyboardActions(onGo = { onGo() }, onSearch = { onGo() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            )
        }
        if (value.isNotEmpty()) Icon(Icons.Rounded.Close, if (hint.any { it in 'ا'..'ي' }) "مسح النص" else "Clear", tint = Glass.Muted, modifier = Modifier.size(48.dp).clip(CircleShape).clickable { onChange("") }.padding(14.dp))
    }
}
