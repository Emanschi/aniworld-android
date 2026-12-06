package io.github.emanschi.aniworldandroid.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.browse.AlphaSection
import io.github.emanschi.aniworldandroid.core.browse.Browse
import io.github.emanschi.aniworldandroid.ui.appViewModel
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.EmptyStateView
import io.github.emanschi.aniworldandroid.ui.components.ErrorStateView
import io.github.emanschi.aniworldandroid.ui.components.LoadPhase
import io.github.emanschi.aniworldandroid.ui.components.PosterCard
import io.github.emanschi.aniworldandroid.ui.components.SkeletonBox
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Spalten des Poster-Rasters wie unter iOS (mindestens 105 dp breit). */
internal val PosterColumns = GridCells.Adaptive(105.dp)

/** Platzhalter-Raster beim Laden. */
internal fun LazyGridScope.skeletonItems(count: Int = 9) {
    items(count) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkeletonBox(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
            SkeletonBox(Modifier.fillMaxWidth().height(10.dp), cornerRadius = 4.dp)
        }
    }
}

internal fun LazyGridScope.posterItems(list: List<SeriesSummary>, onOpen: (SeriesSummary) -> Unit) {
    items(list, key = { it.slug }) { series -> PosterCard(series, onClick = { onOpen(series) }) }
}

internal fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

/** „120 Serien geladen, lädt weitere …“ */
@Composable
internal fun LoadingMoreRow(count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), color = AniworldColors.TextSecondary, strokeWidth = 2.dp)
        Text(
            "  $count Serien geladen, lädt weitere …",
            style = MaterialTheme.typography.bodySmall,
            color = AniworldColors.TextSecondary,
        )
    }
}

// MARK: Genre

class GenreSeriesViewModel(private val service: AniworldService, private val slug: String) : ViewModel() {
    private val _series = MutableStateFlow<List<SeriesSummary>>(emptyList())
    val series = _series.asStateFlow()
    private val _phase = MutableStateFlow<LoadPhase>(LoadPhase.Loading)
    val phase = _phase.asStateFlow()
    private val _loadingMore = MutableStateFlow(false)
    val loadingMore = _loadingMore.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _phase.value = LoadPhase.Loading
            _loadingMore.value = true
            try {
                val result = service.seriesInGenre(slug) { partial ->
                    if (partial.isNotEmpty() && partial.size >= _series.value.size) {
                        _series.value = partial
                        _phase.value = LoadPhase.Loaded
                    }
                }
                _series.value = result
                _phase.value = LoadPhase.Loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _phase.value = if (_series.value.isEmpty()) LoadPhase.Failed(e) else LoadPhase.Loaded
            } finally {
                _loadingMore.value = false
            }
        }
    }
}

/** Alle Serien eines Genres als Poster-Raster (Gegenstück zu `GenreSeriesView`). */
@Composable
fun GenreSeriesScreen(slug: String, name: String, onBack: () -> Unit, onOpenSeries: (SeriesSummary) -> Unit) {
    val vm = appViewModel(key = "genre-$slug") { GenreSeriesViewModel(it.service, slug) }
    val series by vm.series.collectAsStateWithLifecycle()
    val phase by vm.phase.collectAsStateWithLifecycle()
    val loadingMore by vm.loadingMore.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        BackBar(name, onBack)
        when (val p = phase) {
            is LoadPhase.Failed -> ErrorStateView(p.error) { vm.load() }
            LoadPhase.Loaded if series.isEmpty() ->
                EmptyStateView(Icons.Outlined.Inbox, "Keine Serien", "Für dieses Genre wurden keine Serien gefunden.")
            else -> LazyVerticalGrid(
                columns = PosterColumns,
                contentPadding = PaddingValues(start = Metrics.ScreenPadding, end = Metrics.ScreenPadding, top = 8.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (phase == LoadPhase.Loading) skeletonItems() else posterItems(series, onOpenSeries)
                if (loadingMore && series.isNotEmpty()) fullWidth("more") { LoadingMoreRow(series.size) }
            }
        }
    }
}

// MARK: A–Z

class AllSeriesViewModel(private val service: AniworldService) : ViewModel() {
    private var all: List<SeriesSummary> = emptyList()
    private val _sections = MutableStateFlow<List<AlphaSection>>(emptyList())
    val sections = _sections.asStateFlow()
    private val _phase = MutableStateFlow<LoadPhase>(LoadPhase.Loading)
    val phase = _phase.asStateFlow()
    private var filter = ""

    init { load() }

    fun load() {
        viewModelScope.launch {
            _phase.value = LoadPhase.Loading
            try {
                all = service.allSeries()
                _sections.value = Browse.alphaSections(all, filter)
                _phase.value = LoadPhase.Loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _phase.value = LoadPhase.Failed(e)
            }
        }
    }

    fun setFilter(text: String) {
        filter = text
        _sections.value = Browse.alphaSections(all, text)
    }
}

/** Der ganze Katalog nach Anfangsbuchstaben mit Buchstaben-Leiste (Gegenstück zu `AllSeriesView`). */
@Composable
fun AllSeriesScreen(onBack: () -> Unit, onOpenSeries: (SeriesSummary) -> Unit) {
    val vm = appViewModel { AllSeriesViewModel(it.service) }
    val sections by vm.sections.collectAsStateWithLifecycle()
    val phase by vm.phase.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        BackBar("Alle Animes A–Z", onBack)
        SearchField(filter, { filter = it; vm.setFilter(it) }, "Titel filtern", Modifier.padding(horizontal = Metrics.ScreenPadding))
        when (val p = phase) {
            LoadPhase.Loading -> Column(
                Modifier.padding(horizontal = Metrics.ScreenPadding, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { repeat(10) { SkeletonBox(Modifier.fillMaxWidth().height(46.dp), cornerRadius = 12.dp) } }
            is LoadPhase.Failed -> ErrorStateView(p.error) { vm.load() }
            LoadPhase.Loaded ->
                if (sections.isEmpty()) EmptyStateView(Icons.Outlined.SearchOff, "Keine Treffer", "Kein Titel enthält „$filter“.")
                else AlphaList(sections, onOpenSeries)
        }
    }
}

@Composable
private fun AlphaList(sections: List<AlphaSection>, onOpenSeries: (SeriesSummary) -> Unit) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Index der Überschrift jedes Buchstabens in der flachen Liste.
    val headerIndex = remember(sections) {
        var i = 0
        sections.associate { s -> (s.letter to i).also { i += 1 + s.items.size } }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 32.dp), modifier = Modifier.fillMaxSize()) {
            sections.forEach { section ->
                stickyHeader(key = "h-" + section.letter) {
                    Text(
                        section.letter,
                        style = AppFont.SectionTitle,
                        color = AniworldColors.Accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AniworldColors.Background.copy(alpha = 0.92f))
                            .padding(horizontal = Metrics.ScreenPadding, vertical = 6.dp),
                    )
                }
                section.items.forEach { series ->
                    item(key = series.slug) {
                        Row(
                            Modifier
                                .padding(start = Metrics.ScreenPadding, end = 36.dp, bottom = 8.dp)
                                .fillMaxWidth()
                                .background(AniworldColors.Surface, RoundedCornerShape(12.dp))
                                .clickable { onOpenSeries(series) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                series.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 2,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AniworldColors.TextTertiary)
                        }
                    }
                }
            }
        }
        val letters = sections.map { it.letter }
        var lastJump by remember { mutableStateOf("") }
        fun jump(y: Float, height: Int) {
            if (letters.isEmpty() || height <= 0) return
            val index = (y / height * letters.size).toInt().coerceIn(0, letters.lastIndex)
            val letter = letters[index]
            if (letter != lastJump) {
                lastJump = letter
                scope.launch { listState.scrollToItem(headerIndex.getValue(letter)) }
            }
        }
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(vertical = 12.dp)
                .padding(end = 6.dp)
                .width(22.dp)
                .fillMaxHeight()
                .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(50))
                .pointerInput(letters) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            if (change.pressed) jump(change.position.y, size.height) else lastJump = ""
                        }
                    }
                },
        ) {
            letters.forEach { letter ->
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(letter, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AniworldColors.Accent)
                }
            }
        }
    }
}
