package io.github.emanschi.aniworldandroid.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

    val AccentGradient: Brush get() = Brush.linearGradient(listOf(Accent, AccentPink))

    /** Fester Farbverlauf pro Titel, solange (oder statt) ein Cover geladen wird. */
    fun placeholderGradient(title: String): Brush {
        var seed = 0
        for (cp in title.codePoints()) seed = (seed * 31 + cp).mod(360)
        val hue = seed.toFloat()
        val hue2 = (hue + 0.12f * 360f) % 360f
        return Brush.linearGradient(listOf(Color.hsv(hue, 0.55f, 0.55f), Color.hsv(hue2, 0.70f, 0.28f)))
    }

    fun initials(title: String): String =
        title.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase()
}

/** Abstände und Radien (Gegenstück zu `Theme.screenPadding`/`cardRadius`). */
object Metrics {
    val ScreenPadding = 20.dp
    val CardRadius = 14.dp
}

/** Schriften: iOS nutzt „rounded“; hier die Systemschrift mit gleichen Gewichten. */
object AppFont {
    fun display(size: Int) = TextStyle(fontSize = size.sp, fontWeight = FontWeight.ExtraBold)
    val Title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold)
    val SectionTitle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold)
    val Caption = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
    surfaceContainer = AniworldColors.Surface,
    surfaceContainerHigh = AniworldColors.SurfaceHigh,
    secondaryContainer = AniworldColors.Accent.copy(alpha = 0.25f),
    onSecondaryContainer = Color.White,
)

@Composable
fun AniworldTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, typography = Typography(), content = content)
}

/** Dunkler Hintergrund mit weichem Akzent-Schein oben (Gegenstück zu `AppBackground`). */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val glow = AniworldColors.Accent.toArgb()
    Box(
        modifier
            .fillMaxSize()
            .background(AniworldColors.Background)
            .drawBehind {
                val radius = 420.dp.toPx()
                drawRect(
                    Brush.radialGradient(
                        listOf(Color(glow).copy(alpha = 0.28f), Color(glow).copy(alpha = 0f)),
                        center = Offset(size.width / 2, 0f),
                        radius = radius,
                    ),
                )
            },
        content = content,
    )
}
