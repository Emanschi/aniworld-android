package io.github.emanschi.aniworldandroid.ui.downloads

import io.github.emanschi.aniworldandroid.data.LibrarySnapshot
import io.github.emanschi.aniworldandroid.data.RefillMode
import io.github.emanschi.aniworldandroid.data.StreamQuality
import io.github.emanschi.aniworldandroid.ui.Format
import io.github.emanschi.aniworldandroid.ui.components.PickerRow
import io.github.emanschi.aniworldandroid.ui.components.StepperRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Autorenew
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.download.DownloadRecord
import io.github.emanschi.aniworldandroid.core.download.Downloads
import io.github.emanschi.aniworldandroid.download.DownloadItem
import io.github.emanschi.aniworldandroid.download.DownloadPhase
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.EmptyStateView
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SeriesCover
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.components.SwitchRow
import io.github.emanschi.aniworldandroid.ui.settings.ConfirmDialog
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont

/** Statuszeile eines Downloads. */
fun DownloadPhase.label(): String = when (this) {
    DownloadPhase.Queued -> "In Warteschlange"
    DownloadPhase.WaitingForWifi -> "Wartet auf WLAN…"
    DownloadPhase.Resolving -> "Suche Stream…"
    is DownloadPhase.Downloading -> "Lädt herunter" + (progress?.let { " ${Math.round(it * 100)} %" } ?: "…")
    DownloadPhase.Completed -> "Heruntergeladen"
    is DownloadPhase.Failed -> message
}

/**
 * Startet Downloads; fragt beim ersten Mal (ab Android 13) nach der Erlaubnis für Mitteilungen, damit der
 * Fortschritt in der Benachrichtigung erscheint. Die Downloads laufen auch ohne diese Erlaubnis.
 */
@Composable
fun rememberDownloadStarter(): (SeriesSummary, List<EpisodeRef>, StreamLanguage?) -> Unit {
    val context = LocalContext.current
    val downloads = LocalAppContainer.current.downloads
    val container = LocalAppContainer.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var refillQuestion by remember { mutableStateOf<DownloadRequestInfo?>(null) }
    var mobileQuestion by remember { mutableStateOf<DownloadRequestInfo?>(null) }

    fun start(info: DownloadRequestInfo, onlyOnWifi: Boolean) = downloads.download(info.series, info.episodes, info.language, onlyOnWifi = onlyOnWifi)
    fun request(info: DownloadRequestInfo) {
        if (!container.settings.current.downloadOnlyOnWiFi && container.network.current.usesMobileData) mobileQuestion = info
        else start(info, onlyOnWifi = false)
    }

    refillQuestion?.let { info ->
        val count = container.settings.current.refillCount
        ChoiceDialog(
            title = "Automatisch nachladen?",
            text = "Statt alles auf einmal lädt die App im WLAN nur die nächsten Folgen dieser Serie. Hast du eine gesehen, wird sie " +
                "gelöscht und die nächste geladen. Ändern kannst du das im Menü oben rechts.",
            choices = listOf(
                "Ja, immer $count bereithalten" to { downloads.refill.activate(info.series, info.unwatched.first()) },
                "Nein, alle ${info.episodes.size} jetzt laden" to { request(info) },
            ),
            onDismiss = { refillQuestion = null },
        )
    }
    mobileQuestion?.let { info ->
        val size = StreamQuality.approx(info.episodes.size * StreamQuality.Auto.estimatedBytes(24 * 60.0))
        ChoiceDialog(
            title = "Über mobile Daten laden?",
            text = "Du bist gerade nicht im WLAN. Der Download braucht $size Datenvolumen. „Später im WLAN laden“ startet ihn " +
                "automatisch, sobald du wieder im WLAN bist.",
            choices = listOf(
                "Jetzt über mobile Daten laden" to { start(info, onlyOnWifi = false) },
                "Später im WLAN laden" to { start(info, onlyOnWifi = true) },
            ),
            onDismiss = { mobileQuestion = null },
        )
    }
    return remember(downloads) {
        { series, episodes, language ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
            val progress = container.library.current.progress
            val info = DownloadRequestInfo(series, episodes, language, episodes.filter { progress[it.id]?.watched != true })
            val settings = container.settings.current
            val asks = settings.refillMode == RefillMode.Ask && !downloads.refill.isActive(series.slug) &&
                episodes.all { it.season > 0 } && info.unwatched.size > settings.refillCount
            if (asks) refillQuestion = info else request(info)
        }
    }
}

private data class DownloadRequestInfo(
    val series: SeriesSummary, val episodes: List<EpisodeRef>, val language: StreamLanguage?, val unwatched: List<EpisodeRef>,
)

/** Frage mit mehreren Antworten untereinander und „Abbrechen“. */
@Composable
private fun ChoiceDialog(title: String, text: String, choices: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AniworldColors.SurfaceHigh,
        title = { Text(title, color = Color.White) },
        text = { Text(text, color = AniworldColors.TextSecondary) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                choices.forEach { (label, action) ->
                    TextButton(onClick = { onDismiss(); action() }) { Text(label, color = AniworldColors.Accent) }
                }
                TextButton(onClick = onDismiss) { Text("Abbrechen", color = AniworldColors.TextSecondary) }
            }
        },
    )
}

/** Löschen von Downloads: was genau, wie viel Platz es bringt, und dass der Fortschritt bleibt. */
@Composable
fun DeleteDownloadsDialog(title: String, records: List<DownloadRecord>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val downloads = LocalAppContainer.current.downloads
    ConfirmDialog(
        title = title,
        text = "Belegt sind ${Format.bytes(downloads.bytes(records))}. Dein Fortschritt bleibt erhalten.",
        confirm = "Löschen", onConfirm = onConfirm, onDismiss = onDismiss,
    )
}

/** Download-Knopf in einer Folgen-Zeile. */
@Composable
fun EpisodeDownloadButton(item: DownloadItem?, onDownload: () -> Unit, onPrompt: () -> Unit, onRetry: () -> Unit) {
    val phase = item?.phase
    IconButton(
        onClick = {
            when (phase) {
                null -> onDownload()
                is DownloadPhase.Failed -> onRetry()
                else -> onPrompt()
            }
        },
        modifier = Modifier.size(40.dp),
    ) {
        when (phase) {
            null -> Icon(Icons.Outlined.Download, contentDescription = "Herunterladen", tint = AniworldColors.TextSecondary, modifier = Modifier.size(24.dp))
            DownloadPhase.Completed -> Icon(Icons.Filled.DownloadDone, contentDescription = "Heruntergeladen, Download löschen", tint = AniworldColors.Accent, modifier = Modifier.size(24.dp))
            is DownloadPhase.Failed -> Icon(Icons.Outlined.ErrorOutline, contentDescription = "Download fehlgeschlagen, erneut versuchen", tint = AniworldColors.AccentPink, modifier = Modifier.size(24.dp))
            is DownloadPhase.Downloading -> Box(contentAlignment = Alignment.Center) {
                if (phase.progress != null) {
                    CircularProgressIndicator(progress = { phase.progress }, modifier = Modifier.size(24.dp), color = AniworldColors.Accent, strokeWidth = 2.5.dp, trackColor = AniworldColors.SurfaceHigh)
                } else {
                    CircularProgressIndicator(Modifier.size(24.dp), color = AniworldColors.Accent, strokeWidth = 2.5.dp)
                }
                Icon(Icons.Outlined.Close, contentDescription = "Lädt herunter, Download abbrechen", tint = Color.White, modifier = Modifier.size(12.dp))
            }
            else -> Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), color = AniworldColors.TextTertiary, strokeWidth = 2.dp)
                Icon(Icons.Outlined.Close, contentDescription = "In Warteschlange, Download abbrechen", tint = AniworldColors.TextSecondary, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** Nachfrage beim Tippen auf einen laufenden oder fertigen Download. */
@Composable
fun DownloadPromptDialog(episode: EpisodeRef, item: DownloadItem, onDismiss: () -> Unit) {
    val downloads = LocalAppContainer.current.downloads
    if (item.isCompleted) {
        ConfirmDialog(
            title = "Download löschen?",
            text = "${episode.code} wird von diesem Gerät gelöscht.",
            confirm = "Download löschen",
            onConfirm = { downloads.delete(episode.id) },
            onDismiss = onDismiss,
        )
    } else {
        ConfirmDialog(
            title = "Download von ${episode.code} abbrechen?",
            text = item.phase.label(),
            confirm = "Download abbrechen",
            onConfirm = { downloads.delete(episode.id) },
            onDismiss = onDismiss,
        )
    }
}

private const val AUTO_DELETE_HINT = "Das automatische Löschen entfernt eine Folge, sobald du sie gesehen und den Player verlassen hast, " +
    "auch wenn du sie auf einem anderen Gerät geschaut hast."

/** Seite „Downloads“ in den Einstellungen. */
@Composable
fun DownloadsSettingsSection(onOpenDownloads: () -> Unit) {
    val container = LocalAppContainer.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val used by container.downloads.usedBytes.collectAsStateWithLifecycle()
    val refill = container.downloads.refill
    val refillState by refill.state.collectAsStateWithLifecycle()
    SettingsSection("Downloads", AUTO_DELETE_HINT) {
        SettingsRow("Alle Downloads", icon = Icons.Outlined.Download, value = Format.bytes(used), chevron = true, onClick = onOpenDownloads)
        RowDivider()
        SwitchRow("Nur im WLAN herunterladen", settings.downloadOnlyOnWiFi, { v -> container.settings.update { it.copy(downloadOnlyOnWiFi = v) } })
        RowDivider()
        SwitchRow("Gesehene Folgen automatisch löschen", settings.autoDeleteWatchedDownloads, { v -> container.settings.update { it.copy(autoDeleteWatchedDownloads = v) } })
    }
    SettingsSection(
        "Nachladen",
        "Hält von einer Serie immer die nächsten Folgen bereit: Hast du eine gesehen, wird sie gelöscht und die nächste im WLAN " +
            "geladen. „Pro Serie fragen“ fragt, wenn du viele Folgen auf einmal lädst. „Immer“ gilt für jede Serie, von der du " +
            "etwas herunterlädst.",
    ) {
        PickerRow("Automatisch nachladen", settings.refillMode, RefillMode.entries, { it.title }) { v ->
            container.settings.update { it.copy(refillMode = v) }
        }
        if (settings.refillMode != RefillMode.Off) {
            RowDivider()
            StepperRow("Folgen bereithalten", settings.refillCount, 1..10, unit = "") { v ->
                container.settings.update { it.copy(refillCount = v) }
                refillState.series.keys.forEach(refill::refill)
            }
            refillState.series.values.sortedBy { it.series.title }.forEach { entry ->
                RowDivider()
                SettingsRow(entry.series.title, icon = Icons.Outlined.Autorenew, trailing = {
                    TextButton(onClick = { refill.deactivate(entry.series.slug) }) { Text("Beenden", color = AniworldColors.Accent) }
                })
            }
        }
    }
}

/** Alle Downloads (Gegenstück zu `DownloadsView`). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(onBack: () -> Unit, onOpenSeries: (SeriesSummary) -> Unit) {
    val container = LocalAppContainer.current
    val downloads = container.downloads
    val items by downloads.items.collectAsStateWithLifecycle()
    val used by downloads.usedBytes.collectAsStateWithLifecycle()
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val library by container.library.state.collectAsStateWithLifecycle()
    var deleteMenu by remember { mutableStateOf(false) }
    /** Nachfrage vor dem Löschen: null als Serie = alle Downloads. */
    var deletePrompt by remember { mutableStateOf<DeletePrompt?>(null) }
    val active = items.filterNot { it.isCompleted }
    val completed = items.filter { it.isCompleted }
    val groups = Downloads.grouped(completed.map { it.record })
    val byId = items.associateBy { it.id }

    fun play(record: DownloadRecord) {
        container.playback.play(
            // Ohne Folgenliste: Der Player sucht die nächste Folge selbst und überspringt so keine, die nicht geladen ist.
            record.series, record.episode, emptyList(),
            language = record.language,
        )
    }

    Column(Modifier.fillMaxSize()) {
        BackBar("Downloads", onBack) {
            if (items.isNotEmpty()) {
                Box {
                    IconButton(onClick = { deleteMenu = true }) { Icon(Icons.Outlined.Delete, contentDescription = "Downloads löschen", tint = Color.White) }
                    DeleteMenu(deleteMenu, completed, items.size, library, onDismiss = { deleteMenu = false }) { deletePrompt = DeletePrompt(null, it) }
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "settings") {
                SettingsSection(null, AUTO_DELETE_HINT) {
                    SettingsRow("Belegter Speicher", icon = Icons.Outlined.SdStorage, value = Format.bytes(used))
                    RowDivider()
                    SwitchRow("Gesehene Folgen automatisch löschen", settings.autoDeleteWatchedDownloads, { v -> container.settings.update { it.copy(autoDeleteWatchedDownloads = v) } })
                    RowDivider()
                    SwitchRow("Nur im WLAN herunterladen", settings.downloadOnlyOnWiFi, { v -> container.settings.update { it.copy(downloadOnlyOnWiFi = v) } })
                }
            }
            if (items.isEmpty()) {
                item(key = "empty") {
                    EmptyStateView(Icons.Outlined.Download, "Keine Downloads", "Tippe bei einer Folge auf den Download-Pfeil, um sie offline zu speichern.")
                }
            }
            if (active.isNotEmpty()) {
                item(key = "active") {
                    SettingsSection("Aktive Downloads") {
                        active.forEachIndexed { i, item ->
                            if (i > 0) RowDivider()
                            ActiveRow(item, onCancel = { downloads.delete(item.id) }, onRetry = { downloads.retry(item.id) })
                        }
                    }
                }
            }
            items(groups, key = { "series-" + it.series.slug }) { group ->
                SettingsSection(null) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenSeries(group.series) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SeriesCover(group.series, Modifier.width(44.dp), cornerRadius = 8.dp)
                        Column(Modifier.weight(1f)) {
                            Text(group.series.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val bytes = group.records.sumOf { byId[it.id]?.bytes ?: 0 }
                            Text(
                                "${group.records.size} ${if (group.records.size == 1) "Folge" else "Folgen"} · ${Format.bytes(bytes)}",
                                color = AniworldColors.TextSecondary, style = AppFont.Caption,
                            )
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Downloads dieser Serie löschen", tint = AniworldColors.TextSecondary)
                            }
                            val own = completed.filter { it.record.series.slug == group.series.slug }
                            DeleteMenu(menu, own, own.size, library, onDismiss = { menu = false }) { deletePrompt = DeletePrompt(group.series, it) }
                        }
                    }
                    group.records.forEach { record ->
                        RowDivider()
                        CompletedRow(record, byId[record.id]?.bytes ?: 0, library.progress(record.episode)?.watched == true, onPlay = { play(record) }, onDelete = { downloads.delete(record.id) })
                    }
                }
            }
        }
    }

    deletePrompt?.let { prompt ->
        val slug = prompt.series?.slug
        val which = if (prompt.watchedOnly) "Gesehene" else "Alle"
        DeleteDownloadsDialog(
            if (prompt.series == null) "$which Downloads löschen?" else "$which Downloads von „${prompt.series.title}“ löschen?",
            downloads.finished(slug, watchedOnly = prompt.watchedOnly),
            onConfirm = {
                when {
                    prompt.watchedOnly -> downloads.deleteWatched(slug)
                    slug != null -> downloads.deleteSeries(slug)
                    else -> downloads.deleteAll()
                }
            },
            onDismiss = { deletePrompt = null },
        )
    }
}

private data class DeletePrompt(val series: SeriesSummary?, val watchedOnly: Boolean)

@Composable
private fun DeleteMenu(open: Boolean, completed: List<DownloadItem>, total: Int, library: LibrarySnapshot, onDismiss: () -> Unit, onPick: (watchedOnly: Boolean) -> Unit) {
    val watched = completed.count { library.progress(it.record.episode)?.watched == true }
    DropdownMenu(expanded = open, onDismissRequest = onDismiss, containerColor = AniworldColors.SurfaceHigh) {
        if (watched > 0) DropdownMenuItem(text = { Text("Nur gesehene löschen ($watched)") }, onClick = { onDismiss(); onPick(true) })
        DropdownMenuItem(text = { Text("Alle löschen ($total)", color = AniworldColors.AccentPink) }, onClick = { onDismiss(); onPick(false) })
    }
}

@Composable
private fun ActiveRow(item: DownloadItem, onCancel: () -> Unit, onRetry: () -> Unit) {
    val r = item.record
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("${r.series.title} · ${r.episode.code}", color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val phase = item.phase
            Text(
                phase.label(),
                color = if (phase is DownloadPhase.Failed) AniworldColors.AccentPink else AniworldColors.TextSecondary,
                style = AppFont.Caption, maxLines = 2,
            )
            if (phase is DownloadPhase.Downloading) {
                if (phase.progress != null) {
                    LinearProgressIndicator(progress = { phase.progress }, color = AniworldColors.Accent, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(color = AniworldColors.Accent, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (item.phase is DownloadPhase.Failed) {
            IconButton(onClick = onRetry) { Icon(Icons.Outlined.Refresh, contentDescription = "Erneut versuchen", tint = AniworldColors.Accent) }
        }
        IconButton(onClick = onCancel) { Icon(Icons.Outlined.Close, contentDescription = "Download abbrechen", tint = AniworldColors.TextSecondary) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompletedRow(record: DownloadRecord, bytes: Long, watched: Boolean, onPlay: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onPlay, onLongClick = { menu = true }).padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                record.episode.code,
                color = AniworldColors.Accent, style = AppFont.Caption, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(AniworldColors.SurfaceHigh, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    record.episode.title.trim().ifEmpty { if (record.episode.season == 0) "Film ${record.episode.number}" else "Folge ${record.episode.number}" },
                    color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(record.language?.displayName, Format.bytes(bytes)).joinToString(" · "),
                    color = AniworldColors.TextSecondary, style = AppFont.Caption,
                )
            }
            if (watched) Icon(Icons.Filled.CheckCircle, contentDescription = "Gesehen", tint = AniworldColors.Success, modifier = Modifier.size(20.dp))
            Icon(Icons.Filled.DownloadDone, contentDescription = "Offline", tint = AniworldColors.Accent, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = AniworldColors.SurfaceHigh) {
            DropdownMenuItem(
                text = { Text("Download löschen") },
                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                onClick = { menu = false; onDelete() },
            )
        }
    }
}
