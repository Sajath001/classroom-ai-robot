package com.classroomrobot.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SlateBg = Color(0xFF0B1120)
val SlateSurface = Color(0xFF131C31)
val SlateCard = Color(0xFF1A2540)
val CyanAccent = Color(0xFF22D3EE)
val EmeraldOk = Color(0xFF10B981)
val AmberWarn = Color(0xFFF59E0B)
val CrimsonAlert = Color(0xFFEF4444)
val TextPrimary = Color(0xFFF1F5F9)
val TextMuted = Color(0xFF94A3B8)

// Glossy / Glassmorphic Palette Tokens
val DeepSpaceTop = Color(0xFF050A17)
val DeepSpaceMid = Color(0xFF0C1830)
val DeepSpaceBot = Color(0xFF081122)
val GlassFillTop = Color(0x2EFFFFFF)
val GlassFillBottom = Color(0x10FFFFFF)
val GlassSurfaceDark = Color(0xB8101C34)
val ElectricBlue = Color(0xFF3B82F6)
val VioletGlow = Color(0xFF8B5CF6)

private val MissionControlColors = darkColorScheme(
    primary = CyanAccent,
    onPrimary = Color(0xFF00242C),
    secondary = EmeraldOk,
    onSecondary = Color(0xFF002116),
    tertiary = AmberWarn,
    background = DeepSpaceTop,
    onBackground = TextPrimary,
    surface = GlassSurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextMuted,
    error = CrimsonAlert,
    onError = Color.White
)

@Composable
fun ClassroomRobotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MissionControlColors,
        content = content
    )
}
