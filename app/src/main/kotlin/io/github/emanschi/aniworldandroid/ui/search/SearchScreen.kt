package io.github.emanschi.aniworldandroid.ui.search

import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.GenreRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.browse.Browse
import io.github.emanschi.aniworldandroid.ui.appViewModel
import io.github.emanschi.aniworldandroid.ui.components.Chip
import io.github.emanschi.aniworldandroid.ui.components.EmptyStateView
import io.github.emanschi.aniworldandroid.ui.components.ErrorStateView
import io.github.emanschi.aniworldandroid.ui.components.LargeTitle
import io.github.emanschi.aniworldandroid.ui.components.LoadPhase
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Suche nach Titel und/oder Genres (Gegenstück zu `SearchViewModel`). */
class SearchViewModel(private val service: AniworldService, context: Context, private val log: EventLog) : ViewModel() {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()
    private val _results = MutableStateFlow<List<SeriesSummary>>(emptyList())
    val results = _results.asStateFlow()
    private val _phase = MutableStateFlow<LoadPhase>(LoadPhase.Loaded)
    val phase = _phase.asStateFlow()
    private val _loadingMore = MutableStateFlow(false)
    val loadingMore = _loadingMore.asStateFlow()
    private val _genres = MutableStateFlow<List<GenreRef>>(emptyList())
    val genres = _genres.asStateFlow()
    private val _selected = MutableStateFlow<List<String>>(emptyList())
    val selected = _selected.asStateFlow()
    private val _recents = MutableStateFlow(readRecents())
    val recents = _recents.asStateFlow()

    private val genreCache = mutableMapOf<String, List<SeriesSummary>>()
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            runCatching { service.genres() }.onSuccess { _genres.value = it }
        }
    }

    fun setQuery(text: String) {
        _query.value = text
        scheduleSearch(debounce = text.isNotBlank())
    }

    fun toggle(genre: GenreRef) {
        _selected.update { if (genre.slug in it) it - genre.slug else it + genre.slug }
        scheduleSearch(debounce = false)
    }

    fun clearGenres() {
        _selected.value = emptyList()
        scheduleSearch(debounce = false)
    }

    fun retry() = scheduleSearch(debounce = false)

    private fun scheduleSearch(debounce: Boolean) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounce) delay(350)
            search(_query.value.trim(), _selected.value)
        }
    }

    private suspend fun search(query: String, genres: List<String>) {
        _loadingMore.value = false
        if (genres.isEmpty()) {
            if (query.isEmpty()) {
                _results.value = emptyList()
                _phase.value = LoadPhase.Loaded
                return
            }
            _phase.value = LoadPhase.Loading
            try {
                _results.value = service.search(query)
                _phase.value = LoadPhase.Loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _results.value = emptyList()
                _phase.value = LoadPhase.Failed(e)
                log.addError(LogStep.SearchFailed, e)
            }
            return
        }
        // Genre-Filter: Schnittmenge der Genre-Listen, Teil-Ergebnisse schon während des Ladens.
        val partial = mutableMapOf<String, List<SeriesSummary>>()
        fun list(slug: String) = genreCache[slug] ?: partial[slug]
        fun showIfComplete() {
            val lists = genres.map { list(it) ?: return }
            _results.value = Browse.intersect(lists, query)
            _phase.value = LoadPhase.Loaded
        }
        val missing = genres.filter { it !in genreCache }
        if (missing.isEmpty()) return showIfComplete()
        _phase.value = LoadPhase.Loading
        _loadingMore.value = true
        try {
            coroutineScope {
                missing.map { slug ->
                    async {
                        val full = service.seriesInGenre(slug) { part ->
                            partial[slug] = part
                            showIfComplete()
                        }
                        genreCache[slug] = full
                    }
                }.awaitAll()
            }
            _loadingMore.value = false
            showIfComplete()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _loadingMore.value = false
            _results.value = emptyList()
            _phase.value = LoadPhase.Failed(e)
            log.addError(LogStep.SearchFailed, e)
        }
    }

    fun rememberSearch() {
        val updated = Browse.rememberSearch(_recents.value, _query.value)
        if (updated == _recents.value) return
        _recents.value = updated
        prefs.edit { putString(RECENTS_KEY, updated.joinToString("\n")) }
    }

    fun clearRecents() {
        _recents.value = emptyList()
        prefs.edit { remove(RECENTS_KEY) }
    }

    private fun readRecents() = prefs.getString(RECENTS_KEY, "").orEmpty().split("\n").filter { it.isNotBlank() }

    private companion object {
        const val RECENTS_KEY = "recentSearches"
    }
}

@Composable
fun SearchScreen(onOpenSeries: (SeriesSummary) -> Unit, onOpenAllSeries: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm = appViewModel { SearchViewModel(it.service, context, it.log) }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val phase by vm.phase.collectAsStateWithLifecycle()
    val loadingMore by vm.loadingMore.collectAsStateWithLifecycle()
    val genres by vm.genres.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val trimmed = query.trim()
    val idle = trimmed.isEmpty() && selected.isEmpty()
    val open: (SeriesSummary) -> Unit = { vm.rememberSearch(); onOpenSeries(it) }

    Column(Modifier.fillMaxSize()) {
    LargeTitle("Suche")
    SearchField(
        query, vm::setQuery, "Serien suchen",
        Modifier.padding(horizontal = Metrics.ScreenPadding),
        onSubmit = { vm.rememberSearch(); focus.clearFocus() },
    )
    LazyVerticalGrid(
        columns = PosterColumns,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Metrics.ScreenPadding, end = Metrics.ScreenPadding, top = 18.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (genres.isNotEmpty()) {
            fullWidth("genres") {
                GenreFilter(genres, selected, vm::toggle, vm::clearGenres)
            }
        }
        when {
            idle -> {
                fullWidth("all") { BrowseAllRow(onOpenAllSeries) }
                fullWidth("recents") {
                    if (recents.isEmpty()) {
                        EmptyStateView(
                            Icons.Outlined.TravelExplore,
                            "Serien entdecken",
                            "Suche nach Titel oder wähle oben ein Genre – zum Beispiel „Naruto“ oder „Attack on Titan“.",
                        )
                    } else {
                        RecentSearches(recents, onPick = vm::setQuery, onClear = vm::clearRecents)
                    }
                }
            }
            phase is LoadPhase.Failed -> fullWidth("error") { ErrorStateView((phase as LoadPhase.Failed).error) { vm.retry() } }
            phase == LoadPhase.Loading || (results.isEmpty() && loadingMore) -> skeletonItems()
            results.isEmpty() -> fullWidth("empty") {
                if (trimmed.isEmpty()) {
                    EmptyStateView(Icons.Outlined.FilterAltOff, "Keine Treffer", "Zu dieser Genre-Auswahl wurden keine Serien gefunden.")
                } else {
                    EmptyStateView(Icons.Outlined.SearchOff, "Keine Ergebnisse für „$trimmed“", "Prüfe die Schreibweise oder versuche eine neue Suche.")
                }
            }
            else -> {
                posterItems(results, open)
                if (loadingMore) fullWidth("more") { LoadingMoreRow(results.size) }
            }
        }
    }
    }
}

/** Suchfeld im App-Stil (Gegenstück zu `.searchable`). */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: () -> Unit = {},
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) { Icon(Icons.Filled.Close, contentDescription = "Leeren") }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = AniworldColors.SurfaceHigh,
            unfocusedContainerColor = AniworldColors.SurfaceHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = AniworldColors.Accent,
            focusedLeadingIconColor = AniworldColors.TextSecondary,
            unfocusedLeadingIconColor = AniworldColors.TextSecondary,
            focusedPlaceholderColor = AniworldColors.TextTertiary,
            unfocusedPlaceholderColor = AniworldColors.TextTertiary,
        ),
    )
}

@Composable
private fun GenreFilter(genres: List<GenreRef>, selected: List<String>, onToggle: (GenreRef) -> Unit, onClear: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Genres", style = AppFont.SectionTitle, color = Color.White, modifier = Modifier.weight(1f))
            if (selected.isNotEmpty()) {
                TextButton(onClick = onClear) { Text("Zurücksetzen", color = AniworldColors.Accent) }
            }
        }
        // Der Rand des Rasters wird hier aufgehoben, damit die Chips bis zum Bildschirmrand laufen.
        LazyRow(
            Modifier.padding(horizontal = 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(genres, key = { it.slug }) { genre ->
                Chip(genre.name, selected = genre.slug in selected, onClick = { onToggle(genre) })
            }
        }
    }
}

@Composable
private fun BrowseAllRow(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AniworldColors.Surface, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            Icons.Outlined.SortByAlpha,
            contentDescription = null,
            tint = AniworldColors.Accent,
            modifier = Modifier.size(44.dp).background(AniworldColors.SurfaceHigh, CircleShape).padding(10.dp),
        )
        Column(Modifier.weight(1f)) {
            Text("Alle Animes A–Z", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text("Der komplette Katalog nach Anfangsbuchstaben", style = MaterialTheme.typography.bodySmall, color = AniworldColors.TextSecondary)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AniworldColors.TextTertiary)
    }
}

@Composable
private fun RecentSearches(recents: List<String>, onPick: (String) -> Unit, onClear: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Zuletzt gesucht", style = AppFont.SectionTitle, color = Color.White, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Löschen", color = AniworldColors.Accent) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            recents.forEach { term ->
                Row(
                    Modifier
                        .background(AniworldColors.SurfaceHigh, CircleShape)
                        .clickable { onPick(term) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, tint = AniworldColors.TextSecondary, modifier = Modifier.size(16.dp))
                    Text(term, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
