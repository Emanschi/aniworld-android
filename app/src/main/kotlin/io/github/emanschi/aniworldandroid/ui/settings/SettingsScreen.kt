package io.github.emanschi.aniworldandroid.ui.settings

import io.github.emanschi.aniworldandroid.core.player.SleepTimer
import io.github.emanschi.aniworldandroid.core.library.IntroLength
import io.github.emanschi.aniworldandroid.data.StreamQuality
import io.github.emanschi.aniworldandroid.ui.Format
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.PickerRow
import io.github.emanschi.aniworldandroid.ui.downloads.DownloadsSettingsSection
import io.github.emanschi.aniworldandroid.ui.sync.SyncSettingsSection
import io.github.emanschi.aniworldandroid.ui.update.UpdatesSection
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.NetworkCell
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Info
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.ui.components.LargeTitle
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.components.StepperRow
import io.github.emanschi.aniworldandroid.ui.components.SwitchRow
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors

/** Verschiebt ein Element um eins nach oben (-1) oder unten (+1). */
internal fun <T> List<T>.moved(index: Int, by: Int): List<T> {
    val target = index + by
    if (index !in indices || target !in indices) return this
    return toMutableList().also { it.add(target, it.removeAt(index)) }
}

/** Unterseiten der Einstellungen. */
enum class SettingsPage(val title: String) {
    Account("AniWorld-Konto"), Playback("Wiedergabe & Intro"), Language("Sprache & Hoster"), Data("Qualität & mobile Daten"),
    Cast("Chromecast"), Downloads("Downloads"), Sync("Synchronisierung"), Stats("Statistik & Verlauf"), Notifications("Mitteilungen"),
    Updates("Updates & Neuigkeiten"), Info("Info & Lizenzen"),
}

/** Übersicht der Einstellungen. */
@Composable
fun SettingsScreen(onOpenPage: (SettingsPage) -> Unit, onOpenReport: () -> Unit) {
    val container = LocalAppContainer.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val signedIn by container.auth.isSignedIn.collectAsStateWithLifecycle()
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val used by container.downloads.usedBytes.collectAsStateWithLifecycle()

    @Composable
    fun Page(page: SettingsPage, icon: ImageVector, value: String? = null) =
        SettingsRow(page.title, icon = icon, value = value, chevron = true, onClick = { onOpenPage(page) })

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        LargeTitle("Einstellungen")
        SettingsSection(null) { Page(SettingsPage.Account, Icons.Outlined.AccountCircle, if (signedIn) "Angemeldet" else null) }
        SettingsSection("Schauen") {
            Page(SettingsPage.Playback, Icons.Outlined.PlayCircle)
            RowDivider()
            Page(SettingsPage.Language, Icons.Outlined.Language)
            RowDivider()
            Page(SettingsPage.Data, Icons.Outlined.NetworkCell, settings.streamQualityCellular.title.substringBefore(" ("))
            RowDivider()
            Page(SettingsPage.Cast, Icons.Outlined.Cast)
        }
        SettingsSection("Downloads & Daten") {
            Page(SettingsPage.Downloads, Icons.Outlined.Download, Format.bytes(used))
            RowDivider()
            Page(SettingsPage.Sync, Icons.Outlined.CloudSync, if (sync.isConfigured) "An" else "Aus")
            RowDivider()
            Page(SettingsPage.Stats, Icons.Outlined.BarChart)
        }
        SettingsSection("App") {
            Page(SettingsPage.Notifications, Icons.Outlined.Notifications)
            RowDivider()
            Page(SettingsPage.Updates, Icons.Outlined.NewReleases, container.updates.version)
            RowDivider()
            SettingsRow("Tutorial ansehen", icon = Icons.Outlined.School, onClick = container.tutorial::replay)
            RowDivider()
            SettingsRow("Fehler melden", icon = Icons.Outlined.BugReport, chevron = true, onClick = onOpenReport)
            RowDivider()
            Page(SettingsPage.Info, Icons.Outlined.Info)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SettingsPageScreen(
    page: SettingsPage,
    onBack: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenCustomSkips: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenPatchNotes: () -> Unit,
    onOpenAnnouncements: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStats: () -> Unit,
) {
    val container = LocalAppContainer.current
    Column(Modifier.fillMaxSize()) {
        BackBar(page.title, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            when (page) {
                SettingsPage.Account -> AccountPage(onOpenLogin)
                SettingsPage.Playback -> PlaybackPage(onOpenCustomSkips)
                SettingsPage.Language -> LanguagePage()
                SettingsPage.Data -> MobileDataPage()
                SettingsPage.Cast -> {
                    val s by container.settings.state.collectAsStateWithLifecycle()
                    CastSettingsSection(s.castReceiverAppId) { id -> container.settings.update { it.copy(castReceiverAppId = id) } }
                }
                SettingsPage.Downloads -> DownloadsSettingsSection(onOpenDownloads)
                SettingsPage.Sync -> SyncSettingsSection(container.sync)
                SettingsPage.Stats -> StatsPage(onOpenStats)
                SettingsPage.Notifications -> NotificationsSettingsSection()
                SettingsPage.Updates -> UpdatesSection(container.updates, onOpenPatchNotes, onOpenAnnouncements)
                SettingsPage.Info -> InfoPage(onOpenLicenses)
            }
        }
    }
}

@Composable
private fun AccountPage(onOpenLogin: () -> Unit) {
    val container = LocalAppContainer.current
    val auth = container.auth
    val signedIn by auth.isSignedIn.collectAsStateWithLifecycle()
    SettingsSection(
        "AniWorld-Konto",
        "Optional: Solange Streams und Downloads bei dir ohne Anmeldung funktionieren, brauchst du kein Konto. Verlangt aniworld.to " +
            "eine Sicherheitsprüfung, lassen sich Streams und Downloads mit einem kostenlosen Konto direkt ohne Prüfung abrufen.",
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
}

@Composable
private fun LanguagePage() {
    val repo = LocalAppContainer.current.settings
    val s by repo.state.collectAsStateWithLifecycle()
    SettingsSection("Sprachpriorität", "Mit den Pfeilen änderst du die Reihenfolge. Die oberste Sprache wird bevorzugt.") {
        s.languagePriority.forEachIndexed { i, lang ->
            if (i > 0) RowDivider()
            SettingsRow(lang.displayName, icon = Icons.Outlined.Language, trailing = {
                MoveButtons(i, s.languagePriority.size) { by -> repo.update { it.copy(languagePriority = it.languagePriority.moved(i, by)) } }
            })
        }
    }
    SettingsSection("Hosterpriorität", "Fällt ein Hoster aus, wird automatisch der nächste versucht.") {
        s.hosterPriority.forEachIndexed { i, hoster ->
            if (i > 0) RowDivider()
            SettingsRow(hoster, icon = Icons.Outlined.Dns, trailing = {
                MoveButtons(i, s.hosterPriority.size) { by -> repo.update { it.copy(hosterPriority = it.hosterPriority.moved(i, by)) } }
            })
        }
    }
}

@Composable
private fun PlaybackPage(onOpenCustomSkips: () -> Unit) {
    val repo = LocalAppContainer.current.settings
    val s by repo.state.collectAsStateWithLifecycle()
    SettingsSection(
        "Wiedergabe",
        "Gegen Ende einer Folge bietet der Player die nächste an; der Countdown startet erst, wenn sie zu Ende ist. Den " +
            "Schlaf-Timer stellst du im Player unter „Optionen“, hier wählst du seine Standardzeit. Intro-Zeiten " +
            "legst du im Player unter „Optionen“ für eine Folge, die Staffel oder die Serie fest. Ohne eigene Zeiten springt der " +
            "Knopf ${IntroLength.STANDARD} Sekunden weiter. „Streams prüfen“ testet vor dem Start, ob die Videosegmente erreichbar sind.",
    ) {
        SwitchRow("Nächste Folge automatisch abspielen", s.autoplayNext, { v -> repo.update { it.copy(autoplayNext = v) } })
        if (s.autoplayNext) {
            RowDivider()
            StepperRow("Countdown", s.autoplayCountdown, 3..20) { v -> repo.update { it.copy(autoplayCountdown = v) } }
        }
        RowDivider()
        // Dazu der jetzige Wert, falls ein anderes Gerät einen anderen gewählt hat.
        PickerRow("Schlaf-Timer", s.sleepTimerMinutes, (SleepTimer.STANDARD_MINUTES + s.sleepTimerMinutes).distinct().sorted(), { SleepTimer.mode(it).title }) { v ->
            repo.update { it.copy(sleepTimerMinutes = v) }
        }
        RowDivider()
        SwitchRow("„Intro überspringen“ anzeigen", s.enableSkipDetection, { v -> repo.update { it.copy(enableSkipDetection = v) } })
        if (s.enableSkipDetection) {
            SwitchRow("Intro automatisch überspringen", s.autoSkipIntro, { v -> repo.update { it.copy(autoSkipIntro = v) } }, indent = true)
        }
        RowDivider()
        SettingsRow("Eigene Intro-Zeiten", icon = Icons.Outlined.ContentCut, chevron = true, onClick = onOpenCustomSkips)
        RowDivider()
        SwitchRow("Streams prüfen", s.verifyStreams, { v -> repo.update { it.copy(verifyStreams = v) } })
    }
}

@Composable
private fun MobileDataPage() {
    val repo = LocalAppContainer.current.settings
    val s by repo.state.collectAsStateWithLifecycle()
    val option = { q: StreamQuality -> "${q.title} · ${q.perHour}" }
    SettingsSection(
        "Mobile Daten",
        "Begrenzt die Streaming-Qualität, getrennt für WLAN und mobile Daten; die Umschaltung greift auch während der Wiedergabe. " +
            "Das Limit wirkt nur bei Streams mit mehreren Qualitätsstufen (HLS). Bei einigen Hostern gibt es nur eine Qualität (MP4), " +
            "dort lässt sich der Datenverbrauch nicht begrenzen. Die GB-Angaben sind Richtwerte. Ein als getaktet markiertes WLAN " +
            "(z. B. ein Hotspot) zählt wie mobile Daten. Ist „Nur im WLAN herunterladen“ aus, fragt die App vor Downloads über " +
            "mobile Daten nach und bietet „Später im WLAN laden“ an.",
    ) {
        PickerRow("Streaming im WLAN", s.streamQualityWiFi, StreamQuality.entries, { it.title }, option) { v -> repo.update { it.copy(streamQualityWiFi = v) } }
        RowDivider()
        PickerRow("Streaming mobil", s.streamQualityCellular, StreamQuality.entries, { it.title }, option) { v -> repo.update { it.copy(streamQualityCellular = v) } }
        RowDivider()
        SwitchRow("Warnen bei mobilen Daten", s.warnOnCellularStreaming, { v -> repo.update { it.copy(warnOnCellularStreaming = v) } })
        RowDivider()
        SwitchRow("Nur im WLAN herunterladen", s.downloadOnlyOnWiFi, { v -> repo.update { it.copy(downloadOnlyOnWiFi = v) } })
    }
}

@Composable
private fun StatsPage(onOpenStats: () -> Unit) {
    val container = LocalAppContainer.current
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmResetStats by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    SettingsSection("Statistik") {
        SettingsRow("Statistiken ansehen", icon = Icons.Outlined.BarChart, chevron = true, onClick = onOpenStats)
    }
    SettingsSection("Löschen") {
        SettingsRow("Verlauf löschen", color = AniworldColors.AccentPink, onClick = { confirmClearHistory = true })
        RowDivider()
        SettingsRow("Statistik zurücksetzen", color = AniworldColors.AccentPink, onClick = { confirmResetStats = true })
        RowDivider()
        SettingsRow("Alles zurücksetzen", color = AniworldColors.AccentPink, onClick = { confirmReset = true })
    }
    if (confirmResetStats) {
        ConfirmDialog(
            title = "Statistik zurücksetzen?",
            text = "Alle gespeicherten Statistiken werden gelöscht, bei aktiver Synchronisierung auch auf deinen anderen Geräten.",
            confirm = "Statistik zurücksetzen",
            onConfirm = container.stats::reset,
            onDismiss = { confirmResetStats = false },
        )
    }
    if (confirmClearHistory) {
        ConfirmDialog(
            title = "Verlauf löschen?",
            text = "Die Liste „Weiterschauen“ wird geleert. Der Fortschritt der einzelnen Folgen bleibt erhalten.",
            confirm = "Verlauf löschen",
            onConfirm = container.library::clearHistory,
            onDismiss = { confirmClearHistory = false },
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            title = "Alles zurücksetzen?",
            text = "Favoriten, Verlauf, Fortschritt und eigene Intro-Zeiten werden unwiderruflich gelöscht.",
            confirm = "Alles zurücksetzen",
            onConfirm = { container.library.resetAll(); container.log.clear() },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun InfoPage(onOpenLicenses: () -> Unit) {
    val context = LocalContext.current
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    SettingsSection(
        "Info",
        "Diese App ist eine Android-Portierung von aniworld-cli (dxmoc) und aniworld-ios und steht wie das Original unter " +
            "der GPL-3.0. Sie hostet keine Inhalte, sondern verlinkt ausschließlich auf Streams von aniworld.to. Für die " +
            "Inhalte sind allein die jeweiligen Anbieter verantwortlich.",
    ) {
        SettingsRow("Lizenzen & rechtliche Hinweise", icon = Icons.Outlined.Description, chevron = true, onClick = onOpenLicenses)
        RowDivider()
        SettingsRow("Originalprojekt auf GitHub", icon = Icons.Outlined.Link, onClick = { open("https://github.com/dxmoc/aniworld-cli") })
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
