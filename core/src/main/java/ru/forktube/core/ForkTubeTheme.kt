package ru.forktube.core

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object ForkTubeColors {
    val Background = Color(0xFF0E0D0E)
    val Surface = Color(0xFF171516)
    val SurfaceElevated = Color(0xFF211E20)
    val Accent = Color(0xFFFF5A4E)
    val AccentSoft = Color(0x2EFF5A4E)
    val TextPrimary = Color(0xFFF5F2F0)
    val TextSecondary = Color(0xFFA8A19F)
    val Glass = Color.White.copy(alpha = 0.07f)
    val GlassBorder = Color.White.copy(alpha = 0.09f)
}

private val DarkScheme = darkColorScheme(
    primary = ForkTubeColors.Accent,
    onPrimary = Color.White,
    background = ForkTubeColors.Background,
    onBackground = ForkTubeColors.TextPrimary,
    surface = ForkTubeColors.Surface,
    onSurface = ForkTubeColors.TextPrimary,
    surfaceVariant = ForkTubeColors.SurfaceElevated,
    onSurfaceVariant = ForkTubeColors.TextSecondary,
    outlineVariant = ForkTubeColors.GlassBorder
)

@Composable
fun ForkTubeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
