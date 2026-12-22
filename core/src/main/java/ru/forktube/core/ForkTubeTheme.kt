package ru.forktube.core

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
object ForkTubeColors {
    val Background = Color(0xFF0D0E10)
    val Surface = Color(0xFF14161A)
    val SurfaceElevated = Color(0xFF1C1F25)
    val SurfaceFocused = Color(0xFF252A33)
    val Border = Color(0xFF262A33)
    val BorderSubtle = Color(0xFF1D2027)
    val TextPrimary = Color(0xFFF0F1F3)
    val TextSecondary = Color(0xFF8F96A3)
    val TextMuted = Color(0xFF666D7A)

    val YouTubeAccent = Color(0xFFE53935)
    val RuTubeAccent = Color(0xFF0EA593)

    // Backward-compatible alias used in shared styles
    val Accent = YouTubeAccent

    fun accentFor(platform: VideoPlatform): Color = when (platform) {
        VideoPlatform.YOUTUBE -> YouTubeAccent
        VideoPlatform.RUTUBE -> RuTubeAccent
    }
}

val LocalPlatformAccent = staticCompositionLocalOf { ForkTubeColors.YouTubeAccent }

private val ForkTubeTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun ForkTubeTheme(
    platform: VideoPlatform = VideoPlatform.YOUTUBE,
    content: @Composable () -> Unit
) {
    val accent = ForkTubeColors.accentFor(platform)
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        background = ForkTubeColors.Background,
        onBackground = ForkTubeColors.TextPrimary,
        surface = ForkTubeColors.Surface,
        onSurface = ForkTubeColors.TextPrimary,
        surfaceVariant = ForkTubeColors.SurfaceElevated,
        onSurfaceVariant = ForkTubeColors.TextSecondary,
        outline = ForkTubeColors.Border,
        outlineVariant = ForkTubeColors.BorderSubtle
    )
    CompositionLocalProvider(LocalPlatformAccent provides accent) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ForkTubeTypography,
            content = content
        )
    }
}
