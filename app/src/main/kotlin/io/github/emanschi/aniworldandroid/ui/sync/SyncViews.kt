package io.github.emanschi.aniworldandroid.ui.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.core.sync.SyncConflictChoice
import io.github.emanschi.aniworldandroid.core.sync.SyncLosses
import io.github.emanschi.aniworldandroid.core.sync.SyncStateSummary
import io.github.emanschi.aniworldandroid.sync.SyncConflict
import io.github.emanschi.aniworldandroid.sync.SyncService
import io.github.emanschi.aniworldandroid.ui.components.AccentButton
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import java.time.Instant

/** „gerade eben“, „vor 5 Min.“, „vor 3 Std.“, „vor 2 Tagen“ (unabhängig von der Systemsprache). */
private fun relative(time: Instant): String {
    val minutes = java.time.Duration.between(time, Instant.now()).toMinutes()
    return when {
        minutes < 1 -> "gerade eben"
        minutes < 60 -> "vor $minutes Min."
        minutes < 24 * 60 -> "vor ${minutes / 60} Std."
        minutes < 2 * 24 * 60 -> "vor 1 Tag"
        else -> "vor ${minutes / (24 * 60)} Tagen"
    }
}

/** Startet die Ordnerwahl des Systems; das Ergebnis geht an [SyncService.configure]. */
@Composable
private fun rememberFolderPicker(sync: SyncService): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(sync::configure)
    }
    return { launcher.launch(null) }
}

/** Abschnitt „Synchronisierung“ in den Einstellungen. */
@Composable
fun SyncSettingsSection(sync: SyncService) {
    val s by sync.state.collectAsStateWithLifecycle()
    val pick = rememberFolderPicker(sync)
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    val status = when {
        !s.isConfigured -> "Nicht eingerichtet"
        s.lastError != null -> "Fehler: ${s.lastError}"
        s.isSyncing -> "Synchronisiere …"
        s.conflict != null -> "Wartet auf deine Entscheidung"
        s.lastSyncAt != null -> "Zuletzt ${relative(s.lastSyncAt!!)}"
        else -> "Noch nicht synchronisiert"
    }
    SettingsSection(
        "Synchronisierung",
        "Die Daten liegen im versteckten Unterordner „.aniworld-sync“ des gewählten Ordners, z. B. in Google Drive " +
            "oder Nextcloud. Wähle auf jedem Gerät denselben Ordner; Favoriten, Verlauf, Fortschritt, Sprachen, eigene " +
            "Intro-Zeiten und Statistik werden dann automatisch abgeglichen, auch mit der iOS-App. Lege den Ordner am besten vorher " +
            "in der App des Speicherdienstes an.",
    ) {
        SettingsRow(
            "Status",
            icon = Icons.Outlined.CloudSync,
            value = status,
            color = Color.White,
            trailing = if (s.isSyncing) {
                { CircularProgressIndicator(Modifier.size(18.dp), color = AniworldColors.Accent, strokeWidth = 2.dp) }
            } else {
                null
            },
        )
        if (s.isConfigured && s.folderName != null) {
            RowDivider()
            SettingsRow("Ordner", icon = Icons.Outlined.Folder, value = s.folderName)
        }
        for (device in s.devices) {
            RowDivider()
            SettingsRow(device.name.ifEmpty { "Unbekanntes Gerät" }, icon = Icons.Outlined.PhoneAndroid, value = relative(device.writtenAt))
        }
        RowDivider()
        SettingsRow(if (s.isConfigured) "Ordner ändern" else "Ordner wählen", color = AniworldColors.Accent, onClick = pick)
        if (s.isConfigured) {
            RowDivider()
            SettingsRow("Jetzt synchronisieren", icon = Icons.Outlined.Sync, onClick = { if (!s.isSyncing) sync.syncNow() })
            RowDivider()
            SettingsRow("Synchronisierung deaktivieren", color = AniworldColors.AccentPink, onClick = { confirmDisable = true })
        }
        s.lastBackupAt?.let { at ->
            RowDivider()
            SettingsRow("Letzte Sicherung wiederherstellen (${relative(at)})", icon = Icons.Outlined.Restore, onClick = { confirmRestore = true })
        }
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Letzte Sicherung wiederherstellen?") },
            text = {
                Text(
                    "Favoriten, Verlauf, Fortschritt und Intro-Zeiten dieses Geräts werden auf den Stand der Sicherung gesetzt " +
                        "und gelten danach auch für deine anderen Geräte. Der jetzige Stand wird vorher gesichert.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmRestore = false; sync.restoreLastBackup() }) {
                    Text("Wiederherstellen", color = AniworldColors.AccentPink)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Abbrechen") } },
        )
    }
    if (confirmDisable) {
        AlertDialog(
            onDismissRequest = { confirmDisable = false },
            title = { Text("Synchronisierung deaktivieren?") },
            text = { Text("Die Daten auf diesem Gerät und im Ordner bleiben erhalten; es wird nur nicht mehr abgeglichen.") },
            confirmButton = {
                TextButton(onClick = { confirmDisable = false; sync.disable() }) { Text("Deaktivieren", color = AniworldColors.AccentPink) }
            },
            dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("Abbrechen") } },
        )
    }
}

/** Einmaliger Hinweis, solange kein Ordner gewählt ist. */
@Composable
fun SyncOnboardingDialog(sync: SyncService) {
    val pick = rememberFolderPicker(sync)
    AlertDialog(
        onDismissRequest = { sync.skipOnboarding() },
        icon = { Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = AniworldColors.Accent) },
        title = { Text("Geräte synchronisieren") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Favoriten, Weiterschauen-Verlauf und Fortschritt können über einen Ordner, z. B. in Google Drive, " +
                        "zwischen deinen Geräten abgeglichen werden – auch mit der iOS-App.",
                )
                Text(
                    "Lege dafür vorher einen Ordner an, z. B. „AniWorld“ in der Google-Drive-App – im Auswahlfenster erlaubt das nicht " +
                        "jeder Speicherdienst. Wähle ihn dann aus und tippe auf „Diesen Ordner verwenden“. Auf weiteren Geräten wählst du denselben Ordner.",
                    color = AniworldColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = pick) { Text("Ordner wählen", color = AniworldColors.Accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = { sync.skipOnboarding() }) { Text("Später") } },
    )
}

/** Rückfrage, wenn der Abgleich lokale Daten entfernen oder zurücksetzen würde. */
@Composable
fun SyncConflictDialog(sync: SyncService, info: SyncConflict) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 680.dp)
                .background(AniworldColors.Background, RoundedCornerShape(24.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(34.dp))
                Text("Gespeicherte Stände unterscheiden sich", style = AppFont.display(22), color = Color.White, textAlign = TextAlign.Center)
                Text(
                    "Dieses Gerät und der Sync-Ordner haben unterschiedliche Daten. Beim Zusammenführen würde Folgendes von diesem Gerät entfernt oder zurückgesetzt:",
                    color = AniworldColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lossLines(info.losses).forEach { Text("• $it", color = Color.White, style = MaterialTheme.typography.bodyMedium) }
                    info.reasons.forEach { Text(it.text, color = AniworldColors.AccentPink, style = MaterialTheme.typography.bodySmall) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SummaryCard("Dieses Gerät", info.local, Modifier.weight(1f))
                    SummaryCard("Sync-Ordner", info.remote, Modifier.weight(1f))
                }
                Text(
                    "Vor jeder Auswahl wird eine Sicherung dieses Geräts angelegt. Du kannst sie später in den Einstellungen unter „Synchronisierung“ wiederherstellen.",
                    color = AniworldColors.TextTertiary,
                    style = AppFont.Caption,
                )
            }
            Spacer(Modifier.size(14.dp))
            AccentButton("Zusammenführen (empfohlen)", onClick = { sync.resolveConflict(SyncConflictChoice.Merge) }, fillWidth = true)
            TextButton(onClick = { sync.resolveConflict(SyncConflictChoice.KeepLocal) }) { Text("Dieses Gerät behalten", color = AniworldColors.Accent) }
            TextButton(onClick = { sync.resolveConflict(SyncConflictChoice.AdoptRemote) }) { Text("Ordner übernehmen", color = AniworldColors.Accent) }
        }
    }
}

private fun lossLines(l: SyncLosses): List<String> = buildList {
    fun n(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"
    if (l.favorites > 0) add(n(l.favorites, "Favorit", "Favoriten"))
    if (l.history > 0) add(n(l.history, "Eintrag", "Einträge") + " in „Weiterschauen“")
    if (l.progressRemoved > 0) add("Fortschritt bei " + n(l.progressRemoved, "Folge", "Folgen"))
    if (l.progressBackwards > 0) add(n(l.progressBackwards, "Folge geht", "Folgen gehen") + " im Fortschritt zurück")
    if (l.customSkips > 0) add(n(l.customSkips, "eigene Intro-Zeit", "eigene Intro-Zeiten"))
    if (l.statsSessions > 0) add(n(l.statsSessions, "Statistik-Sitzung", "Statistik-Sitzungen"))
}

@Composable
private fun SummaryCard(title: String, s: SyncStateSummary, modifier: Modifier) {
    Column(
        modifier.background(AniworldColors.Surface, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
        s.deviceName?.let { Text(it, color = AniworldColors.TextSecondary, style = AppFont.Caption) }
        Spacer(Modifier.width(1.dp).size(4.dp))
        Stat("Favoriten", s.favorites)
        Stat("Verlauf", s.history)
        Stat("Folgen", s.episodesWithProgress)
        Stat("Intro-Zeiten", s.customSkips)
        Stat("Sitzungen", s.statsSessions)
        s.lastChanged?.let { Text("Geändert ${relative(it)}", color = AniworldColors.TextTertiary, style = AppFont.Caption) }
    }
}

@Composable
private fun Stat(label: String, value: Int) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = AniworldColors.TextSecondary, style = AppFont.Caption, modifier = Modifier.weight(1f))
        Text("$value", color = Color.White, style = AppFont.Caption)
    }
}
