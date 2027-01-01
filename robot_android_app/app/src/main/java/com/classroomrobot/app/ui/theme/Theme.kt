package com.classroomrobot.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.model.ThemeMode

/**
 * WCAG 2.2 AA–verified semantic color tokens for both Light and Dark modes.
 * Anchored on Material 3 Warm Ivory + Burnt Orange (Light) and Warm Charcoal + Peach Orange (Dark).
 */
@Immutable
data class RobotPalette(
    val isDark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBot: Color,
    val cardSurface: Color,
    val cardSurfaceElevated: Color,
    val navSurface: Color,
    val borderSubtle: Color,
    val divider: Color,
    val accent: Color,
    val accentDeep: Color,
    val accentSoft: Color,
    val onAccentButton: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val progressTrack: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val shadowAmbient: Color,
    val shadowSpot: Color,
    val navFloatingBg: Color,
    val popupSurface: Color
)

val LightRobotPalette = RobotPalette(
    isDark = false,
    bgTop = Color(0xFFFFFFFF),
    bgMid = Color(0xFFFFF8F2),
    bgBot = Color(0xFFF6ECE6),
    cardSurface = Color(0xFCFFFFFF),
    cardSurfaceElevated = Color(0xFFFFFAF5),
    navSurface = Color(0xFCFFFFFF),
    borderSubtle = Color(0xFFE6D8CD),
    divider = Color(0x1D201A17),
    accent = Color(0xFFC2410C),          // 5.18:1 on white, 4.92:1 on #FFF8F2
    accentDeep = Color(0xFF9A3412),
    accentSoft = Color(0xFFFFDCC2),
    onAccentButton = Color.White,
    textPrimary = Color(0xFF1F1A17),     // 16.38:1 on #FFF8F2
    textMuted = Color(0xFF5F5249),       // 7.16:1 on #FFF8F2
    success = Color(0xFF0F7B3F),         // 5.35:1 on white
    warning = Color(0xFF8A5300),         // 6.33:1 on white
    error = Color(0xFFB3261E),           // 6.54:1 on white
    progressTrack = Color(0xFFE7DDD8),
    orbPrimary = Color(0x28EA580C),
    orbSecondary = Color(0x1CF59E0B),
    shadowAmbient = Color(0x1F3A1E0A),
    shadowSpot = Color(0x29C2410C),
    navFloatingBg = Color(0xFCFFFFFF),
    popupSurface = Color(0xFFFFFFFF)
)

val DarkRobotPalette = RobotPalette(
    isDark = true,
    bgTop = Color(0xFF141312),           // Warm charcoal (avoids pure #000000 glare)
    bgMid = Color(0xFF181614),
    bgBot = Color(0xFF0F0E0D),
    cardSurface = Color(0xF5201E1B),
    cardSurfaceElevated = Color(0xFF282522),
    navSurface = Color(0xF71C1A17),
    borderSubtle = Color(0xFF433B35),
    divider = Color(0x26EDE0DB),
    accent = Color(0xFFFFB77C),          // 10.88:1 on #141312
    accentDeep = Color(0xFFEA7B2D),
    accentSoft = Color(0xFF673C03),
    onAccentButton = Color(0xFF4A2800),  // 7.72:1 on #FFB77C
    textPrimary = Color(0xFFEDE0DB),     // 14.39:1 on #141312
    textMuted = Color(0xFFB8A99F),       // 7.45:1 on #1E1C1A
    success = Color(0xFF6FDD97),         // 10.08:1 on #1E1C1A
    warning = Color(0xFFFFC773),         // 11.06:1 on #1E1C1A
    error = Color(0xFFFFB4AB),           // 10.01:1 on #1E1C1A
    progressTrack = Color(0xFF363532),
    orbPrimary = Color(0x28FF8A3D),
    orbSecondary = Color(0x1CFFB77C),
    shadowAmbient = Color(0x66000000),
    shadowSpot = Color(0x40FF8A3D),
    navFloatingBg = Color(0xFA221F1C),
    popupSurface = Color(0xFF24211E)
)

private val RobotShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

val LocalRobotPalette = staticCompositionLocalOf { LightRobotPalette }

private val RobotTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.25).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.25.sp
    )
)

private val M3LightScheme = lightColorScheme(
    primary = Color(0xFFC2410C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCC2),
    onPrimaryContainer = Color(0xFF2B1700),
    secondary = Color(0xFF9A3412),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF9EFEC),
    onSecondaryContainer = Color(0xFF201A17),
    tertiary = Color(0xFF8A5300),
    onTertiary = Color.White,
    background = Color(0xFFFFF8F2),
    onBackground = Color(0xFF1F1A17),
    surface = Color.White,
    onSurface = Color(0xFF1F1A17),
    surfaceVariant = Color(0xFFF3E9E4),
    onSurfaceVariant = Color(0xFF5F5249),
    outline = Color(0xFF85766C),
    outlineVariant = Color(0xFFE5D8CE),
    error = Color(0xFFB3261E),
    onError = Color.White
)

private val M3DarkScheme = darkColorScheme(
    primary = Color(0xFFFFB77C),
    onPrimary = Color(0xFF4A2800),
    primaryContainer = Color(0xFF673C03),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFE2C1A6),
    onSecondary = Color(0xFF412C1A),
    secondaryContainer = Color(0xFF2B2A27),
    onSecondaryContainer = Color(0xFFEDE0DB),
    tertiary = Color(0xFFFFC773),
    onTertiary = Color(0xFF452B00),
    background = Color(0xFF141312),
    onBackground = Color(0xFFEDE0DB),
    surface = Color(0xFF1E1C1A),
    onSurface = Color(0xFFEDE0DB),
    surfaceVariant = Color(0xFF2B2A27),
    onSurfaceVariant = Color(0xFFB8A99F),
    outline = Color(0xFF9D8E85),
    outlineVariant = Color(0xFF3D3631),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

@Composable
fun ClassroomRobotTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = if (useDark) DarkRobotPalette else LightRobotPalette
    val colorScheme = if (useDark) M3DarkScheme else M3LightScheme

    CompositionLocalProvider(LocalRobotPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RobotTypography,
            shapes = RobotShapes,
            content = content
        )
    }
}
