package io.github.emanschi.aniworldandroid.ui.home

import io.github.emanschi.aniworldandroid.download.DownloadItem
import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import io.github.emanschi.aniworldandroid.data.NetworkStatus
import io.github.emanschi.aniworldandroid.download.DownloadPhase
import io.github.emanschi.aniworldandroid.player.PlaybackCoordinator
import io.github.emanschi.aniworldandroid.ui.Format
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.ErrorInfo
import io.github.emanschi.aniworldandroid.ui.settings.ReportErrorButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import io.github.emanschi.aniworldandroid.core.stats.StatsPeriod
import io.github.emanschi.aniworldandroid.ui.stats.RecapBanner
import io.github.emanschi.aniworldandroid.ui.stats.RecapPrompt
import io.github.emanschi.aniworldandroid.ui.stats.RecapStory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.HomeSection
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.ui.appViewModel
import io.github.emanschi.aniworldandroid.ui.components.ContinueCard
import io.github.emanschi.aniworldandroid.ui.components.ErrorStateView
import io.github.emanschi.aniworldandroid.ui.components.LoadPhase
import io.github.emanschi.aniworldandroid.ui.components.PosterRow
import io.github.emanschi.aniworldandroid.ui.components.PosterRowSkeleton
import io.github.emanschi.aniworldandroid.ui.components.SectionHeader
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalTime

class HomeViewModel(
    private val service: AniworldService,
    val library: LibraryRepository,
    network: NetworkStatus,
    private val log: EventLog,
) : ViewModel() {
    private val _sections = MutableStateFlow<List<HomeSection>>(emptyList())
    val sections = _sections.asStateFlow()
    private val _phase = MutableStateFlow<LoadPhase>(LoadPhase.Loading)
    val phase = _phase.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()
    private var hasLoaded = false
    private var loadedAt: Instant = Instant.EPOCH
    private var job: Job? = null

    init {
        load()
        viewModelScope.launch {
            // Wieder online: eine gescheiterte Startseite von selbst nachladen.
            network.state.map { it.isOnline }.distinctUntilChanged().drop(1).collect { online ->
                if (online && _phase.value is LoadPhase.Failed) load(force = true)
            }
        }
    }

    /** Zurück nach längerer Pause: Die Listen sind dann alt. Nach einem Fehler gleich noch einmal. */
    fun refreshIfStale() {
        val stale = hasLoaded && Duration.between(loadedAt, Instant.now()) > Duration.ofMinutes(30)
        if (stale || _phase.value is LoadPhase.Failed) load(force = true)
    }

    fun load(force: Boolean = false) {
        if ((hasLoaded && !force) || job?.isActive == true) return
        job = viewModelScope.launch {
            if (!hasLoaded) _phase.value = LoadPhase.Loading else _refreshing.value = true
            try {
                val sections = service.homeSections()
                // Eine leere Startseite gibt es nicht, dann war etwas mit der Seite.
                if (sections.all { it.items.isEmpty() }) throw AniworldException.Parsing("Startseite ohne Einträge")
                _sections.value = sections
                loadedAt = Instant.now()
                log.add(LogStep.HomeLoaded)
                _phase.value = LoadPhase.Loaded
                hasLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.addError(LogStep.HomeFailed, e)
                if (_sections.value.isEmpty()) _phase.value = LoadPhase.Failed(e)
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun removeFromHistory(slug: String) = library.removeFromHistory(slug)
}

/** Startseite (Gegenstück zu `HomeView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSeries: (SeriesSummary) -> Unit,
    onResume: (WatchEntry) -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it.service, it.library, it.network, it.log) }
    val library by vm.library.state.collectAsStateWithLifecycle()
    val sections by vm.sections.collectAsStateWithLifecycle()
    val phase by vm.phase.collectAsStateWithLifecycle()
    val downloads by LocalAppContainer.current.downloads.items.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val statsRepo = io.github.emanschi.aniworldandroid.ui.LocalAppContainer.current.stats
    var recapCandidate by remember { mutableStateOf(RecapPrompt.candidate(context, statsRepo)) }
    var recapPeriod by remember { mutableStateOf<StatsPeriod?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.refreshIfStale() }
    recapPeriod?.let { p -> RecapStory(p, statsRepo.stats(p), onClose = { recapPeriod = null }) }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.load(force = true) }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item(key = "greeting") { Greeting(onOpenCalendar) }
            recapCandidate?.let { period ->
                item(key = "recap") {
                    RecapBanner(
                        period,
                        onOpen = { RecapPrompt.markSeen(context, period); recapCandidate = null; recapPeriod = period },
                        onDismiss = { RecapPrompt.markSeen(context, period); recapCandidate = null },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            (phase as? LoadPhase.Failed)?.let { failed ->
                // Oben und klein, damit Gespeichertes und Downloads im Blick bleiben.
                item(key = "error") { ErrorBanner(failed.error) { vm.load(force = true) } }
            }
            item(key = "continue") {
                if (library.history.isEmpty()) EmptyHistoryCard()
                else ContinueRow(library.history, onResume, onOpenSeries, vm::removeFromHistory)
            }
            if (downloads.isNotEmpty()) item(key = "downloads") { DownloadsCard(downloads, onOpenDownloads) }
            if (library.favorites.isNotEmpty()) {
                item(key = "favorites") {
                    PosterRow("Deine Favoriten", library.favorites.map { it.series }, onOpenSeries)
                }
            }
            when (phase) {
                LoadPhase.Loading -> {
                    item(key = "sk1") { PosterRowSkeleton() }
                    item(key = "sk2") { PosterRowSkeleton() }
                }
                is LoadPhase.Failed -> Unit // steht oben
                LoadPhase.Loaded -> items(sections, key = { "section-" + it.title }) { section ->
                    PosterRow(section.title, section.items, onOpenSeries)
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(error: Throwable, onRetry: () -> Unit) {
    val info = ErrorInfo.of(error)
    Column(
        Modifier.padding(horizontal = Metrics.ScreenPadding).fillMaxWidth()
            .background(AniworldColors.Surface, RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(info.icon, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(20.dp))
            Text(info.title, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        Text(info.message, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(onClick = onRetry) { Text("Erneut versuchen", color = AniworldColors.Accent) }
            ReportErrorButton()
        }
    }
}

/** Weg zu den Downloads, nur wenn es welche gibt. */
@Composable
private fun DownloadsCard(items: List<DownloadItem>, onOpen: () -> Unit) {
    val done = items.count { it.isCompleted }
    val failed = items.count { it.phase is DownloadPhase.Failed }
    val waiting = items.size - done - failed
    val text = buildList {
        if (done > 0) {
            add(if (done == 1) "1 Folge" else "$done Folgen")
            add(Format.bytes(items.filter { it.isCompleted }.sumOf { it.bytes }))
        }
        if (waiting > 0) add("$waiting in Arbeit")
        if (failed > 0) add("$failed fehlgeschlagen")
    }.joinToString(" · ")
    Row(
        Modifier.padding(horizontal = Metrics.ScreenPadding).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(AniworldColors.Surface).clickable(onClick = onOpen).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Filled.DownloadForOffline, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text("Downloads", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(text, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AniworldColors.TextTertiary)
    }
}

@Composable
private fun Greeting(onOpenCalendar: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = Metrics.ScreenPadding)
            .padding(top = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(greetingText(), style = AppFont.display(32), color = Color.White)
            Text("Was schauen wir heute?", style = MaterialTheme.typography.bodyMedium, color = AniworldColors.TextSecondary)
        }
        IconButton(
            onClick = onOpenCalendar,
            modifier = Modifier.size(44.dp).background(AniworldColors.SurfaceHigh, CircleShape),
        ) {
            Icon(Icons.Outlined.CalendarMonth, contentDescription = "Veröffentlichungskalender", tint = Color.White)
        }
    }
}

internal fun greetingText(hour: Int = LocalTime.now().hour): String = when (hour) {
    in 5..10 -> "Guten Morgen"
    in 11..17 -> "Hallo"
    in 18..22 -> "Guten Abend"
    else -> "Gute Nacht"
}

@Composable
private fun ContinueRow(
    history: List<WatchEntry>,
    onResume: (WatchEntry) -> Unit,
    onOpenSeries: (SeriesSummary) -> Unit,
    onRemove: (String) -> Unit,
) {
    val caughtUp by LocalAppContainer.current.playback.caughtUp.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Weiterschauen")
        LazyRow(
            contentPadding = PaddingValues(horizontal = Metrics.ScreenPadding, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(history, key = { it.id }) { entry ->
                var menu by remember { mutableStateOf(false) }
                Box {
                    ContinueCard(
                        entry, onClick = { onResume(entry) }, onLongClick = { menu = true },
                        caughtUp = PlaybackCoordinator.caughtUp(entry, caughtUp), onInfo = { onOpenSeries(entry.series) },
                    )
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = AniworldColors.SurfaceHigh) {
                        DropdownMenuItem(
                            text = { Text("Zur Serie") },
                            leadingIcon = { Icon(Icons.Outlined.ViewCarousel, null) },
                            onClick = { menu = false; onOpenSeries(entry.series) },
                        )
                        DropdownMenuItem(
                            text = { Text("Aus Verlauf entfernen", color = AniworldColors.AccentPink) },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = AniworldColors.AccentPink) },
                            onClick = { menu = false; onRemove(entry.series.slug) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHistoryCard() {
    Row(
        Modifier
            .padding(horizontal = Metrics.ScreenPadding)
            .fillMaxWidth()
            .background(AniworldColors.Surface, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(34.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Noch nichts angeschaut", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(
                "Starte eine Serie – hier findest du sie zum Weiterschauen wieder.",
                style = MaterialTheme.typography.bodySmall,
                color = AniworldColors.TextSecondary,
            )
        }
    }
}
