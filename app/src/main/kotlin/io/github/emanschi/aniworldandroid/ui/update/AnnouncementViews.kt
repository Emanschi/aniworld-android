package io.github.emanschi.aniworldandroid.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.core.update.Announcement
import io.github.emanschi.aniworldandroid.core.update.TextSpan
import io.github.emanschi.aniworldandroid.ui.components.AccentButton
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.update.AnnouncementCenter
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
private fun AnnouncementCard(item: Announcement) {
    Column(
        Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Text(
            remember(item.date) { item.date.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.GERMANY)) },
            color = AniworldColors.TextTertiary, style = AppFont.Caption,
        )
        if (item.text.isNotEmpty()) {
            val text = remember(item.text) {
                buildAnnotatedString {
                    for (span in TextSpan.parse(item.text)) {
                        withStyle(if (span.bold) SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold) else SpanStyle()) {
                            val url = span.url
                            if (url == null) append(span.text)
                            else withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = AniworldColors.Accent, textDecoration = TextDecoration.Underline)))) { append(span.text) }
                        }
                    }
                }
            }
            Text(text, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Neue Ankündigungen, einmal nach dem Erscheinen. */
@Composable
fun AnnouncementDialog(items: List<Announcement>, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 640.dp)
                .background(AniworldColors.Background, RoundedCornerShape(24.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(36.dp))
            Text(if (items.size == 1) "Ankündigung" else "Ankündigungen", style = AppFont.display(28), color = Color.White, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(14.dp))
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(items, key = { it.id }) { AnnouncementCard(it) }
            }
            Spacer(Modifier.height(14.dp))
            AccentButton("Verstanden", onClick = onDismiss, fillWidth = true)
        }
    }
}

/** Alle aktuellen, aus den Einstellungen. */
@Composable
fun AnnouncementsScreen(center: AnnouncementCenter, onBack: () -> Unit) {
    val all by center.all.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { center.refresh(force = true) }
    // Hier gelesen, also nicht noch einmal aufspringen lassen.
    LaunchedEffect(all) { center.markSeen(all) }
    Column(Modifier.fillMaxSize()) {
        BackBar("Ankündigungen", onBack = onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (all.isEmpty()) item { Text("Gerade gibt es keine Ankündigungen.", color = AniworldColors.TextSecondary) }
            items(all, key = { it.id }) { AnnouncementCard(it) }
        }
    }
}
