package dev.drivebridge.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object DriveBridgeColors {
    val BgCanvas = Color(0xFF070B12)
    val SurfaceCard = Color(0xFF101826)
    val SurfaceElevated = Color(0xFF162133)
    val BorderSubtle = Color(0xFF23324A)
    val AccentTeal = Color(0xFF14E0C5)
    val AccentSky = Color(0xFF38BDF8)
    val AccentAmber = Color(0xFFF59E0B)
    val AccentRed = Color(0xFFEF4444)
    val AccentGreen = Color(0xFF22C55E)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
}

private val DriveBridgeColorScheme = darkColorScheme(
    primary = DriveBridgeColors.AccentTeal,
    onPrimary = Color(0xFF031917),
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
