package io.github.emanschi.aniworldandroid.ui.series

import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import java.time.Duration
import java.time.Instant
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeasonRef
import io.github.emanschi.aniworldandroid.core.SeriesDetail
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.StatsRepository
import io.github.emanschi.aniworldandroid.ui.components.LoadPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Zustand der Serienseite. */
data class SeriesUiState(
    val detail: SeriesDetail? = null,
    val detailPhase: LoadPhase = LoadPhase.Loading,
    val selectedSeason: Int? = null,
    val episodesBySeason: Map<Int, List<EpisodeRef>> = emptyMap(),
    val episodesPhase: LoadPhase = LoadPhase.Loading,
) {
    val seasons: List<SeasonRef> get() = detail?.seasons.orEmpty()
    val currentEpisodes: List<EpisodeRef> get() = selectedSeason?.let { episodesBySeason[it] }.orEmpty()

    /** Erste Folge der ersten regulären Staffel; Filme nur, wenn es nichts anderes gibt. */
    val firstEpisode: EpisodeRef?
        get() {
            episodesBySeason.keys.filter { it > 0 }.minOrNull()?.let { s -> episodesBySeason[s]?.firstOrNull()?.let { return it } }
            val films = episodesBySeason[0]?.firstOrNull()
            return if (films != null && seasons.all { it.isFilms }) films else null
        }
}

/** Gegenstück zu `SeriesDetailViewModel`. */
class SeriesViewModel(
    private val service: AniworldService,
    val library: LibraryRepository,
    private val series: SeriesSummary,
    private val stats: StatsRepository,
    private val log: EventLog,
    private val onSeen: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(SeriesUiState())
    val state = _state.asStateFlow()
    private var seasonJob: Job? = null

    private var loadedAt: Instant = Instant.EPOCH
    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    init { load() }

    /** Zurück auf der Seite: nach längerer Pause neu laden, nach einem Fehler gleich. */
    fun refreshIfStale() {
        if (Duration.between(loadedAt, Instant.now()) > Duration.ofMinutes(30) && loadedAt != Instant.EPOCH) refresh()
        else if (_state.value.detailPhase is LoadPhase.Failed) load()
    }

    /** Neu laden, ohne das Gezeigte zu verstecken; scheitert es, bleibt der alte Stand stehen. */
    fun refresh() {
        if (_refreshing.value) return
        if (_state.value.detail == null) return load()
        _refreshing.value = true
        viewModelScope.launch {
            try {
                val detail = service.seriesDetail(series.slug)
                val season = _state.value.selectedSeason
                val episodes = season?.let { service.episodes(series.slug, it) }
                _state.update {
                    // Andere Staffeln werden beim Antippen frisch geladen.
                    val map = if (season != null && episodes != null) mapOf(season to episodes) else emptyMap()
                    it.copy(detail = detail, detailPhase = LoadPhase.Loaded, episodesBySeason = map, episodesPhase = LoadPhase.Loaded)
                }
                // Während des Ladens kann eine andere Staffel gewählt worden sein.
                _state.value.selectedSeason?.takeIf { it != season }?.let(::selectSeason)
                loadedAt = Instant.now()
                onSeen()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.addError(LogStep.SeriesFailed, e)
            } finally {
                _refreshing.value = false
            }
        }
    }

    /** Die beste bekannte Zusammenfassung (Cover und Beschreibung aus der Serienseite ergänzt). */
    fun summary(): SeriesSummary {
        val detail = _state.value.detail ?: return series
        var s = detail.summary
        if (s.coverUrl == null) s = s.copy(coverUrl = detail.coverUrl ?: series.coverUrl)
        if (s.description.isEmpty()) s = s.copy(description = detail.description)
        return s
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(detailPhase = LoadPhase.Loading, episodesPhase = LoadPhase.Loading) }
            try {
                val detail = service.seriesDetail(series.slug)
                _state.update { it.copy(detail = detail, detailPhase = LoadPhase.Loaded) }
                loadedAt = Instant.now()
                onSeen()
                stats.noteSeries(detail)
                library.refreshCover(summary())
                val numbers = detail.seasons.map { it.number }
                val preferred = library.current.lastWatched(series.slug)?.episode?.season
                val target = preferred?.takeIf { it in numbers } ?: numbers.firstOrNull { it > 0 } ?: numbers.firstOrNull()
                if (target != null) selectSeason(target) else _state.update { it.copy(episodesPhase = LoadPhase.Loaded) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.addError(LogStep.SeriesFailed, e)
                _state.update { it.copy(detailPhase = LoadPhase.Failed(e)) }
            }
        }
    }

    fun retry() {
        val season = _state.value.selectedSeason
        if (_state.value.detail != null && season != null) selectSeason(season) else load()
    }

    fun selectSeason(number: Int) {
        _state.update { it.copy(selectedSeason = number) }
        if (_state.value.episodesBySeason.containsKey(number)) {
            _state.update { it.copy(episodesPhase = LoadPhase.Loaded) }
            return
        }
        seasonJob?.cancel()
        seasonJob = viewModelScope.launch {
            _state.update { it.copy(episodesPhase = LoadPhase.Loading) }
            try {
                val episodes = service.episodes(series.slug, number)
                _state.update {
                    val map = it.episodesBySeason + (number to episodes)
                    if (it.selectedSeason == number) it.copy(episodesBySeason = map, episodesPhase = LoadPhase.Loaded)
                    else it.copy(episodesBySeason = map)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.addError(LogStep.SeriesFailed, e)
                _state.update { if (it.selectedSeason == number) it.copy(episodesPhase = LoadPhase.Failed(e)) else it }
            }
        }
    }

    /** Alle regulären Folgen (lädt fehlende Staffeln nach); wirft, wenn eine Staffel nicht lädt. */
    private suspend fun allRegularEpisodes(): List<EpisodeRef> {
        val out = mutableListOf<EpisodeRef>()
        for (season in _state.value.seasons.filterNot { it.isFilms }) {
            val list = _state.value.episodesBySeason[season.number] ?: service.episodes(series.slug, season.number).also { eps ->
                _state.update { it.copy(episodesBySeason = it.episodesBySeason + (season.number to eps)) }
            }
            out += list
        }
        return out
    }

    /** Ganze Serie als gesehen markieren; `onFailed` bei Ladefehler. */
    fun markSeriesWatched(onFailed: () -> Unit) {
        viewModelScope.launch {
            try {
                library.markWatched(allRegularEpisodes(), summary())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFailed()
            }
        }
    }
}
