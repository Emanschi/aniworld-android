package io.github.emanschi.aniworldandroid.player

import io.github.emanschi.aniworldandroid.core.download.WatchedDownloads
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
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

/** Warum es nach einer Folge nicht weitergeht. */
enum class CaughtUp(val label: String) {
    /** Es gibt keine weitere Folge. */
    Finished("Alles gesehen"),
    /** Die nächste ist angekündigt, aber noch nicht erschienen. */
    Waiting("Wartet auf neue Folge"),
    Film("Film gesehen"),
    ;

    fun message(title: String): String = when (this) {
        Finished -> "Nach dieser Folge kommt bei „$title“ keine weitere. Zum erneuten Schauen tippe auf der Serienseite auf eine Folge."
        Waiting -> "Die nächste Folge von „$title“ ist noch nicht erschienen."
        Film -> "Das war der letzte Film von „$title“. Folgen findest du auf der Serienseite."
    }
}

/** Ergebnis der Suche nach der nächsten Folge. */
sealed interface NextEpisode {
    data class Found(val episode: EpisodeRef, val seasonEpisodes: List<EpisodeRef>) : NextEpisode
    data class None(val reason: CaughtUp) : NextEpisode
    /** Unklar, z. B. ohne Internet. */
    data object LookupFailed : NextEpisode
}

data class PlaybackNotice(val title: String, val message: String)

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
    private val prefs = appContext.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val _session = MutableStateFlow<PlaybackSession?>(null)
    val session = _session.asStateFlow()
    private var resumeJob: Job? = null

    /** Fertige Downloads einer Serie, damit es auch ohne Internet weitergeht. */
    var downloadedEpisodes: (slug: String) -> List<EpisodeRef> = { emptyList() }

    /** Pro Serie „<Folge>|<Grund>“, damit „Weiterschauen“ nicht jedes Mal nachsehen muss. */
    private val _caughtUp = MutableStateFlow(prefs.all.mapNotNull { (slug, v) -> (v as? String)?.let { slug to it } }.toMap())
    val caughtUp = _caughtUp.asStateFlow()

    private val _notice = MutableStateFlow<PlaybackNotice?>(null)
    val notice = _notice.asStateFlow()

    fun clearNotice() { _notice.value = null }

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
            when (val next = nextEpisode(entry.episode, entry.series, emptyList())) {
                is NextEpisode.Found -> play(entry.series, next.episode, next.seasonEpisodes, entry.language, fromStart = true)
                is NextEpisode.None -> _notice.value = PlaybackNotice(next.reason.label, next.reason.message(entry.series.title))
                NextEpisode.LookupFailed -> _notice.value = PlaybackNotice(
                    "Nächste Folge", "Die nächste Folge konnte nicht geladen werden. Prüfe deine Internetverbindung und versuche es erneut.",
                )
            }
        }
    }

    /** Die nächste erschienene Folge (auch über Staffelgrenzen) samt Folgenliste ihrer Staffel. */
    suspend fun nextEpisode(after: EpisodeRef, series: SeriesSummary, seasonEpisodes: List<EpisodeRef>): NextEpisode {
        val result = lookup(after, series, seasonEpisodes)
        note(series.slug, after, (result as? NextEpisode.None)?.reason, known = result != NextEpisode.LookupFailed)
        if (result != NextEpisode.LookupFailed) return result
        val downloaded = downloadedEpisodes(series.slug)
        val next = WatchedDownloads.next(after, downloaded) ?: return result
        return NextEpisode.Found(next, downloaded.filter { it.season == next.season })
    }

    private suspend fun lookup(after: EpisodeRef, series: SeriesSummary, seasonEpisodes: List<EpisodeRef>): NextEpisode {
        var current = seasonEpisodes.filter { it.season == after.season }
        if (current.none { it.id == after.id }) {
            current = attempt { service.episodes(series.slug, after.season) } ?: return NextEpisode.LookupFailed
        }
        val sorted = current.sortedBy { it.number }
        sorted.firstOrNull { it.number > after.number && !it.isUpcoming }?.let { return NextEpisode.Found(it, sorted) }
        if (sorted.any { it.number > after.number }) return NextEpisode.None(CaughtUp.Waiting)
        if (after.season == 0) return NextEpisode.None(CaughtUp.Film)
        val detail = attempt { service.seriesDetail(series.slug) } ?: return NextEpisode.LookupFailed
        var announced = false
        for (number in detail.seasons.map { it.number }.filter { it > after.season }.sorted()) {
            // Eine Staffel, die gerade nicht lädt, darf nicht unbemerkt übersprungen werden.
            val ordered = (attempt { service.episodes(series.slug, number) } ?: return NextEpisode.LookupFailed).sortedBy { it.number }
            ordered.firstOrNull { !it.isUpcoming }?.let { return NextEpisode.Found(it, ordered) }
            announced = announced || ordered.isNotEmpty()
        }
        return NextEpisode.None(if (announced) CaughtUp.Waiting else CaughtUp.Finished)
    }

    /** Folgen einer Staffel; ohne Internet die heruntergeladenen. */
    suspend fun seasonEpisodes(slug: String, season: Int): List<EpisodeRef> =
        attempt { service.episodes(slug, season) }?.sortedBy { it.number } ?: downloadedEpisodes(slug).filter { it.season == season }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun note(slug: String, after: EpisodeRef, reason: CaughtUp?, known: Boolean) {
        if (!known) return
        val value = reason?.let { "${after.id}|${it.name}" }
        if (_caughtUp.value[slug] == value) return
        _caughtUp.update { if (value == null) it - slug else it + (slug to value) }
        prefs.edit { if (value == null) remove(slug) else putString(slug, value) }
    }

    /** Der Player hat auf eine andere Folge gewechselt. */
    fun updateEpisode(episode: EpisodeRef, seasonEpisodes: List<EpisodeRef>) {
        _session.update { it?.copy(episode = episode, seasonEpisodes = seasonEpisodes) }
    }

    fun dismiss() {
        _session.value = null
    }

    companion object {
        /** Warum ein fertiger Eintrag in „Weiterschauen“ nicht weitergeht, null = unbekannt oder es geht weiter. */
        fun caughtUp(entry: WatchEntry, stored: Map<String, String>): CaughtUp? {
            if (!entry.isFinished) return null
            val value = stored[entry.series.slug] ?: return null
            if (value.substringBeforeLast('|') != entry.episode.id) return null
            return CaughtUp.entries.firstOrNull { it.name == value.substringAfterLast('|') }
        }
    }
}
