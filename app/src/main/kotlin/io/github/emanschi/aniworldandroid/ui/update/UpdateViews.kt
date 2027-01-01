package io.github.emanschi.aniworldandroid.ui.update

import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.core.update.AppUpdate
import io.github.emanschi.aniworldandroid.core.update.GitHubReleases
import io.github.emanschi.aniworldandroid.core.update.PatchNoteEntry
import io.github.emanschi.aniworldandroid.ui.components.AccentButton
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.update.UpdateManager
import io.github.emanschi.aniworldandroid.update.UpdateManager.CheckState
import io.github.emanschi.aniworldandroid.update.UpdateManager.InstallState

private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}

/** Fortschritt bzw. Fehler beim Installieren, gemeinsam für Hinweis und Einstellungen. */
@Composable
private fun InstallStatus(updates: UpdateManager, state: InstallState) {
    val context = LocalContext.current
    when (state) {
        is InstallState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Update wird geladen…" + (state.progress?.let { " ${Math.round(it * 100)} %" } ?: ""),
                color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
            )
            if (state.progress != null) {
                LinearProgressIndicator(progress = { state.progress }, color = AniworldColors.Accent, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(color = AniworldColors.Accent, modifier = Modifier.fillMaxWidth())
            }
        }
        is InstallState.Installing -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                if (state.waiting) {
                    "Kein Fenster von Android zu sehen? Manche Geräte zeigen es nicht von selbst. Dann geht es so:"
                } else {
                    "Bestätige die Installation im Android-Fenster. Die App schließt sich dabei kurz."
                },
                color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
            )
            if (state.waiting) {
                if (state.confirm != null) {
                    TextButton(onClick = { updates.openConfirmation(context) }) { Text("Fenster noch einmal öffnen", color = AniworldColors.Accent) }
                }
                TextButton(onClick = { updates.openApk(context) }) { Text("Geladene Datei direkt öffnen", color = AniworldColors.Accent) }
                TextButton(onClick = { openUrl(context, GitHubReleases.RELEASES_PAGE) }) { Text("Im Browser herunterladen", color = AniworldColors.Accent) }
            }
        }
        InstallState.NeedsPermission -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Erlaube AniWorld einmalig, Apps zu installieren. Danach erneut auf „Jetzt aktualisieren“ tippen.",
                color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { updates.openInstallPermissionSettings(context) }) {
                Text("Zur Einstellung", color = AniworldColors.Accent)
            }
        }
        is InstallState.Failed -> Text(state.message, color = AniworldColors.AccentPink, style = MaterialTheme.typography.bodySmall)
        InstallState.None -> Unit
    }
}

/** Hinweis beim Start, wenn es eine neue Version gibt. */
@Composable
fun UpdateDialog(updates: UpdateManager, update: AppUpdate) {
    val install by updates.install.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val busy = install is InstallState.Downloading || install is InstallState.Installing
    AlertDialog(
        onDismissRequest = { if (!busy) updates.postpone() },
        icon = { Icon(Icons.Outlined.NewReleases, contentDescription = null, tint = AniworldColors.Accent) },
        title = { Text("Update verfügbar") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AniWorld ${update.version} ist da (installiert: ${updates.version}).", color = Color.White)
                if (update.excerpt.isNotEmpty()) {
                    Text(update.excerpt, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
                InstallStatus(updates, install)
            }
        },
        confirmButton = {
            if (busy) {
                // Läuft schon; die nächsten Schritte stehen im Text.
            } else if (update.apkUrl != null) {
                TextButton(onClick = { updates.installUpdate(update, context) }) {
                    Text("Jetzt aktualisieren", color = AniworldColors.Accent, fontWeight = FontWeight.SemiBold)
                }
            } else {
                TextButton(onClick = { openUrl(context, update.pageUrl) }) { Text("Zum Download", color = AniworldColors.Accent) }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (busy) updates.cancelDownload() else updates.postpone() }) {
                Text(if (busy) "Abbrechen" else "Später")
            }
        },
    )
}

/** Abschnitt „App & Updates“ in den Einstellungen. */
@Composable
fun UpdatesSection(updates: UpdateManager, onOpenPatchNotes: () -> Unit, onOpenAnnouncements: () -> Unit) {
    val check by updates.check.collectAsStateWithLifecycle()
    val install by updates.install.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SettingsSection("App & Updates") {
        SettingsRow("Installierte Version", value = updates.version)
        RowDivider()
        SettingsRow(
            "Nach Updates suchen",
            icon = Icons.Outlined.Refresh,
            onClick = { if (check != CheckState.Checking) updates.check(force = true) },
            trailing = {
                if (check == CheckState.Checking) CircularProgressIndicator(Modifier.size(18.dp), color = AniworldColors.Accent, strokeWidth = 2.dp)
            },
        )
        when (val c = check) {
            CheckState.UpToDate -> {
                RowDivider()
                SettingsRow("Du hast die neueste Version.", icon = Icons.Outlined.CheckCircle, color = AniworldColors.Success)
            }
            is CheckState.Available -> {
                RowDivider()
                val busy = install is InstallState.Downloading || install is InstallState.Installing
                if (c.update.apkUrl != null) {
                    SettingsRow(
                        "Version ${c.update.version} jetzt installieren",
                        icon = Icons.Outlined.Download,
                        color = AniworldColors.Accent,
                        onClick = { if (!busy) updates.installUpdate(c.update, context) },
                    )
                } else {
                    SettingsRow(
                        "Version ${c.update.version} verfügbar – zum Download",
                        icon = Icons.Outlined.Download,
                        color = AniworldColors.Accent,
                        onClick = { openUrl(context, c.update.pageUrl) },
                    )
                }
                if (install != InstallState.None) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { InstallStatus(updates, install) }
                }
            }
            CheckState.Unavailable -> {
                RowDivider()
                SettingsRow("Update-Informationen sind gerade nicht verfügbar.", color = AniworldColors.TextSecondary)
            }
            else -> Unit
        }
        RowDivider()
        SettingsRow("Alle Versionen auf GitHub", icon = Icons.Outlined.OpenInNew, onClick = { openUrl(context, GitHubReleases.RELEASES_PAGE) })
        RowDivider()
        SettingsRow("Ankündigungen", icon = Icons.Outlined.Campaign, chevron = true, onClick = onOpenAnnouncements)
        RowDivider()
        SettingsRow("Patchnotes anzeigen", icon = Icons.Outlined.Notes, chevron = true, onClick = onOpenPatchNotes)
    }
}

@Composable
private fun PatchNoteCard(entry: PatchNoteEntry) {
    Column(
        Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Version ${entry.version}", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (entry.date.isNotEmpty()) Text(entry.date, color = AniworldColors.TextTertiary, style = AppFont.Caption)
        }
        var expanded by rememberSaveable(entry.version) { mutableStateOf(entry.highlights.isEmpty()) }
        for (text in entry.highlights) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.Star, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.padding(top = 3.dp).size(16.dp))
                Text(text, color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (entry.highlights.isNotEmpty()) {
            Text(
                if (expanded) "Weniger anzeigen" else "Alle ${entry.notes.size} Änderungen",
                color = AniworldColors.Accent, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 8.dp),
            )
        }
        if (expanded) for (note in entry.notes) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 7.dp).size(7.dp).background(AniworldColors.AccentGradient, CircleShape))
                Text(note, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** „Was ist neu“ einmal nach einem Update. */
@Composable
fun PatchNotesDialog(entries: List<PatchNoteEntry>, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 640.dp)
                .background(AniworldColors.Background, RoundedCornerShape(24.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(34.dp))
            Text("Was ist neu", style = AppFont.display(28), color = Color.White, modifier = Modifier.padding(top = 6.dp))
            entries.firstOrNull()?.let { Text("AniWorld ${it.version}", color = AniworldColors.TextSecondary, style = AppFont.Caption) }
            Spacer(Modifier.height(14.dp))
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(entries) { PatchNoteCard(it) }
            }
            Spacer(Modifier.height(14.dp))
            AccentButton("Weiter", onClick = onDismiss, fillWidth = true)
        }
    }
}

/** Alle Patchnotes (aus den Einstellungen). */
@Composable
fun PatchNotesScreen(updates: UpdateManager, onBack: () -> Unit) {
    val entries = androidx.compose.runtime.remember { updates.loadPatchNotes() }
    Column(Modifier.fillMaxSize()) {
        BackBar("Patchnotes", onBack = onBack)
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(entries) { PatchNoteCard(it) }
        }
    }
}
