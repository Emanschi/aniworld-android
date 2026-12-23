package io.github.emanschi.aniworldandroid.ui.series

import io.github.emanschi.aniworldandroid.data.AppSettings
import io.github.emanschi.aniworldandroid.data.RefillMode
import io.github.emanschi.aniworldandroid.download.DownloadPhase
import io.github.emanschi.aniworldandroid.player.PlaybackCoordinator
import io.github.emanschi.aniworldandroid.ui.downloads.DeleteDownloadsDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import io.github.emanschi.aniworldandroid.download.DownloadItem
import io.github.emanschi.aniworldandroid.ui.downloads.DownloadPromptDialog
import io.github.emanschi.aniworldandroid.ui.downloads.EpisodeDownloadButton
import io.github.emanschi.aniworldandroid.ui.downloads.rememberDownloadStarter
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.GenreRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.library.EpisodeProgress
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.data.LibrarySnapshot
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.appViewModel
import io.github.emanschi.aniworldandroid.ui.components.AccentButton
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.Chip
import io.github.emanschi.aniworldandroid.ui.components.ErrorStateView
import io.github.emanschi.aniworldandroid.ui.components.LoadPhase
import io.github.emanschi.aniworldandroid.ui.components.ProgressBar
import io.github.emanschi.aniworldandroid.ui.components.SeriesCover
import io.github.emanschi.aniworldandroid.ui.components.SkeletonBox
import io.github.emanschi.aniworldandroid.ui.settings.ConfirmDialog
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics

/** Startet eine Folge: Serie, Folge, alle Folgen der Staffel (für „Nächste Folge“) und ob von vorne. */
typealias PlayEpisode = (series: SeriesSummary, episode: EpisodeRef, seasonEpisodes: List<EpisodeRef>, fromStart: Boolean) -> Unit

private sealed interface ResetScope {
    data class Season(val number: Int) : ResetScope
    data object Series : ResetScope
}

/** Was „löschen“ meint; [season] null = die ganze Serie. */
private data class DeletePrompt(val season: Int?, val watchedOnly: Boolean)

/** Serienseite (Gegenstück zu `SeriesDetailView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesScreen(
    series: SeriesSummary,
    onBack: () -> Unit,
    onOpenGenre: (GenreRef) -> Unit,
    onPlay: PlayEpisode,
    onResume: (WatchEntry) -> Unit,
) {
    val vm = appViewModel(key = "series-${series.slug}") { SeriesViewModel(it.service, it.library, series, it.stats, it.log) { it.episodeWatcher.markSeen(series.slug) } }
    val container = LocalAppContainer.current
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val caughtUp by container.playback.caughtUp.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.refreshIfStale() }
    val state by vm.state.collectAsStateWithLifecycle()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val settings by LocalAppContainer.current.settings.state.collectAsStateWithLifecycle()
    val summary = vm.summary()
    val downloadItems by LocalAppContainer.current.downloads.items.collectAsStateWithLifecycle()
    val downloadsById = remember(downloadItems) { downloadItems.associateBy { it.id } }
    val startDownload = rememberDownloadStarter()
    var downloadPrompt by remember { mutableStateOf<EpisodeRef?>(null) }
    var deletePrompt by remember { mutableStateOf<DeletePrompt?>(null) }
    var resetPrompt by remember { mutableStateOf<ResetScope?>(null) }
    var markAllFailed by remember { mutableStateOf(false) }
    val language = library.languages[series.slug] ?: settings.languagePriority.firstOrNull() ?: StreamLanguage.GermanDub
    fun play(episode: EpisodeRef, fromStart: Boolean) =
        onPlay(summary, episode, state.episodesBySeason[episode.season].orEmpty(), fromStart)

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 300 } }
    val failed = (state.detailPhase as? LoadPhase.Failed) ?: (state.episodesPhase as? LoadPhase.Failed)
    // Ohne Verbindung stehen hier die heruntergeladenen Folgen.
    val offline = if (failed == null) emptyList() else remember(downloadItems, state.selectedSeason) {
        container.downloads.completedEpisodes(series.slug, state.selectedSeason)
    }
    PullToRefreshBox(refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "top") {
                Box {
                    Backdrop(state.detail?.backdropUrl ?: state.detail?.coverUrl ?: series.coverUrl)
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        Box(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(56.dp)) // Platz für die Leiste oben
                        Header(summary, state)
                    }
                }
            }
            item(key = "actions") {
                Column(
                    Modifier.padding(horizontal = Metrics.ScreenPadding).padding(top = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    GenreChips(state, onOpenGenre)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PrimaryButton(library.lastWatched(series.slug), caughtUp, state.firstEpisode, Modifier.weight(1f), onResume) { play(it, false) }
                        FavoriteButton(library.isFavorite(series.slug)) { vm.library.toggleFavorite(summary) }
                    }
                }
            }
            if (summary.description.isNotEmpty()) item(key = "description") { Description(summary.description) }
            if (state.seasons.size > 1) {
                item(key = "seasons") {
                    LazyRow(
                        Modifier.padding(top = 24.dp),
                        contentPadding = PaddingValues(horizontal = Metrics.ScreenPadding),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.seasons, key = { it.number }) { season ->
                            Chip(season.title, selected = state.selectedSeason == season.number, onClick = { vm.selectSeason(season.number) })
                        }
                    }
                }
            }
            item(key = "spacer") { Box(Modifier.height(24.dp)) }
            if (failed == null && state.episodesPhase == LoadPhase.Loaded && state.currentEpisodes.isNotEmpty()) {
                item(key = "downloads") {
                    DownloadActions(
                        series.slug, state, library, settings, downloadItems,
                        onLoad = { startDownload(summary, it, language) },
                        onDelete = { deletePrompt = DeletePrompt(state.selectedSeason, it) },
                    )
                }
            }
            when {
                offline.isNotEmpty() -> {
                    item(key = "offline") {
                        Column(Modifier.padding(horizontal = Metrics.ScreenPadding, vertical = 8.dp)) {
                            Text("Keine Verbindung – hier stehen nur deine heruntergeladenen Folgen.", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = vm::retry, contentPadding = PaddingValues(0.dp)) { Text("Erneut versuchen", color = AniworldColors.Accent) }
                        }
                    }
                    items(offline, key = { it.id }) { episode ->
                        EpisodeRow(
                            episode = episode, progress = library.progress(episode), onPlay = { onPlay(summary, episode, emptyList(), false) },
                            download = downloadsById[episode.id], onDownload = {}, onDownloadPrompt = { downloadPrompt = episode },
                            menu = { close ->
                                MenuItem("Von vorne abspielen", Icons.Outlined.RestartAlt) { close(); onPlay(summary, episode, emptyList(), true) }
                            },
                        )
                    }
                }
                failed != null -> item(key = "error") { ErrorStateView(failed.error) { vm.retry() } }
                state.detailPhase == LoadPhase.Loading || state.episodesPhase == LoadPhase.Loading -> items(5) {
                    SkeletonBox(
                        Modifier.padding(horizontal = Metrics.ScreenPadding, vertical = 5.dp).fillMaxWidth().height(62.dp),
                        cornerRadius = 12.dp,
                    )
                }
                state.currentEpisodes.isEmpty() -> item(key = "none") {
                    Text(
                        "Keine Folgen gefunden.",
                        color = AniworldColors.TextSecondary,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp).wrapContentHeight(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                else -> items(state.currentEpisodes, key = { it.id }) { episode ->
                    EpisodeRow(
                        episode = episode,
                        progress = library.progress(episode),
                        onPlay = { play(episode, false) },
                        download = downloadsById[episode.id],
                        onDownload = { startDownload(summary, listOf(episode), language) },
                        onDownloadPrompt = { downloadPrompt = episode },
                        menu = { close ->
                            EpisodeMenu(episode, library, close,
                                onToggleWatched = { w -> vm.library.setWatched(w, episode, summary) },
                                onResetProgress = { vm.library.resetProgress(series.slug, episodeId = episode.id) },
                                onWatchedUpTo = { vm.library.markWatchedUpTo(episode, state.currentEpisodes, summary) },
                                onPlayFromStart = { play(episode, true) },
                            )
                        },
                    )
                }
            }
        }

        // Leiste oben: Zurück, Fortschritt-Menü, Sprache
        BackBar(
            if (scrolled) summary.title else "",
            onBack,
            Modifier.background(if (scrolled) AniworldColors.Background else Color.Transparent),
        ) {
            SeriesMenu(
                state = state,
                library = library,
                slug = series.slug,
                onMarkSeason = { vm.library.markWatched(state.currentEpisodes.filterNot { it.isUpcoming }, summary) },
                onMarkSeries = { vm.markSeriesWatched { markAllFailed = true } },
                onReset = { resetPrompt = it },
                downloads = downloadItems.filter { it.record.series.slug == series.slug },
                onRefill = { start ->
                    val refill = container.downloads.refill
                    if (refill.isActive(series.slug)) refill.deactivate(series.slug) else refill.activate(summary, start)
                },
                onDelete = { deletePrompt = DeletePrompt(null, it) },
            )
            LanguageMenu(language) { vm.library.setPreferredLanguage(it, series.slug) }
        }
    }

    downloadPrompt?.let { episode ->
        val item = downloadsById[episode.id]
        if (item == null) downloadPrompt = null
        else DownloadPromptDialog(episode, item, onDismiss = { downloadPrompt = null })
    }
    deletePrompt?.let { prompt ->
        val which = if (prompt.watchedOnly) "Gesehene" else "Alle"
        DeleteDownloadsDialog(
            when (prompt.season) {
                0 -> "$which heruntergeladenen Filme löschen?"
                null -> "$which Downloads von „${summary.title}“ löschen?"
                else -> "$which Downloads von Staffel ${prompt.season} löschen?"
            },
            container.downloads.finished(series.slug, prompt.season, prompt.watchedOnly),
            onConfirm = {
                if (prompt.watchedOnly) container.downloads.deleteWatched(series.slug, prompt.season)
                else container.downloads.deleteSeries(series.slug, prompt.season)
            },
            onDismiss = { deletePrompt = null },
        )
    }
    resetPrompt?.let { scope ->
        val title = when (scope) {
            is ResetScope.Season -> if (scope.number == 0) "Fortschritt aller Filme zurücksetzen?" else "Fortschritt von Staffel ${scope.number} zurücksetzen?"
            ResetScope.Series -> "Gesamten Fortschritt von „${summary.title}“ zurücksetzen?"
        }
        ConfirmDialog(
            title = title,
            text = "Gesehen-Markierungen und Fortschritt werden entfernt, damit du von vorne schauen kannst.",
            confirm = "Zurücksetzen",
            onConfirm = {
                when (scope) {
                    is ResetScope.Season -> vm.library.resetProgress(series.slug, season = scope.number)
                    ResetScope.Series -> vm.library.resetProgress(series.slug)
                }
            },
            onDismiss = { resetPrompt = null },
        )
    }
    if (markAllFailed) {
        AlertDialog(
            onDismissRequest = { markAllFailed = false },
            containerColor = AniworldColors.SurfaceHigh,
            title = { Text("Nicht alle Staffeln konnten geladen werden", color = Color.White) },
            text = { Text("Die Serie wurde nicht als gesehen markiert. Prüfe deine Verbindung und versuche es erneut.", color = AniworldColors.TextSecondary) },
            confirmButton = { TextButton(onClick = { markAllFailed = false }) { Text("OK") } },
        )
    }
}

@Composable
private fun Backdrop(url: String?) {
    Box(
        Modifier
            .fillMaxWidth()
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .requiredHeight(440.dp)
            .clipToBounds(),
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().scale(1.3f).blur(26.dp).alpha(0.55f),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, AniworldColors.Background))))
    }
}

@Composable
private fun Header(summary: SeriesSummary, state: SeriesUiState) {
    Row(
        Modifier.padding(horizontal = Metrics.ScreenPadding),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SeriesCover(summary, Modifier.width(130.dp), cornerRadius = 16.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(summary.title, style = AppFont.display(24), color = Color.White)
            metaLine(state)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AniworldColors.TextSecondary) }
            state.detail?.ageRating?.let { FskBadge(it) }
        }
    }
}

internal fun metaLine(state: SeriesUiState): String? {
    val detail = state.detail ?: return null
    val parts = mutableListOf<String>()
    detail.startYear?.let { start ->
        val end = detail.endYear
        parts += when {
            end != null && end != start -> "$start–$end"
            end == null -> "seit $start"
            else -> "$start"
        }
    }
    val count = detail.seasons.count { !it.isFilms }
    if (count > 0) parts += if (count == 1) "1 Staffel" else "$count Staffeln"
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** „FSK 12“ in den Farben der deutschen FSK-Kennzeichen. */
@Composable
fun FskBadge(age: Int) {
    val fill = when {
        age < 6 -> Color(0xFFEBEBEB)
        age < 12 -> Color(0xFFFACC1A)
        age < 16 -> Color(0xFF40B34D)
        age < 18 -> Color(0xFF3373D9)
        else -> Color(0xFFD92626)
    }
    Text(
        "FSK $age",
        fontSize = 12.sp,
        fontWeight = FontWeight.Black,
        color = if (age < 12) Color.Black.copy(alpha = 0.85f) else Color.White,
        modifier = Modifier.background(fill, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun GenreChips(state: SeriesUiState, onOpenGenre: (GenreRef) -> Unit) {
    val detail = state.detail ?: return
    val refs = detail.genreRefs
    if (refs.isEmpty() && detail.genres.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (refs.isNotEmpty()) refs.forEach { g -> GenreChip(g.name, onClick = { onOpenGenre(g) }) }
        else detail.genres.forEach { GenreChip(it, onClick = null) }
    }
}

@Composable
private fun GenreChip(name: String, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .background(Color.White.copy(alpha = 0.10f), CircleShape)
            .let { if (onClick != null) it.combinedClickable(onClick = onClick) else it }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun PrimaryButton(
    last: WatchEntry?,
    stored: Map<String, String>,
    first: EpisodeRef?,
    modifier: Modifier,
    onResume: (WatchEntry) -> Unit,
    onPlay: (EpisodeRef) -> Unit,
) {
    val caughtUp = last?.let { PlaybackCoordinator.caughtUp(it, stored) }
    when {
        last != null -> AccentButton(
            if (caughtUp != null) caughtUp.label else if (last.isFinished) "Nächste Folge" else "Fortsetzen · ${last.episode.code}",
            onClick = { onResume(last) }, modifier = modifier, icon = if (caughtUp != null) Icons.Filled.CheckCircle else Icons.Filled.PlayArrow, fillWidth = true,
        )
        first != null -> AccentButton("Abspielen · ${first.code}", onClick = { onPlay(first) }, modifier = modifier, icon = Icons.Filled.PlayArrow, fillWidth = true)
        else -> AccentButton("Abspielen", onClick = {}, modifier = modifier, icon = Icons.Filled.PlayArrow, enabled = false, fillWidth = true)
    }
}

@Composable
private fun FavoriteButton(isFavorite: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle, modifier = Modifier.size(50.dp).background(AniworldColors.SurfaceHigh, CircleShape)) {
        Icon(
            if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (isFavorite) "Aus Favoriten entfernen" else "Zu Favoriten hinzufügen",
            tint = if (isFavorite) AniworldColors.AccentPink else Color.White,
        )
    }
}

@Composable
private fun Description(text: String) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = Metrics.ScreenPadding).padding(top = 24.dp).animateContentSize()) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
            Text(if (expanded) "Weniger" else "Mehr", color = AniworldColors.Accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: EpisodeRef,
    progress: EpisodeProgress?,
    onPlay: () -> Unit,
    download: DownloadItem?,
    onDownload: () -> Unit,
    onDownloadPrompt: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    val downloads = LocalAppContainer.current.downloads
    val watched = progress?.watched == true
    val fraction = if (watched) 0.0 else progress?.fraction ?: 0.0
    val title = episode.title.trim().ifEmpty { if (episode.season == 0) "Film ${episode.number}" else "Folge ${episode.number}" }
    var showMenu by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = Metrics.ScreenPadding, vertical = 5.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .alpha(if (episode.isUpcoming) 0.55f else 1f)
                .background(AniworldColors.Surface, RoundedCornerShape(14.dp))
                .combinedClickable(
                    enabled = !episode.isUpcoming,
                    onClick = onPlay,
                    onLongClick = { showMenu = true },
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(38.dp).background(AniworldColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                Text("${episode.number}", fontWeight = FontWeight.Bold, color = if (watched) AniworldColors.TextSecondary else Color.White)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (watched || episode.isUpcoming) AniworldColors.TextSecondary else Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episode.isUpcoming) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "DEMNÄCHST",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            modifier = Modifier.background(AniworldColors.Accent.copy(alpha = 0.6f), CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        episode.releaseNote?.takeIf { it.isNotEmpty() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = AniworldColors.TextSecondary, maxLines = 1)
                        }
                    }
                } else if (fraction > 0.01) {
                    ProgressBar(fraction, height = 3.dp)
                }
            }
            if (!episode.isUpcoming) {
                EpisodeDownloadButton(download, onDownload = onDownload, onPrompt = onDownloadPrompt, onRetry = { downloads.retry(episode.id) })
                Icon(
                    if (watched) Icons.Filled.CheckCircle else Icons.Filled.PlayCircle,
                    contentDescription = if (watched) "Gesehen" else null,
                    tint = if (watched) AniworldColors.Accent else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = AniworldColors.SurfaceHigh) {
            menu { showMenu = false }
        }
    }
}

@Composable
private fun EpisodeMenu(
    episode: EpisodeRef,
    library: LibrarySnapshot,
    close: () -> Unit,
    onToggleWatched: (Boolean) -> Unit,
    onResetProgress: () -> Unit,
    onWatchedUpTo: () -> Unit,
    onPlayFromStart: () -> Unit,
) {
    val progress = library.progress(episode)
    val watched = progress?.watched == true
    MenuItem(if (watched) "Als ungesehen markieren" else "Als gesehen markieren", if (watched) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility) {
        close(); onToggleWatched(!watched)
    }
    if (!watched && (progress?.position ?: 0.0) > 0) {
        MenuItem("Fortschritt zurücksetzen", Icons.Outlined.Replay) { close(); onResetProgress() }
    }
    MenuItem("Bis hier als gesehen markieren", Icons.Outlined.CheckCircle) { close(); onWatchedUpTo() }
    MenuItem("Von vorne abspielen", Icons.Outlined.RestartAlt) { close(); onPlayFromStart() }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
private fun SeriesMenu(
    state: SeriesUiState,
    library: LibrarySnapshot,
    slug: String,
    onMarkSeason: () -> Unit,
    onMarkSeries: () -> Unit,
    onReset: (ResetScope) -> Unit,
    downloads: List<DownloadItem>,
    onRefill: (start: EpisodeRef) -> Unit,
    onDelete: (watchedOnly: Boolean) -> Unit,
) {
    val container = LocalAppContainer.current
    var open by remember { mutableStateOf(false) }
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val refillState by container.downloads.refill.state.collectAsStateWithLifecycle()
    val season = state.selectedSeason
    val released = state.currentEpisodes.filterNot { it.isUpcoming }
    val canMarkSeason = season != null && released.isNotEmpty() && !container.library.allWatched(released)
    val hasRegular = state.seasons.any { !it.isFilms }
    val seasonProgress = season != null && container.library.hasProgress(slug, season)
    val anyProgress = library.progress.isNotEmpty() && container.library.hasProgress(slug)
    // Nachladen beginnt bei der ersten offenen Folge der gezeigten Staffel.
    val refillStart = if (season == null || season == 0 || settings.refillMode == RefillMode.Off) null
    else released.firstOrNull { library.progress(it)?.watched != true } ?: released.lastOrNull()
    val hasWatchedDownload = downloads.any { it.isCompleted && library.progress(it.record.episode)?.watched == true }
    if (!canMarkSeason && !hasRegular && !seasonProgress && !anyProgress && refillStart == null && downloads.isEmpty()) return
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Mehr", tint = Color.White) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = AniworldColors.SurfaceHigh) {
            if (canMarkSeason) {
                MenuItem(if (season == 0) "Alle Filme als gesehen markieren" else "Staffel $season als gesehen markieren", Icons.Outlined.CheckCircle) {
                    open = false; onMarkSeason()
                }
            }
            if (hasRegular) MenuItem("Ganze Serie als gesehen markieren", Icons.Filled.CheckCircle) { open = false; onMarkSeries() }
            if (seasonProgress) {
                MenuItem(if (season == 0) "Fortschritt der Filme zurücksetzen" else "Fortschritt von Staffel $season zurücksetzen", Icons.Outlined.Replay) {
                    open = false; onReset(ResetScope.Season(season!!))
                }
            }
            if (anyProgress) MenuItem("Gesamten Fortschritt zurücksetzen", Icons.Outlined.RestartAlt) { open = false; onReset(ResetScope.Series) }
            if (refillStart != null) {
                DropdownMenuItem(
                    text = { Text("Automatisch nachladen") }, leadingIcon = { Icon(Icons.Outlined.Autorenew, null) },
                    trailingIcon = { Checkbox(slug in refillState.series, onCheckedChange = null) },
                    onClick = { open = false; onRefill(refillStart) },
                )
            }
            if (hasWatchedDownload) {
                MenuItem("Gesehene Downloads dieser Serie löschen", Icons.Outlined.Visibility) { open = false; onDelete(true) }
            }
            if (downloads.isNotEmpty()) {
                MenuItem("Alle Downloads dieser Serie löschen", Icons.Outlined.Delete) { open = false; onDelete(false) }
            }
        }
    }
}

/** „löschen“ und „laden“ über den Folgen; ein Pfeil daneben wählt zwischen allen und nur (un)gesehenen. */
@Composable
private fun DownloadActions(
    slug: String,
    state: SeriesUiState,
    library: LibrarySnapshot,
    settings: AppSettings,
    items: List<DownloadItem>,
    onLoad: (List<EpisodeRef>) -> Unit,
    onDelete: (watchedOnly: Boolean) -> Unit,
) {
    val repo = LocalAppContainer.current.settings
    val season = state.selectedSeason
    val own = items.filter { it.record.series.slug == slug && it.record.episode.season == season }
    val finished = own.filter { it.isCompleted }
    val watched = finished.count { library.progress(it.record.episode)?.watched == true }
    val taken = own.filterNot { it.phase is DownloadPhase.Failed }.mapTo(HashSet()) { it.id }
    val released = state.currentEpisodes.filterNot { it.isUpcoming }
    val all = released.filter { it.id !in taken }
    val unwatched = all.filter { library.progress(it)?.watched != true }
    if (finished.isEmpty() && all.isEmpty()) return
    val noun = if (season == 0) "Filme" else "Folgen"
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = Metrics.ScreenPadding).padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (finished.isNotEmpty()) {
            val canSwitch = watched in 1..<finished.size
            val watchedOnly = canSwitch && settings.deleteWatchedOnly
            SwitchableButton(
                "${if (watchedOnly) "Gesehene" else "Alle"} löschen", Icons.Outlined.Delete, AniworldColors.AccentPink,
                if (canSwitch) listOf("Alle (${finished.size})", "Nur gesehene ($watched)") else emptyList(), if (watchedOnly) 1 else 0,
                onSelect = { i -> repo.update { it.copy(deleteWatchedOnly = i == 1) } },
            ) { onDelete(watchedOnly) }
        } else {
            Box(Modifier)
        }
        if (all.isNotEmpty()) {
            val canSwitch = unwatched.isNotEmpty() && unwatched.size < all.size
            val loadAll = unwatched.isEmpty() || (canSwitch && settings.loadWatchedToo)
            val isRest = !loadAll && unwatched.size < released.size
            SwitchableButton(
                "${if (isRest) "Restliche" else "Alle"} ${if (finished.isEmpty()) "$noun " else ""}laden", Icons.Outlined.Download, AniworldColors.Accent,
                if (canSwitch) listOf("Nur ungesehene (${unwatched.size})", "Alle (${all.size})") else emptyList(), if (loadAll) 1 else 0,
                onSelect = { i -> repo.update { it.copy(loadWatchedToo = i == 1) } },
            ) { onLoad(if (loadAll) all else unwatched) }
        }
    }
}

@Composable
private fun SwitchableButton(
    title: String, icon: ImageVector, tint: Color, options: List<String>, selected: Int, onSelect: (Int) -> Unit, onClick: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.clip(CircleShape).background(AniworldColors.SurfaceHigh), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clickable(onClick = onClick).padding(start = 14.dp, end = if (options.isEmpty()) 14.dp else 8.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (options.isNotEmpty()) {
            Box {
                Box(Modifier.clickable { open = true }.padding(start = 6.dp, end = 12.dp, top = 11.dp, bottom = 11.dp)) {
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = "Auswahl ändern", tint = AniworldColors.TextSecondary, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(open, onDismissRequest = { open = false }, containerColor = AniworldColors.SurfaceHigh) {
                    options.forEachIndexed { i, option ->
                        DropdownMenuItem(
                            text = { Text(option, color = if (i == selected) AniworldColors.Accent else Color.White) },
                            onClick = { open = false; onSelect(i) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageMenu(selected: StreamLanguage, onSelect: (StreamLanguage) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.Language, contentDescription = "Sprache", tint = Color.White) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = AniworldColors.SurfaceHigh) {
            StreamLanguage.entries.forEach { language ->
                DropdownMenuItem(
                    text = { Text(language.displayName) },
                    leadingIcon = {
                        RadioButton(
                            selected = language == selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = AniworldColors.Accent),
                        )
                    },
                    onClick = { open = false; onSelect(language) },
                )
            }
        }
    }
}
