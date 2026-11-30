package dev.drivebridge.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object DriveBridgeColors {
    val BgCanvas = Color(0xFF121517) // Proton charcoal
    val SurfaceCard = Color(0xFF1C2124)
    val SurfaceElevated = Color(0xFF262D30)
    val BorderSubtle = Color(0xFF2B3134)
    val AccentTeal = Color(0xFF4C9BFF) // single Proton blue accent
    val AccentSky = Color(0xFF38BDF8)
    val AccentAmber = Color(0xFFF59E0B)
    val AccentRed = Color(0xFFEF4444)
    val AccentGreen = Color(0xFF22C55E)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF8A9399)
}

private val DriveBridgeColorScheme = darkColorScheme(
    primary = DriveBridgeColors.AccentTeal,
    onPrimary = Color(0xFF0A1A33),
    secondary = DriveBridgeColors.AccentSky,
    onSecondary = Color(0xFF031724),
    tertiary = DriveBridgeColors.AccentAmber,
    background = DriveBridgeColors.BgCanvas,
    onBackground = DriveBridgeColors.TextPrimary,
    surface = DriveBridgeColors.SurfaceCard,
    onSurface = DriveBridgeColors.TextPrimary,
    surfaceVariant = DriveBridgeColors.SurfaceElevated,
    onSurfaceVariant = DriveBridgeColors.TextSecondary,
    error = DriveBridgeColors.AccentRed,
    outline = DriveBridgeColors.BorderSubtle,
)

@Composable
fun DriveBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DriveBridgeColorScheme,
        content = content,
    )
}
