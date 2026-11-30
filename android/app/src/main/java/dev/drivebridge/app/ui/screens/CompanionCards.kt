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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
                Text(snapshot.connectedCarName.ifBlank { "Proton Saga" }, color = Glass.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(t("شاشة 2066${snapshot.carWidth}×${snapshot.carHeight}2069", "Screen ${snapshot.carWidth}×${snapshot.carHeight}"), color = Glass.Muted, fontSize = 13.sp)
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
        StatusLine(t("شاشة العربية · USB", "Car screen · USB"), if (linked) t("متصلة", "Linked") else t("مش متصلة", "Not linked"), linked)
        Spacer(Modifier.height(8.dp))
        StatusLine("Android Auto", if (aa) t("شغّال", "Running") else t("مستني", "Waiting"), aa)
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
    onOpenCarPreview: () -> Unit,
    onPickWallpaperFromGallery: () -> Unit,
    onUsePhoneWallpaper: () -> Unit,
) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val prefs by DashboardPrefs.state.collectAsState()

    SectionTitle(t("الداشبورد", "Dashboard"))
    DashboardPreviewCard(isArabic, onOpenCarPreview)

    SectionTitle(t("الخلفية والثيم", "Wallpaper & theme"))
    ThemeCard(isArabic, onPickWallpaperFromGallery, onUsePhoneWallpaper)

    SectionTitle(t("راديو الإنترنت", "Internet radio"))
    RadioManagerCard(isArabic)

    SectionTitle(t("الرادار والسرعة", "Speed cameras & limits"))
    GlassCard(padding = 6.dp) {
        ToggleRow(t("تنبيه الرادارات اللي قدامك", "Alert for cameras ahead"), t("بيانات OpenStreetMap مجانية", "Free OpenStreetMap data"), prefs.radarEnabled) { v ->
            DashboardPrefs.update { it.copy(radarEnabled = v) }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(t("نبّهني قبلها بـ", "Warn me at"), color = Glass.Text, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Segmented(listOf(300, 500, 800).map { "$it ${t("م", "m")}" }, listOf(300, 500, 800).indexOf(prefs.radarLeadMeters).coerceAtLeast(1)) { i ->
                DashboardPrefs.update { it.copy(radarLeadMeters = listOf(300, 500, 800)[i]) }
            }
        }
        ToggleRow(t("تحذير صوتي بالكلام", "Spoken warning"), null, prefs.radarVoice) { v -> DashboardPrefs.update { it.copy(radarVoice = v) } }
        ToggleRow(t("نغمة التنبيه", "Alert chime"), null, prefs.radarChime) { v -> DashboardPrefs.update { it.copy(radarChime = v) } }
        ToggleRow(t("نغمة لما أعدّي السرعة", "Chime over the limit"), null, prefs.overspeedChime) { v -> DashboardPrefs.update { it.copy(overspeedChime = v) } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("حد السرعة الافتراضي", "Default speed limit"), color = Glass.Text, fontSize = 15.sp)
                Text(t("لما الطريق مالوش حد في الخريطة", "When the road has no limit on the map"), color = Glass.Muted, fontSize = 12.sp)
            }
            Stepper("${prefs.fallbackLimitKmh}", {
                DashboardPrefs.update { it.copy(fallbackLimitKmh = (it.fallbackLimitKmh - 10).coerceAtLeast(30)) }
            }) { DashboardPrefs.update { it.copy(fallbackLimitKmh = (it.fallbackLimitKmh + 10).coerceAtMost(140)) } }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(t("تصفير الرحلة", "Reset trip"), Modifier.weight(1f)) { RoadSafetyEngine.resetTrip() }
            GhostButton(t("رادار هنا", "Camera here"), Modifier.weight(1f)) { RoadSafetyEngine.markRadarHere() }
        }
    }

    SectionTitle(t("الوسائط", "Media"))
    GlassCard(padding = 6.dp) {
        ToggleRow(
            t("إلغاء حماية وتشغيل يوتيوب أثناء القيادة", "Bypass YouTube playback & driving lock"),
            t("يشغّل يوتيوب والفيديو وإنت ماشي ومايوقفش في الخلفية. للراكب أو للاستماع بس.", "Plays YouTube while moving and in the background. For passengers or listening only."),
            prefs.youtubeUnlock,
        ) { v -> DashboardPrefs.update { it.copy(youtubeUnlock = v) } }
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
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(92.dp).clickable {
                    DashboardWallpaper.setChoice(ctx, b.id); choice = b.id
                }) {
                    Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(12.dp))
                        .border(if (on) 2.dp else 1.dp, if (on) accent else Glass.Rim, RoundedCornerShape(12.dp)))
                    Text(if (isArabic) b.nameAr else b.nameEn, color = if (on) Glass.Text else Glass.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(t("صورة من المعرض", "From gallery"), Modifier.weight(1f)) { onGallery() }
            GhostButton(t("خلفية الموبايل", "Phone wallpaper"), Modifier.weight(1f)) { onPhone() }
        }
        Spacer(Modifier.height(16.dp))
        Text(t("لون التمييز", "Accent colour"), color = Glass.Text, fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            AccentPreset.values().forEach { a ->
                val on = a == prefs.accent
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { DashboardPrefs.update { it.copy(accent = a) } }) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color(a.color)).border(if (on) 3.dp else 0.dp, Color.White, CircleShape))
                    Text(if (isArabic) a.labelAr else a.labelEn, color = if (on) Glass.Text else Glass.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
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
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = accent, inactiveTrackColor = Glass.CardHi),
            )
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
                Text(radio.station?.name ?: t("مفيش محطة شغالة", "Nothing playing"), color = Glass.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(radio.nowPlaying.ifBlank { if (radio.isBuffering) t("بيحمّل…", "Buffering…") else t("بيشتغل على العربية والموبايل", "Plays in the car and on the phone") },
                    color = Glass.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(44.dp).clip(CircleShape).background(accent).clickable { RadioEngine.togglePlay() }, contentAlignment = Alignment.Center) {
                Icon(if (radio.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color(0xFF0B0C0E))
            }
        }
        Spacer(Modifier.height(14.dp))
        // Search Radio Browser
        SearchField(query, t("دوّر على محطة…", "Search stations…"), { query = it }) {
            if (query.isNotBlank()) RadioEngine.searchAsync(query) { results = it }
        }
        val list = results ?: radio.favorites
        Text(if (results != null) t("نتايج البحث", "Results") else t("المفضلة (بتظهر على العربية)", "Favourites (shown in the car)"),
            color = Glass.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        if (list.isEmpty()) Text(t("مفيش محطات", "No stations"), color = Glass.Muted, fontSize = 13.sp)
        list.take(12).forEachIndexed { i, s ->
            val fav = radio.favorites.any { it.id == s.id }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { RadioEngine.play(s) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, color = if (s.id == radio.station?.id) accent else Glass.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (results == null && i > 0) Icon(Icons.Rounded.ArrowUpward, t("لفوق", "Move up"), tint = Glass.Muted,
                    modifier = Modifier.size(32.dp).clip(CircleShape).clickable { RadioEngine.moveFavorite(i, i - 1) }.padding(6.dp))
                Icon(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, tint = if (fav) accent else Glass.Muted,
                    modifier = Modifier.size(32.dp).clip(CircleShape).clickable { RadioEngine.toggleFavorite(s) }.padding(6.dp))
            }
        }
        if (results != null) GhostButton(t("رجوع للمفضلة", "Back to favourites"), Modifier.fillMaxWidth().padding(top = 6.dp)) { results = null; query = "" }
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
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onChange(!checked) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Glass.Text, fontSize = 15.sp)
            if (subtitle != null) Text(subtitle, color = Glass.Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Color.White, uncheckedTrackColor = Glass.CardHi, uncheckedBorderColor = Glass.Rim))
    }
}

@Composable
internal fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val accent = accentColor()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Glass.Card).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Text(o, color = if (on) Color(0xFF0B0C0E) else Glass.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) accent else Color.Transparent).clickable { onSelect(i) }.padding(vertical = 8.dp))
        }
    }
}

@Composable
internal fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("−", color = Glass.Text, fontSize = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.size(36.dp).clip(CircleShape).background(Glass.CardHi).clickable { onMinus() }.padding(top = 2.dp))
            Text(value, color = Glass.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.width(48.dp))
            Text("+", color = Glass.Text, fontSize = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.size(36.dp).clip(CircleShape).background(Glass.CardHi).clickable { onPlus() }.padding(top = 2.dp))
        }
    }
}

@Composable
internal fun GhostButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(label, color = Glass.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Glass.CardHi).border(1.dp, Glass.Rim, RoundedCornerShape(50)).clickable { onClick() }.padding(vertical = 11.dp, horizontal = 14.dp))
}

@Composable
private fun SearchField(value: String, hint: String, onChange: (String) -> Unit, ltr: Boolean = false, onGo: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Glass.Card).border(1.dp, Glass.Rim, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = Glass.Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = Glass.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = TextStyle(color = Glass.Text, fontSize = 14.sp, textDirection = if (ltr) TextDirection.Ltr else TextDirection.Content),
                cursorBrush = SolidColor(Glass.Text),
                keyboardOptions = KeyboardOptions(keyboardType = if (ltr) KeyboardType.Uri else KeyboardType.Text, imeAction = if (ltr) ImeAction.Go else ImeAction.Search),
                keyboardActions = KeyboardActions(onGo = { onGo() }, onSearch = { onGo() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = Glass.Muted, modifier = Modifier.size(20.dp).clickable { onChange("") })
    }
}
