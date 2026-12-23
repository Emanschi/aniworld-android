package io.github.emanschi.aniworldandroid.ui.library

import io.github.emanschi.aniworldandroid.player.CaughtUp
import io.github.emanschi.aniworldandroid.player.PlaybackCoordinator
import io.github.emanschi.aniworldandroid.ui.components.NewEpisodeBadge
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.data.FavoritesSort
import io.github.emanschi.aniworldandroid.ui.Format
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.EmptyStateView
import io.github.emanschi.aniworldandroid.ui.components.LargeTitle
import io.github.emanschi.aniworldandroid.ui.components.ProgressBar
import io.github.emanschi.aniworldandroid.ui.components.SeriesCover
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics

/** Tab „Favoriten“ (Gegenstück zu `FavoritesView`). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoritesScreen(onOpenSeries: (SeriesSummary) -> Unit, onOpenDownloads: () -> Unit) {
    val library = LocalAppContainer.current.library
    val snapshot by library.state.collectAsStateWithLifecycle()
    val settingsRepo = LocalAppContainer.current.settings
    val settings by settingsRepo.state.collectAsStateWithLifecycle()
    val sort = settings.favoritesSort
    var sortMenu by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }

    val series = when (sort) {
        FavoritesSort.Recent -> snapshot.favorites.sortedByDescending { it.addedAt }.map { it.series }
        FavoritesSort.Alphabetical -> snapshot.favorites.map { it.series }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    }

    Column(Modifier.fillMaxSize()) {
        LargeTitle("Favoriten") {
            IconButton(onClick = onOpenDownloads) {
                Icon(Icons.Outlined.Download, contentDescription = "Downloads", tint = Color.White)
            }
            Box {
                IconButton(onClick = { sortMenu = true }, enabled = series.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sortierung", tint = if (series.isNotEmpty()) Color.White else AniworldColors.TextTertiary)
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    for (option in FavoritesSort.entries) {
                        DropdownMenuItem(
                            text = { Text(option.title) },
                            leadingIcon = { if (option == sort) Icon(Icons.Filled.Check, contentDescription = null) },
                            onClick = {
                                settingsRepo.update { it.copy(favoritesSort = option) }
                                sortMenu = false
                            },
                        )
                    }
                }
            }
        }
        if (series.isEmpty()) {
            EmptyStateView(
                Icons.Outlined.FavoriteBorder,
                "Keine Favoriten",
                "Tippe auf der Seite einer Serie auf das Herz, um sie hier zu speichern.",
                Modifier.weight(1f),
            )
        } else {
            LazyVerticalGrid(
                columns = io.github.emanschi.aniworldandroid.ui.search.PosterColumns,
                contentPadding = PaddingValues(start = Metrics.ScreenPadding, end = Metrics.ScreenPadding, top = 8.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(series, key = { it.slug }) { s ->
                    Box {
                        Column(
                            Modifier.combinedClickable(onClick = { onOpenSeries(s) }, onLongClick = { menuFor = s.slug }),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box {
                                SeriesCover(s, Modifier.fillMaxWidth())
                                NewEpisodeBadge(s.slug, Modifier.align(Alignment.TopStart))
                            }
                            Text(s.title, style = AppFont.Caption, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = menuFor == s.slug, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(
                                text = { Text("Aus Favoriten entfernen", color = AniworldColors.AccentPink) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = AniworldColors.AccentPink) },
                                onClick = { library.removeFavorite(s.slug); menuFor = null },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Tab „Weiterschauen“ (Gegenstück zu `HistoryView`). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(onOpenSeries: (SeriesSummary) -> Unit, onResume: (WatchEntry) -> Unit, onOpenStats: () -> Unit) {
    val library = LocalAppContainer.current.library
    val snapshot by library.state.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val history = snapshot.history
    val caughtUp by LocalAppContainer.current.playback.caughtUp.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        LargeTitle("Weiterschauen") {
            IconButton(onClick = onOpenStats) {
                Icon(Icons.Outlined.BarChart, contentDescription = "Statistiken", tint = Color.White)
            }
            IconButton(onClick = { confirmClear = true }, enabled = history.isNotEmpty()) {
                Icon(Icons.Outlined.Delete, contentDescription = "Verlauf löschen", tint = if (history.isNotEmpty()) Color.White else AniworldColors.TextTertiary)
            }
        }
        if (history.isEmpty()) {
            EmptyStateView(
                Icons.Outlined.PlayCircle,
                "Noch nichts angesehen",
                "Folgen, die du anschaust, erscheinen hier – so kannst du jederzeit dort weitermachen, wo du aufgehört hast.",
                Modifier.weight(1f),
            )
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
                items(history, key = { it.series.slug }) { entry ->
                    val dismiss = rememberSwipeToDismissBoxState()
                    SwipeToDismissBox(
                        state = dismiss,
                        enableDismissFromStartToEnd = false,
                        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) library.removeFromHistory(entry.series.slug) },
                        backgroundContent = {
                            if (dismiss.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                                Box(
                                    Modifier.fillMaxSize().background(AniworldColors.AccentPink.copy(alpha = 0.85f)).padding(end = 24.dp),
                                    contentAlignment = Alignment.CenterEnd,
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Entfernen", tint = Color.White)
                                }
                            }
                        },
                    ) {
                        Box {
                            HistoryRow(
                                entry,
                                PlaybackCoordinator.caughtUp(entry, caughtUp),
                                Modifier.combinedClickable(onClick = { onResume(entry) }, onLongClick = { menuFor = entry.series.slug }),
                            )
                            DropdownMenu(expanded = menuFor == entry.series.slug, onDismissRequest = { menuFor = null }) {
                                DropdownMenuItem(text = { Text("Zur Serie") }, onClick = { menuFor = null; onOpenSeries(entry.series) })
                                DropdownMenuItem(
                                    text = { Text("Entfernen", color = AniworldColors.AccentPink) },
                                    onClick = { menuFor = null; library.removeFromHistory(entry.series.slug) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Gesamten Verlauf löschen?") },
            text = { Text("Favoriten bleiben erhalten.") },
            confirmButton = {
                TextButton(onClick = { library.clearHistory(); confirmClear = false }) {
                    Text("Verlauf löschen", color = AniworldColors.AccentPink)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun HistoryRow(entry: WatchEntry, caughtUp: CaughtUp?, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Metrics.ScreenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(150.dp)) {
            SeriesCover(entry.series, Modifier.fillMaxWidth(), aspect = 16f / 9f, cornerRadius = 12.dp)
            ProgressBar(
                if (entry.isFinished) 1.0 else entry.fraction,
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 6.dp),
                height = 3.dp,
            )
            Box(
                Modifier.align(Alignment.Center).size(30.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.series.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val title = entry.episode.title.trim()
            Text(
                if (title.isEmpty()) entry.episode.code else "${entry.episode.code} · $title",
                color = AniworldColors.TextSecondary, style = AppFont.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(Format.relative(entry.updatedAt), color = AniworldColors.TextTertiary, style = AppFont.Caption)
            if (entry.isFinished) {
                Row(
                    Modifier.padding(top = 2.dp)
                        .then(
                            if (caughtUp == null) Modifier.background(AniworldColors.AccentGradient, RoundedCornerShape(50))
                            else Modifier.background(AniworldColors.SurfaceHigh, RoundedCornerShape(50)),
                        ).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (caughtUp == null) Icon(Icons.Filled.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(caughtUp?.label ?: "Nächste Folge", color = Color.White, fontWeight = FontWeight.Bold, style = AppFont.Caption)
                }
            }
        }
    }
}
