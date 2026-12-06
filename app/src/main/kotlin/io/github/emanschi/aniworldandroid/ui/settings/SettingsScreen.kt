package io.github.emanschi.aniworldandroid.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.data.AppSettings
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import io.github.emanschi.aniworldandroid.ui.appViewModel
import io.github.emanschi.aniworldandroid.ui.components.LargeTitle
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.components.StepperRow
import io.github.emanschi.aniworldandroid.ui.components.SwitchRow
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors

class SettingsViewModel(private val settingsRepo: SettingsRepository, private val library: LibraryRepository) : ViewModel() {
    val settings = settingsRepo.state

    fun update(transform: (AppSettings) -> AppSettings) = settingsRepo.update(transform)
    fun clearHistory() = library.clearHistory()
    fun resetAll() = library.resetAll()
}

/** Verschiebt ein Element um eins nach oben (-1) oder unten (+1). */
internal fun <T> List<T>.moved(index: Int, by: Int): List<T> {
    val target = index + by
    if (index !in indices || target !in indices) return this
    return toMutableList().also { it.add(target, it.removeAt(index)) }
}

@Composable
fun SettingsScreen(
    onOpenLicenses: () -> Unit,
    onOpenCustomSkips: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenPatchNotes: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStats: () -> Unit,
) {
    val vm = appViewModel { SettingsViewModel(it.settings, it.library) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        LargeTitle("Einstellungen")

        val auth = io.github.emanschi.aniworldandroid.ui.LocalAppContainer.current.auth
        val signedIn by auth.isSignedIn.collectAsStateWithLifecycle()
        SettingsSection(
            "AniWorld-Konto",
            "Optional: Solange Streams bei dir ohne Anmeldung funktionieren, brauchst du kein Konto. Verlangt aniworld.to " +
                "eine Sicherheitsprüfung, lassen sich Streams mit einem kostenlosen Konto direkt ohne Prüfung abrufen.",
        ) {
            SettingsRow(
                "Status",
                icon = Icons.Outlined.AccountCircle,
                trailing = {
                    Text(
                        if (signedIn) "Angemeldet" else "Nicht angemeldet",
                        color = if (signedIn) AniworldColors.Success else AniworldColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
            )
            RowDivider()
            if (signedIn) {
                SettingsRow("Abmelden", color = AniworldColors.AccentPink, onClick = auth::signOut)
            } else {
                SettingsRow("Bei aniworld.to anmelden", color = AniworldColors.Accent, chevron = true, onClick = onOpenLogin)
            }
        }

        SettingsSection("Sprachpriorität", "Mit den Pfeilen änderst du die Reihenfolge. Die oberste Sprache wird bevorzugt.") {
            s.languagePriority.forEachIndexed { i, lang ->
                if (i > 0) RowDivider()
                SettingsRow(lang.displayName, icon = Icons.Outlined.Language, trailing = {
                    MoveButtons(i, s.languagePriority.size) { by -> vm.update { it.copy(languagePriority = it.languagePriority.moved(i, by)) } }
                })
            }
        }
        SettingsSection("Hosterpriorität", "Fällt ein Hoster aus, wird automatisch der nächste versucht.") {
            s.hosterPriority.forEachIndexed { i, hoster ->
                if (i > 0) RowDivider()
                SettingsRow(hoster, icon = Icons.Outlined.Dns, trailing = {
                    MoveButtons(i, s.hosterPriority.size) { by -> vm.update { it.copy(hosterPriority = it.hosterPriority.moved(i, by)) } }
                })
            }
        }
        SettingsSection(
            "Wiedergabe",
            "Blendet bei Intro und Outro einen Sprung-Button ein. Die Zeiten legst du selbst fest – im Player für eine Folge " +
                "oder die ganze Staffel („Eigene Intro-Zeiten“); sie bleiben auf deinem Gerät. Ohne eigene Zeiten wird der " +
                "manuelle Sprung verwendet. „Streams prüfen“ testet vor dem Start, ob die Videosegmente erreichbar sind.",
        ) {
            SwitchRow("Nächste Folge automatisch abspielen", s.autoplayNext, { v -> vm.update { it.copy(autoplayNext = v) } })
            RowDivider()
            StepperRow("Countdown", s.autoplayCountdown, 3..20) { v -> vm.update { it.copy(autoplayCountdown = v) } }
            RowDivider()
            SwitchRow("Intro & Outro überspringen", s.enableSkipDetection, { v -> vm.update { it.copy(enableSkipDetection = v) } })
            if (s.enableSkipDetection) {
                SwitchRow("Intro automatisch überspringen", s.autoSkipIntro, { v -> vm.update { it.copy(autoSkipIntro = v) } }, indent = true)
                SwitchRow("Outro automatisch überspringen", s.autoSkipEnding, { v -> vm.update { it.copy(autoSkipEnding = v) } }, indent = true)
                if (s.autoplayNext) {
                    SwitchRow(
                        "Nach dem Outro direkt zur nächsten Folge", s.autoNextOnOutro,
                        { v -> vm.update { it.copy(autoNextOnOutro = v) } }, indent = true,
                    )
                }
            }
            RowDivider()
            StepperRow("Manueller Intro-Sprung", s.introSkipSeconds, 30..150, step = 5) { v -> vm.update { it.copy(introSkipSeconds = v) } }
            RowDivider()
            SettingsRow("Eigene Intro-Zeiten", icon = Icons.Outlined.ContentCut, chevron = true, onClick = onOpenCustomSkips)
            RowDivider()
            SwitchRow("Streams prüfen", s.verifyStreams, { v -> vm.update { it.copy(verifyStreams = v) } })
        }
        CastSettingsSection(s.castReceiverAppId) { id -> vm.update { it.copy(castReceiverAppId = id) } }
        SettingsSection("Statistik") {
            SettingsRow("Statistiken", icon = androidx.compose.material.icons.Icons.Outlined.BarChart, chevron = true, onClick = onOpenStats)
        }
        io.github.emanschi.aniworldandroid.ui.sync.SyncSettingsSection(io.github.emanschi.aniworldandroid.ui.LocalAppContainer.current.sync)
        io.github.emanschi.aniworldandroid.ui.downloads.DownloadsSettingsSection(onOpenDownloads)
        NotificationsSettingsSection()
        SettingsSection("Daten") {
            SettingsRow("Verlauf löschen", color = AniworldColors.AccentPink, onClick = { confirmClearHistory = true })
            RowDivider()
            SettingsRow("Alles zurücksetzen", color = AniworldColors.AccentPink, onClick = { confirmReset = true })
        }
        io.github.emanschi.aniworldandroid.ui.update.UpdatesSection(
            io.github.emanschi.aniworldandroid.ui.LocalAppContainer.current.updates, onOpenPatchNotes,
        )
        SettingsSection(
            "Info",
            "Diese App ist eine Android-Portierung von aniworld-cli (dxmoc) und aniworld-ios und steht wie das Original unter " +
                "der GPL-3.0. Sie hostet keine Inhalte, sondern verlinkt ausschließlich auf Streams von aniworld.to. Für die " +
                "Inhalte sind allein die jeweiligen Anbieter verantwortlich.",
        ) {
            SettingsRow("Fehler melden", icon = Icons.Outlined.BugReport, onClick = { open("${LicenseCatalog.SOURCE_URL}/issues") })
            RowDivider()
            SettingsRow("Lizenzen & rechtliche Hinweise", icon = Icons.Outlined.Description, chevron = true, onClick = onOpenLicenses)
            RowDivider()
            SettingsRow("Originalprojekt auf GitHub", icon = Icons.Outlined.Link, onClick = { open("https://github.com/dxmoc/aniworld-cli") })
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmClearHistory) {
        ConfirmDialog(
            title = "Verlauf löschen?",
            text = "Die Liste „Weiterschauen“ wird geleert. Der Fortschritt der einzelnen Folgen bleibt erhalten.",
            confirm = "Verlauf löschen",
            onConfirm = vm::clearHistory,
            onDismiss = { confirmClearHistory = false },
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            title = "Alles zurücksetzen?",
            text = "Favoriten, Verlauf, Fortschritt und eigene Intro-Zeiten werden unwiderruflich gelöscht.",
            confirm = "Alles zurücksetzen",
            onConfirm = vm::resetAll,
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun MoveButtons(index: Int, count: Int, onMove: (Int) -> Unit) {
    IconButton(onClick = { onMove(-1) }, enabled = index > 0) { Icon(Icons.Filled.ArrowUpward, contentDescription = "Nach oben") }
    IconButton(onClick = { onMove(1) }, enabled = index < count - 1) { Icon(Icons.Filled.ArrowDownward, contentDescription = "Nach unten") }
}

/** Bestätigung für eine zerstörerische Aktion. */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AniworldColors.SurfaceHigh,
        title = { Text(title, color = Color.White) },
        text = { Text(text, color = AniworldColors.TextSecondary) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm, color = AniworldColors.AccentPink) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** Eigener Chromecast-Empfänger (Gegenstück zu `CastSettingsSection`). */
@Composable
private fun CastSettingsSection(appId: String, onChange: (String) -> Unit) {
    SettingsSection(
        "Fernseher (Chromecast)",
        "Optional. Mit der App-ID deines eigenen Empfängers erscheint der Player auf dem Fernseher im AniWorld-Design. " +
            "Ohne App-ID wird der Standard-Player von Google verwendet. Ist der eigene Empfänger nicht erreichbar, " +
            "springt die App automatisch auf den Standard-Player zurück.",
    ) {
        androidx.compose.material3.TextField(
            value = appId,
            onValueChange = { onChange(it.uppercase().filter { c -> c.isLetterOrDigit() }.take(16)) },
            placeholder = { Text("Eigene Empfänger-App-ID", color = AniworldColors.TextTertiary) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
            ),
            colors = androidx.compose.material3.TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = AniworldColors.Accent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
