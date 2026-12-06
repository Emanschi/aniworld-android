package io.github.emanschi.aniworldandroid.ui.home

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

class HomeViewModel(private val service: AniworldService, val library: LibraryRepository) : ViewModel() {
    private val _sections = MutableStateFlow<List<HomeSection>>(emptyList())
    val sections = _sections.asStateFlow()
    private val _phase = MutableStateFlow<LoadPhase>(LoadPhase.Loading)
    val phase = _phase.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()
    private var hasLoaded = false

    init { load() }

    fun load(force: Boolean = false) {
        if (hasLoaded && !force) return
        viewModelScope.launch {
            if (!hasLoaded) _phase.value = LoadPhase.Loading else _refreshing.value = true
            try {
                _sections.value = service.homeSections()
                _phase.value = LoadPhase.Loaded
                hasLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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
) {
    val vm = appViewModel { HomeViewModel(it.service, it.library) }
    val library by vm.library.state.collectAsStateWithLifecycle()
    val sections by vm.sections.collectAsStateWithLifecycle()
    val phase by vm.phase.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val statsRepo = io.github.emanschi.aniworldandroid.ui.LocalAppContainer.current.stats
    var recapCandidate by remember { mutableStateOf(RecapPrompt.candidate(context, statsRepo)) }
    var recapPeriod by remember { mutableStateOf<StatsPeriod?>(null) }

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
            item(key = "continue") {
                if (library.history.isEmpty()) EmptyHistoryCard()
                else ContinueRow(library.history, onResume, onOpenSeries, vm::removeFromHistory)
            }
            if (library.favorites.isNotEmpty()) {
                item(key = "favorites") {
                    PosterRow("Deine Favoriten", library.favorites.map { it.series }, onOpenSeries)
                }
            }
            when (val p = phase) {
                LoadPhase.Loading -> {
                    item(key = "sk1") { PosterRowSkeleton() }
                    item(key = "sk2") { PosterRowSkeleton() }
                }
                is LoadPhase.Failed -> item(key = "error") { ErrorStateView(p.error) { vm.load(force = true) } }
                LoadPhase.Loaded -> items(sections, key = { "section-" + it.title }) { section ->
                    PosterRow(section.title, section.items, onOpenSeries)
                }
            }
        }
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Weiterschauen")
        LazyRow(
            contentPadding = PaddingValues(horizontal = Metrics.ScreenPadding, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(history, key = { it.id }) { entry ->
                var menu by remember { mutableStateOf(false) }
                Box {
                    ContinueCard(entry, onClick = { onResume(entry) }, onLongClick = { menu = true })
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
