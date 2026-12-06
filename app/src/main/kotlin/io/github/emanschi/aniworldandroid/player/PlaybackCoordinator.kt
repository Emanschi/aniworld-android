package io.github.emanschi.aniworldandroid.player

import android.content.Context
import android.content.Intent
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/** Eine laufende Wiedergabe. */
data class PlaybackSession(
    val series: SeriesSummary,
    val episode: EpisodeRef,
    val seasonEpisodes: List<EpisodeRef>,
    val language: StreamLanguage?,
    /** null = gespeicherten Fortschritt nutzen, 0 = von vorne. */
    val startAt: Double?,
    val id: String = UUID.randomUUID().toString(),
)

/**
 * Einziger Einstieg in die Wiedergabe (Gegenstück zu `PlaybackCoordinator`). Screens rufen [play] bzw.
 * [resume]; der Player selbst läuft in der [PlayerActivity].
 */
class PlaybackCoordinator(
    context: Context,
    private val service: AniworldService,
    private val library: LibraryRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _session = MutableStateFlow<PlaybackSession?>(null)
    val session = _session.asStateFlow()
    private var resumeJob: Job? = null

    fun play(
        series: SeriesSummary,
        episode: EpisodeRef,
        seasonEpisodes: List<EpisodeRef> = emptyList(),
        language: StreamLanguage? = null,
        fromStart: Boolean = false,
    ) {
        resumeJob?.cancel()
        _session.value = PlaybackSession(
            series = series,
            episode = episode,
            seasonEpisodes = seasonEpisodes,
            language = language ?: library.preferredLanguage(series.slug),
            startAt = if (fromStart) 0.0 else null,
        )
        appContext.startActivity(
            Intent(appContext, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    /** „Weiterschauen“: angefangene Folge fortsetzen, bei einer fertigen die nächste von vorne. */
    fun resume(entry: WatchEntry) {
        resumeJob?.cancel()
        if (!entry.isFinished) {
            play(entry.series, entry.episode, language = entry.language)
            return
        }
        resumeJob = scope.launch {
            val next = nextEpisode(entry.episode, entry.series, emptyList())
            if (next != null) play(entry.series, next.first, next.second, entry.language, fromStart = true)
            else play(entry.series, entry.episode, language = entry.language, fromStart = true)
        }
    }

    /** Die nächste erschienene Folge (auch über Staffelgrenzen) samt Folgenliste ihrer Staffel. */
    suspend fun nextEpisode(after: EpisodeRef, series: SeriesSummary, seasonEpisodes: List<EpisodeRef>): Pair<EpisodeRef, List<EpisodeRef>>? {
        var current = seasonEpisodes.filter { it.season == after.season }
        if (current.none { it.id == after.id }) {
            current = runCatching { service.episodes(series.slug, after.season) }.getOrNull() ?: return null
        }
        val sorted = current.sortedBy { it.number }
        sorted.firstOrNull { it.number > after.number && !it.isUpcoming }?.let { return it to sorted }
        if (sorted.any { it.number > after.number && it.isUpcoming }) return null
        if (after.season == 0) return null
        val detail = runCatching { service.seriesDetail(series.slug) }.getOrNull() ?: return null
        for (number in detail.seasons.map { it.number }.filter { it > after.season }.sorted()) {
            val eps = runCatching { service.episodes(series.slug, number) }.getOrNull() ?: continue
            val ordered = eps.sortedBy { it.number }
            ordered.firstOrNull { !it.isUpcoming }?.let { return it to ordered }
        }
        return null
    }

    /** Der Player hat auf eine andere Folge gewechselt. */
    fun updateEpisode(episode: EpisodeRef, seasonEpisodes: List<EpisodeRef>) {
        _session.update { it?.copy(episode = episode, seasonEpisodes = seasonEpisodes) }
    }

    fun dismiss() {
        _session.value = null
    }
}
