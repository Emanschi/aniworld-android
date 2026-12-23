package io.github.emanschi.aniworldandroid.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException

/** Lade-Zustand eines Screens. */
sealed interface LoadPhase {
    data object Loading : LoadPhase
    data object Loaded : LoadPhase
    data class Failed(val error: Throwable) : LoadPhase
}

/** Fortschrittsbalken mit Akzent-Verlauf (0…1). */
@Composable
fun ProgressBar(value: Double, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val fraction = value.coerceIn(0.0, 1.0).toFloat()
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.22f)),
    ) {
        if (fraction > 0f) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape).background(AniworldColors.AccentGradient))
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = Metrics.ScreenPadding), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = AppFont.SectionTitle, color = Color.White)
        if (subtitle != null) {
            Text(subtitle, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = AniworldColors.TextSecondary)
        }
    }
}

/** Verständliche Fehlertexte (Gegenstück zu `ErrorInfo`). */
data class ErrorInfo(val icon: ImageVector, val title: String, val message: String) {
    companion object {
        fun of(error: Throwable): ErrorInfo = when (error) {
            is AniworldException.CloudflareChallenge -> ErrorInfo(
                Icons.Outlined.Shield, "Cloudflare-Prüfung",
                "aniworld.to verlangt gerade eine Sicherheitsprüfung. Versuche es in ein paar Minuten erneut oder wechsle das Netzwerk.",
            )
            is AniworldException.Http -> ErrorInfo(
                Icons.Outlined.ErrorOutline, "Serverfehler",
                "aniworld.to hat mit Fehler ${error.status} geantwortet. Bitte versuche es später erneut.",
            )
            is AniworldException.Parsing -> ErrorInfo(
                Icons.Outlined.HelpOutline, "Unerwartete Antwort",
                "Die Seite konnte nicht gelesen werden. Möglicherweise hat aniworld.to sein Layout geändert.",
            )
            is AniworldException.NoPlayableStream -> ErrorInfo(
                Icons.Outlined.Block, "Kein Stream verfügbar",
                "Für diese Folge wurde kein abspielbarer Stream gefunden.",
            )
            is AniworldException.Cancelled -> ErrorInfo(Icons.Outlined.Cancel, "Abgebrochen", "Der Vorgang wurde abgebrochen.")
            is UnknownHostException -> ErrorInfo(
                Icons.Outlined.WifiOff, "Keine Verbindung",
                "Du bist offenbar offline. Prüfe deine Internetverbindung und versuche es erneut.",
            )
            is InterruptedIOException -> ErrorInfo(
                Icons.Outlined.Schedule, "Zeitüberschreitung",
                "Der Server antwortet nicht rechtzeitig. Bitte versuche es erneut.",
            )
            is IOException -> ErrorInfo(
                Icons.Outlined.CloudOff, "Netzwerkfehler",
                "Die Verbindung zu aniworld.to ist fehlgeschlagen. Bitte versuche es erneut.",
            )
            else -> ErrorInfo(Icons.Outlined.ErrorOutline, "Etwas ist schiefgelaufen", "Bitte versuche es erneut.")
        }
    }
}

@Composable
fun ErrorStateView(error: Throwable, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    val info = ErrorInfo.of(error)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(AniworldColors.SurfaceHigh), contentAlignment = Alignment.Center) {
            Icon(info.icon, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(30.dp))
        }
        Text(info.title, style = AppFont.Title, color = Color.White, textAlign = TextAlign.Center)
        Text(
            info.message,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = AniworldColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (retry != null) {
            AccentButton("Erneut versuchen", onClick = retry, icon = Icons.Filled.Refresh, modifier = Modifier.padding(top = 4.dp))
        }
        io.github.emanschi.aniworldandroid.ui.settings.ReportErrorButton()
    }
}

/** Großer Knopf mit Akzent-Verlauf (Gegenstück zu `AccentButtonStyle`). */
@Composable
fun AccentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    fillWidth: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, disabledContainerColor = Color.Transparent),
        contentPadding = PaddingValues(0.dp),
    ) {
        Row(
            Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .clip(CircleShape)
                .background(if (enabled) AniworldColors.AccentGradient else Brush.linearGradient(listOf(AniworldColors.SurfaceHigh, AniworldColors.SurfaceHigh)))
                .padding(horizontal = 22.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
        }
    }
}

/** Kleiner Auswahl-Chip; ausgewählt mit Akzent-Verlauf. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) AniworldColors.AccentGradient else Brush.linearGradient(listOf(AniworldColors.SurfaceHigh, AniworldColors.SurfaceHigh)))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
    }
}

/** Platzhalter-Fläche mit Schimmer beim Laden. */
@Composable
fun SkeletonBox(modifier: Modifier = Modifier, cornerRadius: Dp = Metrics.CardRadius) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val phase by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    Box(
        modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color.White.copy(alpha = 0.07f))
            .drawWithContent {
                drawContent()
                val w = size.width * 0.6f
                val x = phase * size.width
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.14f), Color.Transparent),
                        startX = x,
                        endX = x + w,
                    ),
                    topLeft = Offset(x, 0f),
                    size = androidx.compose.ui.geometry.Size(w, size.height),
                )
            },
    )
}

@Composable
fun PosterRowSkeleton(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SkeletonBox(Modifier.padding(horizontal = Metrics.ScreenPadding).width(140.dp).height(18.dp), cornerRadius = 6.dp)
        LazyRow(
            contentPadding = PaddingValues(horizontal = Metrics.ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false,
        ) {
            items(5) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkeletonBox(Modifier.width(130.dp).height(195.dp))
                    SkeletonBox(Modifier.width(100.dp).height(10.dp), cornerRadius = 4.dp)
                }
            }
        }
    }
}

/** Leerer Zustand mit Symbol, Titel und Text (z. B. keine Favoriten). */
@Composable
fun EmptyStateView(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(AniworldColors.SurfaceHigh), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(30.dp))
        }
        Text(title, style = AppFont.Title, color = Color.White, textAlign = TextAlign.Center)
        Text(message, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = AniworldColors.TextSecondary, textAlign = TextAlign.Center)
    }
}
