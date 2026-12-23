package io.github.emanschi.aniworldandroid.data

import io.github.emanschi.aniworldandroid.core.download.WatchedDownloads
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.json.SafeFile
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.library.CustomSkip
import io.github.emanschi.aniworldandroid.core.library.EpisodeProgress
import io.github.emanschi.aniworldandroid.core.library.FavoriteEntry
import io.github.emanschi.aniworldandroid.core.library.IntroLength
import io.github.emanschi.aniworldandroid.core.library.Library
import io.github.emanschi.aniworldandroid.core.library.LibraryJson
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.library.apply
import io.github.emanschi.aniworldandroid.core.library.exportState
import java.io.File

/** Unveränderlicher Stand der Bibliothek für die Oberfläche. */
data class LibrarySnapshot(
    val favorites: List<FavoriteEntry> = emptyList(),
    val history: List<WatchEntry> = emptyList(),
    val progress: Map<String, EpisodeProgress> = emptyMap(),
    val languages: Map<String, StreamLanguage> = emptyMap(),
    val customSkips: List<CustomSkip> = emptyList(),
    val introLengths: List<IntroLength> = emptyList(),
    val mutedSkipPromptSlugs: Set<String> = emptySet(),
) {
    fun isFavorite(slug: String) = favorites.any { it.series.slug == slug }
    fun progress(episode: EpisodeRef) = progress[episode.id]
    fun lastWatched(slug: String) = history.firstOrNull { it.series.slug == slug }
}

/**
 * Bibliothek mit fester öffentlicher API (Gegenstück zu `LibraryStore`): Favoriten, Weiterschauen, Fortschritt.
 * Gespeichert als `library.json` im App-Ordner, gebündelt 1,5 s nach einer Änderung und sofort bei [flush].
 * Nur vom Hauptthread aufrufen.
 */
class LibraryRepository(private val file: File) {
    private val loaded = SafeFile.load(file, counts = LibraryJson::entryCounts, decode = { LibraryJson.decode(it) })
    private val library: Library = loaded.value ?: Library()

    /** Die gespeicherte Datei war beim Start unlesbar; sie liegt als Kopie daneben. */
    val wasDamaged: Boolean = loaded.damaged
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var saveJob: Job? = null
    private val _state = MutableStateFlow(snapshot())

    val state: StateFlow<LibrarySnapshot> = _state.asStateFlow()

    /** Aktueller Stand (ohne Flow), z. B. für den Player. */
    val current: LibrarySnapshot get() = _state.value

    fun toggleFavorite(series: SeriesSummary) = change { library.toggleFavorite(series) }
    fun removeFavorite(slug: String) = change { library.removeFavorite(slug) }
    fun refreshCover(series: SeriesSummary) { if (library.refreshCover(series)) publish() }

    fun updateProgress(series: SeriesSummary, episode: EpisodeRef, language: StreamLanguage?, position: Double, duration: Double) =
        change { library.updateProgress(series, episode, language, position, duration) }

    fun setWatched(watched: Boolean, episode: EpisodeRef, series: SeriesSummary) = change { library.setWatched(watched, episode, series) }
    fun markWatchedUpTo(episode: EpisodeRef, episodes: List<EpisodeRef>, series: SeriesSummary) =
        change { library.markWatchedUpTo(episode, episodes, series) }
    fun markWatched(episodes: List<EpisodeRef>, series: SeriesSummary) = change { library.markWatched(episodes, series) }
    fun allWatched(episodes: List<EpisodeRef>) = library.allWatched(episodes)
    fun hasProgress(seriesSlug: String, season: Int? = null) = library.hasProgress(seriesSlug, season)
    fun resetProgress(seriesSlug: String, season: Int? = null, episodeId: String? = null) =
        change { library.resetProgress(seriesSlug, season, episodeId) }
    fun removeFromHistory(slug: String) = change { library.removeFromHistory(slug) }
    fun clearHistory() = change { library.clearHistory() }
    fun preferredLanguage(seriesSlug: String) = library.preferredLanguage(seriesSlug)
    fun setPreferredLanguage(language: StreamLanguage, seriesSlug: String) = change { library.setPreferredLanguage(language, seriesSlug) }

    fun customSkip(seriesSlug: String, season: Int, episode: Int) = library.customSkip(seriesSlug, season, episode)
    fun setCustomSkip(skip: CustomSkip) = change { library.setCustomSkip(skip) }
    fun removeCustomSkip(key: String) = change { library.removeCustomSkip(key) }
    fun introLength(seriesSlug: String, season: Int, episode: Int) = library.introLength(seriesSlug, season, episode)
    fun setIntroLength(length: IntroLength) = change { library.setIntroLength(length) }
    fun removeIntroLength(key: String) = change { library.removeIntroLength(key) }
    fun isSkipPromptMuted(seriesSlug: String) = library.isSkipPromptMuted(seriesSlug)
    fun muteSkipPrompt(seriesSlug: String) = change { library.muteSkipPrompt(seriesSlug) }
    fun resetMutedSkipPrompts() = change { library.resetMutedSkipPrompts() }
    fun knownTitle(slug: String) = library.knownTitle(slug)

    /** Nach „Alles zurücksetzen“: auch die automatischen Sicherungen verschwinden. */
    var onReset: (() -> Unit)? = null

    fun resetAll() {
        library.resetAll()
        onReset?.invoke()
        publish()
        onChange?.invoke()
        flush()
    }

    /** Schreibt sofort (beim Wechsel in den Hintergrund). */
    fun flush() {
        saveJob?.cancel()
        saveJob = null
        write(LibraryJson.encode(library))
    }

    // Abgleich (Ordner-Sync)

    /** Wird nach jeder lokalen Änderung aufgerufen, nicht nach [apply]. */
    var onChange: (() -> Unit)? = null

    /** Der synchronisierbare Stand. */
    fun exportState(): LibraryState = library.exportState()

    /** Eine Folge wurde auf diesem Gerät gesehen (Slug der Serie). */
    var onWatched: ((String) -> Unit)? = null

    /** Folgen, die laut Abgleich auf einem anderen Gerät gesehen wurden. */
    var onRemoteWatched: ((Set<String>) -> Unit)? = null

    /** Ersetzt die Bibliothek durch einen zusammengeführten Stand (ohne [onChange]). */
    fun apply(merged: LibraryState) {
        val before = library.progressByEpisode
        if (!library.apply(merged)) return
        publish()
        newlyWatched(before).takeIf { it.isNotEmpty() }?.let { onRemoteWatched?.invoke(it) }
    }

    private fun change(block: () -> Unit) {
        val before = library.progressByEpisode
        block()
        publish()
        onChange?.invoke()
        newlyWatched(before).mapNotNullTo(HashSet(), WatchedDownloads::slugOf).forEach { onWatched?.invoke(it) }
    }

    private fun newlyWatched(before: Map<String, EpisodeProgress>): Set<String> {
        val now = library.progressByEpisode
        if (now === before) return emptySet()
        return now.filter { (id, p) -> p.watched && before[id]?.watched != true }.keys
    }

    private fun publish() {
        _state.value = snapshot()
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1_500)
            val json = LibraryJson.encode(library)
            launch(Dispatchers.IO) { write(json) }
        }
    }

    @Synchronized
    private fun write(json: String) {
        runCatching { SafeFile.write(file, json) }
    }

    private fun snapshot() = LibrarySnapshot(
        favorites = library.favorites,
        history = library.history,
        progress = library.progressByEpisode,
        languages = library.languageBySlug,
        customSkips = library.customSkipList,
        introLengths = library.introLengthList,
        mutedSkipPromptSlugs = library.mutedSkipPromptSlugs,
    )
}
