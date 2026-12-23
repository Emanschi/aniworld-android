package io.github.emanschi.aniworldandroid.ui.sync

import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.emanschi.aniworldandroid.core.sync.WebDavAccount
import io.github.emanschi.aniworldandroid.sync.StorageDamage
import io.github.emanschi.aniworldandroid.sync.SyncKind
import kotlinx.coroutines.launch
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

/** Seite „Synchronisierung“ in den Einstellungen. */
@Composable
fun SyncSettingsSection(sync: SyncService) {
    val s by sync.state.collectAsStateWithLifecycle()
    val pick = rememberFolderPicker(sync)
    var webDavOpen by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(sync::export) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(sync::import) }
    val status = when {
        !s.isConfigured -> "Nicht eingerichtet"
        s.lastError != null -> "Fehler: ${s.lastError}"
        s.isSyncing -> "Synchronisiere …"
        s.conflict != null -> "Wartet auf deine Entscheidung"
        s.lastSyncAt != null -> "Zuletzt ${relative(s.lastSyncAt!!)}"
        else -> "Noch nicht synchronisiert"
    }
    SettingsSection(
        "Automatisch abgleichen",
        "Favoriten, Verlauf, Fortschritt, Intro-Zeiten, Statistik und Einstellungen bleiben auf allen Geräten gleich, auch mit der " +
            "iOS-App. Wähle auf jedem Gerät dasselbe Ziel; die Daten liegen dort im Unterordner „.aniworld-sync“.",
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(20.dp))
                Text("Status", color = Color.White, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                if (s.isSyncing) CircularProgressIndicator(Modifier.size(18.dp), color = AniworldColors.Accent, strokeWidth = 2.dp)
            }
            Text(
                status, style = MaterialTheme.typography.bodyMedium,
                color = if (s.lastError != null) AniworldColors.AccentPink else AniworldColors.TextSecondary,
                modifier = Modifier.padding(start = 32.dp),
            )
        }
        if (s.folderName != null) {
            RowDivider()
            SettingsRow(if (s.kind == SyncKind.WebDav) "Online-Speicher" else "Ordner", icon = Icons.Outlined.Folder, value = s.folderName)
        }
        for (device in s.devices) {
            RowDivider()
            SettingsRow(device.name.ifEmpty { "Unbekanntes Gerät" }, icon = Icons.Outlined.PhoneAndroid, value = relative(device.writtenAt))
        }
        if (s.isConfigured) {
            RowDivider()
            SettingsRow("Jetzt synchronisieren", icon = Icons.Outlined.Sync, onClick = { if (!s.isSyncing) sync.syncNow() })
        }
    }
    SettingsSection(
        if (s.isConfigured) "Ziel ändern" else "Ziel wählen",
        "„Ordner“ zeigt, was dein Handy anbietet, z. B. Nextcloud oder einen Ordner, den eine andere App abgleicht. Google Drive " +
            "taucht dort bei vielen Handys nicht auf oder lässt sich nicht auswählen; das kann die App nicht ändern. „Online-Speicher“ " +
            "verbindet die App direkt mit einem Speicher, der WebDAV kann (Nextcloud, ownCloud und viele andere). Google Drive kann " +
            "kein WebDAV.",
    ) {
        SettingsRow("Ordner auf dem Handy", icon = Icons.Outlined.Folder, chevron = true, onClick = pick)
        RowDivider()
        SettingsRow("Online-Speicher (WebDAV)", icon = Icons.Outlined.Cloud, chevron = true, onClick = { webDavOpen = true })
        if (s.isConfigured) {
            RowDivider()
            SettingsRow("Synchronisierung deaktivieren", color = AniworldColors.AccentPink, onClick = { confirmDisable = true })
        }
    }
    SettingsSection(
        "Von Hand übertragen",
        "Klappt mit jedem Speicher, auch mit Google Drive: Datei speichern oder verschicken und auf dem anderen Gerät öffnen. " +
            "Beim Öffnen werden beide Stände zusammengeführt.",
    ) {
        SettingsRow("Daten in Datei speichern", icon = Icons.Outlined.FileUpload, onClick = {
            runCatching { export.launch("AniWorld-${java.time.LocalDate.now()}.json") }
        })
        RowDivider()
        SettingsRow("Daten aus Datei übernehmen", icon = Icons.Outlined.FileDownload, onClick = {
            // Manche Speicher melden JSON-Dateien mit einem anderen Typ.
            runCatching { import.launch(arrayOf("*/*")) }
        })
        s.lastBackupAt?.let { at ->
            RowDivider()
            SettingsRow("Letzte Sicherung wiederherstellen (${relative(at)})", icon = Icons.Outlined.Restore, onClick = { confirmRestore = true })
        }
    }
    if (webDavOpen) WebDavDialog(sync) { webDavOpen = false }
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
            text = { Text("Die Daten auf diesem Gerät und am Speicherort bleiben erhalten; es wird nur nicht mehr abgeglichen.") },
            confirmButton = {
                TextButton(onClick = { confirmDisable = false; sync.disable() }) { Text("Deaktivieren", color = AniworldColors.AccentPink) }
            },
            dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("Abbrechen") } },
        )
    }
}

/** Zugangsdaten für einen eigenen Online-Speicher; gespeichert wird erst nach einem erfolgreichen Test. */
@Composable
private fun WebDavDialog(sync: SyncService, onClose: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    // Absichtlich nicht gesichert: Das Passwort soll nicht im Zustand der App landen.
    var password by remember { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("AniWorld") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ready = url.isNotBlank() && user.isNotBlank() && password.isNotEmpty() && !busy
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        // Knöpfe bleiben über der Tastatur; ein Tipp daneben verwirft die Eingaben nicht.
        properties = DialogProperties(dismissOnClickOutside = false, decorFitsSystemWindows = false),
        modifier = Modifier.imePadding(),
        title = { Text("Online-Speicher verbinden") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            error?.let { Text(it, color = AniworldColors.AccentPink, style = MaterialTheme.typography.bodyMedium) }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Bei Nextcloud reicht die Adresse, die du auch im Browser öffnest. Lege dort unter Einstellungen → Sicherheit ein " +
                        "eigenes App-Passwort an, statt dein normales zu verwenden.",
                    color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                )
                val uri = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next)
                OutlinedTextField(url, { url = it }, label = { Text("Adresse") }, placeholder = { Text("cloud.beispiel.de") }, singleLine = true, keyboardOptions = uri)
                OutlinedTextField(user, { user = it }, label = { Text("Benutzername") }, singleLine = true, keyboardOptions = uri.copy(keyboardType = KeyboardType.Email))
                OutlinedTextField(
                    password, { password = it }, label = { Text("App-Passwort") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = uri.copy(keyboardType = KeyboardType.Password),
                )
                OutlinedTextField(folder, { folder = it }, label = { Text("Ordner") }, singleLine = true, keyboardOptions = uri.copy(imeAction = ImeAction.Done))
                Text(
                    "Die Zugangsdaten bleiben verschlüsselt auf diesem Handy und gehen nur an deinen Speicher.",
                    color = AniworldColors.TextTertiary, style = AppFont.Caption,
                )
            }
            }
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = {
                busy = true
                error = null
                scope.launch {
                    error = sync.connectWebDav(WebDavAccount(url.trim(), user.trim(), password, folder.trim()))
                    busy = false
                    if (error == null) onClose()
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = AniworldColors.Accent, strokeWidth = 2.dp)
                else Text("Verbinden", color = if (ready) AniworldColors.Accent else AniworldColors.TextTertiary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Abbrechen") } },
    )
}

/** Einmaliger Hinweis, solange nichts eingerichtet ist. */
@Composable
fun SyncOnboardingDialog(sync: SyncService, onOpenSettings: () -> Unit) {
    AlertDialog(
        onDismissRequest = { sync.skipOnboarding() },
        icon = { Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = AniworldColors.Accent) },
        title = { Text("Geräte synchronisieren") },
        text = {
            Text(
                "Favoriten, Verlauf, Fortschritt und Einstellungen können zwischen deinen Geräten gleich bleiben, auch mit der iOS-App. " +
                    "Du brauchst dafür einen eigenen Speicher, z. B. Nextcloud, oder überträgst die Daten ab und zu als Datei.",
            )
        },
        confirmButton = {
            TextButton(onClick = { sync.skipOnboarding(); onOpenSettings() }) { Text("Einrichten", color = AniworldColors.Accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = { sync.skipOnboarding() }) { Text("Später") } },
    )
}

/** Beim Start war eine gespeicherte Datei beschädigt. */
@Composable
fun StorageDamageDialog(sync: SyncService, damage: StorageDamage) {
    val what = when {
        damage.library && damage.stats -> "Deine Bibliothek und die Statistik"
        damage.library -> "Deine Bibliothek"
        else -> "Deine Statistik"
    }
    val verb = if (damage.library && damage.stats) "konnten" else "konnte"
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Outlined.Restore, contentDescription = null, tint = AniworldColors.Accent) },
        title = { Text("Daten nicht lesbar") },
        text = {
            Text(
                "$what $verb nicht gelesen werden. Die beschädigte Datei wurde aufgehoben. " + when {
                    damage.backupAt != null -> "Die letzte Sicherung ist ${relative(damage.backupAt)} entstanden."
                    else -> "Eine Sicherung gibt es auf diesem Gerät nicht. Ist die Synchronisierung eingerichtet, kommen die Daten von dort zurück."
                },
            )
        },
        confirmButton = {
            if (damage.backupAt != null) {
                TextButton(onClick = sync::recoverFromBackup) { Text("Sicherung wiederherstellen", color = AniworldColors.Accent) }
            } else {
                TextButton(onClick = sync::dismissDamage) { Text("OK", color = AniworldColors.Accent) }
            }
        },
        dismissButton = if (damage.backupAt != null) {
            { TextButton(onClick = sync::dismissDamage) { Text("Leer weitermachen") } }
        } else null,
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
                    "Dieses Gerät und ${if (info.fromFile) "die Datei" else "der Sync-Speicher"} haben unterschiedliche Daten. Beim Zusammenführen würde Folgendes von diesem Gerät entfernt oder zurückgesetzt:",
                    color = AniworldColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lossLines(info.losses).forEach { Text("• $it", color = Color.White, style = MaterialTheme.typography.bodyMedium) }
                    info.reasons.forEach { Text(it.text, color = AniworldColors.AccentPink, style = MaterialTheme.typography.bodySmall) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SummaryCard("Dieses Gerät", info.local, Modifier.weight(1f))
                    SummaryCard(if (info.fromFile) "Datei" else "Sync-Speicher", info.remote, Modifier.weight(1f))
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
            TextButton(onClick = { sync.resolveConflict(SyncConflictChoice.AdoptRemote) }) { Text(if (info.fromFile) "Datei übernehmen" else "Andere Daten übernehmen", color = AniworldColors.Accent) }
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
