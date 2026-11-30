package dev.drivebridge.app.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.drivebridge.app.R
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.ConnectionSnapshot
import dev.drivebridge.app.connection.DisplayMode

/** Proton identity: charcoal + white + chrome, one blue accent. */
private object Px {
    val Card = Color(0xFF1C2124)
    val CardHi = Color(0xFF262D30)
    val Line = Color(0xFF2B3134)
    val Text = Color(0xFFF2F4F5)
    val Chrome = Color(0xFFC9CED3)
    val Muted = Color(0xFF8A9399)
    val Blue = Color(0xFF4C9BFF)
    val BlueBg = Color(0xFF13305A)
    val Amber = Color(0xFFEF9F27)
    val AmberText = Color(0xFFFAC775)
    val Red = Color(0xFFE5484D)
    val Ink = Color(0xFF121517)
}

private enum class HomeState { READY, WORKING, CONNECTED, ATTENTION }

@Composable
fun HomeScreen(
    isArabic: Boolean,
    snapshot: ConnectionSnapshot,
    onConnectUsb: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenAndroidAuto: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenNearby: () -> Unit,
    onSwitchDisplayMode: (DisplayMode) -> Unit,
    onOpenDashboardPreview: () -> Unit,
    onOpenCarPreview: () -> Unit,
    onOpenDevTools: () -> Unit,
    onShareLogs: () -> Unit,
    onToggleLanguage: () -> Unit = {},
    onPickWallpaperFromGallery: () -> Unit = {},
    onUsePhoneWallpaper: () -> Unit = {},
) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    var showWallpapers by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (showWallpapers) {
        WallpaperPicker(
            isArabic = isArabic,
            onDismiss = { showWallpapers = false },
            onGallery = { showWallpapers = false; onPickWallpaperFromGallery() },
            onPhone = { showWallpapers = false; onUsePhoneWallpaper() },
        )
    }

    val aaOk = snapshot.aaServerReachable || snapshot.displayMode == DisplayMode.ANDROID_AUTO && snapshot.carScreenLinked
    val cableOk = snapshot.usbCableAttached || snapshot.transportKind != dev.drivebridge.app.connection.TransportKind.NONE
    val screenOk = snapshot.carScreenLinked
    val state = when {
        snapshot.phase == ConnectionPhase.NEEDS_TAP || snapshot.phase == ConnectionPhase.FAILED ||
            snapshot.phase == ConnectionPhase.WIFI_OFF -> HomeState.ATTENTION
        screenOk -> HomeState.CONNECTED
        snapshot.phase == ConnectionPhase.CONNECTING || snapshot.phase == ConnectionPhase.SEARCHING ||
            snapshot.phase == ConnectionPhase.FOUND_NEARBY -> HomeState.WORKING
        else -> HomeState.READY
    }
    val detail = (if (isArabic) snapshot.detailAr else snapshot.detailEn).ifBlank {
        (if (isArabic) snapshot.errorAr else snapshot.errorEn).orEmpty()
    }
    val aaProblem = detail.contains("Android Auto", ignoreCase = true)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Brand header
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_pd_emblem), null, Modifier.size(40.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("PROTON", color = Px.Chrome, fontSize = 12.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Medium)
                Text(
                    when (state) {
                        HomeState.CONNECTED -> t("متصل بالساجا", "Connected to your Saga")
                        else -> "Direct Drive"
                    },
                    color = Px.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                )
            }
            if (state == HomeState.CONNECTED) {
                Pill(t("مباشر", "Live"), Px.BlueBg, Color(0xFF9CC6FF))
                Spacer(Modifier.width(8.dp))
            }
            // Arabic / English switch
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Px.Card)
                    .border(1.dp, Px.Line, RoundedCornerShape(50))
                    .clickable { onToggleLanguage() }
                    .padding(3.dp),
            ) {
                listOf("ع" to true, "EN" to false).forEach { (label, ar) ->
                    val on = isArabic == ar
                    Text(
                        label,
                        color = if (on) Px.Ink else Px.Chrome,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) Px.Text else Color.Transparent)
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        if (state == HomeState.CONNECTED) {
            ConnectedBody(isArabic, snapshot, onSwitchDisplayMode, onDisconnect, onOpenCarPreview)
        } else {
            StatusRing(
                aaOk = aaOk, cableOk = cableOk, screenOk = screenOk,
                attention = state == HomeState.ATTENTION,
                working = state == HomeState.WORKING,
                centerTitle = when (state) {
                    HomeState.ATTENTION -> t("لمسة واحدة", "One tap")
                    HomeState.WORKING -> t("بيتصل…", "Connecting…")
                    else -> t("جاهز", "Ready")
                },
                centerSub = "${listOf(aaOk, cableOk, screenOk).count { it }}/3",
            )
            Spacer(Modifier.height(10.dp))
            Text(
                when (state) {
                    HomeState.ATTENTION -> if (aaProblem) t("أندرويد أوتو مش بيرد", "Android Auto isn't answering")
                    else t("محتاجين لمسة منك", "Needs a quick tap")
                    HomeState.WORKING -> t("بنوصل بشاشة العربية", "Connecting to the car screen")
                    else -> t("وصّل الموبايل بالساجا", "Plug your phone into your Saga")
                },
                color = Px.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            )
            Text(
                detail.ifBlank { t("كابل بيانات في منفذ الشاشة، والباقي أوتوماتيك", "A data cable into the screen's port. The rest is automatic.") },
                color = Px.Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp),
            )

            Spacer(Modifier.height(16.dp))
            StepsCard(isArabic, aaOk, cableOk, screenOk)

            Spacer(Modifier.height(14.dp))
            when {
                state == HomeState.ATTENTION && aaProblem ->
                    PrimaryButton(t("افتح أندرويد أوتو", "Open Android Auto"), onOpenAndroidAuto)
                state == HomeState.ATTENTION && snapshot.phase == ConnectionPhase.WIFI_OFF ->
                    PrimaryButton(t("شغّل الواي فاي", "Turn on Wi-Fi"), onOpenWifiSettings)
                state == HomeState.ATTENTION || state == HomeState.READY ->
                    PrimaryButton(t("اتصل بالعربية", "Connect to the car"), onConnectUsb)
                else -> Unit
            }
            if (state == HomeState.WORKING) SecondaryButton(t("إلغاء", "Cancel"), onDisconnect)
        }

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            LinkText(t("شاشة لاسلكية", "Wireless screen"), Icons.Rounded.Wifi, onOpenNearby)
            LinkText(t("معاينة الداشبورد", "Dashboard preview"), Icons.Rounded.Map, onOpenDashboardPreview)
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            LinkText(t("خلفية الداشبورد", "Dashboard wallpaper"), Icons.Rounded.Wallpaper) { showWallpapers = true }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Text(t("إرسال اللوج", "Send logs"), color = Px.Muted, fontSize = 13.sp, modifier = Modifier.clickable { onShareLogs() }.padding(8.dp))
            Text(t("أدوات المطور", "Developer tools"), color = Px.Muted, fontSize = 13.sp, modifier = Modifier.clickable { onOpenDevTools() }.padding(8.dp))
        }
    }
}

@Composable
private fun ConnectedBody(
    isArabic: Boolean,
    snapshot: ConnectionSnapshot,
    onSwitchDisplayMode: (DisplayMode) -> Unit,
    onDisconnect: () -> Unit,
    onOpenCarPreview: () -> Unit,
) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val showingAa = snapshot.displayMode == DisplayMode.ANDROID_AUTO

    // What the car shows right now
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Px.Card)
            .padding(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Color(0xFF0A0C0D))
                .border(1.dp, Px.Line, RoundedCornerShape(13.dp))
                .clickable { onOpenCarPreview() },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (showingAa) Icons.Rounded.Map else Icons.Rounded.Tv, null, tint = Px.Blue, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(if (showingAa) t("أندرويد أوتو", "Android Auto") else t("داشبورد بروتون", "Proton dashboard"), color = Px.Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(
                        t("على شاشة العربية · ${snapshot.carWidth}×${snapshot.carHeight}", "On the car screen · ${snapshot.carWidth}×${snapshot.carHeight}"),
                        color = Px.Muted, fontSize = 12.sp,
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    // Segmented switch: Android Auto | Dashboard
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Px.Card)
            .padding(4.dp),
    ) {
        Segment(t("أندرويد أوتو", "Android Auto"), showingAa, Modifier.weight(1f)) { onSwitchDisplayMode(DisplayMode.ANDROID_AUTO) }
        Segment(t("داشبورد", "Dashboard"), !showingAa, Modifier.weight(1f)) { onSwitchDisplayMode(DisplayMode.DASHBOARD) }
    }

    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Px.Blue))
        Spacer(Modifier.width(6.dp))
        Text(
            snapshot.connectedCarName.ifBlank { t("شاشة العربية", "Car screen") } + " · " + t("الاتصال شغال", "link is up"),
            color = Px.Muted, fontSize = 13.sp,
        )
    }
    Spacer(Modifier.height(14.dp))
    SecondaryButton(t("فصل", "Disconnect"), onDisconnect)
}

@Composable
private fun StatusRing(
    aaOk: Boolean,
    cableOk: Boolean,
    screenOk: Boolean,
    attention: Boolean,
    working: Boolean,
    centerTitle: String,
    centerSub: String,
) {
    val infinite = rememberInfiniteTransition(label = "ring")
    val pulse by infinite.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val inset = stroke / 2 + 4.dp.toPx()
            val arcSize = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
            // Three segments: Android Auto (top-right), cable (bottom), car screen (top-left)
            val segs = listOf(aaOk, cableOk, screenOk)
            segs.forEachIndexed { i, ok ->
                val start = -90f + i * 120f + 6f
                val color = when {
                    ok -> Px.Blue
                    attention && i == segs.indexOfFirst { !it } -> Px.Amber
                    working && i == segs.indexOfFirst { !it } -> Px.Blue.copy(alpha = pulse)
                    else -> Px.CardHi
                }
                drawArc(color, start, 108f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Box(Modifier.size(132.dp).clip(CircleShape).background(Px.Card), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(centerTitle, color = if (attention) Px.AmberText else Px.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(centerSub, color = Px.Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun StepsCard(isArabic: Boolean, aaOk: Boolean, cableOk: Boolean, screenOk: Boolean) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Px.Card)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StepRow(Icons.Rounded.Map, t("أندرويد أوتو", "Android Auto"), aaOk, t("جاهز", "Ready"), t("مستني", "Waiting"))
        StepRow(Icons.Rounded.Usb, t("الكابل", "Cable"), cableOk, t("متوصّل", "Plugged in"), t("مستني", "Waiting"))
        StepRow(Icons.Rounded.Tv, t("شاشة العربية", "Car screen"), screenOk, t("متصلة", "Linked"), "—")
    }
}

@Composable
private fun StepRow(icon: ImageVector, label: String, ok: Boolean, okText: String, waitText: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (ok) Px.BlueBg else Px.CardHi),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (ok) Icons.Rounded.Check else icon, null, tint = if (ok) Px.Blue else Px.Muted, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, color = if (ok) Px.Text else Px.Chrome, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(if (ok) okText else waitText, color = Px.Muted, fontSize = 13.sp)
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Px.Text else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Px.Ink else Px.Chrome, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color) {
    Text(
        text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Px.Text)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Px.Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
}

@Composable
private fun SecondaryButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Color(0xFF3A4246), RoundedCornerShape(16.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Px.Chrome, fontWeight = FontWeight.Medium, fontSize = 15.sp) }
}

@Composable
private fun LinkText(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable { onClick() }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Px.Chrome, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Px.Chrome, fontSize = 14.sp)
    }
}

/** Android Auto-style wallpaper picker for the car dashboard. */
@Composable
private fun WallpaperPicker(
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onGallery: () -> Unit,
    onPhone: () -> Unit,
) {
    fun t(ar: String, en: String) = if (isArabic) ar else en
    val context = androidx.compose.ui.platform.LocalContext.current
    var current by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(dev.drivebridge.app.video.DashboardWallpaper.choice(context))
    }
    val thumbs = androidx.compose.runtime.remember {
        dev.drivebridge.app.video.DashboardWallpaper.builtIns.map {
            it to dev.drivebridge.app.video.DashboardWallpaper.generate(it.id, 320, 186).asImageBitmap()
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Px.Card)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(t("خلفية شاشة العربية", "Car screen wallpaper"), color = Px.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(t("بتظهر ورا الكروت الزجاجية في الداشبورد", "Shows behind the glass cards on the dashboard"), color = Px.Muted, fontSize = 13.sp)
            thumbs.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (w, img) ->
                        val selected = current == w.id
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    dev.drivebridge.app.video.DashboardWallpaper.setChoice(context, w.id)
                                    current = w.id
                                },
                        ) {
                            Image(
                                img, null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(76.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(if (selected) 2.dp else 1.dp, if (selected) Px.Blue else Px.Line, RoundedCornerShape(14.dp)),
                            )
                            Text(
                                if (isArabic) w.nameAr else w.nameEn,
                                color = if (selected) Px.Text else Px.Muted, fontSize = 12.sp,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                            )
                        }
                    }
                }
            }
            SecondaryButton(t("صورة من المعرض", "Photo from gallery"), onGallery)
            SecondaryButton(t("خلفية الموبايل", "Phone wallpaper"), onPhone)
            Text(
                t("تم", "Done"), color = Px.Blue, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(10.dp)).clickable { onDismiss() }.padding(10.dp),
            )
        }
    }
}

@Suppress("unused")
private val keepFontFamily = FontFamily.Default
