package com.classroomrobot.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// White & Orange Light Mode Glossy Palette
val OrangePrimary = Color(0xFFF97316)
val OrangeDeep = Color(0xFFEA580C)
val OrangeLight = Color(0xFFFB923C)
val OrangeSoft = Color(0xFFFFEDD5)

val WarmWhiteTop = Color(0xFFFFFFFF)
val WarmWhiteMid = Color(0xFFFFFBF7)
val WarmWhiteBot = Color(0xFFFFF3E6)
val GlassSurfaceLight = Color(0xEBFFFFFF)
val GlassBorderLight = Color(0x33EA580C)
val DividerLight = Color(0x1F0F172A)

val TextPrimary = Color(0xFF0F172A)
val TextMuted = Color(0xFF475569)

// Semantic status colors tuned for crisp contrast on light glass
val EmeraldOk = Color(0xFF059669)
val AmberWarn = Color(0xFFD97706)
val CrimsonAlert = Color(0xFFDC2626)

// Legacy symbol aliases mapped to White & Orange tokens
val SlateBg = WarmWhiteTop
val SlateSurface = WarmWhiteMid
val SlateCard = Color(0xFFFFF7ED)
val GlassFillTop = Color(0x99FFFFFF)
val GlassFillBottom = Color(0x40FFFFFF)
val GlassSurfaceDark = GlassSurfaceLight
val DeepSpaceTop = WarmWhiteTop
val DeepSpaceMid = WarmWhiteMid
val DeepSpaceBot = WarmWhiteBot
val CyanAccent = OrangePrimary
val ElectricBlue = OrangeDeep
val VioletGlow = OrangeLight

private val LightOrangeColors = lightColorScheme(
    primary = OrangePrimary,
    onPrimary = Color.White,
    primaryContainer = OrangeSoft,
    onPrimaryContainer = Color(0xFF7C2D12),
    secondary = OrangeDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEDD5),
    onSecondaryContainer = Color(0xFF9A3412),
    tertiary = AmberWarn,
    onTertiary = Color.White,
    background = WarmWhiteTop,
    onBackground = TextPrimary,
    surface = Color.White,
    onSurface = TextPrimary,
    surfaceVariant = Color(0xFFFFF7ED),
    onSurfaceVariant = TextMuted,
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFFED7AA),
    error = CrimsonAlert,
    onError = Color.White
)

@Composable
fun ClassroomRobotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightOrangeColors,
        content = content
    )
}
