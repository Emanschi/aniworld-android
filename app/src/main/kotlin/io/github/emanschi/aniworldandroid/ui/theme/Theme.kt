package io.github.emanschi.aniworldandroid.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Farben wie in der iOS-App (`DesignSystem/Theme.swift`). Die App ist immer dunkel. */
object AniworldColors {
    val Accent = Color(0xFF9E5CFF)
    val AccentPink = Color(0xFFF5529E)
    val Background = Color(0xFF0B0A13)
    val Surface = Color(0xFF1A1726)
    val SurfaceHigh = Color(0xFF29243B)
    val TextPrimary = Color.White
    val TextSecondary = Color.White.copy(alpha = 0.62f)
    val TextTertiary = Color.White.copy(alpha = 0.40f)
    val Success = Color(0xFF59D999)
}

private val ColorScheme = darkColorScheme(
    primary = AniworldColors.Accent,
    onPrimary = Color.White,
    secondary = AniworldColors.AccentPink,
    onSecondary = Color.White,
    background = AniworldColors.Background,
    onBackground = AniworldColors.TextPrimary,
    surface = AniworldColors.Surface,
    onSurface = AniworldColors.TextPrimary,
    surfaceVariant = AniworldColors.SurfaceHigh,
    onSurfaceVariant = AniworldColors.TextSecondary,
)

@Composable
fun AniworldTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, content = content)
}
