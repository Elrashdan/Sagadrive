package dev.drivebridge.app.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The three phone tabs: connect, customise the car screen, app settings. */
enum class PhoneTab { HOME, DASHBOARD, SETTINGS }

/** Floating glass tab bar (3 tabs) matching the car dock. */
@Composable
fun PhoneTabBar(isArabic: Boolean, selected: PhoneTab?, onSelect: (PhoneTab) -> Unit) {
    val accent = accentColor()
    Row(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFF16191D).copy(alpha = 0.96f))
            .border(1.dp, Glass.Rim, RoundedCornerShape(28.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf(
            Triple(PhoneTab.HOME, Icons.Rounded.DirectionsCar, if (isArabic) "الاتصال" else "Connect"),
            Triple(PhoneTab.DASHBOARD, Icons.Rounded.Dashboard, if (isArabic) "لوحة القيادة" else "Dashboard"),
            Triple(PhoneTab.SETTINGS, Icons.Rounded.Settings, if (isArabic) "الإعدادات" else "Settings"),
        ).forEach { (tab, icon, label) ->
            val on = tab == selected
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(if (on) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(tab) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, null, tint = if (on) accent else Glass.Muted, modifier = Modifier.size(22.dp))
                Text(label, color = if (on) Glass.Text else Glass.Muted, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

/** Large title for a tab, or a back row + title for a secondary screen. */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Glass.CardHi).clickable(role = Role.Button) { onBack() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, if (title.any { it in 'ا'..'ي' }) "رجوع" else "Back", tint = Glass.Text) }
            Spacer(Modifier.width(12.dp))
        }
        Column {
            Text(title, color = Glass.Text, fontSize = if (onBack != null) 20.sp else 26.sp, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, color = Glass.Muted, fontSize = 13.sp)
        }
    }
}

/** Everything that changes what the car screen looks like or does. */
@Composable
fun DashboardTabScreen(
    isArabic: Boolean,
    onPickWallpaperFromGallery: () -> Unit,
    onUsePhoneWallpaper: () -> Unit,
    startSection: Int = 0,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        ScreenHeader(
            if (isArabic) "لوحة القيادة" else "Dashboard",
            if (isArabic) "ما يظهر ويعمل على شاشة السيارة" else "What the car screen shows and does",
        )
        CompanionSections(isArabic, onPickWallpaperFromGallery, onUsePhoneWallpaper, startSection)
        Spacer(Modifier.height(24.dp))
    }
}
